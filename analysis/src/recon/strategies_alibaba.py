"""Alibaba reconstruction strategies; only l3_strict/l3_fallback see rpc_id hierarchy (raw nodes_df).
All strategies return a predecessor map keyed by `(traceid, rpc_id)`, since rpc_id alone isn't unique."""

from __future__ import annotations

import random
from typing import Optional

import pandas as pd

from .candidates import compatible_candidates_within_trace, nearest_preceding_compatible
from .clean_alibaba import find_parent_edges
from .schema import AlibabaFrame

NodeKey = tuple[str, str]
PredecessorMap = dict[NodeKey, Optional[NodeKey]]

SYNC_RPCTYPES = ("http", "rpc", "mc", "db")
ASYNC_RPCTYPES = ("mq",)


def _all_keys(alibaba_frame: AlibabaFrame) -> list[NodeKey]:
    df = alibaba_frame.frame
    return list(zip(df["traceid"], df["rpc_id"]))


def random_compatible(alibaba_frame: AlibabaFrame, seed: int) -> PredecessorMap:
    rng = random.Random(seed)
    candidates = compatible_candidates_within_trace(alibaba_frame)
    grouped = candidates.groupby(["traceid", "rpc_id"])

    predecessor: PredecessorMap = {key: None for key in _all_keys(alibaba_frame)}
    for (traceid, rpc_id), group in grouped:
        choice_idx = rng.randrange(len(group))
        chosen = group.iloc[choice_idx]
        predecessor[(traceid, rpc_id)] = (traceid, chosen["candidate_rpc_id"])

    return predecessor


def s0(alibaba_frame: AlibabaFrame, delta_ms: float, enforce_occupancy: bool) -> PredecessorMap:
    """S0 - global nearest-preceding compatible node within a Δ window, keyed by `dm`.
    `enforce_occupancy=True` pops the candidate; `False` only peeks, letting one call parent many children (fan-out)."""
    df = alibaba_frame.frame.sort_values("t_start", kind="stable")

    predecessor: PredecessorMap = {}
    unclaimed: dict[str, list[tuple[str, str, float]]] = {}

    for row in df.itertuples(index=False):
        key = (row.traceid, row.rpc_id)
        stack = unclaimed.get(row.um)

        chosen = None
        if stack and (row.t_start - stack[-1][2]) <= delta_ms:
            chosen = stack[-1]

        if chosen is not None:
            predecessor[key] = (chosen[0], chosen[1])
            if enforce_occupancy:
                stack.pop()
        else:
            predecessor[key] = None

        unclaimed.setdefault(row.dm, []).append((row.traceid, row.rpc_id, row.t_start))

    return predecessor


def l1(alibaba_frame: AlibabaFrame) -> PredecessorMap:
    """L1 - nearest preceding compatible node within the same trace, with no occupancy
    (matches Java GroupedTemporalStrategy: a predecessor may parent any number of successors)."""
    matches = nearest_preceding_compatible(alibaba_frame, group_by_trace=True)
    predecessor: PredecessorMap = {key: None for key in _all_keys(alibaba_frame)}
    for row in matches.itertuples(index=False):
        predecessor[(row.traceid, row.rpc_id)] = (row.candidate_traceid, row.candidate_rpc_id)
    return predecessor


