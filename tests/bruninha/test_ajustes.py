"""Central de configurações: grava só o pedido, nunca devolve segredo e não toca no PC."""

from __future__ import annotations

import json
import os
import re
from pathlib import Path

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

from ultron import owner_lock, phone_link
from ultron.server import ajustes, brand

RAIZ = Path(__file__).resolve().parents[2]
ROTA = "/v1/assistant/settings"
SEGREDO = "segredo-inventado-123"


@pytest.fixture
def cliente(monkeypatch, tmp_path):
    for o in ajustes.CATALOGO:
        monkeypatch.setenv(o.chave, "")  # o fim do teste desfaz o que write_keys mudar
    monkeypatch.setattr(phone_link, "KEY", tmp_path / "phone.key")
    monkeypatch.setattr(owner_lock, "KEY", tmp_path / "owner.key")
    registro = {"valor": ""}
    monkeypatch.setattr(ajustes, "_run_ler", lambda: registro["valor"])
    monkeypatch.setattr(ajustes, "_run_gravar", lambda c: registro.update(valor=c))
    papeis = []
    monkeypatch.setattr(ajustes, "_papel", lambda *a: papeis.append(a))
    app = FastAPI()
    app.include_router(ajustes.ajustes_router)
    c = TestClient(app, base_url="http://127.0.0.1:8000")
    c.registro, c.papeis, c.arquivo = registro, papeis, tmp_path / "cloud-keys.env"
    return c


def _opcao(estado, chave):
    return next(o for o in estado["opcoes"] if o["chave"] == chave)


def test_catalogo_e_env_example_iguais():
    linhas = (RAIZ / ".env.example").read_text(encoding="utf-8").splitlines()
    exemplo = dict(x.split("=", 1) for x in linhas if x and not x.startswith("#"))
    esperado = {}
    for o in ajustes.CATALOGO:
        if o.onde == "arquivo":
            valor = o.padrao if o.exemplo is None else o.exemplo
            esperado[o.chave] = ("0" if valor == "1" else "1") if o.invertida else valor
    assert exemplo == esperado


def test_documentacao_igual_ao_catalogo():
    texto = (RAIZ / "docs/CONFIGURACAO.md").read_text(encoding="utf-8")
    assert ajustes.tabela().strip() in texto, "rode: python -m ultron.server.ajustes"


def test_catalogo_coerente():
    assert len(ajustes.POR_CHAVE) == len(ajustes.CATALOGO)
    assert {o.grupo for o in ajustes.CATALOGO} == {g for g, _, _ in ajustes.GRUPOS}
    for o in ajustes.CATALOGO:
        if o.tipo not in ("segredo", "endereco", "texto", "nomes", "pastas") and (o.padrao or o.tipo == "escolha"):
            assert ajustes.validar(o, o.padrao) == o.padrao, o.chave
    for chave in ("ASSISTANT_PILOT", "ASSISTANT_VISION", "VISION_ALLOW_CLOUD", "CLOUD_FREE_ALLOW_PRIVATE"):
        assert ajustes.POR_CHAVE[chave].padrao == "0" and ajustes.POR_CHAVE[chave].aviso
    # a trava de portões não é opção
    trancas = ajustes.POR_CHAVE["ASSISTANT_LOCKS"]  # liberar e escolha da pessoa, com aviso
    assert trancas.padrao == "" and trancas.aviso and not trancas.exporta and trancas.escolhas[0] == ("", "Bloqueado")
    assert [o.chave for o in ajustes.CATALOGO if re.search("LOCK|fechadura", o.chave + o.rotulo)] == ["ASSISTANT_LOCKS"]


def test_so_minha_voz_segue_a_voz_gravada(cliente, monkeypatch):
    from ultron import voice_id

    monkeypatch.setattr(voice_id, "_prints", lambda: ["uma"])
    assert _opcao(cliente.get(ROTA).json(), "ASSISTANT_ONLY_MY_VOICE")["valor"] == "1"
    r = cliente.put(ROTA, json={"ASSISTANT_ONLY_MY_VOICE": "0"}).json()
    assert _opcao(r, "ASSISTANT_ONLY_MY_VOICE")["valor"] == "0" and not voice_id.only_mine()


def test_avisa_quando_precisa_reiniciar(cliente):
    assert cliente.put(ROTA, json={"HOME_ASSISTANT_LANGUAGE": "en"}).json()["reiniciar"] is True


