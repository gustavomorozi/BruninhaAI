"""Confirmações faladas e o descarte da própria voz."""

from __future__ import annotations

import time
import types

import pytest

from ultron.server import assistant_tools, ultron_brain


def confirmar(monkeypatch, dito):
    feito = []
    modulo = types.SimpleNamespace(__name__="m", execute=lambda a, k: feito.append(a) or "ok")
    monkeypatch.setattr(ultron_brain, "_modules", lambda: (modulo,))
    ultron_brain._DRAFTS.clear()
    ultron_brain._DRAFTS["t"] = {
        "ts": time.time(), "kind": "pc", "mod": "m", "action": "a", "args": {},
        "say": "Vou fechar o chrome. Diga sim, fecha, para fechar, ou cancela.",
    }
    monkeypatch.setattr(ultron_brain, "_chat_stream", lambda *a, **k: iter(()))
    monkeypatch.setattr(ultron_brain, "_chat", lambda *a, **k: {})
    saida = ultron_brain._approved("t", ultron_brain._DRAFTS["t"], dito)
    return saida, bool(feito)


@pytest.mark.parametrize("dito, executa", [
    ("sim", True), ("sim, fecha", True), ("sim, por favor", True),
    ("não", False), ("sim, mas espera", False), ("sim, fecha o outro", False),
])
def test_confirmacao(monkeypatch, dito, executa):
    assert confirmar(monkeypatch, dito)[1] is executa


@pytest.fixture
def falou():
    assistant_tools._SAID.clear()
    yield assistant_tools.remember_said
    assistant_tools._SAID.clear()


@pytest.mark.parametrize("resposta, pedido", [
    ("Ligando o ar condicionado em frio", "desliga o ar condicionado"),
    ("Ligando o ar condicionado em frio", "Bruninha, desliga o ar condicionado"),
    ("Acendi a luz do quarto.", "apaga a luz do quarto"),
    ("O volume do computador está em 40.", "coloca o volume do computador em 10"),
])
def test_pedido_curto_parecido_nao_e_eco(falou, resposta, pedido):
    falou(resposta)
    assert not assistant_tools.is_own_echo(pedido)


def test_repeticao_longa_e_eco(falou):
    fala = "A previsão para amanhã é de sol com poucas nuvens e máxima de vinte e cinco graus."
    falou(fala)
    assert assistant_tools.is_own_echo(fala)
    assert assistant_tools.is_own_echo("previsão para amanhã é de sol com poucas nuvens")


@pytest.mark.parametrize("pedido", [
    "coloca o ar condicionado em 16 graus",
    "Bruninha, coloque o ar condicionado em 16 graus",
    "por favor deixa o ar condicionado em 16 graus",
])
def test_ordem_que_repete_quase_toda_a_resposta_nao_e_eco(falou, pedido):
    falou("O ar condicionado está ligado em modo frio, em 16 graus.")
    falou("Ar condicionado em 17 graus.")
    assert not assistant_tools.is_own_echo(pedido)


def test_fala_dela_com_verbo_de_ordem_continua_eco(falou):
    fala = "Diga: coloca o ar condicionado em 16 graus."
    falou(fala)
    assert assistant_tools.is_own_echo("coloca o ar condicionado em 16 graus")
    falou("Coloquei no mínimo do ar, 16 graus.")
    assert assistant_tools.is_own_echo("coloque no mínimo do ar 16 graus")
