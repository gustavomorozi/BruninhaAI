"""Botão de fora chamando no lugar do nome. Tudo simulado."""

from __future__ import annotations

import threading
import time

import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from ultron.server import ultron_brain


@pytest.fixture
def cliente(isolado, monkeypatch):
    monkeypatch.setattr(ultron_brain, "_CHAMADA", {"n": 0, "fora": False, "som": 0, "wav": b"", "resposta": 0, "segundos": 0.0})
    monkeypatch.setattr(ultron_brain, "_CHAMADA_ESPERA", 0.3)
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        yield c


def test_a_tela_sabe_na_hora_e_sem_aperto_so_espera(cliente, monkeypatch):
    assert cliente.get("/v1/ultron/chamada").json()["n"] == 0  # primeira vez: nao espera
    assert cliente.get("/v1/ultron/chamada?visto=0").json()["n"] == 0
    monkeypatch.setattr(ultron_brain, "_CHAMADA_ESPERA", 10)
    threading.Timer(0.3, lambda: cliente.post("/v1/ultron/chamar")).start()
    antes = time.monotonic()
    assert cliente.get("/v1/ultron/chamada?visto=0").json()["n"] == 1
    assert time.monotonic() - antes < 5


def test_nao_liga_a_escuta_desligada(cliente):
    cliente.post("/v1/ultron/escuta", json={"desligada": True})
    assert cliente.post("/v1/ultron/chamar").json()["ok"] is False
    assert ultron_brain._CHAMADA["n"] == 0 and ultron_brain.mic_off()


@pytest.mark.parametrize("extra", [{"origin": "http://mau.invalid"}, {"host": "mau.invalid"}])
def test_pagina_de_fora_nao_chama(cliente, extra):
    assert cliente.post("/v1/ultron/chamar", headers=extra).status_code == 403
    assert cliente.get("/v1/ultron/chamada", headers=extra).status_code == 403
    assert ultron_brain._CHAMADA["n"] == 0
    assert cliente.post("/v1/ultron/chamar/som", headers=extra, content=b"x").status_code == 403
    assert cliente.get("/v1/ultron/chamada/som", headers=extra).status_code == 403
    assert cliente.post("/v1/ultron/chamada/continua?segundos=9", headers=extra).status_code == 403
    assert cliente.get("/v1/ultron/chamar/continua?visto=0", headers=extra).status_code == 403


def test_fala_do_microfone_do_controle_chega_uma_vez(cliente):
    som = "/v1/ultron/chamar/som"
    assert cliente.post(som, content=bytes(3200)).json()["ok"] is False  # ninguem chamou
    cliente.post("/v1/ultron/chamar")
    assert cliente.post(som, content=bytes(3200)).json()["ok"] is False  # chamou sem microfone
    cliente.post("/v1/ultron/chamar?microfone=true")
    assert cliente.get("/v1/ultron/chamada?visto=1&som=0").json() == {"n": 2, "fora": True, "som": 0}
    assert cliente.post(som + "?rate=1").status_code == 400
    assert cliente.post(som, content=bytes(16000 * 2 * 26)).status_code == 413
    assert cliente.post(som, content=bytes(3200)).json()["ok"] is True
    assert cliente.get("/v1/ultron/chamada?visto=2&som=0").json()["som"] == 1
    wav = cliente.get("/v1/ultron/chamada/som").content
    assert wav[:4] == b"RIFF" and len(wav) == 3244
    assert cliente.get("/v1/ultron/chamada/som").content == b""
    assert cliente.post(som, content=bytes(3200)).json()["ok"] is False  # uma fala por aperto


def test_escuta_desligada_tambem_recusa_a_fala(cliente):
    cliente.post("/v1/ultron/chamar?microfone=true")
    cliente.post("/v1/ultron/escuta", json={"desligada": True})
    assert cliente.post("/v1/ultron/chamar/som", content=bytes(3200)).json()["ok"] is False


def test_controle_sabe_se_ela_espera_a_continuacao(cliente, monkeypatch):
    cliente.post("/v1/ultron/chamar?microfone=true")
    visto = cliente.post("/v1/ultron/chamar/som", content=bytes(3200)).json()["resposta"]
    espera = f"/v1/ultron/chamar/continua?visto={visto}"
    assert cliente.get(espera).json()["resposta"] == visto  # ainda sem resposta
    monkeypatch.setattr(ultron_brain, "_CHAMADA_ESPERA", 10)
    threading.Timer(0.3, lambda: cliente.post("/v1/ultron/chamada/continua?segundos=20")).start()
    assert cliente.get(espera).json() == {"resposta": visto + 1, "segundos": 20.0}
    cliente.post("/v1/ultron/chamada/continua")
    assert cliente.get(espera).json() == {"resposta": visto + 2, "segundos": 0.0}
