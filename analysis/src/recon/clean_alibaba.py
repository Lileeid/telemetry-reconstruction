"""Cleaning rules for Alibaba v2022 raw traces. Missing-value markers are NaN/None, '(?)', '' and
'UNKNOWN' (instance-id columns also treat 'UNAVAILABLE' as missing); `um == "UNKNOWN"` at a root is not missing."""

from __future__ import annotations

import pandas as pd
import networkx as nx

MISSING_MARKERS = ("", "(?)", "UNKNOWN")
INSTANCE_MISSING_MARKERS = MISSING_MARKERS + ("UNAVAILABLE",)
TWO_WAY_RPCTYPES = ("http", "rpc")
ONE_WAY_RPCTYPES = ("mc", "db", "mq")


def _is_missing(value, markers: tuple[str, ...] = MISSING_MARKERS) -> bool:
    return value is None or (isinstance(value, float) and pd.isna(value)) or value in markers


def _resolve_field(values: list[str], markers: tuple[str, ...] = MISSING_MARKERS) -> tuple[str, bool]:
    non_missing = [v for v in values if not _is_missing(v, markers)]
    if not non_missing:
        return values[0], False
    distinct = set(non_missing)
    if len(distinct) == 1:
        return non_missing[0], False
    return non_missing[0], True


def merge_rpc_id_rows(df: pd.DataFrame) -> tuple[pd.DataFrame, dict]:
    working = df.copy()
    working["rt_numeric"] = pd.to_numeric(working["rt"], errors="coerce")
    rt_is_bad = working["rt_numeric"].isna()
    missing_rt_marker = working["rt"].isna() | working["rt"].isin(["None", ""])
    null_rt_rows = int((rt_is_bad & missing_rt_marker).sum())
    shifted_rt_rows = int((rt_is_bad & ~missing_rt_marker).sum())
    working["rt_numeric"] = working["rt_numeric"].fillna(0)

    group_sizes = working.groupby(["traceid", "rpc_id"]).size()
    working = working.join(
        group_sizes.rename("group_size"), on=["traceid", "rpc_id"]
    )

    has_instance_columns = "uminstanceid" in working.columns and "dminstanceid" in working.columns
    resolved_columns = ["um", "dm", "interface"] + (
        ["uminstanceid", "dminstanceid"] if has_instance_columns else []
    )

    singleton = working[working["group_size"] == 1]
    singleton_nodes = pd.DataFrame(
        {
            "traceid": singleton["traceid"].to_numpy(),
            "rpc_id": singleton["rpc_id"].to_numpy(),
            "rpctype": singleton["rpctype"].to_numpy(),
            "um": singleton["um"].to_numpy(),
            "dm": singleton["dm"].to_numpy(),
            "interface": singleton["interface"].to_numpy(),
            "t_start": singleton["timestamp"].to_numpy(),
            "t_end": (singleton["timestamp"] + singleton["rt_numeric"]).to_numpy(),
            "row_count": 1,
            **(
                {
                    "uminstanceid": singleton["uminstanceid"].to_numpy(),
                    "dminstanceid": singleton["dminstanceid"].to_numpy(),
                }
                if has_instance_columns
                else {}
            ),
        }
    )

    multi = working[working["group_size"] > 1]
    conflict_counts = {column: 0 for column in resolved_columns}
    multi_nodes = []

    for (traceid, rpc_id), group in multi.groupby(["traceid", "rpc_id"], sort=False):
        t_start = group["timestamp"].min()
        t_end = (group["timestamp"] + group["rt_numeric"]).max()

        ordered = group.sort_values("rt_numeric", ascending=False)
        resolved = {}
        for column in resolved_columns:
            markers = INSTANCE_MISSING_MARKERS if column.endswith("instanceid") else MISSING_MARKERS
            value, conflicted = _resolve_field(ordered[column].tolist(), markers)
            resolved[column] = value
            if conflicted:
                conflict_counts[column] += 1

        multi_nodes.append(
            {
                "traceid": traceid,
                "rpc_id": rpc_id,
                "rpctype": group["rpctype"].iloc[0],
                "t_start": t_start,
                "t_end": t_end,
                "row_count": len(group),
                **resolved,
            }
        )

    multi_nodes_df = pd.DataFrame(multi_nodes)
    nodes_df = pd.concat([singleton_nodes, multi_nodes_df], ignore_index=True)
    stats = {
        "input_rows": len(df),
        "null_rt_rows": null_rt_rows,
        "shifted_rt_rows": shifted_rt_rows,
        "groups_total": int(len(group_sizes)),
        "groups_size_1": int((group_sizes == 1).sum()),
        "groups_size_2": int((group_sizes == 2).sum()),
        "groups_size_gt_2": int((group_sizes > 2).sum()),
        **{f"conflict_{column}": count for column, count in conflict_counts.items()},
    }
    return nodes_df, stats


def _trace_min_depth(rpc_ids: pd.Series) -> pd.Series:
    return rpc_ids.str.count(r"\.")