def test_grava_so_o_pedido(cliente):
    antes = "# meu comentário\r\nOUTRA=1\r\nDEFAULT_CITY=Velha\r\nHOME_ASSISTANT_TOKEN=" + SEGREDO + "\r\n"
    cliente.arquivo.write_bytes(antes.encode())
    r = cliente.put(ROTA, json={"DEFAULT_CITY": " São Paulo ", "ASSISTANT_SCREEN_OFF_S": 30})
    assert r.status_code == 200 and r.json()["reiniciar"] is False
    assert cliente.arquivo.read_bytes().decode() == antes.replace("Velha", "São Paulo") + "ASSISTANT_SCREEN_OFF_S=30\r\n"
    assert _opcao(r.json(), "DEFAULT_CITY")["valor"] == "São Paulo"
    assert brand.setting("DEFAULT_CITY") == "São Paulo"  # vale sem reiniciar o servidor
    assert not list(cliente.arquivo.parent.glob(".keys-*"))


def test_segredo_entra_e_nao_sai(cliente):
    r = cliente.put(ROTA, json={"HOME_ASSISTANT_TOKEN": SEGREDO, "GMAIL_APP_PASSWORD": "abcd efgh"})
    assert f"HOME_ASSISTANT_TOKEN={SEGREDO}" in cliente.arquivo.read_text(encoding="utf-8")
    for resposta in (r, cliente.get(ROTA), cliente.get(f"{ROTA}/exportar")):
        assert resposta.status_code == 200 and SEGREDO not in resposta.text and "abcdefgh" not in resposta.text
    item = _opcao(r.json(), "HOME_ASSISTANT_TOKEN")
    assert item["configurado"] is True and "valor" not in item
    r = cliente.put(ROTA, json={"HOME_ASSISTANT_TOKEN": None})
    assert _opcao(r.json(), "HOME_ASSISTANT_TOKEN")["configurado"] is False
    assert SEGREDO not in cliente.arquivo.read_text(encoding="utf-8")


@pytest.mark.parametrize("corpo", [
    {"PATH": "x"}, {"ALLOW_VOICE_LOCKS": "1"}, {"SATELLITE_BIND_ADDRESS": "0.0.0.0"},
    {"DEFAULT_CITY": "x\nHOME_ASSISTANT_TOKEN=y"}, {"DEFAULT_CITY": "a\u2028B=1"}, {"DEFAULT_CITY": '"a"'},
    {"ASSISTANT_NAME": "x"}, {"ASSISTANT_NAME": "sim"}, {"ASSISTANT_COLOR": "azul"}, {"ASSISTANT_PILOT": "talvez"},
    {"ASSISTANT_SCREEN_OFF_S": 1}, {"ASSISTANT_SCREEN_OFF_S": "9999"}, {"ASSISTANT_ORB_POSITION": "teto"},
    {"HOME_ASSISTANT_URL": "ftp://x"}, {"HOME_ASSISTANT_URL": "http://a:b@x"}, {"HOME_ASSISTANT_URL": "http://x/y"},
    {"HOME_ASSISTANT_TOKEN": ""}, {"HOME_ASSISTANT_TOKEN": "a b"}, {"DEFAULT_CITY": ["x"]},
    {"OPENJARVIS_WORKSPACE": "C:\\"}, {"OPENJARVIS_WORKSPACE": "."}, {"CLOUD_POLICY_GOOGLE": "local"},
])
def test_recusa_sem_gravar_nada(cliente, corpo):
    r = cliente.put(ROTA, json={"ASSISTANT_WALLPAPER": "1", **corpo})
    assert r.status_code == 400 and r.json()["detail"]["erros"]
    assert not cliente.arquivo.exists() and cliente.papeis == []


def test_mesma_protecao_das_outras_rotas(cliente):
    fora = {"Origin": "https://site-ruim.example"}
    assert cliente.get(ROTA, headers=fora).status_code == 403
    assert cliente.put(ROTA, json={}, headers=fora).status_code == 403
    assert cliente.get(ROTA, headers={"Host": "ruim.example"}).status_code == 403
    assert cliente.put(ROTA, content="{}", headers={"Content-Type": "text/plain"}).status_code in (415, 422)
    # o celular pareado lê, mas não muda
    celular = {"Host": "pc.exemplo.ts.net", "X-Forwarded-For": "100.64.0.1", phone_link.HEADER: phone_link.pair()}
    assert cliente.get(ROTA, headers=celular).status_code == 200
    assert cliente.put(ROTA, json={}, headers=celular).status_code == 403


