#!/usr/bin/env python3
"""Runs the Phase 2 EDA against the downloaded sample and writes analysis/results/eda/*.csv"""

from __future__ import annotations

import sys
import time
from pathlib import Path

import yaml

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))

from recon.calibration import split_traceids
from recon.clean_alibaba import merge_rpc_id_rows
from recon.eda_alibaba import (
    ambiguity_per_node,
    async_fraction,
    concurrency_per_node,
    equal_timestamp_fraction,
    nesting_violations,
    rpctype_distribution,
    trace_shape_stats,
)
from recon.io_alibaba import load_raw_v2022


def main(config_path: Path) -> None:
    config = yaml.safe_load(config_path.read_text())
    root = config_path.resolve().parent.parent
    results_dir = root / "results" / "eda"
    results_dir.mkdir(parents=True, exist_ok=True)

    t0 = time.time()
    df = load_raw_v2022(root / config["source_file"])
    print(f"loaded {len(df)} raw rows in {time.time() - t0:.1f}s")

    t0 = time.time()
    nodes, _ = merge_rpc_id_rows(df)
    print(f"merged into {len(nodes)} nodes in {time.time() - t0:.1f}s")

    t0 = time.time()
    trace_shape_stats(nodes).to_csv(results_dir / "trace_shape.csv", index=False)
    rpctype_distribution(nodes).to_csv(results_dir / "rpctype_distribution.csv", index=False)
    print(f"trace shape + rpctype distribution done in {time.time() - t0:.1f}s")

    scalar_rows = [
        ("source_file", config["source_file"]),
        ("nodes_total", len(nodes)),
        ("traces_total", nodes["traceid"].nunique()),
        ("async_fraction", async_fraction(nodes)),
        ("equal_timestamp_fraction", equal_timestamp_fraction(nodes)),
    ]

    t0 = time.time()
    ambiguity_per_node(nodes).to_csv(results_dir / "ambiguity.csv", index=False)
    print(f"ambiguity done in {time.time() - t0:.1f}s")

    t0 = time.time()
    concurrency_per_node(nodes, config["concurrency_deltas_ms"]).to_csv(
        results_dir / "concurrency.csv", index=False
    )
    print(f"concurrency done in {time.time() - t0:.1f}s")

    t0 = time.time()
    calibration_ids, test_ids = split_traceids(
        nodes["traceid"], config["calibration_fraction"], config["calibration_salt"]
    )
    scalar_rows.append(("calibration_traces", len(calibration_ids)))
    scalar_rows.append(("test_traces", len(test_ids)))
    nesting_violations(nodes, calibration_ids).to_csv(results_dir / "nesting_violations.csv", index=False)
    print(f"nesting violations (calibration split) done in {time.time() - t0:.1f}s")

    import csv

    with (results_dir / "summary.csv").open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["metric", "value"])
        writer.writerows(scalar_rows)

    print(f"Wrote results to {results_dir}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: report_eda.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