def annotate_root(nodes_df: pd.DataFrame) -> pd.DataFrame:
    nodes_df = nodes_df.copy()
    nodes_df["depth"] = _trace_min_depth(nodes_df["rpc_id"])
    min_depth_by_trace = nodes_df.groupby("traceid")["depth"].transform("min")
    nodes_df["is_root_candidate"] = nodes_df["depth"] == min_depth_by_trace
    return nodes_df


def count_missing_names(nodes_df: pd.DataFrame) -> dict:
    annotated = annotate_root(nodes_df)

    um_is_missing_marker = annotated["um"].apply(_is_missing)
    root_um_unknown = (annotated["um"] == "UNKNOWN") & annotated["is_root_candidate"]
    um_missing = um_is_missing_marker & ~root_um_unknown

    dm_missing = annotated["dm"].apply(_is_missing)
    interface_missing = annotated["interface"].apply(_is_missing)

    return {
        "nodes_total": len(annotated),
        "missing_um": int(um_missing.sum()),
        "missing_dm": int(dm_missing.sum()),
        "missing_interface": int(interface_missing.sum()),
        "root_um_unknown_excluded": int(root_um_unknown.sum()),
    }


def count_duplicates_and_unexpected_repeats(df: pd.DataFrame) -> dict:
    exact_duplicate_rows = int(df.duplicated(keep="first").sum())

    group_sizes = df.groupby(["traceid", "rpc_id"]).size().rename("group_size")
    first_rpctype = df.groupby(["traceid", "rpc_id"])["rpctype"].first()
    groups = pd.concat([group_sizes, first_rpctype], axis=1)

    two_way = groups[groups["rpctype"].isin(TWO_WAY_RPCTYPES)]
    one_way = groups[groups["rpctype"].isin(ONE_WAY_RPCTYPES)]
    unclassified = groups[~groups["rpctype"].isin(TWO_WAY_RPCTYPES + ONE_WAY_RPCTYPES)]

    return {
        "exact_duplicate_rows": exact_duplicate_rows,
        "groups_total": int(len(groups)),
        "two_way_groups": int(len(two_way)),
        "two_way_missing_duplicate_row": int((two_way["group_size"] < 2).sum()),
        "two_way_matches_expected": int((two_way["group_size"] == 2).sum()),
        "two_way_unexpected_extra_rows": int((two_way["group_size"] > 2).sum()),
        "one_way_groups": int(len(one_way)),
        "one_way_matches_expected": int((one_way["group_size"] == 1).sum()),
        "one_way_unexpected_extra_rows": int((one_way["group_size"] > 1).sum()),
        "unclassified_rpctype_groups": int(len(unclassified)),
    }


def find_parent_edges(nodes_df: pd.DataFrame) -> pd.DataFrame:
    annotated = annotate_root(nodes_df).reset_index(drop=True)
    annotated["parent_rpc_id"] = annotated["rpc_id"].str.rsplit(".", n=1).str[0]

    existing = pd.MultiIndex.from_frame(annotated[["traceid", "rpc_id"]])
    parent_lookup = pd.MultiIndex.from_frame(
        annotated[["traceid", "parent_rpc_id"]].rename(columns={"parent_rpc_id": "rpc_id"})
    )
    has_parent = parent_lookup.isin(existing)
    annotated["has_parent"] = has_parent
    annotated["is_orphan"] = ~annotated["is_root_candidate"] & ~has_parent
    return annotated


def trace_is_tree_flags(nodes_df: pd.DataFrame) -> pd.Series:
    annotated = find_parent_edges(nodes_df)

    edges = annotated.loc[
        ~annotated["is_root_candidate"] & annotated["has_parent"], ["traceid", "parent_rpc_id", "rpc_id"]
    ]
    edges_by_trace = edges.groupby("traceid")[["parent_rpc_id", "rpc_id"]].apply(
        lambda g: list(zip(g["parent_rpc_id"], g["rpc_id"]))
    )
    nodes_by_trace = annotated.groupby("traceid")["rpc_id"].apply(list)

    is_tree = {}
    for traceid, node_list in nodes_by_trace.items():
        graph = nx.DiGraph()
        graph.add_nodes_from(node_list)
        graph.add_edges_from(edges_by_trace.get(traceid, []))
        is_tree[traceid] = nx.is_tree(graph)

    return pd.Series(is_tree, name="is_tree")


def check_hierarchy(nodes_df: pd.DataFrame) -> dict:
    annotated = find_parent_edges(nodes_df)

    roots_per_trace = annotated.groupby("traceid")["is_root_candidate"].sum()
    traces_single_root = int((roots_per_trace == 1).sum())
    traces_total = int(len(roots_per_trace))
    traces_with_orphans = int(annotated.groupby("traceid")["is_orphan"].any().sum())

    is_tree_flags = trace_is_tree_flags(nodes_df)
    traces_is_tree = int(is_tree_flags.sum())

    return {
        "traces_total": traces_total,
        "traces_single_root": traces_single_root,
        "traces_multi_or_zero_root": traces_total - traces_single_root,
        "traces_with_orphans": traces_with_orphans,
        "traces_is_tree": traces_is_tree,
        "traces_not_tree": traces_total - traces_is_tree,
    }
