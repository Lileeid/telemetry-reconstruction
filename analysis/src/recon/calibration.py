"""Deterministic calibration/test split by traceid: a hash of (salt, traceid) decides the
side, so the same traceid always lands on the same side for a given salt."""

from __future__ import annotations

import hashlib

import pandas as pd


def is_calibration(traceid: str, calibration_fraction: float = 0.5, salt: str = "lab2-phase2") -> bool:
    digest = hashlib.sha256(f"{salt}:{traceid}".encode()).hexdigest()
    bucket = int(digest[:8], 16) / 0xFFFFFFFF
    return bucket < calibration_fraction


def split_traceids(
    traceids: pd.Series, calibration_fraction: float = 0.5, salt: str = "lab2-phase2"
) -> tuple[set[str], set[str]]:
    unique_ids = traceids.unique()
    calibration = {t for t in unique_ids if is_calibration(t, calibration_fraction, salt)}
    test = set(unique_ids) - calibration
    return calibration, test
