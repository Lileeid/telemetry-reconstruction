import pandas as pd

from recon.ml_features import (
    FEATURE_GROUPS,
    apply_transition_frequency,
    build_pairs,
    transition_frequency_table,
)
from recon.schema import AlibabaFrame


def _node(traceid, rpc_id, um, dm, t_start, t_end=None, rpctype="http", interface="if1", umi=None, dmi=None):
    row = {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "rpctype": rpctype,
        "um": um,
        "dm": dm,
        "t_start": t_start,
        "t_end": t_end if t_end is not None else t_start + 1,
        "interface": interface,
    }
    if umi is not None or dmi is not None:
        row["uminstanceid"] = umi
        row["dminstanceid"] = dmi
    return row


def _frame(*rows):
    return AlibabaFrame(pd.DataFrame(rows))


def test_build_pairs_basic_label_and_features():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, interface="root-if"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, interface="if-B"),
    )
    pairs = build_pairs(frame, epsilon_ms=100, latency_quantile_ms=None)

    row = pairs.iloc[0]
    assert row["candidate_rpc_id"] == "0.1"
    assert row["label"] is True or row["label"] == True  # noqa: E712 - numpy/py bool either way
    assert row["delta_t_start"] == 1  # child_t_start(1) - parent_t_start(0)
    assert row["delta_t_end"] == -8  # child_t_end(2) - parent_t_end(10)
    assert row["is_nested"]  # 0 <= 1 and 2 <= 10


def test_is_nested_false_when_child_end_exceeds_parent_end():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=2, interface="root-if"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=20, interface="if-B"),
    )
    pairs = build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=None)
    assert not pairs.iloc[0]["is_nested"]


def test_rt_ratio_and_zero_duration_parent_does_not_crash():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=0, interface="root-if"),  # zero-duration parent
        _node("t1", "0.1.1", "A", "B", t_start=0, t_end=4, interface="if-B"),
    )
    pairs = build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=None)
    assert pairs.iloc[0]["rt_ratio"] == 0.0  # guarded against division by zero, not NaN/inf


def test_rank_delta_t_start_orders_nearest_candidate_first():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, interface="root-if"),
        _node("t1", "0.1.a", "A", "B", t_start=5, t_end=6, interface="if-B"),
        _node("t1", "0.1.b", "A", "B", t_start=1, t_end=2, interface="if-B"),
        _node("t1", "0.1.1", "B", "C", t_start=6, t_end=7, interface="if-C"),
    )
    pairs = build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=None)
    child_pairs = pairs[pairs["rpc_id"] == "0.1.1"].set_index("candidate_rpc_id")
    assert child_pairs.loc["0.1.a", "rank_delta_t_start"] == 1  # nearer in time (t_start=5)
    assert child_pairs.loc["0.1.b", "rank_delta_t_start"] == 2


def test_num_candidates_matches_candidate_count_per_child():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, interface="root-if"),
        _node("t1", "0.1.a", "A", "B", t_start=1, t_end=2, interface="if-B"),
        _node("t1", "0.1.b", "A", "B", t_start=2, t_end=3, interface="if-B"),
        _node("t1", "0.1.1", "B", "C", t_start=6, t_end=7, interface="if-C"),
    )
    pairs = build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=None)
    child_pairs = pairs[pairs["rpc_id"] == "0.1.1"]
    assert (child_pairs["num_candidates"] == 2).all()


def test_parent_and_child_async_flags():
    frame = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, rpctype="mq", interface="root-if"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, rpctype="http", interface="if-B"),
    )
    pairs = build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=1000)
    row = pairs.iloc[0]
    assert row["parent_is_async"]
    assert not row["child_is_async"]


def test_instance_match_present_only_when_columns_exist():
    with_inst = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, interface="root-if", dmi="inst-A"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, interface="if-B", umi="inst-A", dmi="inst-B"),
    )
    pairs = build_pairs(with_inst, epsilon_ms=1000, latency_quantile_ms=None)
    assert "instance_match" in pairs.columns
    assert bool(pairs.iloc[0]["instance_match"]) is True

    without_inst = _frame(
        _node("t1", "0.1", "root", "A", t_start=0, t_end=10, interface="root-if"),
        _node("t1", "0.1.1", "A", "B", t_start=1, t_end=2, interface="if-B"),
    )
    pairs_no_inst = build_pairs(without_inst, epsilon_ms=1000, latency_quantile_ms=None)
    assert "instance_match" not in pairs_no_inst.columns


def test_feature_groups_never_reference_rpc_id_hierarchy():
    forbidden = {"rpc_id", "parent_rpc_id", "depth", "is_root_candidate", "is_orphan", "has_parent"}
    for columns in FEATURE_GROUPS.values():
        assert forbidden.isdisjoint(columns)


# --- transition_frequency_table: must never see test-fold rows ------------------

def test_transition_frequency_table_reflects_only_the_rows_it_is_given():
    train_pairs = pd.DataFrame(
        {
            "parent_interface": ["if-A", "if-A"],
            "child_interface": ["if-B", "if-B"],
            "label": [True, True],
        }
    )
    # A disjoint "test" set with a DIFFERENT true transition - if the table leaked test data,
    # this combination would show up; it must not, because it was never passed in.
    test_pairs = pd.DataFrame(
        {
            "parent_interface": ["if-X"],
            "child_interface": ["if-Y"],
            "label": [True],
        }
    )

    table = transition_frequency_table(train_pairs)

    assert table[("if-A", "if-B")] == 1.0
    assert ("if-X", "if-Y") not in table

    looked_up = apply_transition_frequency(test_pairs, table)
    assert looked_up.iloc[0] == 0.0  # unseen combination defaults to 0, not an error


def test_transition_frequency_table_only_counts_true_parent_pairs():
    train_pairs = pd.DataFrame(
        {
            "parent_interface": ["if-A", "if-A"],
            "child_interface": ["if-B", "if-B"],
            "label": [True, False],  # only the first row is a true transition
        }
    )
    table = transition_frequency_table(train_pairs)
    assert table[("if-A", "if-B")] == 1.0  # normalized over true rows only (1 out of 1)
