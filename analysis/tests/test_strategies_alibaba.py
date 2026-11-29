"""Toy-trace tests for the Alibaba strategy ladder: each strategy gets a basic-correctness,
equal-timestamp, and repeated-same-type ("ambiguity") case."""

import pandas as pd
import pytest

from recon.schema import AlibabaFrame
from recon.strategies_alibaba import (
    l1,
    l2,
    l2_inst,
    l3_fallback,
    l3_strict,
    random_compatible,
    s0,
)


def _node(traceid, rpc_id, um, dm, t_start, t_end=None, rpctype="rpc", umi=None, dmi=None):
    row = {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "rpctype": rpctype,
        "um": um,
        "dm": dm,
        "t_start": t_start,
        "t_end": t_end if t_end is not None else t_start + 1,
    }
    if umi is not None or dmi is not None:
        row["uminstanceid"] = umi
        row["dminstanceid"] = dmi
    return row


def _frame(*rows):
    return AlibabaFrame(pd.DataFrame(rows))


# --- random_compatible -------------------------------------------------------

def test_random_compatible_basic_match():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
    )
    assert random_compatible(frame, seed=1)[("t1", "0.1.1")] == ("t1", "0.1")


def test_random_compatible_is_deterministic_for_a_fixed_seed():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t1", "0.1.2", "A", "B", t_start=2),
        _node("t1", "0.1.3", "B", "C", t_start=3),
    )
    first = random_compatible(frame, seed=42)
    second = random_compatible(frame, seed=42)
    assert first == second


def test_random_compatible_picks_only_among_compatible_not_later_candidates():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=5),  # only compatible candidate for 0.1.2
        _node("t1", "0.1.2", "B", "C", t_start=6),
    )
    result = random_compatible(frame, seed=7)
    assert result[("t1", "0.1.2")] == ("t1", "0.1.1")


# --- s0 -----------------------------------------------------------------------

def test_s0_basic_match():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
    )
    result = s0(frame, delta_ms=1000, enforce_occupancy=True)
    assert result[("t1", "0.1.1")] == ("t1", "0.1")


def test_s0_matches_across_traces_globally():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t2", "0.1.1", "A", "B", t_start=1),  # different trace, still compatible
    )
    result = s0(frame, delta_ms=1000, enforce_occupancy=True)
    assert result[("t2", "0.1.1")] == ("t1", "0.1")


def test_s0_respects_delta_window():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1000),
    )
    assert s0(frame, delta_ms=10, enforce_occupancy=True)[("t1", "0.1.1")] is None
    assert s0(frame, delta_ms=10000, enforce_occupancy=True)[("t1", "0.1.1")] == ("t1", "0.1")


def test_s0_occupancy_true_exhausts_a_claimed_candidate():
    # One producer of "A", two consumers of "A" - occupancy=True means only the first gets it.
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t1", "0.1.2", "A", "B", t_start=2),
    )
    result = s0(frame, delta_ms=1000, enforce_occupancy=True)
    assert result[("t1", "0.1.1")] == ("t1", "0.1")
    assert result[("t1", "0.1.2")] is None  # already claimed, no capacity left


def test_s0_occupancy_false_lets_one_predecessor_serve_many_children():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t1", "0.1.2", "A", "B", t_start=2),
    )
    result = s0(frame, delta_ms=1000, enforce_occupancy=False)
    assert result[("t1", "0.1.1")] == ("t1", "0.1")
    assert result[("t1", "0.1.2")] == ("t1", "0.1")  # reused, not exhausted


# --- l1 -------------------------------------------------------------------

def test_l1_basic_match():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
    )
    assert l1(frame)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l1_ignores_cross_trace_candidates():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t2", "0.1.1", "A", "B", t_start=1),
    )
    assert l1(frame)[("t2", "0.1.1")] is None


def test_l1_equal_t_start_still_resolves_to_a_valid_earlier_or_equal_candidate():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=0),  # tie with its own compatible parent
    )
    assert l1(frame)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l1_repeated_same_type_candidates_picks_nearest():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
        _node("t1", "0.1.2", "A", "B", t_start=5),
        _node("t1", "0.1.3", "B", "C", t_start=6),
    )
    assert l1(frame)[("t1", "0.1.3")] == ("t1", "0.1.2")


# --- l2 ------------------------------------------------------------------

def test_l2_sync_within_epsilon_matches():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, rpctype="http"),
        _node("t1", "0.1.1", "A", "B", t_start=11, t_end=12, rpctype="http"),
    )
    assert l2(frame, epsilon_ms=5)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l2_sync_outside_epsilon_rejects_the_only_compatible_candidate():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, rpctype="http"),
        # only compatible candidate for 0.1.1 (dm=B == um), but its own interval is far too
        # short to contain the child's - a real containment violation, not just a timing gap.
        _node("t1", "0.1.a", "A", "B", t_start=1, t_end=2, rpctype="http"),
        _node("t1", "0.1.1", "B", "C", t_start=20, t_end=25, rpctype="http"),
    )
    assert l2(frame, epsilon_ms=1)[("t1", "0.1.1")] is None


