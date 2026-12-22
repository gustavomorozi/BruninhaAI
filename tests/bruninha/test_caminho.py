"""O caminho do pedido: etapas certas e nunca as palavras ditas."""

import pytest

from ultron.server import caminho, ultron_safety
from ultron.server import home_assistant_brain as casa


@pytest.fixture
def ha(monkeypatch):
    feitos = []
    monkeypatch.setattr(casa, "_access", lambda: ("http://casa", "x"))
    monkeypatch.setattr(casa, "_agents", lambda: ["conversation.a", "conversation.b"])
    monkeypatch.setattr(casa, "_AGENT_DOWN", {})
    monkeypatch.setattr(casa, "_in_steps", lambda *_: None)
    monkeypatch.setattr(ultron_safety, "log_action", lambda *a: feitos.append(a))
    return feitos


def _responde(monkeypatch, por_agente):
    monkeypatch.setattr(casa, "_send", lambda conv, h, t, body, s: por_agente[body["agent_id"]])


def test_mostra_quem_passou_adiante_e_quem_resolveu(monkeypatch, ha):
    _responde(monkeypatch, {
        casa.LOCAL_AGENT: ("nao", "", ""),
        "conversation.a": ("ok", "Não reconheci esse comando.", ""),
        "conversation.b": ("ok", "Ar em ventilação.", ""),
    })
    turno = caminho.comeca()
    assert casa.ask("c", "trocar o ar condicionado para ventilador") == "Ar em ventilação."
    caminho.fim(turno)
    visto = caminho.estado()
    assert [(p["kind"], p["state"]) for p in visto["steps"]] == [("casa", "passou"), ("modelo", "passou"), ("modelo", "ok")]
    assert not visto["running"]
    assert "ventila" not in str(visto)
    assert ha[0][1] == "home_assistant" and "→ Ar em ventilação." in ha[0][3]


def test_frase_fixa_para_no_home_assistant(monkeypatch, ha):
    _responde(monkeypatch, {casa.LOCAL_AGENT: ("ok", "Pronto.", "")})
    turno = caminho.comeca()
    casa.ask("c", "ligar a luz por favor")
    caminho.fim(turno)
    assert [p["name"] for p in caminho.estado()["steps"]] == ["Home Assistant"]
    assert len(ha) == 1


def test_pedido_antigo_nao_fecha_o_novo():
    velho = caminho.comeca()
    novo = caminho.comeca()
    caminho.fim(velho)
    assert caminho.estado()["running"]
    caminho.fim(novo)
    assert caminho.estado()["steps"][0]["name"] == "Resposta pronta"
