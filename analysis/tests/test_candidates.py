import pandas as pd

from recon.candidates import compatible_candidates_within_trace, nearest_preceding_compatible
from recon.schema import AlibabaFrame


def _node(traceid, rpc_id, um, dm, t_start, t_end=None, rpctype="rpc"):
    return {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "rpctype": rpctype,
        "um": um,
        "dm": dm,
        "t_start": t_start,
        "t_end": t_end if t_end is not None else t_start + 1,
    }


def _frame(*rows):
    return AlibabaFrame(pd.DataFrame(rows))


def test_compatible_candidates_within_trace_excludes_self_and_cross_trace():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t2", "0.1", "root", "A", t_start=0),  # same shape, different trace
    )
    candidates = compatible_candidates_within_trace(frame)
    row = candidates[(candidates["traceid"] == "t1") & (candidates["rpc_id"] == "0.1.1")]
    assert list(row["candidate_rpc_id"]) == ["0.1"]


def test_compatible_candidates_within_trace_lists_all_compatible_not_just_nearest():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),  # dm=B, compatible parent for um=B below
        _node("t1", "0.1.2", "A", "B", t_start=2),  # also dm=B
        _node("t1", "0.1.3", "B", "C", t_start=3),
    )
    candidates = compatible_candidates_within_trace(frame)
    row = candidates[(candidates["traceid"] == "t1") & (candidates["rpc_id"] == "0.1.3")]
    assert sorted(row["candidate_rpc_id"]) == ["0.1.1", "0.1.2"]


def test_nearest_preceding_compatible_within_trace_picks_the_closest_in_time():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t1", "0.1.2", "A", "B", t_start=5),
        _node("t1", "0.1.3", "B", "C", t_start=6),
    )
    result = nearest_preceding_compatible(frame, group_by_trace=True)
    row = result[result["rpc_id"] == "0.1.3"].iloc[0]
    assert row["candidate_rpc_id"] == "0.1.2"  # nearer in time than 0.1.1


def test_nearest_preceding_compatible_within_trace_ignores_other_traces():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t2", "0.1", "root", "A", t_start=4),  # closer in time, but different trace
        _node("t1", "0.1.1", "A", "B", t_start=5),
    )
    result = nearest_preceding_compatible(frame, group_by_trace=True)
    row = result[(result["traceid"] == "t1") & (result["rpc_id"] == "0.1.1")].iloc[0]
    assert row["candidate_traceid"] == "t1"
    assert row["candidate_rpc_id"] == "0.1"


def test_nearest_preceding_compatible_global_crosses_trace_boundaries():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t2", "0.1", "root", "A", t_start=4),  # closer in time, different trace
        _node("t1", "0.1.1", "A", "B", t_start=5),
    )
    result = nearest_preceding_compatible(frame, group_by_trace=False)
    row = result[(result["traceid"] == "t1") & (result["rpc_id"] == "0.1.1")].iloc[0]
    assert row["candidate_traceid"] == "t2"
    assert row["candidate_rpc_id"] == "0.1"


def test_nearest_preceding_compatible_returns_no_row_when_nothing_compatible():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
    )
    result = nearest_preceding_compatible(frame, group_by_trace=True)
    assert result.empty
