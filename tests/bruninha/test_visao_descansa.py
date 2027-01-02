"""O modelo de imagem que fica falhando é chamado cada vez menos, e volta logo que responde."""

from __future__ import annotations

import httpx
import pytest

from ultron.server import vision_mode as v


@pytest.mark.parametrize(("falhas", "pausa"), [(0, 120), (1, 120), (2, 240), (4, 960), (9, 1800)])
def test_pausa_dobra_ate_meia_hora(monkeypatch, falhas, pausa):
    agora = [10_000.0]
    monkeypatch.setattr(v.time, "time", lambda: agora[0])
    monkeypatch.setattr(v, "_DOWN", {"m": 10_000.0})
    monkeypatch.setattr(v, "_FAILED", {"m": falhas})
    agora[0] += pausa - 1
    assert v._resting("m")
    agora[0] += 1
    assert not v._resting("m")


def test_so_falha_do_provedor_alonga_a_pausa():
    def erro(status: int) -> httpx.HTTPStatusError:
        r = httpx.Response(status, request=httpx.Request("POST", "https://x.test"))
        return httpx.HTTPStatusError("x", request=r.request, response=r)

    assert v._provider_down(erro(503)) and v._provider_down(httpx.ReadTimeout("lento"))
    assert not v._provider_down(erro(429)) and not v._provider_down(httpx.ConnectError("sem rede"))
