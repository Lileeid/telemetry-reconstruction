#!/usr/bin/env python3
"""L2-ML: trains a ranking classifier over L2/L2+inst's allowed signals plus per-fold
rank/frequency features, on the full node set (calibration+test, 133,554 traces)."""

from __future__ import annotations

import csv
import sys
import time
from pathlib import Path

import pandas as pd
import yaml
from sklearn.ensemble import HistGradientBoostingClassifier
from sklearn.linear_model import LogisticRegression
from sklearn.pipeline import make_pipeline
from sklearn.preprocessing import StandardScaler

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from _common import load_l2_thresholds, load_merged_nodes
from recon.ground_truth_alibaba import build_truth_edges
from recon.io_alibaba import load_raw_v2022
from recon.l2_ml import (
    ablation_study,
    cross_validate,
    permutation_importance_report,
    predecessor_map_from_predictions,
    shuffled_label_sanity_check,
    top1_accuracy,
)
from recon.metrics import compare
from recon.ml_features import FEATURE_GROUPS, build_pairs
from recon.schema import AlibabaFrame

ANALYSIS_ROOT = Path(__file__).resolve().parent.parent

MODELS = {
    "logreg": lambda: make_pipeline(StandardScaler(), LogisticRegression(max_iter=1000)),
    "hgb": lambda: HistGradientBoostingClassifier(),
}

AMBIGUITY_BIN_EDGES = [-1, 1, 2, 4, 8, 10**9]
AMBIGUITY_BIN_LABELS = ["1", "2", "3-4", "5-8", "9+"]


def _all_node_keys(nodes: pd.DataFrame) -> list:
    return list(zip(nodes["traceid"], nodes["rpc_id"]))


def _full_predecessor_map(all_keys: list, oof: pd.DataFrame) -> dict:
    predecessor = {key: None for key in all_keys}
    predecessor.update(predecessor_map_from_predictions(oof))
    return predecessor


def _write_csv(rows: list[dict], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(rows[0].keys()))
        writer.writeheader()
        writer.writerows(rows)
    print(f"Wrote {path} ({len(rows)} rows)")


def _cv_rows(oof: pd.DataFrame, all_keys: list, ground_truth: dict, model_name: str, group_name: str) -> list[dict]:
    rows = []
    overall_map = _full_predecessor_map(all_keys, oof)
    overall_metrics = compare(ground_truth, overall_map, all_keys)
    rows.append(
        {
            "group_scheme": group_name,
            "model": model_name,
            "bin": "overall",
            "n_pairs": len(oof),
            "top1_accuracy": top1_accuracy(oof),
            "precision": overall_metrics.precision,
            "recall": overall_metrics.recall,
            "f1": overall_metrics.f1,
        }
    )

    bins = pd.cut(oof["num_candidates"], bins=AMBIGUITY_BIN_EDGES, labels=AMBIGUITY_BIN_LABELS)
    for bin_label in AMBIGUITY_BIN_LABELS:
        bin_oof = oof[bins == bin_label]
        if bin_oof.empty:
            continue
        bin_keys = list(zip(bin_oof["traceid"], bin_oof["rpc_id"]))
        bin_map = _full_predecessor_map(bin_keys, bin_oof)
        bin_metrics = compare(ground_truth, bin_map, bin_keys)
        rows.append(
            {
                "group_scheme": group_name,
                "model": model_name,
                "bin": bin_label,
                "n_pairs": len(bin_oof),
                "top1_accuracy": top1_accuracy(bin_oof),
                "precision": bin_metrics.precision,
                "recall": bin_metrics.recall,
                "f1": bin_metrics.f1,
            }
        )
    return rows


def main(config_path: Path) -> None:
    config = yaml.safe_load(config_path.read_text())
    root = ANALYSIS_ROOT

    t0 = time.time()
    nodes = load_merged_nodes(root, config["source_file"])
    print(f"loaded+merged {len(nodes)} nodes in {time.time() - t0:.1f}s")

    epsilon_ms, latency_quantile_ms = load_l2_thresholds(root, config["l2_thresholds_file"])

    frame = AlibabaFrame(nodes)
    all_keys = _all_node_keys(nodes)

    t0 = time.time()
    ground_truth = build_truth_edges(nodes)
    pairs = build_pairs(frame, epsilon_ms, latency_quantile_ms, ground_truth)
    print(f"built {len(pairs)} training pairs in {time.time() - t0:.1f}s "
          f"(positive: {int(pairs['label'].sum())})")

    raw = load_raw_v2022(root / config["source_file"])
    trace_service = raw.groupby("traceid")["service"].first()
    pairs["service"] = pairs["traceid"].map(trace_service)

    n_splits = config["n_splits"]
    seed = config["seed"]

    cv_by_trace_rows = []
    cv_by_service_rows = []
    for model_name, model_factory in MODELS.items():
        t0 = time.time()
        _, oof_trace = cross_validate(pairs, "traceid", FEATURE_GROUPS["all"], model_factory, n_splits)
        cv_by_trace_rows += _cv_rows(oof_trace, all_keys, ground_truth, model_name, "by_trace")
        print(f"{model_name} CV by traceid: {time.time() - t0:.1f}s")

        t0 = time.time()
        _, oof_service = cross_validate(pairs, "service", FEATURE_GROUPS["all"], model_factory, n_splits)
        cv_by_service_rows += _cv_rows(oof_service, all_keys, ground_truth, model_name, "by_service")
        print(f"{model_name} CV by service: {time.time() - t0:.1f}s")

    _write_csv(cv_by_trace_rows, root / "results" / "l2_ml_cv_by_trace.csv")
    _write_csv(cv_by_service_rows, root / "results" / "l2_ml_cv_by_service.csv")

    t0 = time.time()
    ablation = ablation_study(pairs, "traceid", FEATURE_GROUPS, MODELS["hgb"], n_splits)
    ablation.to_csv(root / "results" / "l2_ml_ablation.csv", index=False)
    print(f"Wrote l2_ml_ablation.csv in {time.time() - t0:.1f}s")
    print(ablation)

    t0 = time.time()
    perm = permutation_importance_report(
        pairs, "traceid", FEATURE_GROUPS["all"], MODELS["hgb"], n_splits, seed=seed
    )
    perm.to_csv(root / "results" / "l2_ml_permutation_importance.csv", index=False)
    print(f"Wrote l2_ml_permutation_importance.csv in {time.time() - t0:.1f}s")
    print(perm)

    t0 = time.time()
    leakage = shuffled_label_sanity_check(
        pairs, "traceid", FEATURE_GROUPS["all"], MODELS["hgb"], n_splits, seed=seed
    )
    _write_csv(
        [
            {
                "real_top1_accuracy": leakage.real_top1_accuracy,
                "shuffled_top1_accuracy": leakage.shuffled_top1_accuracy,
                "nearest_candidate_baseline_top1_accuracy": leakage.nearest_candidate_baseline_top1_accuracy,
            }
        ],
        root / "results" / "l2_ml_leakage_check.csv",
    )
    print(f"Leakage check in {time.time() - t0:.1f}s: {leakage}")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: run_l2_ml.py <config.yaml>", file=sys.stderr)
        sys.exit(1)
    main(Path(sys.argv[1]))
