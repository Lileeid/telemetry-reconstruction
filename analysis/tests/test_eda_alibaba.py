import pandas as pd

from recon.eda_alibaba import (
    ambiguity_per_node,
    async_fraction,
    concurrency_per_node,
    equal_timestamp_fraction,
    nesting_violations,
    rpctype_distribution,
    trace_shape_stats,
)


def _node(traceid, rpc_id, um, dm, rpctype="rpc", t_start=0, t_end=1):
    return {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "um": um,
        "dm": dm,
        "rpctype": rpctype,
        "t_start": t_start,
        "t_end": t_end,
    }


def test_trace_shape_stats_size_depth_fanout():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0, t_end=10),
            _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2),
            _node("t1", "0.1.2", "A", "C", t_start=1, t_end=2),
        ]
    )
    shape = trace_shape_stats(nodes).set_index("traceid").loc["t1"]
    assert shape["size"] == 3
    assert shape["depth"] == 2  # depth is dot-count in rpc_id; root "0.1" has 1, children have 2
    assert shape["fanout"] == 2  # root has two children


def test_rpctype_distribution_counts():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "A", "B", rpctype="http"),
            _node("t1", "0.1.1", "B", "C", rpctype="http"),
            _node("t1", "0.1.2", "B", "D", rpctype="mq"),
        ]
    )
    dist = rpctype_distribution(nodes).set_index("rpctype")["count"]
    assert dist["http"] == 2
    assert dist["mq"] == 1


def test_async_fraction_counts_mq_only():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "A", "B", rpctype="http"),
            _node("t1", "0.1.1", "B", "C", rpctype="mq"),
        ]
    )
    assert async_fraction(nodes) == 0.5


def test_equal_timestamp_fraction_only_within_same_trace():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "A", "B", t_start=100),
            _node("t1", "0.1.1", "B", "C", t_start=100),  # tie within t1
            _node("t2", "0.1", "A", "B", t_start=100),  # same t_start, different trace
        ]
    )
    # 2 of 3 nodes have an in-trace tie
    assert equal_timestamp_fraction(nodes) == 2 / 3


def test_ambiguity_counts_compatible_earlier_candidates_only():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0),  # root
            _node("t1", "0.1.1", "A", "B", t_start=1),  # candidate for below (dm A matches um)
            _node("t1", "0.1.2", "A", "B", t_start=2),  # another candidate, same dm/um pair
            _node("t1", "0.1.3", "B", "C", t_start=3),  # child: um=B, compatible parents have dm=B
        ]
    )
    result = ambiguity_per_node(nodes).set_index("rpc_id")
    # the child at 0.1.3 (um=B) has two compatible, not-later candidates: 0.1.1 and 0.1.2 (both dm=B)
    assert result.loc["0.1.3", "candidate_count"] == 2
    assert "0.1" not in result.index  # root excluded


def test_concurrency_counts_distinct_other_traces_within_delta():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "X", t_start=0),  # trace 1's node whose dm=X
            _node("t2", "0.1", "Y", "X", t_start=50),  # trace 2's node, also dm=X
            _node("t3", "0.1", "X", "Z", t_start=100),  # the node we measure concurrency for (um=X)
        ]
    )
    # for the t3 node itself (um=X), compatible predecessors are t1 (t_start=0) and t2 (t_start=50)
    full = concurrency_per_node(nodes, deltas_ms=[10, 60, 200])
    t3_row_small_delta = full[(full["traceid"] == "t3") & (full["delta_ms"] == 10)]
    t3_row_mid_delta = full[(full["traceid"] == "t3") & (full["delta_ms"] == 60)]
    t3_row_big_delta = full[(full["traceid"] == "t3") & (full["delta_ms"] == 200)]
    assert t3_row_small_delta["concurrent_trace_count"].iloc[0] == 0  # neither within 10ms of t=100
    assert t3_row_mid_delta["concurrent_trace_count"].iloc[0] == 1  # only t2 (t_start=50) within 60ms
    assert t3_row_big_delta["concurrent_trace_count"].iloc[0] == 2  # both t1 and t2 within 200ms


def test_nesting_violations_flags_sync_child_starting_before_parent():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", rpctype="http", t_start=10, t_end=20),
            _node("t1", "0.1.1", "A", "B", rpctype="http", t_start=5, t_end=8),  # starts before parent
        ]
    )
    result = nesting_violations(nodes, calibration_traceids={"t1"}).set_index("rpc_id")
    row = result.loc["0.1.1"]
    assert row["late_start_violation"] == 5  # parent_t_start(10) - t_start(5)
    assert not row["is_async"]


def test_nesting_violations_skips_late_end_check_for_async():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", rpctype="mq", t_start=0, t_end=5),
            _node("t1", "0.1.1", "A", "B", rpctype="mq", t_start=1, t_end=100),  # ends long after parent
        ]
    )
    result = nesting_violations(nodes, calibration_traceids={"t1"}).set_index("rpc_id")
    row = result.loc["0.1.1"]
    assert row["is_async"]
    assert pd.isna(row["late_end_violation"])


def test_nesting_violations_only_considers_calibration_traceids():
    nodes = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", rpctype="http", t_start=0, t_end=10),
            _node("t1", "0.1.1", "A", "B", rpctype="http", t_start=1, t_end=2),
            _node("t2", "0.1", "root", "A", rpctype="http", t_start=0, t_end=10),
            _node("t2", "0.1.1", "A", "B", rpctype="http", t_start=1, t_end=2),
        ]
    )
    result = nesting_violations(nodes, calibration_traceids={"t1"})
    assert set(result["traceid"]) == {"t1"}
