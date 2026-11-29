"""Shared loading helpers for the RQ1-RQ3 experiment scripts - caches the merged nodes so repeated
runs don't re-pay the raw-load+merge cost."""

from __future__ import annotations

from pathlib import Path

import pandas as pd

from recon.calibration import split_traceids
from recon.clean_alibaba import merge_rpc_id_rows
from recon.io_alibaba import load_raw_v2022

DEFAULT_MERGED_CACHE = "nodes_merged.parquet"


def load_merged_nodes(root: Path, source_file: str, cache_name: str = DEFAULT_MERGED_CACHE) -> pd.DataFrame:
    cache_path = root / "data" / "alibaba" / "parquet" / cache_name
    if cache_path.exists():
        return pd.read_parquet(cache_path)

    raw = load_raw_v2022(root / source_file)
    nodes, _ = merge_rpc_id_rows(raw)
    cache_path.parent.mkdir(parents=True, exist_ok=True)
    nodes.to_parquet(cache_path, index=False)
    return nodes


def load_l2_thresholds(root: Path, thresholds_file: str) -> tuple[float, float]:
    thresholds = pd.read_csv(root / thresholds_file).set_index("metric")["value"]
    return float(thresholds["epsilon_ms"]), float(thresholds["latency_quantile_ms"])


def test_split_nodes(
    nodes: pd.DataFrame, calibration_fraction: float, calibration_salt: str
) -> tuple[pd.DataFrame, set[str]]:
    _, test_traceids = split_traceids(nodes["traceid"], calibration_fraction, calibration_salt)
    return nodes[nodes["traceid"].isin(test_traceids)], test_traceids
