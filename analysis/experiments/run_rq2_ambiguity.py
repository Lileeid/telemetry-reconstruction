#!/usr/bin/env python3
"""RQ2 - intra-transaction ambiguity: L1/L2/L2+inst scored separately per ambiguity bin
(1, 2, 3-4, 5-8, 9+) on the test split, using bins from results/eda/ambiguity.csv."""

from __future__ import annotations

import csv
import sys
import time
from pathlib import Path

import pandas as pd
import yaml

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from _common import load_l2_thresholds, load_merged_nodes, test_split_nodes
from recon.ground_truth_alibaba import build_truth_edges
from recon.metrics import compare, macro_average
from recon.schema import AlibabaFrame
from recon.stats import bootstrap_ci
from recon.strategies_alibaba import l1, l2, l2_inst, random_compatible

ANALYSIS_ROOT = Path(__file__).resolve().parent.parent


def _bin_ambiguity(ambiguity: pd.DataFrame, bin_edges: list[int], bin_labels: list[str]) -> pd.Series:
    edges = [-1] + bin_edges + [10**9]
    return pd.cut(ambiguity["candidate_count"], bins=edges, labels=bin_labels)


def main(config_path: Path) -> None:
    config = yaml.safe_load(config_path.read_text())
    root = ANALYSIS_ROOT

    t0 = time.time()
    nodes = load_merged_nodes(root, config["source_file"])
    print(f"loaded+merged {len(nodes)} nodes in {time.time() - t0:.1f}s")

    epsilon_ms, latency_quantile_ms = load_l2_thresholds(root, config["l2_thresholds_file"])

    test_nodes, test_traceids = test_split_nodes(
        nodes, config["calibration_fraction"], config["calibration_salt"]
    )

    ambiguity = pd.read_csv(root / config["ambiguity_file"])
    ambiguity = ambiguity[ambiguity["traceid"].isin(test_traceids)].copy()
    ambiguity["bin"] = _bin_ambiguity(ambiguity, config["bin_edges"], config["bin_labels"])
    print(f"test-split ambiguity rows: {len(ambiguity)}")
    print(ambiguity["bin"].value_counts().sort_index())

    truth = build_truth_edges(test_nodes)
    frame = AlibabaFrame(test_nodes)

    t0 = time.time()
    reconstructed_by_strategy = {
        "Random-compatible": random_compatible(frame, seed=config["seed"]),
        "L1": l1(frame),
        "L2": l2(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
        "L2+inst": l2_inst(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
    }
    print(f"ran Random-compatible/L1/L2/L2+inst once on full test set in {time.time() - t0:.1f}s")

    rows = []
    for bin_label in config["bin_labels"]:
        bin_rows = ambiguity[ambiguity["bin"] == bin_label]
        bin_keys_by_trace: dict[str, list] = {}
        for traceid, rpc_id in zip(bin_rows["traceid"], bin_rows["rpc_id"]):
            bin_keys_by_trace.setdefault(traceid, []).append((traceid, rpc_id))
        all_bin_keys = [key for keys in bin_keys_by_trace.values() for key in keys]

        for strategy_name, reconstructed in reconstructed_by_strategy.items():
            micro = compare(truth, reconstructed, all_bin_keys)

            per_trace_f1 = [
                compare(truth, reconstructed, keys).f1 for keys in bin_keys_by_trace.values()
            ]
            macro = macro_average(per_trace_f1)
            ci = bootstrap_ci(per_trace_f1, seed=0)

            rows.append(
                {
                    "bin": bin_label,
                    "strategy": strategy_name,
                    "n_nodes": len(all_bin_keys),
                    "n_traces": len(bin_keys_by_trace),
                    "micro_coverage": micro.coverage,
                    "micro_precision": micro.precision,
                    "micro_recall": micro.recall,
                    "micro_f1": micro.f1,
                    "micro_tp": micro.tp,
                    "micro_fp": micro.fp,
                    "micro_fn": micro.fn,
                    "macro_f1_mean": macro.mean,
                    "macro_f1_median": macro.median,
                    "macro_f1_stddev": macro.stddev,
                    "macro_f1_ci_low": ci.ci_low,
                    "macro_f1_ci_high": ci.ci_high,
                }
            )

    output_path = root / "results" / "rq2_ambiguity.csv"
    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {output_path} ({len(rows)} rows)")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: run_rq2_ambiguity.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
