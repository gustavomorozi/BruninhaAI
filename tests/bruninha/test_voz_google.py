"""Voz do Google: fala por ela quando dá, e pela reserva quando não dá. Sem rede."""

import base64
import sys
import types

import httpx
import numpy as np
import pytest

from ultron import ultron_voice as voz

WAV = voz.wav_bytes(np.zeros(2400, np.float32) + 0.25, 24000)
RESERVA = voz.wav_bytes(np.zeros(1200, np.float32) - 0.25, 24000)


@pytest.fixture
def google(monkeypatch):
    """Troca o Google e a Microsoft por dublês; devolve o que foi pedido a cada um."""
    visto = types.SimpleNamespace(google=[], edge=[], resposta=None)

    def post(url, **k):
        visto.google.append(k["json"]["contents"][0]["parts"][0]["text"])
        if isinstance(visto.resposta, Exception):
            raise visto.resposta
        if visto.resposta:
            codigo, texto = visto.resposta
            return httpx.Response(codigo, text=texto, request=httpx.Request("POST", url))
        dado = {"mimeType": "audio/wav", "data": base64.b64encode(WAV).decode()}
        corpo = {"candidates": [{"content": {"parts": [{"inlineData": dado}]}}]}
        return httpx.Response(200, json=corpo, request=httpx.Request("POST", url))

    class Falada:
        def __init__(self, text, voice, **_):
            visto.edge.append((text, voice))

        async def stream(self):
            yield {"type": "audio", "data": RESERVA}

    edge = types.ModuleType("edge_tts")
    edge.Communicate = Falada
    edge.exceptions = types.SimpleNamespace(NoAudioReceived=RuntimeError)
    monkeypatch.setitem(sys.modules, "edge_tts", edge)
    monkeypatch.setattr(httpx, "post", post)
    monkeypatch.setenv("ULTRON_VOICE", "gemini:Sulafat")
    monkeypatch.setenv("GEMINI_API_KEY", "chave-de-teste")
    monkeypatch.setattr(voz, "_guardadas", voz.OrderedDict())
    monkeypatch.setattr(voz, "_ESTADO", {"pausa": 0.0, "reserva": False})
    return visto


def test_fala_pelo_google(google):
    audio, sr = voz.synth("Oi, tudo certo por aqui.")
    assert sr == 24000 and audio.mean() > 0 and not google.edge
    assert voz.em_uso().endswith("Sulafat")


def test_frase_curta_repetida_nao_gasta_de_novo(google):
    voz.synth("Pode falar.")
    voz.synth("Pode falar.")
    assert google.google == ["Pode falar."]


def test_frase_longa_nao_fica_guardada(google):
    voz.synth("a" * 80)
    voz.synth("a" * 80)
    assert len(google.google) == 2


@pytest.mark.parametrize(
    "resposta",
    [(429, "GenerateRequestsPerDay"), (500, "x"), (200, "{}"), httpx.ReadTimeout("lento")],
)
def test_sem_google_a_francisca_fala_e_ele_descansa(google, resposta):
    google.resposta = resposta
    audio, _ = voz.synth("Oi")
    voz.synth("Oi de novo")
    assert audio.mean() < 0
    assert [v for _, v in google.edge] == [voz.RESERVA] * 2
    assert len(google.google) == 1  # não insiste a cada frase
    assert "reserva" in voz.em_uso()


def test_sem_chave_nem_tenta(google, monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "")
    monkeypatch.setenv("GEMINI_TTS_API_KEY", "")
    assert voz.synth("Oi")[0].mean() < 0
    assert not google.google


def test_voz_da_microsoft_nao_passa_pelo_google(google, monkeypatch):
    monkeypatch.setenv("ULTRON_VOICE", "pt-BR-AntonioNeural")
    voz.synth("Oi")
    assert not google.google and google.edge[0][1] == "pt-BR-AntonioNeural"


def test_microsoft_guarda_frase_curta_por_voz(google, monkeypatch):
    monkeypatch.setenv("ULTRON_VOICE", "pt-BR-AntonioNeural")
    primeira = voz.synth("Luz ligada.")[0]
    assert np.allclose(voz.synth("Luz ligada.")[0], primeira) and len(google.edge) == 1
    voz.synth("Luz ligada.", "pt-BR-FranciscaNeural")
    voz.synth("a" * 80)
    voz.synth("a" * 80)
    assert len(google.edge) == 4
