"""O caminho da voz (/reply/stream) responde de ponta a ponta, com o pedido feito neste PC."""

import pytest

pytest.importorskip("fastapi")

from fastapi import FastAPI  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402

from ultron.server import ultron_brain  # noqa: E402


@pytest.mark.parametrize("eventos", [True, False])
def test_a_fala_recebe_a_resposta(monkeypatch, eventos):
    vistos = []

    def responde(conv, mensagens, local=False, **_):
        vistos.append(local)
        yield "Ar condicionado em 17 graus."

    monkeypatch.setattr(ultron_brain, "reply_events", responde)
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        r = c.post(
            "/v1/ultron/reply/stream",
            json={"conversation_id": "t", "events": eventos, "messages": [{"role": "user", "content": "ar em 17 graus"}]},
        )
    assert r.status_code == 200
    assert "17 graus" in r.text and "deu errado" not in r.text
    assert vistos == [True]
