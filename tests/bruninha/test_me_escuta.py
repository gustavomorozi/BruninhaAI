""" "Bruninha, me escuta": responde "Pode falar." na hora, e a tela espera sem o nome."""

import pytest

from ultron.server import ultron_brain as cerebro


@pytest.mark.parametrize(
    "frase",
    ["me escuta", "Me escuta aqui.", "me ouve", "escuta só", "fica me ouvindo", "presta atenção"],
)
def test_abre_a_escuta(frase):
    assert cerebro._instant("t", frase) == "Pode falar."


@pytest.mark.parametrize(
    "frase",
    ["você me ouve", "me escuta e liga a tv", "escuta essa música", "desliga a escuta", "para de ouvir"],
)
def test_o_resto_segue_o_caminho_normal(frase):
    assert cerebro._instant("t", frase) != "Pode falar."
