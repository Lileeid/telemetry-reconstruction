from __future__ import annotations

from pathlib import Path

import duckdb
import pandas as pd

RAW_COLUMNS_V2022 = (
    "timestamp",
    "traceid",
    "service",
    "rpc_id",
    "um",
    "uminstanceid",
    "rpctype",
    "interface",
    "dm",
    "dminstanceid",
    "rt",
)


def load_raw_v2022(path: Path) -> pd.DataFrame:
    """Reads one v2022 shuffled .csv.gz file as-is (no cleaning, no renaming)."""
    con = duckdb.connect()
    df = con.execute("SELECT * FROM read_csv(?, header=true)", [str(path)]).df()
    missing = [c for c in RAW_COLUMNS_V2022 if c not in df.columns]
    if missing:
        raise ValueError(f"{path}: missing expected v2022 column(s): {missing}")
    return df


def convert_to_parquet(csv_path: Path, parquet_path: Path) -> None:
    parquet_path.parent.mkdir(parents=True, exist_ok=True)
    df = load_raw_v2022(csv_path)
    df.to_parquet(parquet_path, index=False)


def raw_report(df: pd.DataFrame, source_path: Path) -> dict:
    return {
        "source": str(source_path),
        "file_size_bytes": source_path.stat().st_size,
        "rows": len(df),
        "unique_traceids": int(df["traceid"].nunique()),
    }
