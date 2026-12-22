"""Home Assistant de mentira: falhas, segundo agente, conversa e sigilo do token."""

from __future__ import annotations

import logging

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from ultron.server import home_assistant_brain as cerebro
from ultron.server import ultron_brain

from .conftest import Resposta, fala

SEGREDO = "segredo-inventado"
NAO_ENTENDI = fala("não entendi", tipo="error")


@pytest.mark.parametrize("url, token", [("", ""), ("", SEGREDO), ("http://ha.invalid", ""), ("ha.invalid", SEGREDO)])
def test_nao_configurado_nao_chama(monkeypatch, ha, url, token):
    monkeypatch.setenv("HOME_ASSISTANT_URL", url)
    monkeypatch.setenv("HOME_ASSISTANT_TOKEN", token)
    assert cerebro.ask("t", "liga a luz") is None and ha.chamadas == []


@pytest.mark.parametrize(
    "falha", [Resposta(status=401), httpx.ConnectTimeout(f"tempo esgotado Bearer {SEGREDO}")], ids=["401", "tempo"]
)
def test_pedido_da_casa_com_ha_fora_nao_vai_ao_modelo_comum(ha, caplog, monkeypatch, falha):
    caplog.set_level(logging.DEBUG)
    modelo = []
    for nome in ("_chat", "_chat_stream", "_run_tool"):
        monkeypatch.setattr(ultron_brain, nome, lambda *a, _n=nome, **k: modelo.append(_n) or "")
    ha.configurar("conversation.inventado")
    ha.respostas = [falha]
    for _ in range(2):  # a segunda cai na pausa: não insiste, e também não passa adiante
        saida = list(ultron_brain.reply_events("t", [{"role": "user", "content": "liga a luz"}]))
        assert [s for s in saida if isinstance(s, str)] == ["O Home Assistant não respondeu; nada foi feito."]
    assert len(ha.chamadas) == 1 and modelo == []
    assert cerebro.ask("t", "quem foi Santos Dumont") is None  # conversa comum segue para o modelo
    assert caplog.text and SEGREDO not in caplog.text


@pytest.mark.parametrize("vazio", [{}, {"response": {}}, {"response": {"speech": {}}}])
def test_resposta_vazia_nao_vira_feito(ha, vazio):
    ha.configurar()
    ha.respostas = [Resposta(vazio), Resposta(vazio)]
    assert cerebro.ask("t", "liga a luz") == cerebro.NOT_UNDERSTOOD
    assert cerebro.ask("t", "quem foi Santos Dumont") is None


def test_falha_do_segundo_agente_nao_vaza(ha, caplog):
    ha.configurar("conversation.inventado")
    ha.respostas = [NAO_ENTENDI, httpx.ReadTimeout(f"Bearer {SEGREDO}")]
    assert cerebro.ask("t", "quem foi Santos Dumont") is None
    assert len(ha.chamadas) == 2 and SEGREDO not in caplog.text


def test_segundo_agente_e_conversa_continua(ha):
    ha.configurar("conversation.inventado")
    ha.respostas = [NAO_ENTENDI, fala("um aviador", conversa="abc"), NAO_ENTENDI, fala("em 1873")]
    assert cerebro.ask("t", "quem foi Santos Dumont") == "um aviador"
    assert cerebro.ask("t", "quando nasceu") == "em 1873"
    corpos = [k["json"] for _, k in ha.chamadas]
    assert [c["agent_id"] for c in corpos] == ["conversation.home_assistant", "conversation.inventado"] * 2
    assert corpos[3]["conversation_id"] == "abc" and "conversation_id" not in corpos[1]
    url, kw = ha.chamadas[0]
    assert url == "http://ha.invalid:8123/api/conversation/process"
    assert kw["headers"]["Authorization"] == f"Bearer {SEGREDO}" and SEGREDO not in str(kw["json"])


def test_sem_agente_proprio_uma_chamada_so(ha):
    ha.configurar()
    ha.respostas = [NAO_ENTENDI]
    assert cerebro.ask("t", "quem foi Santos Dumont") is None and len(ha.chamadas) == 1


def test_rota_de_marca_so_tem_nomes(ha, monkeypatch, isolado):
    ha.configurar("conversation.inventado")
    monkeypatch.setenv("ASSISTANT_NAME", "Jarvis")
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as cliente:
        r = cliente.get("/v1/assistant/brand")
        assert r.status_code == 200, r.text
        assert set(r.json()) == {"product_name", "name", "wake_aliases", "color"}
        assert r.json()["name"] == "Jarvis" and SEGREDO not in r.text and "ha.invalid" not in r.text
        assert cliente.get("/v1/assistant/brand", headers={"origin": "http://mau.invalid"}).status_code == 403