def test_l2_sync_falls_through_a_violating_nearer_candidate_to_a_valid_further_one():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, rpctype="http"),
        # 0.1.a is nearer in time but its short interval can't contain the child - L2 must
        # skip it and use 0.1.b (further away, but a valid containing interval) instead.
        _node("t1", "0.1.a", "A", "B", t_start=1, t_end=2, rpctype="http"),
        _node("t1", "0.1.b", "A", "B", t_start=5, t_end=100, rpctype="http"),
        _node("t1", "0.1.1", "B", "C", t_start=20, t_end=25, rpctype="http"),
    )
    assert l2(frame, epsilon_ms=1)[("t1", "0.1.1")] == ("t1", "0.1.b")


def test_l2_async_lower_bound_only():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=10, t_end=15, rpctype="mq"),
        _node("t1", "0.1.1", "A", "B", t_start=20, t_end=1000, rpctype="mq"),  # ends way after parent - fine for async
    )
    assert l2(frame, epsilon_ms=1)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l2_async_child_before_parent_start_is_rejected():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=10, t_end=15, rpctype="mq"),
        _node("t1", "0.1.1", "A", "B", t_start=5, t_end=6, rpctype="mq"),
    )
    assert l2(frame, epsilon_ms=100)[("t1", "0.1.1")] is None


def test_l2_async_latency_quantile_upper_bound():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=1, rpctype="mq"),
        _node("t1", "0.1.1", "A", "B", t_start=1000, t_end=1001, rpctype="mq"),
    )
    assert l2(frame, epsilon_ms=1, latency_quantile_ms=10)[("t1", "0.1.1")] is None
    assert l2(frame, epsilon_ms=1, latency_quantile_ms=10000)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l2_repeated_same_type_candidates_picks_nearest_valid():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=100, rpctype="http"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, rpctype="http"),
        _node("t1", "0.1.2", "A", "B", t_start=5, t_end=6, rpctype="http"),
        _node("t1", "0.1.3", "B", "C", t_start=6, t_end=7, rpctype="http"),
    )
    assert l2(frame, epsilon_ms=1)[("t1", "0.1.3")] == ("t1", "0.1.2")


# --- l2_inst ---------------------------------------------------------------

def test_l2_inst_requires_matching_instance_even_over_a_nearer_candidate():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, dmi="inst-A"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, umi="inst-A", dmi="inst-B1"),
        _node("t1", "0.1.2", "A", "B", t_start=5, t_end=6, umi="inst-A", dmi="inst-B2"),
        _node("t1", "0.1.3", "B", "C", t_start=6, t_end=7, umi="inst-B1", dmi="inst-C"),
    )
    assert l2(frame, epsilon_ms=1000)[("t1", "0.1.3")] == ("t1", "0.1.2")  # L2 ignores instance
    assert l2_inst(frame, epsilon_ms=1000)[("t1", "0.1.3")] == ("t1", "0.1.1")  # L2+inst does not


def test_l2_inst_raises_without_instance_columns():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0),
        _node("t1", "0.1.1", "A", "B", t_start=1),
    )
    with pytest.raises(ValueError):
        l2_inst(frame, epsilon_ms=100)


# --- l3_strict / l3_fallback -------------------------------------------------

def test_l3_strict_basic_match():
    nodes_df = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0),
            _node("t1", "0.1.1", "A", "B", t_start=1),
        ]
    )
    assert l3_strict(nodes_df)[("t1", "0.1.1")] == ("t1", "0.1")


def test_l3_strict_orphan_stays_unparented():
    # rpc_id "0.1.1" is missing (data loss) - "0.1.1.1"'s parent is not observed.
    nodes_df = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0),
            _node("t1", "0.1.1.1", "A", "B", t_start=5),
        ]
    )
    assert l3_strict(nodes_df)[("t1", "0.1.1.1")] is None


def test_l3_fallback_recovers_an_l3_strict_orphan_via_l2():
    nodes_df = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0, t_end=10),
            _node("t1", "0.1.1.1", "A", "B", t_start=5, t_end=6),
        ]
    )
    assert l3_strict(nodes_df)[("t1", "0.1.1.1")] is None
    assert l3_fallback(nodes_df, epsilon_ms=1000)[("t1", "0.1.1.1")] == ("t1", "0.1")


def test_l3_fallback_leaves_a_truly_unrecoverable_orphan_unparented():
    # No compatible candidate exists at all (um doesn't match any dm) - fallback can't help.
    nodes_df = pd.DataFrame(
        [
            _node("t1", "0.1", "root", "A", t_start=0, t_end=10),
            _node("t1", "0.1.1.1", "Z", "B", t_start=5, t_end=6),
        ]
    )
    assert l3_fallback(nodes_df, epsilon_ms=1000)[("t1", "0.1.1.1")] is None
