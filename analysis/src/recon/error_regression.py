"""Logistic regression of L1/L2 error on ambiguity, concurrency, and comm_class,
with cluster-robust standard errors by trace_id."""

from __future__ import annotations

import numpy as np
import pandas as pd
import statsmodels.api as sm

from .strategies_alibaba import ASYNC_RPCTYPES


def build_regression_frame(
    nodes: pd.DataFrame,
    predecessor_map: dict,
    ground_truth: dict,
    ambiguity_df: pd.DataFrame,
    concurrency_df: pd.DataFrame,
    delta_ms: float,
) -> pd.DataFrame:
    non_root_keys = [key for key, parent in ground_truth.items() if parent is not None]
    is_error = [
        int(predecessor_map.get(key) != ground_truth[key]) for key in non_root_keys
    ]
    non_root = pd.DataFrame(non_root_keys, columns=["traceid", "rpc_id"])
    non_root["is_error"] = is_error

    ambiguity = ambiguity_df[["traceid", "rpc_id", "candidate_count"]]
    non_root = non_root.merge(ambiguity, on=["traceid", "rpc_id"], how="left")
    non_root["candidate_count"] = non_root["candidate_count"].fillna(0).astype(float)
    non_root["log_ambiguity"] = np.log1p(non_root["candidate_count"])

    concurrency = concurrency_df[concurrency_df["delta_ms"] == delta_ms][
        ["traceid", "rpc_id", "concurrent_trace_count"]
    ]
    non_root = non_root.merge(concurrency, on=["traceid", "rpc_id"], how="left")
    non_root["concurrent_trace_count"] = non_root["concurrent_trace_count"].fillna(0).astype(float)
    non_root["log_concurrency"] = np.log1p(non_root["concurrent_trace_count"])

    non_root = non_root.merge(nodes[["traceid", "rpc_id", "rpctype"]], on=["traceid", "rpc_id"], how="left")
    non_root["is_async"] = non_root["rpctype"].isin(ASYNC_RPCTYPES).astype(int)
    non_root = non_root.drop(columns=["rpctype"])

    return non_root[
        ["traceid", "rpc_id", "is_error", "log_ambiguity", "log_concurrency", "is_async"]
    ]


def fit_error_logit(frame: pd.DataFrame) -> pd.DataFrame:
    predictors = ["log_ambiguity", "log_concurrency", "is_async"]
    X = sm.add_constant(frame[predictors])
    y = frame["is_error"]

    model = sm.Logit(y, X)
    result = model.fit(cov_type="cluster", cov_kwds={"groups": frame["traceid"]}, disp=0)

    ci = result.conf_int()
    return pd.DataFrame(
        {
            "predictor": X.columns,
            "odds_ratio": np.exp(result.params.to_numpy()),
            "ci_low": np.exp(ci[0].to_numpy()),
            "ci_high": np.exp(ci[1].to_numpy()),
            "p_value": result.pvalues.to_numpy(),
        }
    )
