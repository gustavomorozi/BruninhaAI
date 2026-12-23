"""Fala que mistura conversa e casa: separar, executar e só então conversar. Tudo simulado."""

from __future__ import annotations

import json
import time

import httpx
import pytest

from ultron.server import ha_assist
from ultron.server import home_assistant_brain as cerebro

from .conftest import fala

FALA = "hoje foi um dia puxado, liga o ventilador em 15 graus e a luminaria"


@pytest.fixture
def casa(ha, monkeypatch):
    """HA de mentira que responde conforme o agente e o texto (os pedidos correm um por vez)."""
    ha.configurar("conversation.um")
    plano = {"pedidos": ["ligar o ventilador em 15 graus", "ligar a luminaria"], "conversa": "hoje foi um dia puxado"}
    estado = {"plano": plano, "final": "Que dia, hein. Liguei os dois. Quer contar?", "pedidos": {}, "textos": []}

    def post(url, **kwargs):
        texto, agente = kwargs["json"]["text"], kwargs["json"]["agent_id"]
        estado["textos"].append((agente, texto))
        if texto.startswith(cerebro._SPLIT):
            return fala(json.dumps(estado["plano"], ensure_ascii=False), "query_answer")
        if texto.startswith("[Instrucoes"):
            return fala(estado["final"], "query_answer")
        if texto == FALA:
            return fala(tipo="error")
        for trecho, resposta in estado["pedidos"].items():
            if trecho in texto:
                if isinstance(resposta, Exception):
                    raise resposta
                return resposta
        return fala("Feito.")

    monkeypatch.setattr(cerebro.httpx, "post", post)
    estado["executados"] = lambda: [t for a, t in estado["textos"] if a == cerebro.LOCAL_AGENT and t != FALA]
    return estado


def test_separa_executa_e_conversa(casa):
    assert cerebro.ask("c", FALA) == casa["final"]
    assert casa["executados"]() == ["ligar o ventilador em 15 graus", "ligar a luminaria"]  # na ordem falada
    final = casa["textos"][-1][1]
    assert final.startswith("[Instrucoes") and "hoje foi um dia puxado" in final and FALA not in final


def test_um_pedido_so_comeca_quando_o_anterior_termina(casa, monkeypatch):
    abertos, juntos = [], []
    post = cerebro.httpx.post

    def lento(url, **kwargs):
        abertos.append(1)
        juntos.append(len(abertos))
        try:
            time.sleep(0.02)
            return post(url, **kwargs)
        finally:
            abertos.pop()

    monkeypatch.setattr(cerebro.httpx, "post", lento)
    cerebro.ask("c", FALA)
    assert max(juntos) == 1


def test_varios_pedidos_esperam_a_casa_terminar(casa, monkeypatch):
    esperas = []
    talk = cerebro._talk
    monkeypatch.setattr(cerebro, "_talk", lambda c, h, t, b, s: esperas.append(s) or talk(c, h, t, b, s))
    cerebro.ask("c", FALA)
    cerebro.ask("c", "liga a luminaria")
    assert esperas[0] == 60 and esperas[-1] == 12


def test_comando_simples_nao_paga_a_chamada_extra(casa):
    cerebro.ask("c", "liga a luminaria")
    assert not any(t.startswith(cerebro._SPLIT) for _, t in casa["textos"])


@pytest.mark.parametrize("inventado", [
    "desligar o forno", "ligar o forno", "desligar a luminaria", "ligar a luminaria do quarto",
    "ligar o ventilador em 99 graus", "ligar a luminaria https://mal.example",
])
def test_pedido_que_nao_bate_com_a_fala_nao_separa(casa, inventado):
    casa["plano"]["pedidos"] = [inventado, "ligar a luminaria"]
    cerebro.ask("c", FALA)
    assert casa["executados"]() == []  # a fala inteira segue numa chamada so
    assert casa["textos"][-1] == ("conversation.um", FALA)


DUAS = "liga a lampada da sala e desliga o ventilador do escritorio"


@pytest.mark.parametrize("fala_,pedidos", [
    (DUAS, ["ligar a lampada do quarto", "desligar o ventilador do escritorio"]),
    (DUAS, ["desligar a lampada da sala", "ligar o ventilador do escritorio"]),
    (DUAS, ["ligar o ventilador do escritorio", "desligar a lampada da sala"]),
    (DUAS, ["ligar a lampada", "desligar o ventilador do escritorio"]),
    ("hoje foi puxado, nao apaga a lampada do quarto e liga o ventilador",
     ["apagar a lampada do quarto", "ligar o ventilador"]),
    ("liga tudo na sala, menos o ventilador e a lampada", ["ligar o ventilador"]),
])
def test_alvo_trocado_verbo_invertido_ou_negado(fala_, pedidos):
    assert not cerebro._all_from_speech(pedidos, fala_)


def test_verbo_vale_para_os_dois_itens_e_o_limite_sobe(casa, monkeypatch):
    dito = ("hoje meu dia foi tão cansativo, você pode por favor ligar o ar condicionado em 15 graus "
            "e o projetor")
    pedidos = ["ligar o ar condicionado em 15 graus", "ligar o projetor"]
    assert cerebro._all_from_speech(pedidos, dito)
    assert cerebro._all_from_speech(["ligar a lampada da sala", "desligar o ventilador do escritorio"], DUAS)
    monkeypatch.setattr(ha_assist, "_ws", lambda url, token, tipos: [[
        {"entity_id": "climate.x", "attributes": {"friendly_name": "Ar", "min_temp": 16, "max_temp": 30}}]])
    assert cerebro._within_limits(pedidos[0], dito)[0] == "ligar o ar condicionado em 16 graus"


def test_sem_resposta_nao_confirma_nem_repete(casa):
    casa["pedidos"]["ventilador"] = httpx.ReadTimeout("x")
    resposta = cerebro.ask("c", FALA)
    assert sum("ventilador" in t for t in casa["executados"]()) == 1
    assert not any(a != cerebro.LOCAL_AGENT and t.startswith(cerebro._ONE) for a, t in casa["textos"])
    assert cerebro.UNCONFIRMED in casa["textos"][-1][1] and resposta.startswith("Só não deu")


def test_limite_vem_do_aparelho(casa, monkeypatch):
    monkeypatch.setattr(ha_assist, "_ws", lambda url, token, tipos: [[
        {"entity_id": "climate.x", "attributes": {"friendly_name": "Ventilador", "min_temp": 16, "max_temp": 30}}]])
    casa["plano"]["conversa"] = ""
    resposta = cerebro.ask("c", FALA)
    assert "ligar o ventilador em 16 graus" in casa["executados"]()
    assert "usei 16" in resposta


@pytest.mark.parametrize("fala_", [
    "o dia foi longo, não é para ligar a luz do quarto",
    "cansei hoje, não é pra você ligar a luz do quarto",
    "cansei hoje, não precisa mais agora ligar a luz do quarto",
    "cansei hoje, jamais liga a luz do quarto",
    "cansei hoje, evita ligar a luz do quarto",
])
def test_negacao_longe_do_verbo_nao_separa(fala_):
    pecas = cerebro._pieces(fala_)
    assert not pecas or not cerebro._all_from_speech(["ligar a luz do quarto"], fala_)
