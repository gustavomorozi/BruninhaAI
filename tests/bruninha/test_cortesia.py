"""Cortesia nas pontas nao pode derrubar um comando, e a recusa de um modelo passa a vez."""

import pytest

from ultron.server import home_assistant_brain as casa


@pytest.mark.parametrize("fala,limpa", [
    ("desliga o ar condicionado por favor", "desliga o ar condicionado"),
    ("Por favor, ligar a luz para mim.", "ligar a luz"),
    ("ligar o ar", "ligar o ar"),
    ("por favor", "por favor"),
    ("coloca para mim o ar em 20", "coloca para mim o ar em 20"),
])
def test_tira_so_a_cortesia_das_pontas(fala, limpa):
    assert casa._sem_cortesia(fala) == limpa


def _agentes(monkeypatch, respostas):
    pedidos = []

    def fala(conv, host, token, body, timeout):
        pedidos.append(body["agent_id"])
        return respostas[body["agent_id"]]

    monkeypatch.setattr(casa, "_talk", fala)
    monkeypatch.setattr(casa, "_access", lambda: ("http://casa", "x"))
    monkeypatch.setattr(casa, "_agents", lambda: list(respostas))
    monkeypatch.setattr(casa, "_AGENT_DOWN", {})
    return pedidos


def test_modelo_que_recusa_passa_a_vez_sem_ficar_de_castigo(monkeypatch):
    pedidos = _agentes(monkeypatch, {
        "a": ("ok", "Não reconheci esse comando. Tente outro.", ""),
        "b": ("ok", "Ar em modo ventilação.", ""),
    })
    assert casa._ask_agents("", "ar no modo ventilador") == ("ok", "Ar em modo ventilação.")
    assert pedidos == ["a", "b"]
    assert casa._AGENT_DOWN == {}


def test_se_todos_recusam_conta_a_recusa(monkeypatch):
    _agentes(monkeypatch, {"a": ("ok", "Não reconheci esse comando.", "")})
    assert casa._ask_agents("", "xyz") == ("ok", "Não reconheci esse comando.")
