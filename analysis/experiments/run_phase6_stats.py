#!/usr/bin/env python3
"""Phase 6 - statistical analysis: McNemar + Wilcoxon paired comparisons across the L1 -> L2 -> L2+inst -> L2-ML
ladder with a joint Holm correction, plus a cluster-robust logistic regression of node-level error."""

from __future__ import annotations

import csv
import sys
import time
from pathlib import Path

import pandas as pd
import yaml
from sklearn.ensemble import HistGradientBoostingClassifier

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from _common import load_l2_thresholds, load_merged_nodes
from recon.error_regression import build_regression_frame, fit_error_logit
from recon.ground_truth_alibaba import build_truth_edges
from recon.l2_ml import cross_validate, predecessor_map_from_predictions
from recon.metrics import compare
from recon.ml_features import FEATURE_GROUPS, build_pairs
from recon.paired_tests import holm_correction, mcnemar_test, wilcoxon_test
from recon.schema import AlibabaFrame
from recon.strategies_alibaba import l1, l2, l2_inst

ANALYSIS_ROOT = Path(__file__).resolve().parent.parent

LADDER_PAIRS = [("L1", "L2"), ("L2", "L2+inst"), ("L2+inst", "L2-ML")]


def _full_predecessor_map(all_keys: list, partial_map: dict) -> dict:
    predecessor = {key: None for key in all_keys}
    predecessor.update(partial_map)
    return predecessor


def _keys_by_trace(all_keys: list) -> dict[str, list]:
    grouped: dict[str, list] = {}
    for key in all_keys:
        grouped.setdefault(key[0], []).append(key)
    return grouped


def _per_trace_f1(ground_truth: dict, predecessor_map: dict, keys_by_trace: dict, trace_order: list) -> list[float]:
    return [compare(ground_truth, predecessor_map, keys_by_trace[traceid]).f1 for traceid in trace_order]


def _write_csv(rows: list[dict], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {path} ({len(rows)} rows)")


def main(config_path: Path) -> None:
    config = yaml.safe_load(config_path.read_text())
    root = ANALYSIS_ROOT

    t0 = time.time()
    nodes = load_merged_nodes(root, config["source_file"])
    print(f"loaded+merged {len(nodes)} nodes in {time.time() - t0:.1f}s")

    epsilon_ms, latency_quantile_ms = load_l2_thresholds(root, config["l2_thresholds_file"])
    frame = AlibabaFrame(nodes)
    all_keys = list(zip(nodes["traceid"], nodes["rpc_id"]))

    t0 = time.time()
    ground_truth = build_truth_edges(nodes)
    print(f"built ground truth in {time.time() - t0:.1f}s")

    t0 = time.time()
    strategy_maps = {
        "L1": l1(frame),
        "L2": l2(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
        "L2+inst": l2_inst(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
    }
    print(f"ran L1/L2/L2+inst in {time.time() - t0:.1f}s")

    t0 = time.time()
    pairs = build_pairs(frame, epsilon_ms, latency_quantile_ms, ground_truth)
    print(f"built {len(pairs)} L2-ML training pairs in {time.time() - t0:.1f}s")
    _, oof = cross_validate(pairs, "traceid", FEATURE_GROUPS["all"], lambda: HistGradientBoostingClassifier(),
                             config["n_splits"])
    strategy_maps["L2-ML"] = _full_predecessor_map(all_keys, predecessor_map_from_predictions(oof))
    print(f"L2-ML CV (HGB, by_trace) in {time.time() - t0:.1f}s")

    # --- McNemar (node-level, non-root nodes only - the population an edge is actually
    # predicted for; roots trivially agree across every strategy and would dilute the test).
    non_root_keys = [key for key, parent in ground_truth.items() if parent is not None]
    correctness = {
        name: [predecessor_map.get(key) == ground_truth[key] for key in non_root_keys]
        for name, predecessor_map in strategy_maps.items()
    }

    # --- Wilcoxon (trace-level F1), computed once per strategy and reused across pairs.
    t0 = time.time()
    keys_by_trace = _keys_by_trace(all_keys)
    trace_order = list(keys_by_trace.keys())
    per_trace_f1 = {
        name: _per_trace_f1(ground_truth, predecessor_map, keys_by_trace, trace_order)
        for name, predecessor_map in strategy_maps.items()
    }
    print(f"computed per-trace F1 for {len(strategy_maps)} strategies in {time.time() - t0:.1f}s")

    raw_rows = []
    for name_a, name_b in LADDER_PAIRS:
        mcnemar_result = mcnemar_test(correctness[name_a], correctness[name_b])
        raw_rows.append(
            {
                "pair": f"{name_a} vs {name_b}",
                "test": "mcnemar",
                "statistic": mcnemar_result.statistic,
                "n": mcnemar_result.n_discordant,
                "effect_size": mcnemar_result.error_rate_diff,
                "p_value_raw": mcnemar_result.p_value,
            }
        )

        wilcoxon_result = wilcoxon_test(per_trace_f1[name_a], per_trace_f1[name_b])
        raw_rows.append(
            {
                "pair": f"{name_a} vs {name_b}",
                "test": "wilcoxon",
                "statistic": wilcoxon_result.statistic,
                "n": wilcoxon_result.n_pairs,
                "effect_size": wilcoxon_result.median_diff,
                "p_value_raw": wilcoxon_result.p_value,
            }
        )

    adjusted = holm_correction([row["p_value_raw"] for row in raw_rows])
    for row, p_holm in zip(raw_rows, adjusted):
        row["p_value_holm"] = p_holm

    _write_csv(raw_rows, root / "results" / "phase6_paired_tests.csv")
    for row in raw_rows:
        print(row)

    # --- Logistic regression (L1, L2) of node-level error on ambiguity/concurrency/comm_class.
    ambiguity_df = pd.read_csv(root / config["ambiguity_file"])
    concurrency_df = pd.read_csv(root / config["concurrency_file"])
    delta_ms = config["concurrency_delta_ms"]

    regression_rows = []
    for strategy_name in ("L1", "L2"):
        t0 = time.time()
        regression_frame = build_regression_frame(
            nodes, strategy_maps[strategy_name], ground_truth, ambiguity_df, concurrency_df, delta_ms
        )
        result = fit_error_logit(regression_frame)
        result["strategy"] = strategy_name
        regression_rows.append(result)
        print(f"{strategy_name} regression ({len(regression_frame)} rows) in {time.time() - t0:.1f}s")
        print(result)

    regression_result = pd.concat(regression_rows, ignore_index=True)
    regression_result = regression_result[["strategy", "predictor", "odds_ratio", "ci_low", "ci_high", "p_value"]]
    regression_result.to_csv(root / "results" / "phase6_logistic_regression.csv", index=False)
    print(f"Wrote {root / 'results' / 'phase6_logistic_regression.csv'} ({len(regression_result)} rows)")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: run_phase6_stats.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