def l2_temporal_survivors(
    alibaba_frame: AlibabaFrame,
    epsilon_ms: float,
    latency_quantile_ms: Optional[float],
    require_instance_match: bool,
    reduce_to_nearest: bool = True,
) -> pd.DataFrame:
    """The full compatible-candidate set filtered by temporal containment (+ instance match if requested).
    `reduce_to_nearest=False` (ML ranking) returns every surviving candidate instead of just the nearest."""
    df = alibaba_frame.frame
    candidates = compatible_candidates_within_trace(alibaba_frame)

    has_interface = "interface" in df.columns
    child_columns = ["traceid", "rpc_id", "rpctype", "t_start", "t_end"]
    parent_columns = ["traceid", "rpc_id", "rpctype", "t_start", "t_end"]
    if has_interface:
        child_columns.append("interface")
        parent_columns.append("interface")
    if require_instance_match:
        if "uminstanceid" not in df.columns or "dminstanceid" not in df.columns:
            raise ValueError("l2_inst requires uminstanceid/dminstanceid columns")
        child_columns.append("uminstanceid")
        parent_columns.append("dminstanceid")

    child = df[child_columns].rename(
        columns={"t_start": "child_t_start", "t_end": "child_t_end", "interface": "child_interface"}
    )
    parent = df[parent_columns].rename(
        columns={
            "rpc_id": "candidate_rpc_id",
            "t_start": "parent_t_start",
            "t_end": "parent_t_end",
            "rpctype": "parent_rpctype",
            "interface": "parent_interface",
        }
    )

    joined = candidates.merge(child, on=["traceid", "rpc_id"]).merge(
        parent, on=["traceid", "candidate_rpc_id"]
    )

    is_async = joined["rpctype"].isin(ASYNC_RPCTYPES)
    sync_ok = (~is_async) & (
        (joined["parent_t_start"] - epsilon_ms <= joined["child_t_start"])
        & (joined["child_t_end"] <= joined["parent_t_end"] + epsilon_ms)
    )

    async_lower_ok = joined["child_t_start"] >= joined["parent_t_start"]
    if latency_quantile_ms is None:
        async_ok = is_async & async_lower_ok
    else:
        async_upper_ok = (joined["child_t_start"] - joined["parent_t_start"]) <= latency_quantile_ms
        async_ok = is_async & async_lower_ok & async_upper_ok

    survivors = joined[sync_ok | async_ok]
    if require_instance_match:
        survivors = survivors[survivors["uminstanceid"] == survivors["dminstanceid"]]

    if survivors.empty or not reduce_to_nearest:
        return survivors

    nearest_idx = survivors.groupby(["traceid", "rpc_id"])["candidate_t_start"].idxmax()
    return survivors.loc[nearest_idx]


def l2(
    alibaba_frame: AlibabaFrame,
    epsilon_ms: float,
    latency_quantile_ms: Optional[float] = None,
) -> PredecessorMap:
    """L1's candidate set, filtered by temporal containment (sync: nested within epsilon_ms; async: lower-bounded,
    optionally upper-bounded by latency_quantile_ms) and reduced to the nearest survivor."""
    filtered = l2_temporal_survivors(alibaba_frame, epsilon_ms, latency_quantile_ms, require_instance_match=False)

    predecessor: PredecessorMap = {key: None for key in _all_keys(alibaba_frame)}
    for row in filtered.itertuples(index=False):
        predecessor[(row.traceid, row.rpc_id)] = (row.traceid, row.candidate_rpc_id)
    return predecessor


def l2_inst(
    alibaba_frame: AlibabaFrame,
    epsilon_ms: float,
    latency_quantile_ms: Optional[float] = None,
) -> PredecessorMap:
    """L2 plus `parent.dminstanceid == child.uminstanceid` (allowed: service instance is an observable OTel attribute).
    Requires `alibaba_frame` to carry the instance-id columns."""
    filtered = l2_temporal_survivors(alibaba_frame, epsilon_ms, latency_quantile_ms, require_instance_match=True)

    predecessor: PredecessorMap = {key: None for key in _all_keys(alibaba_frame)}
    for row in filtered.itertuples(index=False):
        predecessor[(row.traceid, row.rpc_id)] = (row.traceid, row.candidate_rpc_id)
    return predecessor


def l3_strict(nodes_df: pd.DataFrame) -> PredecessorMap:
    """L3 strict - rpc_id hierarchy among observed nodes, leaving orphans (missing/lost parent) unparented"""
    annotated = find_parent_edges(nodes_df)
    predecessor: PredecessorMap = {}
    for row in annotated.itertuples(index=False):
        key = (row.traceid, row.rpc_id)
        if row.has_parent and not row.is_root_candidate:
            predecessor[key] = (row.traceid, row.parent_rpc_id)
        else:
            predecessor[key] = None
    return predecessor


def l3_fallback(
    nodes_df: pd.DataFrame,
    epsilon_ms: float,
    latency_quantile_ms: Optional[float] = None,
) -> PredecessorMap:
    """L3 strict, then orphans attempt an L2 match among observed nodes."""
    strict_result = l3_strict(nodes_df)
    orphan_keys = [key for key, value in strict_result.items() if value is None]
    if not orphan_keys:
        return strict_result

    derived_columns = ("parent_rpc_id", "depth", "is_root_candidate", "is_orphan", "has_parent")
    plain_columns = [c for c in nodes_df.columns if c not in derived_columns]
    alibaba_frame = AlibabaFrame(nodes_df[plain_columns])
    l2_result = l2(alibaba_frame, epsilon_ms, latency_quantile_ms)

    result = dict(strict_result)
    for key in orphan_keys:
        fallback_value = l2_result.get(key)
        if fallback_value is not None:
            result[key] = fallback_value
    return result
