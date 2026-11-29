"""Mirrors GraphComparatorTest.java, plus micro/macro aggregation cases."""

import pytest

from recon.metrics import Metrics, compare, macro_average, micro_average


def test_perfectReconstruction_scoresFullMarks():
    ground_truth = {"e1": None, "e2": "e1", "e3": "e2"}
    reconstructed = {"e1": None, "e2": "e1", "e3": "e2"}

    metrics = compare(ground_truth, reconstructed, ["e1", "e2", "e3"])

    assert metrics.coverage == 1.0
    assert metrics.precision == 1.0
    assert metrics.recall == 1.0
    assert metrics.f1 == 1.0


def test_wrongPredecessor_countsAsBothFalsePositiveAndFalseNegative():
    ground_truth = {"e1": None, "e2": None, "e3": "e1"}
    reconstructed = {"e1": None, "e2": None, "e3": "e2"}

    metrics = compare(ground_truth, reconstructed, ["e1", "e2", "e3"])

    assert metrics.tp == 0
    assert metrics.fp == 1
    assert metrics.fn == 1
    assert metrics.precision == 0.0
    assert metrics.recall == 0.0


def test_missingEvent_reducesCoverageOnly():
    ground_truth = {"e1": None, "e2": "e1"}
    reconstructed = {"e1": None}

    metrics = compare(ground_truth, reconstructed, ["e1", "e2"])

    assert metrics.coverage == 0.5
    assert metrics.recall == 0.0


def test_micro_average_sums_tp_fp_fn_but_means_coverage():
    a = Metrics(coverage=1.0, precision=1.0, recall=1.0, f1=1.0, tp=2, fp=0, fn=0)
    b = Metrics(coverage=0.5, precision=0.0, recall=0.0, f1=0.0, tp=0, fp=1, fn=1)

    aggregate = micro_average([a, b])

    assert aggregate.tp == 2
    assert aggregate.fp == 1
    assert aggregate.fn == 1
    assert aggregate.precision == pytest.approx(2 / 3)
    assert aggregate.recall == pytest.approx(2 / 3)
    assert aggregate.coverage == pytest.approx(0.75)  # averaged, not summed


def test_macro_average_matches_summary_statistics_known_values():
    # Same fixture as SummaryStatisticsTest.knownValues_computeExpectedMeanMedianStddevAndRange.
    summary = macro_average([2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0])

    assert summary.count == 8
    assert summary.mean == pytest.approx(5.0)
    assert summary.median == pytest.approx(4.5)
    assert summary.stddev == pytest.approx(2.13809, abs=1e-4)
    assert summary.min == 2.0
    assert summary.max == 9.0


def test_macro_average_empty_returns_zeroed_summary():
    summary = macro_average([])
    assert summary.count == 0
    assert summary.mean == 0.0
