"""Esquecer e cancelar mexem só no que a pessoa disse, e dizem o que foi."""

from __future__ import annotations

from datetime import datetime, timedelta

import pytest

from ultron.server import assistant_tools as a
from ultron.server import ultron_safety


@pytest.fixture(autouse=True)
def _banco(tmp_path, monkeypatch):
    monkeypatch.setattr(ultron_safety, "DB_PATH", tmp_path / "ultron.db")
    monkeypatch.setenv("ULTRON_REPLY_LANGUAGE", "Brazilian Portuguese")


def _esquece(palavras: str, *fatos: str) -> tuple[str, list[str]]:
    for fato in fatos:
        a.run("remember", {"fact": fato}, f"lembra: {fato}")
    return a.run("forget", {"fact": palavras}, "esqueça isso"), sorted(a.memory_facts())


def test_palavra_dentro_de_outra_fica():
    outros = ["O contrato vence em março", "Tenho um ratoeiro"]
    assert _esquece("rato", "Meu rato se chama Milo", *outros) == ("Esqueci: Meu rato se chama Milo", outros)


@pytest.mark.parametrize(
    ("palavras", "fato"),
    [
        ("GATO", "Meu gato se chama Milo"),
        ("meu armário é o 12.", "Meu armário é o 12"),
        ("armario", "Meu armário é o 12"),
        ("meu armário número", "Meu armário é o número 12"),
        ("gato", "Dois gatos moram aqui"),
        ("猫", "我的猫叫米洛"),
        ("100%", "O limite é 100%"),
    ],
)
def test_acha_como_a_pessoa_fala(palavras, fato):
    assert _esquece(palavras, fato, "Gosto de chá") == (f"Esqueci: {fato}", ["Gosto de chá"])


@pytest.mark.parametrize("palavras", ["%", "_", ".", "meu número"])
def test_na_duvida_nao_apaga_nada(palavras):
    fatos = ["Meu armário é o número 12.", "Meu prédio é o número 7."]
    assert _esquece(palavras, *fatos)[1] == fatos


def _lembra(texto: str, **quando) -> None:
    a.run("set_reminder", {"text": texto, **quando}, f"me lembra de {texto}")


def _faltam() -> list[str]:
    return [r["text"] for r in a.run("list_reminders", {}, "")["reminders"]]


def _cancela(qual) -> str:
    return a.run("cancel_reminder", {"id_or_text": qual}, "cancela o lembrete")


def test_cancela_so_o_dito_e_diz_qual():
    _lembra("ir ao médico", in_minutes=30)
    _lembra("ligar para o paramedico", in_minutes=60)
    assert _cancela("medico") == "Cancelei: ir ao médico"
    assert _faltam() == ["ligar para o paramedico"]
    assert _cancela("dentista") == (
        "Não achei esse lembrete e não cancelei nenhum. Os lembretes são: ligar para o paramedico"
    )
    for vazio in ("", None, "."):
        _cancela(vazio)
    assert _faltam() == ["ligar para o paramedico"]
    assert _cancela("2") == "Cancelei: ligar para o paramedico"
    assert _cancela("2") == "Não há lembretes para cancelar."


@pytest.mark.parametrize("sobra", [0, "0", None, ""])
def test_minutos_zerados_nao_apagam_a_hora(sobra):
    hora = (datetime.now() + timedelta(days=2)).replace(second=0, microsecond=0)
    assert a._parse_when(f"{hora:%Y-%m-%d %H:%M}", sobra) == hora
    assert a._parse_when(None, 20) > datetime.now() + timedelta(minutes=19)
