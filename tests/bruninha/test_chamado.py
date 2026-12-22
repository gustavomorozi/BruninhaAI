"""Foi com ela ou só perto dela? Frases como a transcrição as escreve."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from ultron import chamado
from ultron.chamado import dirigida_a_mim, tem_nome, variantes

# [nome, frase, pedido]; null = não é com ela. A tela lê o mesmo arquivo (chamado.test.ts).
CASOS = json.loads(Path(__file__).with_name("chamado_casos.json").read_text("utf-8"))


@pytest.mark.parametrize(("nome", "frase", "pedido"), CASOS)
def test_tabela(nome, frase, pedido):
    assert dirigida_a_mim(frase, nome) == ((False, "") if pedido is None else (True, pedido))


def test_apelidos():
    assert dirigida_a_mim("Bru, acende a luz", "Bruninha", ["Bru"]) == (True, "acende a luz")
    assert dirigida_a_mim("Bru, acende a luz", "Bruninha") == (False, "")


def test_variantes_de_transcricao():
    for ouvido in ("Bruninhas Brunninha Bruninia Bruniña Brunhinha Brunilha Bruniha Brunina Broninha "
                   "Pruninha Burninha Bruninja Bruninhaaa").split():
        assert tem_nome(f"{ouvido}, liga a luz", "Bruninha"), ouvido
    for outro in ("Bruna", "Bruno", "Brunão", "Bruninho", "Brunas", "brincadeira", "ninha"):
        assert not tem_nome(f"{outro}, liga a luz", "Bruninha"), outro
    assert variantes("Lia") == ["lia", "lya"]


@pytest.mark.parametrize("ouvido, certo", [
    ("Bruninda, acende a luz", "Bruninha, acende a luz"), ("Bru ninda, para", "Bruninha, para"),
    ("Bruninha, oi", "Bruninha, oi"), ("Bruna, acende a luz", "Bruna, acende a luz"), ("Bruninho, vem cá", "Bruninho, vem cá"),
    ("O cachorro latiu", "O cachorro latiu"), ("", "")])
def test_corrigir_so_o_que_soa_quase_igual(ouvido, certo):
    assert chamado.corrigir(ouvido, "Bruninha") == certo


def test_corrigir_nome_curto_nao_arrisca():
    assert chamado.corrigir("Lea, acende", "Lia") == "Lea, acende"


@pytest.mark.parametrize("ouvido, certo", [
    ("Bruninha, bruninha, Bruninha", "Bruninha"), ("Bruninha, liga o ar. Bruninha, liga o ar.", "Bruninha, liga o ar."),
    ("Bruninha apaga a luz Bruninha apaga a", "Bruninha apaga a luz"),
    ("Bruninha, liga o ar. Bruninha, apaga a luz.", "Bruninha, liga o ar. Bruninha, apaga a luz."),
    ("Que horas são, Bruninha?", "Que horas são, Bruninha?"), ("", "")])
def test_repeticao_vira_uma_vez(ouvido, certo):
    assert chamado.uma_vez(ouvido, "Bruninha") == certo
