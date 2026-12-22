"""Outro site aberto no navegador não pode comandar o servidor; a tela e os programas podem."""

from __future__ import annotations

import shutil
from types import SimpleNamespace
from unittest.mock import MagicMock

import pytest
from fastapi import FastAPI, WebSocket
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

from ultron import phone_link
from ultron.server import ultron_brain
from ultron.server.api_routes import memory_router
from ultron.server.origin_guard import OriginGuard

SITE = "https://site-ruim.example"
LOCAL = "http://127.0.0.1:8000"
TELA = "http://localhost:5173"
CELULAR = {"Host": "pc.exemplo.ts.net", "X-Forwarded-For": "100.64.0.1"}


def navegacao(**troca):
    return {
        "Sec-Fetch-Site": "cross-site", "Sec-Fetch-Mode": "navigate", "Sec-Fetch-Dest": "document",
    } | {k.replace("_", "-"): v for k, v in troca.items()}


@pytest.fixture
def feito():
    return []


@pytest.fixture
def cliente(feito, monkeypatch, tmp_path):
    """As mesmas travas do app.py, na mesma ordem, sobre rotas que só anotam o que rodou."""
    monkeypatch.setattr(phone_link, "KEY", tmp_path / "phone.key")
    app = FastAPI()

    @app.websocket("/v1/chat/stream")
    @app.websocket("/v1/agents/events")
    async def ws(s: WebSocket):
        await s.accept()
        feito.append("ws")
        await s.send_text("ok")
        await s.close()

    @app.api_route("/{caminho:path}", methods=["GET", "POST", "DELETE"])
    async def tudo(caminho: str):
        feito.append(caminho)
        return {}

    app.add_middleware(phone_link.guard_middleware)
    app.add_middleware(OriginGuard, origins=["*", "null", *ultron_brain._ALLOWED_ORIGINS])
    return TestClient(app, base_url=LOCAL)


@pytest.mark.parametrize("rota", [
    "/v1/tools/web_search/credentials", "/v1/channels/send", "/v1/telemetry/reset",
    "/v1/connectors/upload/ingest/files", "/v1/managed-agents/a/run", "/webhooks/twilio",
])
@pytest.mark.parametrize("cabecalhos", [
    {"Origin": SITE}, {"Origin": "null"}, {"Origin": "http://localhost:3999"},
    {"Origin": "http://127.0.0.1:8000.site-ruim.example"}, {"Origin": "file://"},
    {"Sec-Fetch-Site": "cross-site"}, navegacao(),
])
def test_outro_site_nao_executa(cliente, feito, rota, cabecalhos):
    r = cliente.post(rota, content="{}", headers={"Content-Type": "text/plain", **cabecalhos})
    assert r.status_code == 403 and feito == []


@pytest.mark.parametrize("cabecalhos", [
    {"Origin": SITE}, {"Sec-Fetch-Site": "cross-site"},
    navegacao(), navegacao(Sec_Fetch_Dest="iframe"), navegacao(Sec_Fetch_Dest="image"),
])
def test_get_que_muda_estado_recusa_outro_site(cliente, feito, cabecalhos):
    r = cliente.get("/v1/ultron/events?listening=true", headers=cabecalhos)
    assert r.status_code == 403 and feito == []


@pytest.mark.parametrize("cabecalhos", [
    {},  # bandeja, linha de comando e webhooks de canais: nenhum cabeçalho de navegador
    {"Origin": TELA, "Sec-Fetch-Site": "same-origin"},  # tela, pelo proxy do Vite
    {"Origin": "http://127.0.0.1:5182", "Sec-Fetch-Site": "cross-site"},  # tela em outra porta
    {"Origin": LOCAL, "Sec-Fetch-Site": "same-origin"},  # tela servida pelo próprio servidor
    {"Origin": "http://tauri.localhost", "Sec-Fetch-Site": "cross-site"},  # app empacotado
    {"Sec-Fetch-Site": "none"},  # endereço digitado
])
def test_uso_normal_continua(cliente, feito, cabecalhos):
    assert cliente.post("/v1/channels/send", headers=cabecalhos).status_code == 200
    assert cliente.get("/v1/ultron/events", headers=cabecalhos).status_code == 200
    assert len(feito) == 2


@pytest.mark.parametrize("rota, codigo", [
    ("/", 200), ("/ultron", 200),  # um link para a tela
    ("/v1/connectors/gmail/oauth/start", 200), ("/v1/connectors/gmail/oauth/callback?code=x", 200),
    ("/v1/connectors/gmail/sync", 403), ("/v1/ultron/oauth/callback", 403), ("/api/x", 403),
])
def test_navegacao_vinda_de_outro_site(cliente, rota, codigo):
    assert cliente.get(rota, headers=navegacao()).status_code == codigo


