"""Falhas do modelo que antes viravam silêncio, resposta pela metade ou troca cedo demais."""

from __future__ import annotations

import json

import httpx
import pytest

from ultron.server import model_guard
from ultron.server import ultron_brain as b

NVIDIA = "https://integrate.api.nvidia.com/v1/chat/completions"
CHAVE = {"Authorization": "Bearer teste"}
PERGUNTA = [{"role": "user", "content": "oi"}]


@pytest.mark.parametrize(
    ("url", "segundos"), [(f"{b.OMNIROUTE}/v1/chat/completions", 2.0), (NVIDIA, 10.0)]
)
def test_ia_na_internet_tem_mais_tempo_para_conectar(url, segundos):
    assert b._connect_s(url) == segundos


def _ollama(monkeypatch, corpo: str) -> None:
    def stream(metodo, url, **_kw):
        return httpx.Client(transport=httpx.MockTransport(lambda r: httpx.Response(200, text=corpo))).stream(metodo, url)

    monkeypatch.setattr(b.httpx, "stream", stream)


MEIA = '{"message":{"content":"Metade"}}\n'


@pytest.mark.parametrize("fim", ['{"error": "model stopped"}', ""])
def test_resposta_local_cortada_e_avisada(monkeypatch, fim):
    _ollama(monkeypatch, MEIA + fim)
    dito = list(b._local_stream(PERGUNTA))
    assert dito == ["Metade", " " + b._no_model()]


def test_resposta_local_inteira_fica_como_veio(monkeypatch):
    _ollama(monkeypatch, MEIA + '{"done": true}')
    assert list(b._local_stream(PERGUNTA)) == ["Metade"]