def test_trava_do_dono(cliente):
    chave = owner_lock.enable()
    assert cliente.put(ROTA, json={"DEFAULT_CITY": "Rio"}).status_code == 403
    assert cliente.put(ROTA, json={"DEFAULT_CITY": "Rio"}, headers={"X-Ultron-Owner": chave}).status_code == 200


def test_invertida_idioma_e_papel(cliente):
    r = cliente.put(ROTA, json={"ULTRON_DISABLE_DESKTOP_CONTROL": False, "HOME_ASSISTANT_LANGUAGE": "en",
                                "ASSISTANT_WALLPAPER": True})
    texto = cliente.arquivo.read_text(encoding="utf-8")
    assert "ULTRON_DISABLE_DESKTOP_CONTROL=1" in texto and "ULTRON_STT_LANGUAGE=en" in texto
    assert _opcao(r.json(), "ULTRON_DISABLE_DESKTOP_CONTROL")["valor"] == "0"
    assert os.environ["ULTRON_DISABLE_DESKTOP_CONTROL"] == "1"
    assert cliente.papeis == [(False, True, brand.DEFAULT_COLOR)]


def test_iniciar_com_windows(cliente, monkeypatch, tmp_path):
    monkeypatch.setattr(ajustes.sys, "platform", "win32")
    monkeypatch.setattr(ajustes, "_RAIZ", tmp_path)
    liga = {"iniciar_com_windows": "1"}
    assert "install.ps1" in cliente.put(ROTA, json=liga).text  # programa não instalado
    exe = tmp_path / ".venv" / "Scripts" / "pythonw.exe"
    exe.parent.mkdir(parents=True)
    exe.touch()
    if os.sep == "\\":
        assert _opcao(cliente.put(ROTA, json=liga).json(), "iniciar_com_windows")["valor"] == "1"
        assert cliente.registro["valor"] == f'"{exe}" -m ultron.ultron_desktop'
        cliente.put(ROTA, json={"iniciar_com_windows": "0"})
        assert cliente.registro["valor"] == ""
    cliente.registro["valor"] = '"X:\\outra\\pythonw.exe" -m ultron.ultron_desktop'
    assert cliente.put(ROTA, json=liga).status_code == 400
    cliente.put(ROTA, json={"iniciar_com_windows": "0"})
    assert "outra" in cliente.registro["valor"]  # a de outra instalação fica
    assert not cliente.arquivo.exists()


@pytest.fixture
def casa(cliente, monkeypatch):
    pedidos = []
    respostas = {
        "/api/config": httpx.Response(200, json={"version": "2026.12.1", "location_name": "Minha casa"}),
        "/api/states": httpx.Response(200, json=[
            {"entity_id": "conversation.ia", "attributes": {"friendly_name": "IA"}}, {"entity_id": "light.sala"}]),
    }

    def get(url, **k):
        pedidos.append((url, k))
        r = respostas["/api/" + url.rsplit("/", 1)[1]]
        if isinstance(r, Exception):
            raise r
        return r

    monkeypatch.setattr(ajustes.httpx, "get", get)
    cliente.pedidos, cliente.respostas = pedidos, respostas
    return cliente


def test_testar_casa_so_le(casa):
    corpo = {"url": "http://homeassistant.local:8123/", "token": SEGREDO}
    r = casa.post(f"{ROTA}/testar-casa", json=corpo)
    assert r.json() == {"ok": True, "mensagem": "Conectado. Home Assistant 2026.12.1.",
                        "agentes": [{"id": "conversation.ia", "nome": "IA"}]}
    assert [u for u, _ in casa.pedidos] == [
        "http://homeassistant.local:8123/api/config", "http://homeassistant.local:8123/api/states"]
    assert all(k["follow_redirects"] is False for _, k in casa.pedidos)
    assert not casa.arquivo.exists()  # testar não grava


