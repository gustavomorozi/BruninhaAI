"""O plano B da escuta e um por vez, em um passo so, e o caminho normal nao muda."""

import types

import pytest

fastapi = pytest.importorskip("fastapi")
from fastapi.testclient import TestClient  # noqa: E402

from ultron.server import api_routes  # noqa: E402


@pytest.fixture
def pedido():
    vistos = []

    class Voz:
        backend_id = "faster-whisper"

        def transcribe(self, audio, *, format="wav", language=None, rapido=False):
            vistos.append((language, rapido))
            return types.SimpleNamespace(text="oi", language="pt", confidence=1.0, duration_seconds=1.0)

    app = fastapi.FastAPI()
    app.include_router(api_routes.speech_router)
    app.state.speech_backend = Voz()
    envia_para = app.state
    cliente = TestClient(app)

    def envia(**dados):
        return cliente.post("/v1/speech/transcribe", files={"file": ("f.wav", b"x" * 2000, "audio/wav")}, data=dados)

    envia.estado = envia_para
    return envia, vistos


def test_rapido_leva_o_idioma_e_solta_a_vez(pedido):
    envia, vistos = pedido
    assert envia(language="pt", rapido="1").status_code == 200
    assert envia(language="pt", rapido="1").status_code == 200
    assert envia(language="pt").status_code == 200
    assert vistos == [("pt", True), ("pt", True), ("pt", False)]


def test_ocupado_recusa_so_o_rapido(pedido):
    envia, vistos = pedido
    with api_routes._RAPIDO:
        assert envia(rapido="1").status_code == 503
        assert envia().status_code == 200
    assert vistos == [(None, False)]


def test_som_da_sala_nao_sai_deste_pc(pedido, monkeypatch):
    """O rapido ouve antes de saber se falavam com ela: nem o HA nem um modelo da nuvem recebem."""
    from ultron.server import ha_assist

    envia, vistos = pedido
    fora = []
    monkeypatch.setattr(ha_assist, "transcribe", lambda som: fora.append(som) or ("da nuvem", "pt"))
    assert envia(rapido="1").json()["text"] == "oi" and not fora
    assert envia().json()["text"] == "da nuvem" and len(fora) == 1
    envia.estado.speech_backend.backend_id = "openai-whisper"
    assert envia(rapido="1").status_code == 501 and len(fora) == 1 and len(vistos) == 1
