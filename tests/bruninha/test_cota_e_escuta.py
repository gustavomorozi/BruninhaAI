"""Erro do provedor entregue como fala e o interruptor único de escuta. Tudo simulado."""

from __future__ import annotations

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from ultron.server import home_assistant_brain as cerebro
from ultron.server import ultron_brain

from .conftest import fala

ESTOURO = "Sorry, I had a problem talking to Modelo: Error code: 429 - rate_limit_error"


def test_erro_falado_nunca_e_lido_e_troca_de_modelo(ha, monkeypatch):
    ha.configurar("conversation.um")
    monkeypatch.setenv("HOME_ASSISTANT_FALLBACK_AGENTS", "conversation.dois")
    ha.respostas[:] = [fala(tipo="error"), fala(ESTOURO, "query_answer"), fala("Brasília.", "query_answer")]
    assert cerebro.ask("c", "qual a capital") == "Brasília."
    assert cerebro.ANSWERED["agent"] == "conversation.dois"
    assert cerebro._AGENT_DOWN["conversation.um"] > 0


@pytest.mark.parametrize("texto", ["A quota de leite acabou.", "O limite de velocidade é 80."])
def test_fala_normal_nao_e_erro(texto):
    assert not cerebro._SPOKEN_ERROR.search(texto)


def test_interruptor_de_escuta_fica_em_disco(isolado, monkeypatch):
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        assert c.get("/v1/ultron/events").json()["mic_off"] is False
        # a tela só diz que o outro ouvido atende quando o programa da bandeja deu sinal há pouco
        monkeypatch.setitem(ultron_brain._BANDEJA, "at", 0.0)
        assert c.get("/v1/ultron/events").json()["ouvido_bandeja"] is False
        assert c.get("/v1/ultron/events?client=desktop").json()["ouvido_bandeja"] is True
        assert c.post("/v1/ultron/escuta", json={"desligada": True}).json() == {"desligada": True}
        assert ultron_brain.mic_off() and c.get("/v1/ultron/events").json()["mic_off"] is True
        assert c.post("/v1/ultron/escuta", json={"desligada": "sim"}).status_code == 400
        fora = c.post("/v1/ultron/escuta", json={"desligada": False}, headers={"origin": "http://mau.invalid"})
        assert fora.status_code == 403 and ultron_brain.mic_off()


def test_tela_apagada_so_vale_do_programa_da_bandeja_e_fresca(isolado, monkeypatch):
    monkeypatch.setattr(ultron_brain, "_TELA", {"acesa": True, "at": 0.0})
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:

        def apagada(**params):
            return c.get("/v1/ultron/events", params=params).json()["tela_apagada"]

        assert apagada() is False
        assert apagada(client="hud", tela=False) is False
        assert apagada(client="desktop", tela=False) is True and apagada() is True
        assert apagada(client="desktop", tela=True) is False
        apagada(client="desktop", tela=False)
        ultron_brain._TELA["at"] -= 20  # a bandeja fechou
        assert apagada() is False


def test_religar_so_da_tela_deste_pc_e_com_a_trava(isolado, monkeypatch):
    from ultron import owner_lock, phone_link

    monkeypatch.setattr(phone_link, "verify", lambda chave: chave == "celular")
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        de_fora = {"host": "pc.exemplo", phone_link.HEADER: "celular"}
        assert c.post("/v1/ultron/escuta", json={"desligada": True}, headers=de_fora).status_code == 200
        assert c.post("/v1/ultron/escuta", json={"desligada": False}, headers=de_fora).status_code == 403
        monkeypatch.setattr(owner_lock, "locked", lambda: True)
        assert c.post("/v1/ultron/escuta", json={"desligada": False}).status_code == 403
        monkeypatch.setattr(owner_lock, "locked", lambda: False)
        assert c.post("/v1/ultron/escuta", json={"desligada": False}).status_code == 200


def test_ouvido_aparece_por_segundos_e_nunca_mostra_segredo(isolado, monkeypatch):
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    relogio = [1000.0]
    monkeypatch.setattr(ultron_brain.time, "time", lambda: relogio[0])
    monkeypatch.setattr(ultron_brain, "mic_off", lambda: False)
    with TestClient(app, base_url="http://127.0.0.1:8000", client=("127.0.0.1", 50000)) as c:
        def ouve(texto):
            assert c.post("/v1/ultron/ouvido", json={"texto": texto, "nome": False}).status_code == 200
            return c.get("/v1/ultron/ouvido").json()

        assert ouve("O que é isso?")["texto"] == "O que é isso?"
        relogio[0] += 8
        assert c.get("/v1/ultron/ouvido").json() == {}
        assert ouve("a senha é tal") == {}
        monkeypatch.setattr(ultron_brain, "mic_off", lambda: True)
        assert ouve("escuta desligada") == {}
