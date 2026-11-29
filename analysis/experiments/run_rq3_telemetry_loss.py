#!/usr/bin/env python3
"""RQ3 - telemetry loss on clean test-split traces only, scored with l3_strict/l3_fallback/l2/l1;
ground truth stays the full uncorrupted graph, so a removed node's true edge counts as an FN."""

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
from recon.clean_alibaba import trace_is_tree_flags
from recon.ground_truth_alibaba import build_truth_edges
from recon.loss import random_node_loss, structural_node_loss
from recon.metrics import Metrics, compare, macro_average, micro_average
from recon.schema import AlibabaFrame
from recon.stats import bootstrap_ci
from recon.strategies_alibaba import l1, l2, l3_fallback, l3_strict

ANALYSIS_ROOT = Path(__file__).resolve().parent.parent
MISSING_DM_MARKERS = ("UNKNOWN", "UNAVAILABLE")
MISSING_RPCTYPE_MARKERS = ("UNKNOWN",)


def _run_strategies(reduced_nodes: pd.DataFrame, epsilon_ms: float, latency_quantile_ms: float) -> dict:
    frame = AlibabaFrame(reduced_nodes)
    return {
        "L3-strict": l3_strict(reduced_nodes),
        "L3-fallback": l3_fallback(reduced_nodes, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
        "L2": l2(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms),
        "L1": l1(frame),
    }


def _score(
    truth,
    full_node_keys: list,
    reduced_nodes: pd.DataFrame,
    epsilon_ms: float,
    latency_quantile_ms: float,
) -> dict[str, Metrics]:
    results = _run_strategies(reduced_nodes, epsilon_ms, latency_quantile_ms)
    return {name: compare(truth, reconstructed, full_node_keys) for name, reconstructed in results.items()}


def _write_rows(rows: list[dict], output_path: Path) -> None:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {output_path} ({len(rows)} rows)")


def main(config_path: Path) -> None:
    config = yaml.safe_load(config_path.read_text())
    root = ANALYSIS_ROOT

    t0 = time.time()
    nodes = load_merged_nodes(root, config["source_file"])
    print(f"loaded+merged {len(nodes)} nodes in {time.time() - t0:.1f}s")

    epsilon_ms, latency_quantile_ms = load_l2_thresholds(root, config["l2_thresholds_file"])

    test_nodes, _ = test_split_nodes(nodes, config["calibration_fraction"], config["calibration_salt"])

    is_tree = trace_is_tree_flags(test_nodes)
    clean_traceids = is_tree[is_tree].index
    clean_nodes = test_nodes[test_nodes["traceid"].isin(clean_traceids)]
    print(
        f"clean test traces: {len(clean_traceids)} / {test_nodes['traceid'].nunique()} "
        f"({len(clean_nodes)} nodes)"
    )

    truth = build_truth_edges(clean_nodes)
    full_node_keys = list(zip(clean_nodes["traceid"], clean_nodes["rpc_id"]))

    rows = []

    # --- Random loss --------------------------------------------------------
    for p in config["random_loss_p"]:
        t0 = time.time()
        per_strategy_seed_metrics: dict[str, list] = {}
        for seed_idx in range(config["random_loss_seeds"]):
            seed = config["base_seed"] * 1_000_000 + int(p * 1000) * 1000 + seed_idx
            reduced = random_node_loss(clean_nodes, p, seed=seed)
            metrics_by_strategy = _score(truth, full_node_keys, reduced, epsilon_ms, latency_quantile_ms)
            for name, metrics in metrics_by_strategy.items():
                per_strategy_seed_metrics.setdefault(name, []).append(metrics)

            if p == 0:
                # p=0 is deterministic (random_node_loss short-circuits) - one seed suffices.
                break

        elapsed = time.time() - t0
        n_seeds = len(next(iter(per_strategy_seed_metrics.values())))
        print(f"random loss p={p}: {n_seeds} seed(s) in {elapsed:.1f}s")

        for strategy_name, metrics_list in per_strategy_seed_metrics.items():
            micro = micro_average(metrics_list)
            f1_values = [m.f1 for m in metrics_list]
            macro = macro_average(f1_values)
            ci = bootstrap_ci(f1_values, seed=config["base_seed"])
            rows.append(
                {
                    "loss_type": "random",
                    "loss_target": f"p={p}",
                    "n_seeds": n_seeds,
                    "strategy": strategy_name,
                    "micro_coverage": micro.coverage,
                    "micro_precision": micro.precision,
                    "micro_recall": micro.recall,
                    "micro_f1": micro.f1,
                    "micro_tp": micro.tp,
                    "micro_fp": micro.fp,
                    "micro_fn": micro.fn,
                    "macro_f1_mean": macro.mean,
                    "macro_f1_ci_low": ci.ci_low,
                    "macro_f1_ci_high": ci.ci_high,
                }
            )

    # --- Structural loss -----------------------------------------------------
    dm_counts = clean_nodes.loc[~clean_nodes["dm"].isin(MISSING_DM_MARKERS), "dm"].value_counts()
    top_dm = dm_counts.idxmax()
    rpctype_counts = clean_nodes.loc[
        ~clean_nodes["rpctype"].isin(MISSING_RPCTYPE_MARKERS), "rpctype"
    ].value_counts()
    top_rpctype = rpctype_counts.idxmax()
    print(f"structural loss targets: dm={top_dm} ({dm_counts.max()} nodes), "
          f"rpctype={top_rpctype} ({rpctype_counts.max()} nodes)")

    structural_targets = [("dm", top_dm, {"dm": top_dm}), ("rpctype", top_rpctype, {"rpctype": top_rpctype})]
    for target_kind, target_value, kwargs in structural_targets:
        reduced = structural_node_loss(clean_nodes, **kwargs)
        metrics_by_strategy = _score(truth, full_node_keys, reduced, epsilon_ms, latency_quantile_ms)
        for strategy_name, metrics in metrics_by_strategy.items():
            rows.append(
                {
                    "loss_type": "structural",
                    "loss_target": f"{target_kind}={target_value}",
                    "n_seeds": 1,
                    "strategy": strategy_name,
                    "micro_coverage": metrics.coverage,
                    "micro_precision": metrics.precision,
                    "micro_recall": metrics.recall,
                    "micro_f1": metrics.f1,
                    "micro_tp": metrics.tp,
                    "micro_fp": metrics.fp,
                    "micro_fn": metrics.fn,
                    "macro_f1_mean": metrics.f1,
                    "macro_f1_ci_low": metrics.f1,
                    "macro_f1_ci_high": metrics.f1,
                }
            )

    _write_rows(rows, root / "results" / "rq3_telemetry_loss.csv")

    print("\n--- Key check: does L3-strict Precision stay at 100%? ---")
    for row in rows:
        if row["strategy"] == "L3-strict":
            status = "OK" if row["micro_precision"] == 1.0 else "VIOLATED"
            print(f"  {row['loss_type']} {row['loss_target']}: precision={row['micro_precision']:.4f} [{status}]")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: run_rq3_telemetry_loss.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
