"""Paired strategy comparisons: McNemar (node-level correctness), Wilcoxon signed-rank (trace-level F1),
Holm correction across the combined set of p-values."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Sequence

import numpy as np
from scipy.stats import wilcoxon
from statsmodels.stats.contingency_tables import mcnemar
from statsmodels.stats.multitest import multipletests


@dataclass(frozen=True)
class McNemarResult:
    statistic: float
    p_value: float
    n_discordant: int
    error_rate_diff: float  # mean(~correct_b) - mean(~correct_a): positive = B errs more than A


@dataclass(frozen=True)
class WilcoxonResult:
    statistic: float
    p_value: float
    n_pairs: int
    median_diff: float  # median(f1_b - f1_a)


def mcnemar_test(correct_a: Sequence[bool], correct_b: Sequence[bool]) -> McNemarResult:
    a = np.asarray(correct_a, dtype=bool)
    b = np.asarray(correct_b, dtype=bool)
    if len(a) != len(b):
        raise ValueError("correct_a and correct_b must be the same length (paired by node)")

    both_correct = int(np.sum(a & b))
    a_only = int(np.sum(a & ~b))
    b_only = int(np.sum(~a & b))
    both_wrong = int(np.sum(~a & ~b))
    table = [[both_correct, a_only], [b_only, both_wrong]]

    n_discordant = a_only + b_only
    result = mcnemar(table, exact=n_discordant < 25, correction=True)

    error_rate_diff = float(np.mean(~b) - np.mean(~a))
    return McNemarResult(
        statistic=float(result.statistic),
        p_value=float(result.pvalue),
        n_discordant=n_discordant,
        error_rate_diff=error_rate_diff,
    )


def wilcoxon_test(f1_a_per_trace: Sequence[float], f1_b_per_trace: Sequence[float]) -> WilcoxonResult:
    a = np.asarray(f1_a_per_trace, dtype=float)
    b = np.asarray(f1_b_per_trace, dtype=float)
    if len(a) != len(b):
        raise ValueError("f1_a_per_trace and f1_b_per_trace must be the same length (paired by trace)")

    diffs = b - a
    if np.all(diffs == 0):
        return WilcoxonResult(statistic=0.0, p_value=1.0, n_pairs=len(a), median_diff=0.0)

    result = wilcoxon(a, b)
    return WilcoxonResult(
        statistic=float(result.statistic),
        p_value=float(result.pvalue),
        n_pairs=len(a),
        median_diff=float(np.median(diffs)),
    )


def holm_correction(p_values: Sequence[float]) -> list[float]:
    """Holm-adjusted p-values, same order as input."""
    _, adjusted, _, _ = multipletests(list(p_values), method="holm")
    return list(adjusted)
