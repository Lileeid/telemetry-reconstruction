"""Candidate-predecessor generation for Alibaba strategies, shared via the compatibility rule
`parent.dm == child.um` (the parent's callee is the child's own caller)."""

from __future__ import annotations

import duckdb
import pandas as pd

from .schema import AlibabaFrame


def compatible_candidates_within_trace(alibaba_frame: AlibabaFrame) -> pd.DataFrame:
    working = alibaba_frame.frame[["traceid", "rpc_id", "um", "dm", "t_start"]]
    query = """
        SELECT c.traceid AS traceid, c.rpc_id AS rpc_id,
               p.rpc_id AS candidate_rpc_id, p.t_start AS candidate_t_start
        FROM working c
        JOIN working p
          ON p.traceid = c.traceid
         AND p.dm = c.um
         AND p.t_start <= c.t_start
         AND p.rpc_id != c.rpc_id
    """
    return duckdb.sql(query).df()


def nearest_preceding_compatible(alibaba_frame: AlibabaFrame, group_by_trace: bool) -> pd.DataFrame:
    working = alibaba_frame.frame[["traceid", "rpc_id", "um", "dm", "t_start"]]
    trace_condition = "AND c.traceid = p.traceid" if group_by_trace else ""
    query = f"""
        SELECT c.traceid AS traceid, c.rpc_id AS rpc_id,
               p.traceid AS candidate_traceid, p.rpc_id AS candidate_rpc_id,
               p.t_start AS candidate_t_start
        FROM working c
        ASOF JOIN working p
          ON p.dm = c.um
         AND p.t_start <= c.t_start
         AND NOT (p.traceid = c.traceid AND p.rpc_id = c.rpc_id)
         {trace_condition}
    """
    return duckdb.sql(query).df()