@pytest.mark.parametrize("rota", ["/v1/chat/stream", "/v1/agents/events"])
def test_websocket(cliente, feito, rota):
    for origem in (SITE, "null"):
        with pytest.raises(WebSocketDisconnect) as erro:
            with cliente.websocket_connect(f"ws://127.0.0.1:8000{rota}", headers={"Origin": origem}):
                pass
        assert erro.value.code == 1008
    assert feito == []
    for bons in ({}, {"Origin": TELA}, {"Origin": LOCAL}):
        with cliente.websocket_connect(f"ws://127.0.0.1:8000{rota}", headers=bons) as s:
            assert s.receive_text() == "ok"


def test_celular_pareado_continua_e_rebinding_nao(cliente, feito):
    chave = {phone_link.HEADER: phone_link.pair()}
    for origem in ("http://tauri.localhost", "https://pc.exemplo.ts.net"):
        h = CELULAR | {"Origin": origem, "Sec-Fetch-Site": "cross-site"}
        assert cliente.post("/v1/ultron/reply", headers=h).status_code == 403  # sem a chave
        assert cliente.post("/v1/ultron/reply", headers=h | chave).status_code == 200
    # a chave não vale para uma página de outro site
    assert cliente.post("/v1/ultron/reply", headers=CELULAR | chave | {"Origin": SITE}).status_code == 403
    # DNS rebinding: Host e Origin iguais, os dois do atacante
    mau = {"Host": "site-ruim.example", "Origin": "http://site-ruim.example"}
    assert cliente.post("/v1/ultron/reply", headers=mau).status_code == 403
    assert len(feito) == 2


@pytest.fixture
def indexador(monkeypatch):
    app = FastAPI()
    app.include_router(memory_router)
    guardado = []
    app.state.memory_backend = SimpleNamespace(store=lambda c, metadata=None: guardado.append(c))
    from ultron.tools.storage import ingest

    monkeypatch.setattr(ingest, "ingest_path", lambda p: [SimpleNamespace(content=str(p))])
    monkeypatch.delenv("OPENJARVIS_WORKSPACE", raising=False)
    http = TestClient(app, base_url=LOCAL)
    return lambda p: http.post("/v1/memory/index", json={"path": str(p)}).status_code, guardado


def test_indexar_so_na_pasta_definida(indexador, monkeypatch, tmp_path):
    indexar, guardado = indexador
    dentro, fora = tmp_path / "notas", tmp_path / "notas-fora"
    dentro.mkdir()
    fora.mkdir()
    assert indexar(dentro) == 403  # nenhuma pasta definida
    monkeypatch.setenv("OPENJARVIS_WORKSPACE", " ")
    assert indexar(dentro) == 403
    monkeypatch.setenv("OPENJARVIS_WORKSPACE", str(dentro))
    assert [indexar(p) for p in (fora, dentro / ".." / "notas-fora", fora / "nao-existe")] == [403] * 3
    assert guardado == []
    assert indexar(dentro) == 200 and len(guardado) == 1
    assert indexar(dentro / "nao-existe") == 404


def test_app_de_verdade_usa_a_trava(monkeypatch):
    """O create_app inteiro, para a trava não sumir do app.py sem ninguém notar."""
    pytest.importorskip("yaml")
    pytest.importorskip("openai")
    from ultron.server import app as modulo
    from ultron.server import assistant_tools
    from ultron import ultron_voice

    monkeypatch.setattr(assistant_tools, "start", lambda: None)
    monkeypatch.setattr(ultron_voice, "warm", lambda: None)
    monkeypatch.setattr(shutil, "which", lambda *a, **k: None)  # não procura placa de vídeo
    ponte = MagicMock()
    motor = MagicMock(engine_id="m")
    motor.list_models.return_value = ["m"]
    c = TestClient(modulo.create_app(motor, "m", channel_bridge=ponte), base_url=LOCAL)
    pedido = {"content": '{"channel": "x", "content": "y"}'}
    texto = {"Content-Type": "text/plain"}
    assert c.post("/v1/channels/send", headers=texto | {"Origin": SITE}, **pedido).status_code == 403
    ponte.send.assert_not_called()
    assert c.post("/v1/channels/send", headers=texto | {"Origin": TELA}, **pedido).status_code == 200
    ponte.send.assert_called_once()
