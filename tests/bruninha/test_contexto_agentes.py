"""Quando outro modelo assume no meio da conversa, ele recebe o que foi dito; portao e texto de fora, nunca."""

import pytest

from ultron.server import home_assistant_brain as casa
from ultron.server import ultron_brain as cerebro

from .conftest import fala

A, B = "conversation.a", "conversation.b"


@pytest.fixture
def conversa(ha, monkeypatch):
    """Diz uma frase pela conversa inteira, como a tela faz. O modelo comum responde `comum`."""
    ha.configurar(A)
    monkeypatch.setenv("HOME_ASSISTANT_FALLBACK_AGENTS", B)
    historico, comum = [], {"fala": "Achei Alfa, Beta e Gama. Qual prefere?", "suja": False, "vezes": 0}

    def modelo(conv, messages, last, desde=None):
        comum["vezes"] += 1
        if comum["suja"]:
            casa.TAINT.add(conv)
        yield comum["fala"]

    monkeypatch.setattr(cerebro, "_model_events", modelo)

    def diz(texto, *respostas):
        ha.respostas, ha.chamadas = list(respostas), []
        historico.append({"role": "user", "content": texto})
        dito = "".join(x for x in cerebro.reply_events("c", list(historico)) if isinstance(x, str))
        historico.append({"role": "assistant", "content": dito})
        return dito, [k["json"] for _, k in ha.chamadas if k["json"]["agent_id"] != casa.LOCAL_AGENT]

    diz.comum, diz.historico = comum, historico
    return diz


NAO = lambda: fala("", "error")  # noqa: E731


def test_outro_agente_recebe_a_conversa(conversa):
    conversa("me indica um filme", NAO(), fala("Prefere drama ou comedia?", conversa="1"))
    _, foi = conversa("qualquer um", NAO(), NAO(), fala("Entao comedia.", conversa="2"))
    assert foi[0] == {"text": "qualquer um", "language": foi[0]["language"], "agent_id": A, "conversation_id": "1"}
    assert foi[1]["agent_id"] == B and "Prefere drama ou comedia?" in foi[1]["text"] and foi[1]["text"].endswith("Fala: qualquer um")


def test_agente_recebe_o_que_o_modelo_comum_respondeu(conversa):
    conversa("quero um jogo", NAO(), TimeoutError())
    casa._STATE["down"] = 0.0
    _, foi = conversa("qualquer um", NAO(), fala("Alfa.", conversa="1"))
    assert "Alfa, Beta e Gama" in foi[0]["text"]


def test_conteudo_externo_segue_no_modelo_comum(conversa):
    conversa.comum["suja"] = True
    conversa("quero um jogo", NAO(), TimeoutError())
    casa._STATE["down"] = 0.0
    _, foi = conversa("qualquer um", NAO())
    assert foi == [] and conversa.comum["vezes"] == 2


def test_portao_e_conversa_velha_nao_viram_contexto(conversa):
    conversa("me indica um filme", NAO(), fala("Prefere drama?", conversa="1"))
    conversa("abre o portao")
    casa._GATE.update(at=-1e9, ha=-1e9)
    _, foi = conversa("me conta uma piada", NAO(), fala("Era uma vez.", conversa="2"))
    assert foi[0]["text"] == "me conta uma piada"
    quando, limpos = casa._TURNO["c"]
    casa._TURNO["c"] = (quando - casa.CONV_SECONDS - 1, limpos)
    casa._SOUBE.clear()
    _, foi = conversa("fala sobre gatos", NAO(), fala("Outra.", conversa="3"))
    assert foi[0]["text"] == "fala sobre gatos"


@pytest.mark.parametrize("texto", ["a senha do wifi e azul", "o codigo e nove", "a porta ficou aberta"])
def test_segredo_no_meio_corta_tudo(texto):
    casa.novo_turno("s"), casa.novo_turno("s")
    antes = [{"role": "user", "content": texto}, {"role": "assistant", "content": "Certo."}]
    assert casa.contexto("s", [*antes, {"role": "user", "content": "e agora"}]) == ("", "Certo.")
