"""Edge-level Coverage/Precision/Recall/F1, matching GraphComparator.java"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Iterable, Mapping, Optional, Sequence

Edge = tuple[str, str]
PredecessorMap = Mapping[str, Optional[str]]


@dataclass(frozen=True)
class Metrics:
    coverage: float
    precision: float
    recall: float
    f1: float
    tp: int
    fp: int
    fn: int


def _edges_for(graph: PredecessorMap, transaction_event_ids: Sequence[str]) -> set[Edge]:
    edges: set[Edge] = set()
    for event_id in transaction_event_ids:
        predecessor = graph.get(event_id)
        if predecessor is not None:
            edges.add((predecessor, event_id))
    return edges


def compare(
    ground_truth: PredecessorMap,
    reconstructed: PredecessorMap,
    transaction_event_ids: Iterable[str],
) -> Metrics:
    """Edge-level comparison for one scenario/trial. Port of GraphComparator.compare()."""
    ids = list(transaction_event_ids)

    observed = sum(1 for event_id in ids if event_id in reconstructed)
    coverage = 1.0 if not ids else observed / len(ids)

    true_edges = _edges_for(ground_truth, ids)
    predicted_edges = _edges_for(reconstructed, ids)

    tp = len(true_edges & predicted_edges)
    fp = len(predicted_edges) - tp
    fn = len(true_edges) - tp

    if (tp + fp) == 0:
        precision = 1.0 if not true_edges else 0.0
    else:
        precision = tp / (tp + fp)

    recall = 1.0 if not true_edges else tp / (tp + fn)
    f1 = 0.0 if (precision + recall) == 0 else 2 * precision * recall / (precision + recall)

    return Metrics(coverage, precision, recall, f1, tp, fp, fn)


def micro_average(metrics_list: Sequence[Metrics]) -> Metrics:
    # Port of Java's ReportWriter.microAverage(): P/R/F1 are summed (true micro), but Coverage below is averaged (macro).
    tp = sum(m.tp for m in metrics_list)
    fp = sum(m.fp for m in metrics_list)
    fn = sum(m.fn for m in metrics_list)
    coverage = 0.0 if not metrics_list else sum(m.coverage for m in metrics_list) / len(metrics_list)

    precision = 1.0 if (tp + fp) == 0 else tp / (tp + fp)
    recall = 1.0 if (tp + fn) == 0 else tp / (tp + fn)
    f1 = 0.0 if (precision + recall) == 0 else 2 * precision * recall / (precision + recall)

    return Metrics(coverage, precision, recall, f1, tp, fp, fn)


@dataclass(frozen=True)
class MacroSummary:
    count: int
    mean: float
    median: float
    stddev: float
    min: float
    max: float


def _percentile(sorted_values: Sequence[float], fraction: float) -> float:
    n = len(sorted_values)
    if n == 1:
        return sorted_values[0]
    rank = fraction * (n - 1)
    lower_index = math.floor(rank)
    upper_index = math.ceil(rank)
    if lower_index == upper_index:
        return sorted_values[lower_index]
    weight = rank - lower_index
    return sorted_values[lower_index] * (1 - weight) + sorted_values[upper_index] * weight


def macro_average(values: Sequence[float]) -> MacroSummary:
    if not values:
        return MacroSummary(0, 0.0, 0.0, 0.0, 0.0, 0.0)

    sorted_values = sorted(values)
    n = len(sorted_values)
    mean = sum(sorted_values) / n
    sum_squared_deviations = sum((v - mean) ** 2 for v in sorted_values)
    stddev = 0.0 if n < 2 else math.sqrt(sum_squared_deviations / (n - 1))

    return MacroSummary(
        count=n,
        mean=mean,
        median=_percentile(sorted_values, 0.50),
        stddev=stddev,
        min=sorted_values[0],
        max=sorted_values[-1],
    )
