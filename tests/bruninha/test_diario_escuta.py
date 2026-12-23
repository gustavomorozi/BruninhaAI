"""O diário da escuta: guarda o motivo, protege a conversa da casa e não cresce para sempre."""

import json

import pytest

from ultron.server import diario_escuta as diario


@pytest.fixture
def pasta(monkeypatch, tmp_path):
    monkeypatch.setattr(diario, "get_config_dir", lambda: tmp_path)
    monkeypatch.setenv("ASSISTANT_DEBUG_TRANSCRIPTS", "1")
    return tmp_path


def _linhas(pasta):
    return [json.loads(x) for x in (pasta / "escuta.log").read_text("utf-8").splitlines()]


def test_guarda_o_motivo_e_ignora_campo_estranho(pasta):
    assert diario.anota({"evento": "ignorada", "motivo": "fora do prazo", "falta_ms": -800, "texto": "vou à praia", "x": 1})
    (linha,) = _linhas(pasta)
    assert linha["motivo"] == "fora do prazo" and linha["falta_ms"] == -800 and linha["texto"] == "vou à praia"
    assert "x" not in linha


def test_desligado_nao_grava(pasta, monkeypatch):
    monkeypatch.setenv("ASSISTANT_DEBUG_TRANSCRIPTS", "0")
    assert not diario.anota({"evento": "aceita", "texto": "oi"})
    assert not (pasta / "escuta.log").exists()


def test_portao_nunca_entra_com_texto(pasta, monkeypatch):
    monkeypatch.setattr(diario, "_portao", lambda t: True)
    diario.anota({"evento": "aceita", "texto": "frase secreta"})
    assert "secreta" not in (pasta / "escuta.log").read_text("utf-8")


def test_quebra_de_linha_nao_cria_outra_linha(pasta):
    diario.anota({"evento": "aceita", "texto": 'a\n{"evento":"falso"}'})
    assert len(_linhas(pasta)) == 1


def test_troca_o_arquivo_quando_enche(pasta, monkeypatch):
    monkeypatch.setattr(diario, "_LIMITE", 10)
    diario.anota({"evento": "aceita"})
    diario.anota({"evento": "ignorada"})
    assert (pasta / "escuta.antigo.log").exists() and len(_linhas(pasta)) == 1


def test_grava_a_voz_e_guarda_so_as_ultimas(pasta, monkeypatch):
    monkeypatch.setattr(diario, "_VOZES", 2)
    for evento in ("aceita", "ignorada", "../../fora"):
        assert diario.grava_voz(b"\1\0" * 16000, 16000, evento)
    vozes = sorted((pasta / "escuta_voz").glob("*.wav"))
    assert len(vozes) == 2 and not list(pasta.parent.glob("*fora*.wav"))


def test_desligado_nao_grava_a_voz(pasta, monkeypatch):
    monkeypatch.setenv("ASSISTANT_DEBUG_TRANSCRIPTS", "")
    assert not diario.grava_voz(b"\1\0" * 16000, 16000, "aceita")
    assert not (pasta / "escuta_voz").exists()
