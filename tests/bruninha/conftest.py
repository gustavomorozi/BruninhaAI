"""Tudo simulado: sem rede, sem Home Assistant, sem programas e sem as chaves do usuário."""

from __future__ import annotations

import sys

import pytest

from . import rede_proibida

VARIAVEIS = (
    "ASSISTANT_PRODUCT_NAME", "ASSISTANT_NAME", "ASSISTANT_WAKE_ALIASES", "HOME_ASSISTANT_URL",
    "HOME_ASSISTANT_TOKEN", "HOME_ASSISTANT_AGENT", "DEFAULT_CITY", "ALLOW_VOICE_LOCKS",
    "ULTRON_REPLY_LANGUAGE", "HOME_ASSISTANT_FALLBACK_AGENTS", "HOME_ASSISTANT_STT",
    "HOME_ASSISTANT_EVENT_LISTENING", "HOME_ASSISTANT_EVENT_DONE",
)


@pytest.fixture(autouse=True)
def isolado(monkeypatch, tmp_path):
    for nome in VARIAVEIS:
        monkeypatch.delenv(nome, raising=False)
    monkeypatch.setenv("OPENJARVIS_HOME", str(tmp_path))
    monkeypatch.setitem(sys.modules, "sounddevice", None)  # sem microfone
    rede_proibida.TENTATIVAS.clear()
    rede_proibida.instalar(monkeypatch.setattr)
    from ultron.server import home_assistant_brain as cerebro

    from ultron.server import brand, scripts_temporarios

    monkeypatch.setattr(brand, "CALM_S", 0.0)  # a bandeja aberta num teste não vale no seguinte

    monkeypatch.setitem(scripts_temporarios._MAPA, "itens", {})  # sem mapa da casa: quem quiser um, troca
    monkeypatch.setitem(scripts_temporarios._MAPA, "ate", float("inf"))
    cerebro._GATE.update(at=-1e9, ha=-1e9)  # o portão citado num teste não vale no seguinte
    cerebro.TAINT.clear()
    yield tmp_path
    assert not rede_proibida.TENTATIVAS, rede_proibida.TENTATIVAS


class Resposta:
    def __init__(self, dados=None, status=200):
        self.dados, self.status_code = dados or {}, status

    def raise_for_status(self):
        if self.status_code >= 400:
            raise RuntimeError(f"HTTP {self.status_code} Bearer segredo-inventado")

    def json(self):
        return self.dados


def fala(texto="", tipo="action_done", conversa=None):
    dados = {"response": {"response_type": tipo, "speech": {"plain": {"speech": texto}}}}
    if conversa:
        dados["conversation_id"] = conversa
    return Resposta(dados)


@pytest.fixture
def ha(monkeypatch):
    """Home Assistant de mentira: `ha.respostas` em ordem, `ha.chamadas` anotadas."""
    from ultron.server import home_assistant_brain as cerebro

    class Falso:
        def __init__(self):
            self.respostas, self.chamadas = [], []

        def post(self, url, **kwargs):
            self.chamadas.append((url, kwargs))
            r = self.respostas.pop(0) if self.respostas else fala("feito")
            if isinstance(r, Exception):
                raise r
            return r

        def configurar(self, agente=""):
            monkeypatch.setenv("HOME_ASSISTANT_URL", "http://ha.invalid:8123/")
            monkeypatch.setenv("HOME_ASSISTANT_TOKEN", "segredo-inventado")
            monkeypatch.setenv("HOME_ASSISTANT_AGENT", agente)

    falso = Falso()
    monkeypatch.setattr(cerebro.httpx, "post", falso.post)
    monkeypatch.setitem(cerebro._STATE, "on", True)
    monkeypatch.setitem(cerebro._STATE, "down", 0.0)
    cerebro._CONV.clear()
    cerebro._TURNO.clear()
    cerebro._SOUBE.clear()
    cerebro._DE_FORA.clear()
    cerebro._AGENT_DOWN.clear()
    from ultron.server import ha_assist

    def sem_websocket(*_):  # sem pipeline: quem quiser um, troca ha_assist._ws
        raise OSError("sem websocket no teste")

    ha_assist._CACHE.clear()
    monkeypatch.setattr(ha_assist, "_ws", sem_websocket)
    return falso
