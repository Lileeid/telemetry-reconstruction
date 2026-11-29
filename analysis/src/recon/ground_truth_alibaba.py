from __future__ import annotations

import pandas as pd

from .strategies_alibaba import PredecessorMap, l3_strict


def build_truth_edges(nodes_df: pd.DataFrame) -> PredecessorMap:
    return l3_strict(nodes_df)
