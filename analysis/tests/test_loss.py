import pandas as pd
import pytest

from recon.loss import random_node_loss, structural_node_loss


def _nodes():
    return pd.DataFrame(
        [
            {"traceid": "t1", "rpc_id": "0.1", "dm": "A", "rpctype": "http"},
            {"traceid": "t1", "rpc_id": "0.1.1", "dm": "B", "rpctype": "mc"},
            {"traceid": "t1", "rpc_id": "0.1.2", "dm": "B", "rpctype": "mq"},
        ]
    )


def test_random_node_loss_zero_p_keeps_everything():
    df = _nodes()
    result = random_node_loss(df, p=0, seed=1)
    assert len(result) == len(df)


def test_random_node_loss_full_p_drops_everything():
    df = _nodes()
    result = random_node_loss(df, p=1.0, seed=1)
    assert result.empty


def test_random_node_loss_is_deterministic_for_a_fixed_seed():
    df = _nodes()
    first = random_node_loss(df, p=0.5, seed=42)
    second = random_node_loss(df, p=0.5, seed=42)
    assert list(first["rpc_id"]) == list(second["rpc_id"])


def test_structural_node_loss_by_dm():
    df = _nodes()
    result = structural_node_loss(df, dm="B")
    assert list(result["rpc_id"]) == ["0.1"]


def test_structural_node_loss_by_rpctype():
    df = _nodes()
    result = structural_node_loss(df, rpctype="mq")
    assert list(result["rpc_id"]) == ["0.1", "0.1.1"]


def test_structural_node_loss_combines_dm_and_rpctype_as_union():
    df = _nodes()
    result = structural_node_loss(df, dm="B", rpctype="mc")
    assert list(result["rpc_id"]) == ["0.1"]


def test_structural_node_loss_requires_at_least_one_target():
    with pytest.raises(ValueError):
        structural_node_loss(_nodes())
