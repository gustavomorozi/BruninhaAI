"""Nome configurável e palavra de ativação no servidor."""

from __future__ import annotations

import re

import pytest

from ultron.server import brand


def chama(frase):
    return bool(re.search(r"\b" + brand.name_pattern() + r"\b", frase, re.I))


@pytest.mark.parametrize(
    "nome, sim, nao",
    [
        ("Bruninha", ["Bruninha, liga a luz", "ei bruninha", "BRUNINHA"],
         ["a Bruna chegou", "o Bruno ligou", "brunin", "bruninhazinha"]),
        ("Zé Maria", ["Zé Maria, que horas são", "ze maria", "zemaria"], ["Maria, vem cá", "José Maria", "Zé"]),
        ("Jarvis", ["ok Jarvis"], ["jarvisson", "Bruninha"]),
    ],
)
def test_ativacao(monkeypatch, nome, sim, nao):
    monkeypatch.setenv("ASSISTANT_NAME", nome)
    assert brand.name() == nome
    assert [f for f in sim if not chama(f)] == []
    assert [f for f in nao if chama(f)] == []


@pytest.mark.parametrize("ruim", [".*", "Jo(ana", "a|b", "Ana+", "", "   ", "A", "A" * 25, "Ana\n<script>"])
def test_nome_invalido_cai_no_padrao(monkeypatch, ruim):
    monkeypatch.setenv("ASSISTANT_NAME", ruim)
    assert brand.name() == "Bruninha"
    assert not chama("qualquer coisa")


def test_limites_e_apelidos(monkeypatch):
    monkeypatch.setenv("ASSISTANT_NAME", "A" * 24)
    assert brand.name() == "A" * 24
    monkeypatch.setenv("ASSISTANT_NAME", "Jarvis")
    monkeypatch.setenv("ASSISTANT_WAKE_ALIASES", "Járvis, .*, a|b, ,Jair")
    assert chama("jair, liga a luz") and not chama("liga a luz") and not chama("a")


def test_tira_o_vocativo(monkeypatch):
    assert brand.strip_vocative("Bruninha, volume em 40") == "volume em 40"
    assert brand.strip_vocative("sim, Bruninha.") == "sim."
    assert brand.strip_vocative("a Bruna chegou") == "a Bruna chegou"
