"""A animação flutuante: cor, tamanho, transparência e fim junto com o programa."""

from __future__ import annotations

import pytest

pytest.importorskip("PIL")
from PIL import Image  # noqa: E402

from ultron import orbe  # noqa: E402


@pytest.fixture(scope="module")
def quadros():
    return orbe.Frames()


def test_tres_estados_leves_e_sem_emenda(quadros):
    from PIL import ImageChops, ImageStat

    assert sum(p.stat().st_size for p in orbe.HERE.glob("*.zip")) < 10_000_000
    dif = lambda a, b: sum(ImageStat.Stat(ImageChops.difference(a, b)).mean)  # noqa: E731
    for nome in orbe.STATES:
        n = len(quadros.data[nome])
        assert n == 90
        passos = [dif(quadros.picture(nome, i), quadros.picture(nome, i + 1)) for i in range(0, n - 1, 11)]
        assert dif(quadros.picture(nome, n - 1), quadros.picture(nome, 0)) < 1.6 * max(passos)


@pytest.mark.parametrize("cor", ["#ff0000", "#ff5fb0", "#22cc44", "#2f9bff"])
def test_cor_escolhida_com_o_centro_branco(cor):
    alvo = tuple(int(cor[i : i + 2], 16) for i in (1, 3, 5))
    amostra = Image.new("RGB", (3, 1))
    amostra.putdata([orbe.DRAWN, (255, 255, 255), (0, 0, 0)])
    matriz = orbe.tint(cor)
    saida = amostra.convert("RGB", matriz) if matriz else amostra
    for visto, certo in zip((saida.getpixel((i, 0)) for i in range(3)), (alvo, (255,) * 3, (0,) * 3), strict=True):
        assert all(abs(a - b) <= 1 for a, b in zip(visto, certo, strict=True))


def test_quadro_para_o_windows(quadros):
    quadros.setup(200, "#ff0000")
    im = quadros.picture("hearing", 5)
    cru = quadros.pixels(im)
    assert len(cru) == 200 * 200 * 4 and cru[:4] == b"\0\0\0\0"  # canto transparente
    centro = cru[(100 * 200 + 98) * 4 :][:4]
    assert min(centro) > 200
    cor = [cru[i : i + 4] for i in range(0, len(cru), 4)]
    assert all(max(p[:3]) <= p[3] for p in cor if p[3])  # cor pré-multiplicada
    assert len(quadros.pixels(im, 0.4)) == len(cru)
    assert quadros.pixels(im, text="Iniciando...\nabrindo o microfone") != cru


def test_surge_e_some():
    assert orbe.grow(0, True) <= 0.02 and orbe.grow(1, True) == orbe.grow(1, False) == 1
    assert orbe.grow(0.2, False) < orbe.grow(0.8, False)


def test_texto_quebra_em_linhas(quadros):
    texto = orbe.wrap("uma frase bem comprida para caber numa linha", quadros.font, 90)
    assert "\n" in texto and all(quadros.font.getlength(x) <= 90 for x in texto.split("\n"))


def test_pedidos_ruins_nao_derrubam():
    w = orbe.Wishes()
    w.listen(['{"state": "hearing"}', "lixo", "3", '{"size": 100}'])
    assert w.now["state"] == "hearing" and w.now["size"] == 100 and w.closed


def test_aparece_troca_de_estado_some_e_fecha(quadros):
    w, feito = orbe.Wishes(), []

    class Vidro:
        def pump(self):
            pass

        def resize(self, tamanho):
            feito.append(tamanho)

        def draw(self, cru, x, y, alfa):
            feito.append("quadro")
            n = feito.count("quadro")
            if n == 8:
                w.listen_one(state="speaking", color="#ff0000")
            elif n == 14:
                w.listen_one(state="hide")

        def show(self):
            feito.append("mostra")

        def hide(self):
            feito.append("some")
            w.closed = True

    w.listen_one = lambda **k: setattr(w, "now", {**w.now, **k})
    w.listen_one(state="boot", text="Iniciando\nligando o servidor", size=64, x=5, y=6)
    orbe.play(w, quadros, Vidro())
    assert feito[:3] == [64, "quadro", "mostra"] and feito[-1] == "some"
    assert feito.count("mostra") == 1 and feito.count(64) == 2  # a cor nova refaz a janela


def test_iniciando_nao_ocupa_o_processador():
    quadros_boot, prioridade_boot = orbe.pace("boot")
    quadros_fala, prioridade_fala = orbe.pace("speaking")
    assert quadros_boot * 4 <= quadros_fala
    assert (prioridade_boot, prioridade_fala) == (0x4000, 0x8000)
