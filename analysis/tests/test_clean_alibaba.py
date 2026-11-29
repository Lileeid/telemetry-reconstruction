"""One test per cleaning rule on small synthetic frames; real counts live in analysis/results/cleaning_log.csv."""

import pandas as pd

from recon.clean_alibaba import (
    check_hierarchy,
    count_duplicates_and_unexpected_repeats,
    count_missing_names,
    merge_rpc_id_rows,
)


def _raw_row(traceid, rpc_id, rpctype, um, dm, interface, timestamp, rt):
    return {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "rpctype": rpctype,
        "um": um,
        "dm": dm,
        "interface": interface,
        "timestamp": timestamp,
        "rt": rt,
    }


# --- Rule 1: merge_rpc_id_rows ----------------------------------------------

def test_merge_singleton_group_keeps_its_own_interval():
    df = pd.DataFrame([_raw_row("t1", "0.1", "mc", "A", "B", "if1", 100, 5)])
    nodes, stats = merge_rpc_id_rows(df)

    row = nodes.iloc[0]
    assert row["t_start"] == 100
    assert row["t_end"] == 105
    assert stats["groups_size_1"] == 1
    assert stats["conflict_um"] == 0


def test_merge_pair_recovers_missing_value_from_the_other_row():
    df = pd.DataFrame(
        [
            _raw_row("t1", "0.1", "http", "UNKNOWN", "B", "if1", 100, 6),
            _raw_row("t1", "0.1", "http", "A", "B", "if1", 101, 5),
        ]
    )
    nodes, stats = merge_rpc_id_rows(df)

    row = nodes.iloc[0]
    assert row["um"] == "A"
    assert row["t_start"] == 100
    assert row["t_end"] == 106
    assert stats["conflict_um"] == 0


def test_merge_pair_with_real_conflict_keeps_larger_rt_row_and_counts_it():
    df = pd.DataFrame(
        [
            _raw_row("t1", "0.1", "http", "A", "B", "if1", 100, 6),
            _raw_row("t1", "0.1", "http", "C", "B", "if1", 101, 5),
        ]
    )
    nodes, stats = merge_rpc_id_rows(df)

    assert nodes.iloc[0]["um"] == "A"
    assert stats["conflict_um"] == 1


def test_merge_resolves_instance_columns_when_present():
    df = pd.DataFrame(
        [
            {
                **_raw_row("t1", "0.1", "http", "UNKNOWN", "B", "if1", 100, 6),
                "uminstanceid": "UNAVAILABLE",
                "dminstanceid": "POD-1",
            },
            {
                **_raw_row("t1", "0.1", "http", "A", "B", "if1", 101, 5),
                "uminstanceid": "POD-A",
                "dminstanceid": "POD-1",
            },
        ]
    )
    nodes, stats = merge_rpc_id_rows(df)

    row = nodes.iloc[0]
    assert row["uminstanceid"] == "POD-A"
    assert row["dminstanceid"] == "POD-1"
    assert stats["conflict_uminstanceid"] == 0
    assert stats["conflict_dminstanceid"] == 0


def test_merge_without_instance_columns_still_works_and_omits_their_stats():
    df = pd.DataFrame([_raw_row("t1", "0.1", "mc", "A", "B", "if1", 100, 5)])
    nodes, stats = merge_rpc_id_rows(df)

    assert "uminstanceid" not in nodes.columns
    assert "conflict_uminstanceid" not in stats


def test_merge_counts_null_rt_separately_from_shifted_rt_without_crashing():
    # Real raw data stores a missing rt as the literal string "None", not an actual NaN/NULL
    # (confirmed by direct inspection of the downloaded sample - see clean_alibaba docstring).
    df = pd.DataFrame(
        [
            _raw_row("t1", "0.1", "http", "A", "B", "if1", 100, "None"),
            _raw_row("t2", "0.1", "0.1.2", "A", "B", "if1", 200, "MS_123_POD_1"),
        ]
    )
    nodes, stats = merge_rpc_id_rows(df)

    assert stats["null_rt_rows"] == 1
    assert stats["shifted_rt_rows"] == 1
    # both coerced to rt=0, so t_end == t_start for each
    assert (nodes["t_end"] == nodes["t_start"]).all()


