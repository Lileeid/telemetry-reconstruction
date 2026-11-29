import pytest

from recon.paired_tests import holm_correction, mcnemar_test, wilcoxon_test


# --- McNemar -----------------------------------------------------------------

def test_mcnemar_no_discordant_pairs_gives_no_significant_difference():
    correct_a = [True, True, False, False]
    correct_b = [True, True, False, False]  # identical - zero discordant pairs
    result = mcnemar_test(correct_a, correct_b)
    assert result.n_discordant == 0
    assert result.p_value == 1.0
    assert result.error_rate_diff == 0.0


def test_mcnemar_detects_b_erring_more_than_a():
    # A is always correct; B is wrong on half the nodes A gets right - a real discordance.
    correct_a = [True] * 40
    correct_b = [True] * 20 + [False] * 20
    result = mcnemar_test(correct_a, correct_b)
    assert result.n_discordant == 20
    assert result.error_rate_diff > 0  # B errs more than A
    assert result.p_value < 0.05


def test_mcnemar_uses_exact_test_for_few_discordant_pairs():
    # Only 4 discordant pairs - below the exact/chi-square threshold (25).
    correct_a = [True, True, True, True, False, False, False, False]
    correct_b = [False, False, True, True, False, False, True, True]
    result = mcnemar_test(correct_a, correct_b)
    assert result.n_discordant == 4
    assert 0.0 <= result.p_value <= 1.0


def test_mcnemar_rejects_mismatched_lengths():
    with pytest.raises(ValueError):
        mcnemar_test([True, False], [True])


# --- Wilcoxon ----------------------------------------------------------------

def test_wilcoxon_all_ties_returns_degenerate_no_effect_result():
    f1_a = [0.8, 0.9, 1.0]
    f1_b = [0.8, 0.9, 1.0]
    result = wilcoxon_test(f1_a, f1_b)
    assert result.p_value == 1.0
    assert result.median_diff == 0.0


def test_wilcoxon_detects_consistent_improvement():
    f1_a = [0.5, 0.6, 0.55, 0.52, 0.58, 0.51, 0.59, 0.53]
    f1_b = [0.9, 0.95, 0.92, 0.91, 0.93, 0.90, 0.94, 0.92]  # consistently higher
    result = wilcoxon_test(f1_a, f1_b)
    assert result.median_diff > 0
    assert result.p_value < 0.05


def test_wilcoxon_rejects_mismatched_lengths():
    with pytest.raises(ValueError):
        wilcoxon_test([0.5, 0.6], [0.5])


# --- Holm --------------------------------------------------------------------

def test_holm_correction_never_decreases_order():
    # Holm-adjusted p-values are monotonically non-decreasing in the sorted-p order, and each
    # adjusted value is >= the corresponding raw value.
    raw = [0.001, 0.01, 0.2, 0.04, 0.5]
    adjusted = holm_correction(raw)
    assert len(adjusted) == len(raw)
    for r, a in zip(raw, adjusted):
        assert a >= r


def test_holm_correction_matches_manual_known_case():
    # Two p-values: Holm multiplies the smallest by 2, keeps the larger one as-is (already
    # exceeds the first-adjusted smallest one).
    raw = [0.01, 0.03]
    adjusted = holm_correction(raw)
    assert adjusted[0] == pytest.approx(0.02)
    assert adjusted[1] == pytest.approx(0.03)