def test_casa_de_outra_pessoa(cliente):
    """Outra casa, outro nome, outra cor: tudo pela tela, sem editar arquivo nem reiniciar."""
    from ultron.server import ha_assist, home_assistant_brain

    assert ha_assist.access() is None and home_assistant_brain._access() is None  # tudo vazio
    corpo = {"HOME_ASSISTANT_URL": "http://casa.exemplo:8123", "HOME_ASSISTANT_TOKEN": SEGREDO,
             "ASSISTANT_NAME": "Luna", "ASSISTANT_COLOR": "#22c55e"}
    assert cliente.put(ROTA, json=corpo).json()["reiniciar"] is False
    assert ha_assist.access() == home_assistant_brain._access() == ("http://casa.exemplo:8123", SEGREDO)
    assert (brand.name(), brand.color()) == ("Luna", "#22c55e")
    # mudou de casa sem chave nova: nada muda e a chave antiga não vai para lá
    r = cliente.put(ROTA, json={"HOME_ASSISTANT_URL": "http://nova.exemplo:8123"})
    assert r.status_code == 400 and "chave" in r.json()["detail"]["erros"]["HOME_ASSISTANT_TOKEN"]
    assert ha_assist.access()[0] == "http://casa.exemplo:8123"
    novo = {"HOME_ASSISTANT_URL": "http://nova.exemplo:8123", "HOME_ASSISTANT_TOKEN": "outra-inventada"}
    assert cliente.put(ROTA, json=novo).status_code == 200
    assert ha_assist.access() == home_assistant_brain._access() == ("http://nova.exemplo:8123", "outra-inventada")
    # sem endereço, a chave sai junto
    r = cliente.put(ROTA, json={"HOME_ASSISTANT_URL": ""}).json()
    assert _opcao(r, "HOME_ASSISTANT_TOKEN")["configurado"] is False and ha_assist.access() is None


def test_chave_guardada_nao_vai_a_outro_endereco(casa):
    casa.put(ROTA, json={"HOME_ASSISTANT_URL": "http://ha.local:8123", "HOME_ASSISTANT_TOKEN": SEGREDO})
    for outro in ("http://ruim.example", "http://ha.local:9999", "https://ha.local:8123"):
        assert casa.post(f"{ROTA}/testar-casa", json={"url": outro}).json()["ok"] is False
    assert casa.pedidos == []
    assert casa.post(f"{ROTA}/testar-casa", json={}).json()["ok"] is True


@pytest.mark.parametrize("resposta", [
    httpx.Response(401), httpx.Response(200, text="<html>"), httpx.Response(200, json=[1]), httpx.Response(302),
    httpx.ConnectError(SEGREDO), httpx.ReadTimeout(SEGREDO),
])
def test_erros_da_casa_sem_segredo(casa, resposta):
    casa.respostas["/api/config"] = resposta
    r = casa.post(f"{ROTA}/testar-casa", json={"url": "http://ha.local", "token": SEGREDO})
    assert r.status_code == 200 and r.json()["ok"] is False and SEGREDO not in r.text


def test_exporta_e_importa(cliente):
    cliente.put(ROTA, json={"ASSISTANT_COLOR": "#ff5fb0", "HOME_ASSISTANT_URL": "http://ha.local:8123",
                            "HOME_ASSISTANT_TOKEN": SEGREDO, "GMAIL_ADDRESS": "a@exemplo.com"})
    copia = cliente.get(f"{ROTA}/exportar").json()
    assert copia["valores"] == {"ASSISTANT_COLOR": "#ff5fb0", "HOME_ASSISTANT_URL": "http://ha.local:8123"}
    copia["valores"] |= {
        "HOME_ASSISTANT_URL": "http://ruim.example", "VISION_ALLOW_CLOUD": "1", "ASSISTANT_PILOT": "1",
        "HOME_ASSISTANT_TOKEN": "x", "PATH": "x", "ASSISTANT_COLOR": "#2fd574", "ASSISTANT_SCREEN_OFF_S": "2",
    }
    antes = cliente.arquivo.read_bytes()
    previa = cliente.post(f"{ROTA}/importar", json=copia).json()
    assert previa["mudar"] == [{"rotulo": "Cor", "de": "#ff5fb0", "para": "#2fd574"}]
    assert previa["salvas"] == [] and cliente.arquivo.read_bytes() == antes  # sem confirmar, nada muda
    r = cliente.post(f"{ROTA}/importar", json=copia | {"confirmar": True})
    assert r.status_code == 200 and r.json()["salvas"] == ["ASSISTANT_COLOR"] and len(r.json()["fora"]) == 6
    texto = cliente.arquivo.read_text(encoding="utf-8")
    assert "ruim" not in texto and SEGREDO in texto and "VISION" not in texto
    assert cliente.post(f"{ROTA}/importar", json={"valores": {}}).status_code == 400