# --- Rule 2: count_missing_names --------------------------------------------

def test_missing_names_excludes_unknown_um_only_at_the_root():
    nodes = pd.DataFrame(
        [
            {"traceid": "t1", "rpc_id": "0.1", "um": "UNKNOWN", "dm": "B", "interface": "if"},
            {"traceid": "t1", "rpc_id": "0.1.1", "um": "UNKNOWN", "dm": "C", "interface": "if"},
        ]
    )
    counts = count_missing_names(nodes)

    assert counts["missing_um"] == 1  # only the non-root UNKNOWN counts
    assert counts["root_um_unknown_excluded"] == 1
    assert counts["missing_dm"] == 0


def test_missing_names_counts_dm_unknown_everywhere_including_root():
    nodes = pd.DataFrame(
        [{"traceid": "t1", "rpc_id": "0.1", "um": "A", "dm": "UNKNOWN", "interface": "if"}]
    )
    counts = count_missing_names(nodes)
    assert counts["missing_dm"] == 1


# --- Rule 3: count_duplicates_and_unexpected_repeats ------------------------

def test_exact_duplicate_raw_rows_are_counted():
    df = pd.DataFrame(
        [
            _raw_row("t1", "0.1", "mc", "A", "B", "if1", 100, 5),
            _raw_row("t1", "0.1", "mc", "A", "B", "if1", 100, 5),
        ]
    )
    counts = count_duplicates_and_unexpected_repeats(df)
    assert counts["exact_duplicate_rows"] == 1


def test_two_way_rpctype_missing_its_duplicate_row_is_flagged():
    df = pd.DataFrame([_raw_row("t1", "0.1", "http", "A", "B", "if1", 100, 5)])
    counts = count_duplicates_and_unexpected_repeats(df)
    assert counts["two_way_missing_duplicate_row"] == 1
    assert counts["two_way_matches_expected"] == 0


def test_one_way_rpctype_with_extra_rows_is_flagged():
    df = pd.DataFrame(
        [
            _raw_row("t1", "0.1", "mc", "A", "B", "if1", 100, 5),
            _raw_row("t1", "0.1", "mc", "A", "B", "if1", 101, 5),
        ]
    )
    counts = count_duplicates_and_unexpected_repeats(df)
    assert counts["one_way_unexpected_extra_rows"] == 1
    assert counts["one_way_matches_expected"] == 0


# --- Rule 4: check_hierarchy -------------------------------------------------

def _node(traceid, rpc_id):
    return {"traceid": traceid, "rpc_id": rpc_id}


def test_valid_tree_has_single_root_and_no_orphans():
    nodes = pd.DataFrame(
        [_node("t1", "0.1"), _node("t1", "0.1.1"), _node("t1", "0.1.2")]
    )
    counts = check_hierarchy(nodes)
    assert counts["traces_single_root"] == 1
    assert counts["traces_with_orphans"] == 0
    assert counts["traces_is_tree"] == 1


def test_missing_intermediate_rpc_id_is_an_orphan_and_breaks_the_tree():
    # 0.1.1.1's parent 0.1.1 is missing (data loss) - matches the paper's "missing rpcid" case.
    nodes = pd.DataFrame([_node("t1", "0.1"), _node("t1", "0.1.1.1")])
    counts = check_hierarchy(nodes)
    assert counts["traces_with_orphans"] == 1
    assert counts["traces_is_tree"] == 0


def test_two_nodes_at_minimum_depth_count_as_multi_root():
    nodes = pd.DataFrame([_node("t1", "0.1"), _node("t1", "0.2")])
    counts = check_hierarchy(nodes)
    assert counts["traces_single_root"] == 0
    assert counts["traces_multi_or_zero_root"] == 1
