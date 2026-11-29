#!/usr/bin/env python3
"""Selects L2's epsilon_ms/latency_quantile_ms from the calibration-split
nesting-violation distribution and writes analysis/results/l2_thresholds.csv"""

from __future__ import annotations

import csv
import sys
from pathlib import Path

import pandas as pd

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))

from recon.threshold_selection import select_l2_thresholds


def main(nesting_violations_path: Path, output_path: Path) -> None:
    df = pd.read_csv(nesting_violations_path)
    result = select_l2_thresholds(df)
    result["source_file"] = str(nesting_violations_path)
    result["calibration_edges_total"] = len(df)

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["metric", "value"])
        for key, value in result.items():
            writer.writerow([key, value])

    print(f"Wrote {output_path}")
    for key, value in result.items():
        print(f"  {key}: {value}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: report_l2_thresholds.py <nesting_violations.csv>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]), Path(__file__).resolve().parent.parent / "results" / "l2_thresholds.csv")
