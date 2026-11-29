"""L2-ML: ranking candidate predecessors with a trained classifier, trained as binary classification over
(candidate, child) pairs pooled across children, then picked by argmax per child at prediction time."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Optional

import numpy as np
import pandas as pd
from sklearn.base import ClassifierMixin
from sklearn.inspection import permutation_importance
from sklearn.model_selection import GroupKFold

from .ml_features import apply_transition_frequency, transition_frequency_table

ModelFactory = Callable[[], ClassifierMixin]


def cross_validate(
    pairs: pd.DataFrame,
    group_column: str,
    feature_columns: list[str],
    model_factory: ModelFactory,
    n_splits: int = 5,
) -> tuple[list[dict], pd.DataFrame]:
    groups = pairs[group_column].to_numpy()
    splitter = GroupKFold(n_splits=n_splits)

    per_fold_metrics = []
    oof_scores = np.full(len(pairs), np.nan)

    for fold_idx, (train_idx, test_idx) in enumerate(splitter.split(pairs, groups=groups)):
        train = pairs.iloc[train_idx]
        test = pairs.iloc[test_idx]

        train_features = train[[c for c in feature_columns if c != "transition_frequency"]].copy()
        test_features = test[[c for c in feature_columns if c != "transition_frequency"]].copy()

        if "transition_frequency" in feature_columns:
            table = transition_frequency_table(train)
            train_features["transition_frequency"] = apply_transition_frequency(train, table).to_numpy()
            test_features["transition_frequency"] = apply_transition_frequency(test, table).to_numpy()

        model = model_factory()
        model.fit(train_features.to_numpy(dtype=float), train["label"].to_numpy())
        test_scores = model.predict_proba(test_features.to_numpy(dtype=float))[:, 1]

        oof_scores[test_idx] = test_scores
        per_fold_metrics.append(
            {
                "fold": fold_idx,
                "n_train": len(train),
                "n_test": len(test),
            }
        )

    oof_predictions = pairs.copy()
    oof_predictions["score"] = oof_scores
    return per_fold_metrics, oof_predictions


def _argmax_score_rows(pairs_with_scores: pd.DataFrame) -> pd.DataFrame:
    idx = pairs_with_scores.groupby(["traceid", "rpc_id"], observed=True)["score"].idxmax()
    return pairs_with_scores.loc[idx]


def predecessor_map_from_predictions(pairs_with_scores: pd.DataFrame) -> dict:
    best_rows = _argmax_score_rows(pairs_with_scores)
    return {
        (traceid, rpc_id): (traceid, candidate_rpc_id)
        for traceid, rpc_id, candidate_rpc_id in zip(
            best_rows["traceid"], best_rows["rpc_id"], best_rows["candidate_rpc_id"]
        )
    }


def top1_accuracy(pairs_with_scores: pd.DataFrame) -> float:
    """Fraction of children whose argmax-selected candidate is the true parent."""
    best_rows = _argmax_score_rows(pairs_with_scores)
    if best_rows.empty:
        return float("nan")
    return float(best_rows["label"].mean())


def ablation_study(
    pairs: pd.DataFrame,
    group_column: str,
    feature_groups: dict[str, list[str]],
    model_factory: ModelFactory,
    n_splits: int = 5,
) -> pd.DataFrame:
    rows = []
    for group_name, feature_columns in feature_groups.items():
        _, oof = cross_validate(pairs, group_column, feature_columns, model_factory, n_splits)
        rows.append({"feature_group": group_name, "top1_accuracy": top1_accuracy(oof), "n_pairs": len(oof)})
    return pd.DataFrame(rows)


def permutation_importance_report(
    pairs: pd.DataFrame,
    group_column: str,
    feature_columns: list[str],
    model_factory: ModelFactory,
    n_splits: int = 5,
    seed: int = 0,
) -> pd.DataFrame:
    groups = pairs[group_column].to_numpy()
    splitter = GroupKFold(n_splits=n_splits)
    train_idx, test_idx = next(splitter.split(pairs, groups=groups))

    train = pairs.iloc[train_idx]
    test = pairs.iloc[test_idx]

    plain_features = [c for c in feature_columns if c != "transition_frequency"]
    train_features = train[plain_features].copy()
    test_features = test[plain_features].copy()
    if "transition_frequency" in feature_columns:
        table = transition_frequency_table(train)
        train_features["transition_frequency"] = apply_transition_frequency(train, table).to_numpy()
        test_features["transition_frequency"] = apply_transition_frequency(test, table).to_numpy()

    model = model_factory()
    model.fit(train_features.to_numpy(dtype=float), train["label"].to_numpy())

    result = permutation_importance(
        model, test_features.to_numpy(dtype=float), test["label"].to_numpy(),
        n_repeats=10, random_state=seed, scoring="accuracy",
    )

    return pd.DataFrame(
        {
            "feature": feature_columns,
            "importance_mean": result.importances_mean,
            "importance_std": result.importances_std,
        }
    ).sort_values("importance_mean", ascending=False)


@dataclass(frozen=True)
class LeakageCheckResult:
    real_top1_accuracy: float
    shuffled_top1_accuracy: float
    nearest_candidate_baseline_top1_accuracy: float


def shuffled_label_sanity_check(
    pairs: pd.DataFrame,
    group_column: str,
    feature_columns: list[str],
    model_factory: ModelFactory,
    n_splits: int = 5,
    seed: int = 0,
) -> LeakageCheckResult:
    _, real_oof = cross_validate(pairs, group_column, feature_columns, model_factory, n_splits)
    real_accuracy = top1_accuracy(real_oof)

    rng = np.random.default_rng(seed)
    shuffled_pairs = pairs.copy()
    shuffled_pairs["label"] = rng.permutation(pairs["label"].to_numpy())
    _, shuffled_oof = cross_validate(shuffled_pairs, group_column, feature_columns, model_factory, n_splits)
    shuffled_accuracy = top1_accuracy(shuffled_oof)

    nearest_baseline = pairs.copy()
    nearest_baseline["score"] = -nearest_baseline["rank_delta_t_start"]
    nearest_accuracy = top1_accuracy(nearest_baseline)

    return LeakageCheckResult(
        real_top1_accuracy=real_accuracy,
        shuffled_top1_accuracy=shuffled_accuracy,
        nearest_candidate_baseline_top1_accuracy=nearest_accuracy,
    )
