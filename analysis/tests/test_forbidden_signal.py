"""Non-L3 strategies only accept an AlibabaFrame, and schema.py's constructor is the one place
that guarantee has to hold against rpc_id-hierarchy-derived columns."""

import pandas as pd
import pytest

from recon.schema import AlibabaFrame, ForbiddenSignalError


def _alibaba_nodes():
    return pd.DataFrame(
        [
            {
                "traceid": "t1",
                "rpc_id": "0.1",
                "rpctype": "http",
                "um": "A",
                "dm": "B",
                "t_start": 0,
                "t_end": 5,
            }
        ]
    )


def test_alibaba_frame_accepts_plain_nodes():
    frame = AlibabaFrame(_alibaba_nodes())
    assert len(frame) == 1


@pytest.mark.parametrize(
    "forbidden_column,value",
    [
        ("parent_rpc_id", "0"),
        ("depth", 1),
        ("is_root_candidate", False),
        ("is_orphan", False),
        ("has_parent", True),
    ],
)
def test_alibaba_frame_rejects_rpc_id_hierarchy_derived_columns(forbidden_column, value):
    df = _alibaba_nodes()
    df[forbidden_column] = value
    with pytest.raises(ForbiddenSignalError):
        AlibabaFrame(df)
