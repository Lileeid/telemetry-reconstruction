"""Canonical schema for cleaned Alibaba nodes consumed by non-L3 strategies."""

from __future__ import annotations

import pandas as pd


class ForbiddenSignalError(ValueError):
    """Raised when input data carries a ground-truth-only signal a strategy must never see."""


ALIBABA_REQUIRED_COLUMNS = ("traceid", "rpc_id", "rpctype", "um", "dm", "t_start", "t_end")

ALIBABA_FORBIDDEN_DERIVED_COLUMNS = (
    "parent_rpc_id",
    "depth",
    "is_root_candidate",
    "is_orphan",
    "has_parent",
)


class AlibabaFrame:
    """Validated, read-only view over cleaned Alibaba nodes for non-L3 strategies, so they can never be
    handed rpc_id-hierarchy-derived columns by accident."""

    def __init__(self, data: pd.DataFrame):
        missing = [c for c in ALIBABA_REQUIRED_COLUMNS if c not in data.columns]
        if missing:
            raise ValueError(f"AlibabaFrame is missing required column(s): {missing}")

        forbidden_present = [c for c in ALIBABA_FORBIDDEN_DERIVED_COLUMNS if c in data.columns]
        if forbidden_present:
            raise ForbiddenSignalError(
                f"input contains rpc_id-derived column(s) forbidden outside L3: {forbidden_present}"
            )

        self._frame = data.reset_index(drop=True)

    @property
    def frame(self) -> pd.DataFrame:
        return self._frame

    def __len__(self) -> int:
        return len(self._frame)
