"""Pronúncia: só o que vai para a voz muda, e a lista nunca deixa a voz muda."""

import json
import sys
import types
from pathlib import Path

import numpy as np
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from ultron import ultron_voice as voz
from ultron.server import ajustes, assistant_tools, pronuncia, ultron_brain

TABELA = json.loads(Path(__file__).with_name("pronuncia_casos.json").read_text("utf-8"))
ROTA = "/v1/ultron/pronuncia"


@pytest.fixture
def cliente():
    app = FastAPI()
    app.include_router(ultron_brain.ultron_router)
    with TestClient(app, base_url="http://127.0.0.1:8000") as c:
        yield c


@pytest.fixture
def edge(monkeypatch):
    """A voz da Microsoft de mentira: devolve os textos que chegaram a ela."""
    lidos = []

    class Fala:
        def __init__(self, text, qual, **_):
            lidos.append(text)

        async def stream(self):
            yield {"type": "audio", "data": voz.wav_bytes(np.zeros(800, np.float32), 24000)}

    falso = types.SimpleNamespace(Communicate=Fala, exceptions=types.SimpleNamespace(NoAudioReceived=RuntimeError))
    monkeypatch.setitem(sys.modules, "edge_tts", falso)
    monkeypatch.setenv("ULTRON_VOICE", "pt-BR-AntonioNeural")
    monkeypatch.setattr(voz, "_guardadas", voz.OrderedDict())
    return lidos


@pytest.mark.parametrize(("texto", "esperado"), TABELA["casos"])
def test_a_mesma_tabela_da_tela(texto, esperado):
    pronuncia.salvar(TABELA["lista"])
    assert pronuncia.falada(texto) == esperado


def test_a_voz_recebe_a_pronuncia_e_o_ouvir_fala_exato(cliente, edge):
    pronuncia.salvar([{"escrita": "Wi-Fi", "fala": "uai fai"}])
    assert cliente.post("/v1/ultron/speak", json={"text": "O Wi-Fi caiu."}).status_code == 200
    assert cliente.post("/v1/ultron/speak", json={"text": "Wi-Fi", "cru": True}).status_code == 200
    assert edge == ["O uai fai caiu.", "Wi-Fi"]


def test_o_nome_dela_tambem_sai_como_se_fala(monkeypatch, edge):
    monkeypatch.setenv("ASSISTANT_NAME", "Edith")
    pronuncia.salvar([{"escrita": "Edith", "fala": "Editi"}])
    voz.synth("Oi, eu sou a Edith.")
    voz.synth("Oi, eu sou o Ultron.")  # nome embutido vira o escolhido, e o escolhido é falado certo
    assert edge == ["Oi, eu sou a Editi.", "Oi, eu sou o Editi."]


def test_mudar_a_lista_vale_na_hora_mesmo_com_a_frase_guardada(edge):
    for fala in ("uai fai", "uifi"):
        pronuncia.salvar([{"escrita": "Wi-Fi", "fala": fala}])
        voz.synth("Wi-Fi ligado.")
    assert edge == ["uai fai ligado.", "uifi ligado."]


def test_grava_le_e_recusa_dizendo_a_linha(cliente):
    assert cliente.get(ROTA).json()["lista"] == pronuncia.PADRAO
    boa = {"escrita": "  Home   Assistant ", "fala": "rôum assístent", "ativa": False}
    r = cliente.post(ROTA, json={"lista": [boa]})
    assert r.json()["lista"] == [{"escrita": "Home Assistant", "fala": "rôum assístent", "ativa": False}]
    ruins = [
        ({"escrita": "", "fala": "x"}, "Linha 2"),
        ({"escrita": "a", "fala": "..."}, "Linha 2"),
        ({"escrita": "a" * 61, "fala": "x"}, "Linha 2"),
        ({"escrita": "a", "fala": "x" * 121}, "Linha 2"),
        ({"escrita": "HOME assistánt", "fala": "x"}, "já está"),
        ("texto", "Linha 2"),
    ]
    for ruim, motivo in ruins:
        r = cliente.post(ROTA, json={"lista": [boa, ruim]})
        assert r.status_code == 400 and motivo in r.json()["detail"]
    assert cliente.post(ROTA, json={"lista": "x"}).status_code == 400
    muitas = [{"escrita": f"p{n}", "fala": "x"} for n in range(201)]
    assert cliente.post(ROTA, json={"lista": muitas}).status_code == 400
    assert len(cliente.get(ROTA).json()["lista"]) == 1  # nada do que foi recusado ficou
    assert cliente.post(ROTA, json={"lista": []}).json()["lista"] == []
    assert cliente.get(ROTA).json()["lista"] == []  # apagou tudo: os exemplos não voltam


def test_outra_origem_nao_mexe(cliente):
    r = cliente.post(ROTA, json={"lista": []}, headers={"Origin": "https://outro.exemplo"})
    assert r.status_code == 403


@pytest.mark.parametrize("conteudo", ["{", "{}", "null", '[1, {"escrita": "Wi-Fi", "fala": ""}, null]'])
def test_arquivo_estragado_nao_cala_a_voz(isolado, conteudo):
    pronuncia.salvar([])
    pronuncia._arquivo().write_text(conteudo, encoding="utf-8")
    pronuncia._cache["marca"] = None
    assert pronuncia.falada("Luz ligada.") == "Luz ligada."


def test_o_eco_conhece_as_duas_formas(monkeypatch):
    pronuncia.salvar([{"escrita": "Home Assistant", "fala": "rôum assístent"}])
    monkeypatch.setattr(assistant_tools, "_SAID", assistant_tools.deque(maxlen=40))
    assistant_tools.remember_said("Agora o Home Assistant está ligado de novo.")
    assert assistant_tools.is_own_echo("agora o home assistant está ligado de novo")
    assert assistant_tools.is_own_echo("agora o roum assistent está ligado de novo")
    assert not assistant_tools.is_own_echo("me conta como foi o jogo de ontem")


def test_vai_e_volta_no_arquivo_de_configuracoes():
    pronuncia.salvar([{"escrita": "Wi-Fi", "fala": "uai fai"}])
    copia = ajustes.exportar()
    pronuncia.salvar([])
    previa = ajustes.importar(copia)
    assert [m["rotulo"] for m in previa["mudar"]] == ["Pronúncia"] and pronuncia.ler() == []
    ajustes.importar(copia, confirmar=True)
    assert pronuncia.ler()[0]["fala"] == "uai fai"
    fora = ajustes.importar({"versao": 1, "valores": {}, "pronuncia": "x"}, confirmar=True)["fora"]
    assert fora[0]["rotulo"] == "Pronúncia" and len(pronuncia.ler()) == 1


def test_so_a_voz_e_o_eco_usam_a_lista():
    """Pedido da pessoa, comando da casa e filtro do portão nunca passam pela pronúncia."""
    raiz = Path(pronuncia.__file__).parents[1]
    usam = {p.relative_to(raiz).as_posix() for p in raiz.rglob("*.py") if "pronuncia.falada(" in p.read_text("utf-8")}
    assert usam == {
        "ultron_voice.py", "ultron_desktop.py", "channels/telegram.py",
        "server/api_routes.py", "server/assistant_tools.py",
    }
