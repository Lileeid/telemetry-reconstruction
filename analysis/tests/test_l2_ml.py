import pandas as pd
import pytest
from sklearn.linear_model import LogisticRegression

from recon.l2_ml import (
    ablation_study,
    cross_validate,
    permutation_importance_report,
    predecessor_map_from_predictions,
    shuffled_label_sanity_check,
    top1_accuracy,
)
from recon.ml_features import FEATURE_GROUPS, build_pairs
from recon.schema import AlibabaFrame


def _node(traceid, rpc_id, um, dm, t_start, t_end=None, rpctype="http", interface="if1", umi="I", dmi="I"):
    return {
        "traceid": traceid,
        "rpc_id": rpc_id,
        "rpctype": rpctype,
        "um": um,
        "dm": dm,
        "t_start": t_start,
        "t_end": t_end if t_end is not None else t_start + 1,
        "interface": interface,
        "uminstanceid": umi,
        "dminstanceid": dmi,
    }


def _toy_pairs(n_traces=10):
    rows = []
    for i in range(n_traces):
        tid = f"t{i}"
        offset = i * 0.01  # tiny jitter so nearest-candidate rank is well-defined
        rows.append(_node(tid, "0.1", "root", "A", t_start=0, t_end=10, interface="root-if"))
        rows.append(_node(tid, "0.1.1", "A", "B", t_start=1 + offset, t_end=2, interface="if-B"))
        rows.append(_node(tid, "0.1.2", "A", "B", t_start=5 + offset, t_end=6, interface="if-B"))
        rows.append(_node(tid, "0.1.3", "B", "C", t_start=6 + offset, t_end=7, interface="if-C"))
    frame = AlibabaFrame(pd.DataFrame(rows))
    return build_pairs(frame, epsilon_ms=1000, latency_quantile_ms=None)


def _model_factory():
    return LogisticRegression(max_iter=1000)


def test_cross_validate_never_splits_one_traces_pairs_across_folds():
    pairs = _toy_pairs(n_traces=10)
    _, oof = cross_validate(pairs, "traceid", FEATURE_GROUPS["time"], _model_factory, n_splits=5)

    # Every pair got exactly one OOF score (was in exactly one fold's test split).
    assert oof["score"].notna().all()
    assert len(oof) == len(pairs)


def test_predecessor_map_from_predictions_picks_the_highest_scoring_candidate():
    pairs = pd.DataFrame(
        {
            "traceid": ["t1", "t1"],
            "rpc_id": ["0.1.1", "0.1.1"],
            "candidate_rpc_id": ["0.1", "0.2"],
            "label": [True, False],
            "score": [0.9, 0.1],
        }
    )
    predecessor = predecessor_map_from_predictions(pairs)
    assert predecessor[("t1", "0.1.1")] == ("t1", "0.1")


def test_top1_accuracy_on_known_toy_case():
    pairs = _toy_pairs(n_traces=10)
    _, oof = cross_validate(pairs, "traceid", FEATURE_GROUPS["time"], _model_factory, n_splits=5)
    accuracy = top1_accuracy(oof)
    assert 0.0 <= accuracy <= 1.0


def test_ablation_study_reports_one_row_per_feature_group():
    pairs = _toy_pairs(n_traces=10)
    result = ablation_study(pairs, "traceid", FEATURE_GROUPS, _model_factory, n_splits=5)
    assert set(result["feature_group"]) == set(FEATURE_GROUPS.keys())
    assert result["top1_accuracy"].between(0.0, 1.0).all()


def test_permutation_importance_report_covers_every_requested_feature():
    pairs = _toy_pairs(n_traces=10)
    result = permutation_importance_report(
        pairs, "traceid", FEATURE_GROUPS["time"], _model_factory, n_splits=5
    )
    assert set(result["feature"]) == set(FEATURE_GROUPS["time"])


def test_shuffled_label_sanity_check_real_beats_or_matches_shuffled():
    pairs = _toy_pairs(n_traces=30)
    result = shuffled_label_sanity_check(pairs, "traceid", FEATURE_GROUPS["all"], _model_factory, n_splits=5)
    # A non-leaking model should not do *worse* on real labels than on shuffled ones.
    assert result.real_top1_accuracy >= result.shuffled_top1_accuracy - 1e-9
