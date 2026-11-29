from __future__ import annotations

import numpy as np
import pandas as pd


def random_node_loss(nodes_df: pd.DataFrame, p: float, seed: int) -> pd.DataFrame:
    if p <= 0:
        return nodes_df.copy()
    rng = np.random.default_rng(seed)
    keep_mask = rng.random(len(nodes_df)) >= p
    return nodes_df[keep_mask].reset_index(drop=True)


def structural_node_loss(
    nodes_df: pd.DataFrame, dm: str | None = None, rpctype: str | None = None
) -> pd.DataFrame:
    if dm is None and rpctype is None:
        raise ValueError("structural_node_loss requires at least one of dm/rpctype")

    keep_mask = pd.Series(True, index=nodes_df.index)
    if dm is not None:
        keep_mask &= nodes_df["dm"] != dm
    if rpctype is not None:
        keep_mask &= nodes_df["rpctype"] != rpctype
    return nodes_df[keep_mask].reset_index(drop=True)
