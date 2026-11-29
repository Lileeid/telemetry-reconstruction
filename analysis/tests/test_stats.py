import pytest

from recon.stats import bootstrap_ci


def test_bootstrap_ci_point_estimate_matches_mean():
    result = bootstrap_ci([1.0, 2.0, 3.0, 4.0, 5.0], seed=42)
    assert result.point_estimate == pytest.approx(3.0)
    assert result.n == 5


def test_bootstrap_ci_bounds_contain_the_point_estimate():
    result = bootstrap_ci([1.0, 2.0, 3.0, 4.0, 5.0], seed=42)
    assert result.ci_low <= result.point_estimate <= result.ci_high


def test_bootstrap_ci_identical_values_have_zero_width():
    result = bootstrap_ci([2.0, 2.0, 2.0, 2.0], seed=1)
    assert result.ci_low == result.ci_high == 2.0


def test_bootstrap_ci_empty_returns_nan_with_zero_n():
    result = bootstrap_ci([])
    assert result.n == 0
    assert result.point_estimate != result.point_estimate  # NaN != NaN


def test_bootstrap_ci_single_value_is_degenerate_not_a_crash():
    result = bootstrap_ci([7.0])
    assert result.n == 1
    assert result.point_estimate == 7.0
    assert result.ci_low == result.ci_high == 7.0


def test_bootstrap_ci_is_deterministic_for_a_fixed_seed():
    first = bootstrap_ci([1.0, 5.0, 2.0, 8.0, 3.0], seed=99)
    second = bootstrap_ci([1.0, 5.0, 2.0, 8.0, 3.0], seed=99)
    assert first == second
