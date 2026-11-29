import math
import runpy
from pathlib import Path

import pandas as pd

from recon.threshold_selection import select_l2_thresholds


def test_saved_thresholds_load_with_experiment_loader():
    """The committed calibration artifact must be usable before running EDA."""
    root = Path(__file__).resolve().parents[1]
    loader = runpy.run_path(str(root / "experiments" / "_common.py"))["load_l2_thresholds"]
    epsilon, latency = loader(root, "results/l2_thresholds.csv")
    assert math.isfinite(epsilon) and epsilon >= 0
    assert math.isfinite(latency) and latency >= 0


def _row(is_async, late_start_violation, late_end_violation=None):
    return {
        "is_async": is_async,
        "late_start_violation": late_start_violation,
        "late_end_violation": late_end_violation,
    }


def test_epsilon_ignores_non_violating_sync_edges():
    df = pd.DataFrame(
        [
            _row(False, -5, -5),  # properly nested, not a violation
            _row(False, 10, 20),  # violates both bounds
        ]
    )
    result = select_l2_thresholds(df, epsilon_percentile=50, latency_percentile=50)
    assert result["epsilon_ms"] == 20  # max of the two violation percentiles


def test_epsilon_takes_the_larger_of_start_and_end_percentiles():
    df = pd.DataFrame(
        [
            _row(False, 100, 1),  # large start violation, tiny end violation
        ]
    )
    result = select_l2_thresholds(df, epsilon_percentile=50, latency_percentile=50)
    assert result["epsilon_ms"] == 100


def test_epsilon_zero_when_no_sync_violations_at_all():
    df = pd.DataFrame([_row(False, -10, -10)])
    result = select_l2_thresholds(df)
    assert result["epsilon_ms"] == 0.0


def test_latency_quantile_from_async_gap():
    # late_start_violation = parent_t_start - t_start; for a normal async call (child after
    # parent) this is negative, and the actual gap is its negation.
    df = pd.DataFrame(
        [
            _row(True, -10),  # gap = 10ms
            _row(True, -20),  # gap = 20ms
        ]
    )
    result = select_l2_thresholds(df, latency_percentile=100)
    assert result["latency_quantile_ms"] == 20.0


def test_latency_quantile_none_when_no_async_edges():
    df = pd.DataFrame([_row(False, 10, 20)])
    result = select_l2_thresholds(df)
    assert result["latency_quantile_ms"] is None


def test_reports_percentile_choice_and_counts():
    df = pd.DataFrame([_row(False, 10, 20), _row(True, -5)])
    result = select_l2_thresholds(df, epsilon_percentile=95, latency_percentile=90)
    assert result["epsilon_percentile"] == 95
    assert result["latency_percentile"] == 90
    assert result["sync_violating_edges"] == 2
    assert result["async_edges"] == 1
