#!/usr/bin/env python3
"""RQ1(a) - controlled overlap: N real traces of one online service shifted in time to overlap
within window W, the Alibaba analogue of the stand's table 1 (concurrent-nN)."""

from __future__ import annotations

import csv
import sys
import time
from pathlib import Path

import numpy as np
import pandas as pd
import yaml

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from _common import load_l2_thresholds, load_merged_nodes, test_split_nodes
from recon.ground_truth_alibaba import build_truth_edges
from recon.io_alibaba import load_raw_v2022
from recon.metrics import Metrics, compare, macro_average, micro_average
from recon.schema import AlibabaFrame
from recon.stats import bootstrap_ci
from recon.strategies_alibaba import l1, l2, s0


def _shift_traces(nodes: pd.DataFrame, window_ms: float, rng: np.random.Generator) -> pd.DataFrame:
    starts = nodes.groupby("traceid")["t_start"].min()
    new_anchors = pd.Series(rng.uniform(0, window_ms, size=len(starts)), index=starts.index)
    offsets = new_anchors - starts

    shifted = nodes.copy()
    shifted["t_start"] = shifted["t_start"] + shifted["traceid"].map(offsets)
    shifted["t_end"] = shifted["t_end"] + shifted["traceid"].map(offsets)
    return shifted


def _run_one_repeat(
    pool_nodes: pd.DataFrame,
    epsilon_ms: float,
    latency_quantile_ms: float,
    s0_delta_ms: float,
) -> dict[str, Metrics]:
    truth = build_truth_edges(pool_nodes)
    frame = AlibabaFrame(pool_nodes)
    node_keys = list(zip(pool_nodes["traceid"], pool_nodes["rpc_id"]))

    results = {}
    results["S0-occupancy"] = s0(frame, delta_ms=s0_delta_ms, enforce_occupancy=True)
    results["S0-no-occupancy"] = s0(frame, delta_ms=s0_delta_ms, enforce_occupancy=False)
    results["L1"] = l1(frame)
    results["L2"] = l2(frame, epsilon_ms=epsilon_ms, latency_quantile_ms=latency_quantile_ms)

    return {name: compare(truth, reconstructed, node_keys) for name, reconstructed in results.items()}


ANALYSIS_ROOT = Path(__file__).resolve().parent.parent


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

    # `service` isn't carried through merge_rpc_id_rows (it's a raw-row attribute, not a node
    # field) - load the raw file directly just for this trace-level lookup.
    raw = load_raw_v2022(root / config["source_file"])
    trace_service = raw[raw["traceid"].isin(test_traceids)].groupby("traceid")["service"].first()
    target_service = trace_service.value_counts().idxmax()
    service_trace_pool = trace_service[trace_service == target_service].index.to_numpy()
    print(f"target service: {target_service} ({len(service_trace_pool)} test traces available)")

    window_ms = config["window_ms"]
    s0_delta_ms = config["s0_delta_ms"]
    repeats = config["repeats"]
    base_seed = config["base_seed"]

    rows = []
    for n in config["n_levels"]:
        if n > len(service_trace_pool):
            raise ValueError(f"N={n} exceeds available trace pool ({len(service_trace_pool)})")

        per_strategy_repeat_metrics: dict[str, list] = {}
        t0 = time.time()
        for repeat in range(repeats):
            seed = base_seed * 1_000_000 + n * 1000 + repeat
            rng = np.random.default_rng(seed)

            sampled_traceids = rng.choice(service_trace_pool, size=n, replace=False)
            pool_nodes = test_nodes[test_nodes["traceid"].isin(sampled_traceids)]
            pool_nodes = _shift_traces(pool_nodes, window_ms, rng)

            metrics_by_strategy = _run_one_repeat(pool_nodes, epsilon_ms, latency_quantile_ms, s0_delta_ms)
            for name, metrics in metrics_by_strategy.items():
                per_strategy_repeat_metrics.setdefault(name, []).append(metrics)

        elapsed = time.time() - t0
        print(f"N={n}: {repeats} repeats in {elapsed:.1f}s ({elapsed / repeats * 1000:.0f} ms/repeat)")

        for strategy_name, metrics_list in per_strategy_repeat_metrics.items():
            micro = micro_average(metrics_list)
            f1_values = [m.f1 for m in metrics_list]
            macro = macro_average(f1_values)
            ci = bootstrap_ci(f1_values, seed=base_seed)

            rows.append(
                {
                    "n": n,
                    "strategy": strategy_name,
                    "repeats": repeats,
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

    output_path = root / "results" / "rq1_controlled_overlap.csv"
    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {output_path} ({len(rows)} rows)")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: run_rq1_controlled_overlap.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
