#!/usr/bin/env python3
"""Render the saved Alibaba CSV results as Markdown, using only the standard library."""

from __future__ import annotations

import argparse
import csv
from pathlib import Path

ANALYSIS_ROOT = Path(__file__).resolve().parent.parent


def rows(name: str) -> list[dict[str, str]]:
    with (ANALYSIS_ROOT / "results" / name).open(newline="", encoding="utf-8") as stream:
        return list(csv.DictReader(stream))


def percent(value: str) -> str:
    return f"{float(value) * 100:.1f}%"


def table(headers: list[str], values: list[list[str]]) -> str:
    return "\n".join(
        ["| " + " | ".join(headers) + " |", "| " + " | ".join(["---"] * len(headers)) + " |"]
        + ["| " + " | ".join(value) + " |" for value in values]
    )


def render() -> str:
    sections = [
        "# Alibaba reconstruction results\n\n"
        "Summary automatically assembled from the saved CSVs by `make -C analysis report`. "
        "Reading this page does not require running the experiments. "
        "[Reproduction instructions](../../analysis/README.md), "
        "[strategy code](../../analysis/src/recon/strategies_alibaba.py), "
        "[ML code](../../analysis/src/recon/l2_ml.py).",
    ]
    summary = {row["metric"]: row["value"] for row in rows("eda/summary.csv")}
    sections.append(
        "## Data and conditions\n\n"
        f"Sample `{summary['source_file']}`: {int(summary['traces_total']):,} traces, "
        f"{int(summary['nodes_total']):,} merged nodes. "
        f"Calibration: {int(summary['calibration_traces']):,} traces; "
        f"test: {int(summary['test_traces']):,}. "
        "RQ1-RQ3 use the test split; ML and paired statistical comparisons use the full set "
        "with grouped ML validation. So numbers from different experiments cannot be directly "
        "treated as a comparison on the same sample.\n\n"
        "Sources: [data summary](../../analysis/results/eda/summary.csv), "
        "[cleaning log](../../analysis/results/cleaning_log.csv), "
        "[configs](../../analysis/configs/). "
        "On Alibaba, L3 uses the `rpc_id` hierarchy, which coincides with ground truth: it is a "
        "structural upper bound for the loss analysis, not an independent check of reconstruction."
    )
    rq1 = rows("rq1_controlled_overlap.csv")
    sections.append(
        "## RQ1: controlled concurrency\n\n"
        "Micro-F1 over all edges of all repeats at each level. "
        "The overlap window and repeat count are set by the RQ1 config.\n\n"
        + table(
            ["N", "Strategy", "Repeats", "Micro-F1"],
            [[r["n"], r["strategy"], r["repeats"], percent(r["micro_f1"])] for r in rq1],
        )
        + "\n\n[Full table, including macro-F1 and CI](../../analysis/results/rq1_controlled_overlap.csv). "
        "Mean macro-F1 here is computed over repeats, each of which combines N traces."
    )
    rq2 = rows("rq2_ambiguity.csv")
    strategies = list(dict.fromkeys(r["strategy"] for r in rq2))
    bins = list(dict.fromkeys(r["bin"] for r in rq2))
    lookup = {(r["bin"], r["strategy"]): r for r in rq2}
    sections.append(
        "## RQ2: parent-selection ambiguity\n\n"
        "Micro-F1 by bin of compatible-candidate count.\n\n"
        + table(
            ["Candidates", "Nodes", *strategies],
            [[b, lookup[b, strategies[0]]["n_nodes"]]
             + [percent(lookup[b, s]["micro_f1"]) for s in strategies] for b in bins],
        )
        + "\n\n[Full table and CI](../../analysis/results/rq2_ambiguity.csv). "
        "On a rerun the runner also computes Random-compatible; the original saved "
        "measurements include only L1, L2 and L2+inst."
    )
    loss = rows("rq3_telemetry_loss.csv")
    sections.append(
        "## RQ3: telemetry loss\n\n"
        "Nodes are dropped entirely at random; the ground truth stays complete. "
        "Micro-F1 aggregates edges across seeds.\n\n"
        + table(
            ["Loss", "Seeds", "Strategy", "Precision", "Recall", "F1"],
            [[r["loss_target"], r["n_seeds"], r["strategy"], percent(r["micro_precision"]),
              percent(r["micro_recall"]), percent(r["micro_f1"])]
             for r in loss if r["loss_type"] == "random"],
        )
        + "\n\n[Full table, structural loss and intervals](../../analysis/results/rq3_telemetry_loss.csv). "
        "L3-fallback cannot recover a removed true parent: picking another "
        "observed node instead adds a false edge."
    )
    cv = rows("l2_ml_cv_by_trace.csv") + rows("l2_ml_cv_by_service.csv")
    sections.append(
        "## L2-ML: quality and generalization\n\n"
        "Out-of-fold results; fold count is in `l2_ml.yaml`. "
        "`n_pairs` is the number of candidate-child pairs, not the number of traces.\n\n"
        + table(
            ["CV grouping", "Model", "Pairs", "Top-1", "Edge F1"],
            [[r["group_scheme"], r["model"], r["n_pairs"], percent(r["top1_accuracy"]), percent(r["f1"])]
             for r in cv if r["bin"] == "overall"],
        )
        + "\n\n[CV by trace](../../analysis/results/l2_ml_cv_by_trace.csv), "
        "[CV by service](../../analysis/results/l2_ml_cv_by_service.csv), including ambiguity bins. "
        "CV by service evaluates transfer to services absent from training."
    )
    sections.append(
        "## Ablation and ML sanity checks\n\n"
        + table(["Feature group", "Top-1"],
                [[r["feature_group"], percent(r["top1_accuracy"])] for r in rows("l2_ml_ablation.csv")])
        + "\n\n[Ablation](../../analysis/results/l2_ml_ablation.csv), "
        "[permutation importance](../../analysis/results/l2_ml_permutation_importance.csv).\n\n"
        + table(
            ["Real labels", "Shuffled labels", "Nearest candidate"],
            [[percent(r["real_top1_accuracy"]), percent(r["shuffled_top1_accuracy"]),
              percent(r["nearest_candidate_baseline_top1_accuracy"])]
             for r in rows("l2_ml_leakage_check.csv")],
        )
        + "\n\n[Label-shuffle check](../../analysis/results/l2_ml_leakage_check.csv). "
        "This is a separate validation split; its Top-1 is not the final CV estimate."
    )
    sections.append(
        "## Statistical comparisons\n\n"
        + table(
            ["Pair", "Test", "n", "Effect", "p after Holm"],
            [[r["pair"], r["test"], r["n"], f"{float(r['effect_size']):.4f}",
              "below float64 precision" if float(r["p_value_holm"]) == 0 else f"{float(r['p_value_holm']):.3g}"]
             for r in rows("phase6_paired_tests.csv")],
        )
        + "\n\n[Paired tests](../../analysis/results/phase6_paired_tests.csv), "
        "[error regression and odds ratios](../../analysis/results/phase6_logistic_regression.csv). "
        "For McNemar, `n` is the number of discordant nodes, and effect is the change in error "
        "rate of the second strategy relative to the first. For Wilcoxon, `n` is the number of "
        "traces, and effect is the median paired F1 difference; a zero median does not rule out "
        "a significant difference in distributions. Zero p-values in the CSV reflect numeric "
        "rounding, not a mathematically zero probability."
    )
    return "\n\n".join(sections) + "\n"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="fail if the saved overview differs from CSVs")
    args = parser.parse_args()
    output = ANALYSIS_ROOT.parent / "docs" / "analysis" / "results.md"
    content = render()
    if args.check:
        if not output.exists() or output.read_text(encoding="utf-8") != content:
            parser.exit(1, "Overview is out of date; run make -C analysis report.\n")
        print("Overview matches saved CSVs.")
    else:
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(content, encoding="utf-8")
        print(f"Wrote {output}")


if __name__ == "__main__":
    main()