def test_importar_nao_afrouxa(cliente):
    cliente.put(ROTA, json={"ASSISTANT_ONLY_MY_VOICE": "1", "ULTRON_DISABLE_DESKTOP_CONTROL": "0",
                            "CLOUD_POLICY_OPENAI": "gratis", "HOME_ASSISTANT_STT": "0"})
    perigosas = {"ASSISTANT_ONLY_MY_VOICE": "0", "ULTRON_DISABLE_DESKTOP_CONTROL": "1", "ASSISTANT_PILOT": "1",
                 "ASSISTANT_VISION": "1", "CLOUD_POLICY_OPENAI": "", "HOME_ASSISTANT_STT": "1"}
    antes = cliente.arquivo.read_bytes()
    corpo = {"versao": 1, "valores": perigosas, "confirmar": True}
    r = cliente.post(f"{ROTA}/importar", json=corpo).json()
    assert len(r["fora"]) == len(perigosas) and all("segurança" in f["motivo"] for f in r["fora"])
    assert r["mudar"] == r["salvas"] == [] and cliente.arquivo.read_bytes() == antes
    # apertar a segurança pode; trocar quem manda na casa aparece antes de valer
    cliente.put(ROTA, json={"ULTRON_DISABLE_DESKTOP_CONTROL": "1"})
    corpo = {"versao": 1, "valores": {"ULTRON_DISABLE_DESKTOP_CONTROL": "0", "HOME_ASSISTANT_AGENT": "conversation.x"}}
    r = cliente.post(f"{ROTA}/importar", json=corpo).json()
    assert {m["para"] for m in r["mudar"]} == {"Desligado", "conversation.x"} and r["salvas"] == []
    assert brand.setting("HOME_ASSISTANT_AGENT") == ""


@pytest.mark.parametrize("novo", ["http://b.exemplo:1/v1", "https://a.exemplo:1/v1", "http://a.exemplo:2/v1", ""])
def test_chave_do_outro_servidor_nao_segue_o_endereco(cliente, novo):
    # a chave pode ser digitada antes do primeiro endereço
    cliente.put(ROTA, json={"ULTRON_API_KEY": SEGREDO})
    cliente.put(ROTA, json={"ULTRON_API_BASE": "http://a.exemplo:1/v1"})
    assert brand.setting("ULTRON_API_KEY") == SEGREDO
    cliente.put(ROTA, json={"ULTRON_API_BASE": "http://a.exemplo:1/v2"})  # a mesma máquina
    assert brand.setting("ULTRON_API_KEY") == SEGREDO
    r = cliente.put(ROTA, json={"ULTRON_API_BASE": novo}).json()
    assert _opcao(r, "ULTRON_API_KEY")["configurado"] is False and brand.setting("ULTRON_API_KEY") == ""
    assert SEGREDO not in cliente.arquivo.read_text(encoding="utf-8")


def test_todo_endereco_com_chave_esta_nos_pares():
    assert {o.chave for o in ajustes.CATALOGO if o.tipo == "endereco"} == set(ajustes._PARES)


def test_apagar_pede_confirmacao(cliente, monkeypatch, tmp_path):
    from ultron.server import ultron_safety

    monkeypatch.setattr(ultron_safety, "DB_PATH", tmp_path / "ultron.db")
    historico = tmp_path / "ultron_history.jsonl"
    historico.write_text('{"a":1}\n', encoding="utf-8")
    con = ultron_safety.db()
    with con:
        con.execute("INSERT INTO memory (fact, ts) VALUES ('fato', 0)")
        con.execute("INSERT INTO reminders (due, text) VALUES (0, 'fica')")
    assert cliente.post(f"{ROTA}/apagar", json={"o_que": "historico"}).status_code == 400
    assert cliente.post(f"{ROTA}/apagar", json={"o_que": "tudo", "confirmar": True}).status_code == 400
    assert historico.exists()
    assert cliente.post(f"{ROTA}/apagar", json={"o_que": "historico", "confirmar": True}).json() == {"apagados": 1}
    assert not historico.exists() and con.execute("SELECT count(*) FROM memory").fetchone()[0] == 1
    assert cliente.post(f"{ROTA}/apagar", json={"o_que": "memoria", "confirmar": True}).json() == {"apagados": 1}
    assert con.execute("SELECT count(*) FROM reminders").fetchone()[0] == 1
    con.close()


def test_personalidade_muda_o_prompt(monkeypatch):
    from ultron.server.personalidade import prompt_personalidade

    base = prompt_personalidade("Lia")
    monkeypatch.setenv("ASSISTANT_PERSONALITY", "direta")
    assert "direto" in prompt_personalidade("Lia")[len(base):]
    assert "Estilo escolhido" not in prompt_personalidade("Lia", tom="crise")
