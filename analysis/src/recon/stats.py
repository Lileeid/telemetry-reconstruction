"""Bootstrap confidence intervals for RQ1-RQ3 tables via scipy.stats.bootstrap (percentile method, B=2000),
used early because Phase 4 needs a CI before Phase 6's full McNemar/Wilcoxon/Holm machinery exists."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, Sequence

import numpy as np
from scipy.stats import bootstrap as _scipy_bootstrap

DEFAULT_B = 2000
DEFAULT_CONFIDENCE = 0.95


@dataclass(frozen=True)
class BootstrapResult:
    point_estimate: float
    ci_low: float
    ci_high: float
    n: int


def bootstrap_ci(
    values: Sequence[float],
    statistic: Callable[[np.ndarray], float] = np.mean,
    b: int = DEFAULT_B,
    confidence: float = DEFAULT_CONFIDENCE,
    seed: int = 0,
) -> BootstrapResult:
    array = np.asarray(values, dtype=float)
    n = len(array)

    if n == 0:
        return BootstrapResult(point_estimate=float("nan"), ci_low=float("nan"), ci_high=float("nan"), n=0)
    if n < 2:
        point = float(statistic(array))
        return BootstrapResult(point_estimate=point, ci_low=point, ci_high=point, n=n)

    point_estimate = float(statistic(array))
    result = _scipy_bootstrap(
        (array,),
        statistic,
        n_resamples=b,
        confidence_level=confidence,
        method="percentile",
        random_state=seed,
    )
    return BootstrapResult(
        point_estimate=point_estimate,
        ci_low=float(result.confidence_interval.low),
        ci_high=float(result.confidence_interval.high),
        n=n,
    )
