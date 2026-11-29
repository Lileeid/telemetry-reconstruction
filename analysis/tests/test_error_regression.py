import numpy as np
import pandas as pd
import pytest

from recon.error_regression import build_regression_frame, fit_error_logit


# --- build_regression_frame ---------------------------------------------------

def test_build_regression_frame_computes_expected_columns():
    nodes = pd.DataFrame(
        {
            "traceid": ["t1", "t1", "t1", "t2", "t2"],
            "rpc_id": ["0", "0.1", "0.2", "0", "0.1"],
            "rpctype": ["rpc", "rpc", "mq", "rpc", "rpc"],
        }
    )

    # t1/0 is root (excluded); t1/0.1 and t1/0.2 both have true parent t1/0.
    # t2/0 is root (excluded); t2/0.1's true parent is t2/0.
    ground_truth = {
        ("t1", "0"): None,
        ("t1", "0.1"): ("t1", "0"),
        ("t1", "0.2"): ("t1", "0"),
        ("t2", "0"): None,
        ("t2", "0.1"): ("t2", "0"),
    }
    # predecessor_map: correct for t1/0.1, wrong for t1/0.2 (predicts itself as parent), correct for t2/0.1.
    predecessor_map = {
        ("t1", "0.1"): ("t1", "0"),
        ("t1", "0.2"): ("t1", "0.2"),
        ("t2", "0.1"): ("t2", "0"),
    }

    ambiguity_df = pd.DataFrame(
        {
            "traceid": ["t1", "t1", "t2"],
            "rpc_id": ["0.1", "0.2", "0.1"],
            "candidate_count": [1, 3, 0],
        }
    )
    concurrency_df = pd.DataFrame(
        {
            "traceid": ["t1", "t1", "t1", "t1", "t2", "t2"],
            "rpc_id": ["0.1", "0.1", "0.2", "0.2", "0.1", "0.1"],
            "delta_ms": [10000, 100, 10000, 100, 10000, 100],
            "concurrent_trace_count": [2, 0, 5, 1, 0, 0],
        }
    )

    frame = build_regression_frame(
        nodes, predecessor_map, ground_truth, ambiguity_df, concurrency_df, delta_ms=10000
    )

    assert set(frame.columns) == {
        "traceid", "rpc_id", "is_error", "log_ambiguity", "log_concurrency", "is_async",
    }
    assert len(frame) == 3  # the three non-root nodes

    row = frame[(frame["traceid"] == "t1") & (frame["rpc_id"] == "0.1")].iloc[0]
    assert row["is_error"] == 0
    assert row["log_ambiguity"] == pytest.approx(np.log1p(1))
    assert row["log_concurrency"] == pytest.approx(np.log1p(2))
    assert row["is_async"] == 0

    row = frame[(frame["traceid"] == "t1") & (frame["rpc_id"] == "0.2")].iloc[0]
    assert row["is_error"] == 1
    assert row["log_ambiguity"] == pytest.approx(np.log1p(3))
    assert row["log_concurrency"] == pytest.approx(np.log1p(5))
    assert row["is_async"] == 1  # rpctype "mq" is not in the sync set

    row = frame[(frame["traceid"] == "t2") & (frame["rpc_id"] == "0.1")].iloc[0]
    assert row["is_error"] == 0
    assert row["log_ambiguity"] == pytest.approx(np.log1p(0))
    assert row["log_concurrency"] == pytest.approx(np.log1p(0))
    assert row["is_async"] == 0


def test_build_regression_frame_fills_missing_eda_lookups_with_zero():
    nodes = pd.DataFrame({"traceid": ["t1"], "rpc_id": ["0.1"], "rpctype": ["rpc"]})
    ground_truth = {("t1", "0"): None, ("t1", "0.1"): ("t1", "0")}
    predecessor_map = {("t1", "0.1"): ("t1", "0")}
    ambiguity_df = pd.DataFrame(columns=["traceid", "rpc_id", "candidate_count"])
    concurrency_df = pd.DataFrame(columns=["traceid", "rpc_id", "delta_ms", "concurrent_trace_count"])

    frame = build_regression_frame(
        nodes, predecessor_map, ground_truth, ambiguity_df, concurrency_df, delta_ms=10000
    )

    assert len(frame) == 1
    assert frame.iloc[0]["log_ambiguity"] == 0.0
    assert frame.iloc[0]["log_concurrency"] == 0.0


# --- fit_error_logit -----------------------------------------------------------

def test_fit_error_logit_recovers_known_positive_effect():
    rng = np.random.default_rng(0)
    n = 2000
    traceid = np.array([f"t{i}" for i in range(n)])
    log_ambiguity = rng.uniform(0, 3, size=n)
    log_concurrency = rng.uniform(0, 2, size=n)
    is_async = rng.integers(0, 2, size=n)

    # is_error probability rises sharply with log_ambiguity; other predictors have no effect.
    logit_p = -3.0 + 3.0 * log_ambiguity
    prob = 1 / (1 + np.exp(-logit_p))
    is_error = rng.binomial(1, prob)

    frame = pd.DataFrame(
        {
            "traceid": traceid,
            "log_ambiguity": log_ambiguity,
            "log_concurrency": log_concurrency,
            "is_async": is_async,
            "is_error": is_error,
        }
    )

    result = fit_error_logit(frame)

    assert set(result["predictor"]) == {"const", "log_ambiguity", "log_concurrency", "is_async"}
    ambiguity_row = result[result["predictor"] == "log_ambiguity"].iloc[0]
    assert ambiguity_row["odds_ratio"] > 1
    assert ambiguity_row["ci_low"] > 1  # CI excludes 1 - statistically significant
    assert ambiguity_row["p_value"] < 0.05
