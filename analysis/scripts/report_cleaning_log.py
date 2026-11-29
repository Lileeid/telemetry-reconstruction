#!/usr/bin/env python3
"""Runs the four cleaning rules (recon.clean_alibaba) against a downloaded Alibaba sample and
writes analysis/results/cleaning_log.csv"""

from __future__ import annotations

import csv
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))

from recon.clean_alibaba import (
    check_hierarchy,
    count_duplicates_and_unexpected_repeats,
    count_missing_names,
    merge_rpc_id_rows,
)
from recon.io_alibaba import load_raw_v2022


def main(csv_path: Path, output_path: Path) -> None:
    df = load_raw_v2022(csv_path)

    nodes, merge_stats = merge_rpc_id_rows(df)
    missing_stats = count_missing_names(nodes)
    duplicate_stats = count_duplicates_and_unexpected_repeats(df)
    hierarchy_stats = check_hierarchy(nodes)

    rows = []
    rows.append(("source_file", str(csv_path)))
    rows.append(("source_rows", len(df)))
    for rule, stats in (
        ("rule1_merge_rpc_id_rows", merge_stats),
        ("rule2_missing_names", missing_stats),
        ("rule3_duplicates_and_unexpected_repeats", duplicate_stats),
        ("rule4_hierarchy", hierarchy_stats),
    ):
        for metric, value in stats.items():
            rows.append((f"{rule}.{metric}", value))

    output_path.parent.mkdir(parents=True, exist_ok=True)
    with output_path.open("w", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["metric", "value"])
        writer.writerows(rows)

    print(f"Wrote {output_path} ({len(rows)} rows)")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: report_cleaning_log.py <alibaba-v2022-csv-gz>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]), Path(__file__).resolve().parent.parent / "results" / "cleaning_log.csv")
