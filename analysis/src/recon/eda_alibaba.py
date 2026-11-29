"""EDA on cleaned Alibaba v2022 nodes: every function is descriptive (no thresholds chosen) except
nesting_violations(), restricted to the calibration split since it feeds L2's epsilon choice (Phase 3)."""

from __future__ import annotations

import duckdb
import pandas as pd

from .clean_alibaba import find_parent_edges

SYNC_RPCTYPES = ("http", "rpc", "mc", "db")
ASYNC_RPCTYPES = ("mq",)


def trace_shape_stats(nodes_df: pd.DataFrame) -> pd.DataFrame:
    edges = find_parent_edges(nodes_df)

    size = edges.groupby("traceid").size().rename("size")
    depth = edges.groupby("traceid")["depth"].max().rename("depth")

    child_counts = (
        edges.loc[edges["has_parent"], ["traceid", "parent_rpc_id"]]
        .value_counts()
        .rename("children")
        .reset_index()
    )
    fanout = child_counts.groupby("traceid")["children"].max().rename("fanout")

    result = pd.concat([size, depth, fanout], axis=1)
    result["fanout"] = result["fanout"].fillna(0).astype(int)
    return result.reset_index()


def rpctype_distribution(nodes_df: pd.DataFrame) -> pd.DataFrame:
    counts = nodes_df["rpctype"].value_counts().rename("count").reset_index()
    counts.columns = ["rpctype", "count"]
    return counts


def async_fraction(nodes_df: pd.DataFrame) -> float:
    return float(nodes_df["rpctype"].isin(ASYNC_RPCTYPES).mean())


def equal_timestamp_fraction(nodes_df: pd.DataFrame) -> float:
    tie_sizes = nodes_df.groupby(["traceid", "t_start"])["rpc_id"].transform("size")
    return float((tie_sizes > 1).mean())


def ambiguity_per_node(nodes_df: pd.DataFrame) -> pd.DataFrame:
    working = nodes_df[["traceid", "rpc_id", "um", "dm", "t_start"]]
    query = """
        SELECT c.traceid AS traceid, c.rpc_id AS rpc_id, COUNT(*) AS candidate_count
        FROM working c
        JOIN working p
          ON p.traceid = c.traceid
         AND p.dm = c.um
         AND p.t_start <= c.t_start
         AND p.rpc_id != c.rpc_id
        GROUP BY c.traceid, c.rpc_id
    """
    candidates = duckdb.sql(query).df()

    non_root = find_parent_edges(nodes_df)
    non_root = non_root.loc[~non_root["is_root_candidate"], ["traceid", "rpc_id"]]
    result = non_root.merge(candidates, on=["traceid", "rpc_id"], how="left")
    result["candidate_count"] = result["candidate_count"].fillna(0).astype(int)
    return result


def concurrency_per_node(nodes_df: pd.DataFrame, deltas_ms: list[int]) -> pd.DataFrame:
    working = nodes_df[["traceid", "rpc_id", "um", "dm", "t_start"]]
    rows = []
    for delta_ms in deltas_ms:
        query = f"""
            SELECT c.traceid AS traceid, c.rpc_id AS rpc_id,
                   COUNT(DISTINCT p.traceid) AS concurrent_trace_count
            FROM working c
            JOIN working p
              ON p.dm = c.um
             AND p.traceid != c.traceid
             AND p.t_start BETWEEN c.t_start - {int(delta_ms)} AND c.t_start
            GROUP BY c.traceid, c.rpc_id
        """
        result = duckdb.sql(query).df()
        result["delta_ms"] = delta_ms
        rows.append(result)

    combined = pd.concat(rows, ignore_index=True) if rows else pd.DataFrame(
        columns=["traceid", "rpc_id", "concurrent_trace_count", "delta_ms"]
    )

    all_nodes = nodes_df[["traceid", "rpc_id"]]
    full = all_nodes.merge(
        pd.DataFrame({"delta_ms": deltas_ms}), how="cross"
    ).merge(combined, on=["traceid", "rpc_id", "delta_ms"], how="left")
    full["concurrent_trace_count"] = full["concurrent_trace_count"].fillna(0).astype(int)
    return full


def nesting_violations(nodes_df: pd.DataFrame, calibration_traceids: set[str]) -> pd.DataFrame:
    calibration_nodes = nodes_df[nodes_df["traceid"].isin(calibration_traceids)]
    annotated = find_parent_edges(calibration_nodes)
    edges = annotated.loc[annotated["has_parent"] & ~annotated["is_root_candidate"]].copy()

    parents = calibration_nodes.set_index(["traceid", "rpc_id"])[["t_start", "t_end"]]
    edges = edges.join(
        parents.rename(columns={"t_start": "parent_t_start", "t_end": "parent_t_end"}),
        on=["traceid", "parent_rpc_id"],
    )

    edges["is_async"] = edges["rpctype"].isin(ASYNC_RPCTYPES)
    edges["late_start_violation"] = edges["parent_t_start"] - edges["t_start"]
    edges["late_end_violation"] = edges["t_end"] - edges["parent_t_end"]
    edges["late_end_violation"] = edges["late_end_violation"].where(~edges["is_async"])

    return edges[
        [
            "traceid",
            "rpc_id",
            "rpctype",
            "is_async",
            "t_start",
            "t_end",
            "parent_t_start",
            "parent_t_end",
            "late_start_violation",
            "late_end_violation",
        ]
    ]
