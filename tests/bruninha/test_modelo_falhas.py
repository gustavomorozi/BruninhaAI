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


def _nuvem(monkeypatch, url: str, *respostas: dict) -> list[dict]:
    """O provedor direto responde cada uma destas, na ordem; devolve o que foi pedido."""
    pedidos: list[dict] = []
    fila = iter(respostas)

    def responde(r: httpx.Request) -> httpx.Response:
        pedidos.append(json.loads(r.content))
        delta = next(fila)
        if pedidos[-1].get("stream"):
            return httpx.Response(200, text=f"data: {json.dumps({'choices': [{'delta': delta}]})}\n\ndata: [DONE]\n")
        return httpx.Response(200, json={"choices": [{"message": delta}]})

    cliente = httpx.Client(transport=httpx.MockTransport(responde))
    monkeypatch.setattr(b, "_endpoint", lambda modelo: (url, CHAVE, modelo))
    monkeypatch.setattr(b, "_tools", lambda own_browser=True: [])
    monkeypatch.setattr(b.httpx, "stream", lambda m, u, **kw: cliente.stream(m, u, json=kw["json"]))
    monkeypatch.setattr(b.httpx, "post", lambda u, **kw: cliente.post(u, json=kw["json"]))
    monkeypatch.setattr(b, "_local", lambda m: {"role": "assistant", "content": "daqui"})

    def local(_m):
        yield "daqui"
        return {"role": "assistant", "content": "daqui"}

    monkeypatch.setattr(b, "_local_stream", local)
    model_guard._breaker.clear()
    return pedidos


def test_resposta_vazia_passa_para_o_proximo(monkeypatch):
    pedidos = _nuvem(monkeypatch, NVIDIA, {}, {"content": "Oi."})
    assert list(b._chat_stream(PERGUNTA, model="outro")) == ["Oi."]
    assert [p["model"] for p in pedidos] == ["outro", b.CLOUD_MODEL]
    assert not model_guard._breaker  # o provedor está de pé


def test_tudo_vazio_cai_no_modelo_deste_pc(monkeypatch):
    _nuvem(monkeypatch, NVIDIA, {}, {"content": None})
    assert list(b._chat_stream(PERGUNTA, model=b.CLOUD_MODEL)) == ["daqui"]
    assert b._chat(PERGUNTA, tools=False)["content"] == "daqui"


def test_so_a_nvidia_recebe_o_nivel_de_raciocinio(monkeypatch):
    assert _pede(monkeypatch, NVIDIA)["reasoning_effort"] == "none"
    assert "reasoning_effort" not in _pede(monkeypatch, "https://api.openai.com/v1/chat/completions")


def _pede(monkeypatch, url: str, mensagens=PERGUNTA) -> dict:
    pedidos = _nuvem(monkeypatch, url, {"content": "ok"})
    monkeypatch.delenv("ULTRON_BRAIN_EFFORT", raising=False)
    list(b._chat_stream(mensagens, model=b.CLOUD_MODEL))
    return pedidos[0]


GOOGLE = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"


@pytest.mark.parametrize(("url", "assinada"), [(GOOGLE, True), (NVIDIA, False)])
def test_ferramenta_volta_assinada_so_para_o_google(monkeypatch, url, assinada):
    chamadas = [
        {"id": str(i), "type": "function", "function": {"name": "get_weather", "arguments": "{}"}} for i in range(2)
    ]
    conversa = [
        *PERGUNTA,
        {"role": "assistant", "content": "", "tool_calls": chamadas},
        {"role": "tool", "tool_call_id": "0", "content": "sol"},
    ]
    enviado = _pede(monkeypatch, url, conversa)["messages"][1]["tool_calls"]
    assert ("extra_content" in enviado[0]) is assinada and "extra_content" not in enviado[1]
    assert "extra_content" not in chamadas[0]  # a conversa guardada não muda
