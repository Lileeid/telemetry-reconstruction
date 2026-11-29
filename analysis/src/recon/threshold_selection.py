"""Picks L2's `epsilon_ms`/`latency_quantile_ms` from the calibration-split nesting-violation distribution,
keeping "choose the threshold" separate from "apply the threshold" (strategies_alibaba.l2/l2_inst)."""

from __future__ import annotations

import pandas as pd

DEFAULT_EPSILON_PERCENTILE = 99.0
DEFAULT_LATENCY_PERCENTILE = 99.0


def select_l2_thresholds(
    nesting_violations: pd.DataFrame,
    epsilon_percentile: float = DEFAULT_EPSILON_PERCENTILE,
    latency_percentile: float = DEFAULT_LATENCY_PERCENTILE,
) -> dict:
    sync = nesting_violations[~nesting_violations["is_async"]]
    sync_start_violations = sync.loc[sync["late_start_violation"] > 0, "late_start_violation"]
    sync_end_violations = sync.loc[sync["late_end_violation"] > 0, "late_end_violation"]

    epsilon_candidates = []
    if not sync_start_violations.empty:
        epsilon_candidates.append(sync_start_violations.quantile(epsilon_percentile / 100.0))
    if not sync_end_violations.empty:
        epsilon_candidates.append(sync_end_violations.quantile(epsilon_percentile / 100.0))
    epsilon_ms = max(epsilon_candidates) if epsilon_candidates else 0.0

    async_edges = nesting_violations[nesting_violations["is_async"]]
    async_gap = -async_edges["late_start_violation"]
    async_gap = async_gap[async_gap >= 0]
    latency_quantile_ms = (
        float(async_gap.quantile(latency_percentile / 100.0)) if not async_gap.empty else None
    )

    return {
        "epsilon_ms": float(epsilon_ms),
        "latency_quantile_ms": latency_quantile_ms,
        "epsilon_percentile": epsilon_percentile,
        "latency_percentile": latency_percentile,
        "sync_violating_edges": int(len(sync_start_violations) + len(sync_end_violations)),
        "async_edges": int(len(async_edges)),
    }
