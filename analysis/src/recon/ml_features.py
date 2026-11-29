"""Feature engineering for L2-ML"""

from __future__ import annotations

import numpy as np
import pandas as pd

from .ground_truth_alibaba import build_truth_edges
from .schema import AlibabaFrame
from .strategies_alibaba import ASYNC_RPCTYPES, l2_temporal_survivors


TIME_FEATURES = [
    "delta_t_start",
    "delta_t_end",
    "rt_ratio",
    "rank_delta_t_start",
    "num_candidates",
    "is_nested",
]
INTERACTION_FEATURES = ["parent_is_async", "child_is_async"]
INSTANCE_FEATURES = ["instance_match"]
TRANSITION_FEATURES = ["transition_frequency"]

FEATURE_GROUPS = {
    "time": list(TIME_FEATURES),
    "time_interaction": TIME_FEATURES + INTERACTION_FEATURES,
    "time_instance": TIME_FEATURES + INSTANCE_FEATURES,
    "time_transitions": TIME_FEATURES + TRANSITION_FEATURES,
    "all": TIME_FEATURES + INTERACTION_FEATURES + INSTANCE_FEATURES + TRANSITION_FEATURES,
}


def build_pairs(
    alibaba_frame: AlibabaFrame,
    epsilon_ms: float,
    latency_quantile_ms: float | None,
    ground_truth: dict | None = None,
) -> pd.DataFrame:
    df = alibaba_frame.frame
    has_instance = "uminstanceid" in df.columns and "dminstanceid" in df.columns

    survivors = l2_temporal_survivors(
        alibaba_frame,
        epsilon_ms,
        latency_quantile_ms,
        require_instance_match=False,
        reduce_to_nearest=False,
    )
    if survivors.empty:
        return survivors

    pairs = survivors.copy()
    pairs["delta_t_start"] = pairs["child_t_start"] - pairs["parent_t_start"]
    pairs["delta_t_end"] = pairs["child_t_end"] - pairs["parent_t_end"]
    pairs["is_nested"] = (pairs["parent_t_start"] <= pairs["child_t_start"]) & (
        pairs["child_t_end"] <= pairs["parent_t_end"]
    )

    parent_duration = pairs["parent_t_end"] - pairs["parent_t_start"]
    child_duration = pairs["child_t_end"] - pairs["child_t_start"]
    pairs["rt_ratio"] = np.where(parent_duration != 0, child_duration / parent_duration, 0.0)

    pairs["rank_delta_t_start"] = pairs.groupby(["traceid", "rpc_id"])["delta_t_start"].rank(
        method="first", ascending=True
    )
    pairs["num_candidates"] = pairs.groupby(["traceid", "rpc_id"])["candidate_rpc_id"].transform("size")

    pairs["parent_is_async"] = pairs["parent_rpctype"].isin(ASYNC_RPCTYPES)
    pairs["child_is_async"] = pairs["rpctype"].isin(ASYNC_RPCTYPES)
    pairs = pairs.drop(columns=["rpctype", "parent_rpctype"])

    if has_instance:
        inst = df[["traceid", "rpc_id", "uminstanceid", "dminstanceid"]]
        child_inst = inst.rename(columns={"uminstanceid": "child_uminstanceid"})[
            ["traceid", "rpc_id", "child_uminstanceid"]
        ]
        parent_inst = inst.rename(
            columns={
                "traceid": "candidate_traceid_tmp",
                "rpc_id": "candidate_rpc_id",
                "dminstanceid": "parent_dminstanceid",
            }
        )[["candidate_traceid_tmp", "candidate_rpc_id", "parent_dminstanceid"]]
        pairs = pairs.merge(child_inst, on=["traceid", "rpc_id"]).merge(
            parent_inst,
            left_on=["traceid", "candidate_rpc_id"],
            right_on=["candidate_traceid_tmp", "candidate_rpc_id"],
        )
        pairs["instance_match"] = pairs["child_uminstanceid"] == pairs["parent_dminstanceid"]
        pairs = pairs.drop(
            columns=["candidate_traceid_tmp", "child_uminstanceid", "parent_dminstanceid"]
        )

    truth = ground_truth if ground_truth is not None else build_truth_edges(df)
    pairs["label"] = [
        truth.get((traceid, rpc_id)) == (traceid, candidate_rpc_id)
        for traceid, rpc_id, candidate_rpc_id in zip(
            pairs["traceid"], pairs["rpc_id"], pairs["candidate_rpc_id"]
        )
    ]

    for column in ("traceid", "rpc_id", "candidate_rpc_id", "child_interface", "parent_interface"):
        pairs[column] = pairs[column].astype("category")

    return pairs.reset_index(drop=True)


def transition_frequency_table(train_pairs: pd.DataFrame) -> dict[tuple[str, str], float]:
    positive = train_pairs[train_pairs["label"]]
    if positive.empty:
        return {}
    counts = positive.groupby(["parent_interface", "child_interface"], observed=True).size()
    frequencies = counts / counts.sum()
    return frequencies.to_dict()


def apply_transition_frequency(
    pairs: pd.DataFrame, table: dict[tuple[str, str], float]
) -> pd.Series:
    keys = list(zip(pairs["parent_interface"], pairs["child_interface"]))
    return pd.Series([table.get(key, 0.0) for key in keys], index=pairs.index, name="transition_frequency")
