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
    monkeypatch.setattr(ultron_brain, "_CHAMADA", {"n": 0})
    monkeypatch.setattr(ultron_brain, "_CHAMADA_ESPERA", 0.3)
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        yield c


def test_a_tela_sabe_na_hora_e_sem_aperto_so_espera(cliente, monkeypatch):
    assert cliente.get("/v1/ultron/chamada").json() == {"n": 0}  # primeira vez: nao espera
    assert cliente.get("/v1/ultron/chamada?visto=0").json() == {"n": 0}
    monkeypatch.setattr(ultron_brain, "_CHAMADA_ESPERA", 10)
    threading.Timer(0.3, lambda: cliente.post("/v1/ultron/chamar")).start()
    antes = time.monotonic()
    assert cliente.get("/v1/ultron/chamada?visto=0").json() == {"n": 1}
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
