"""O reator: laco sem emenda, borda limpa e lugar do texto."""

from __future__ import annotations

import pytest

pytest.importorskip("PIL")
from PIL import ImageChops, ImageStat  # noqa: E402

from ultron import reactor  # noqa: E402

N = 130
ESTADOS = ("hearing", "thinking", "speaking")


def _dif(a, b) -> float:
    d = ImageChops.difference(a.convert("RGB"), b.convert("RGB"))
    return sum(ImageStat.Stat(d).mean)


@pytest.mark.parametrize("estado", ESTADOS)
def test_laco_sem_emenda(estado):
    q = reactor.quadros(estado, N)
    assert len(q) == 48 and q[0].size == (N, N)
    passos = [_dif(q[i], q[i + 1]) for i in range(47)]
    assert 0 < _dif(q[-1], q[0]) <= max(passos) * 1.1


def test_estados_diferentes():
    a, b, c = (reactor.quadros(e, N)[12] for e in ESTADOS)
    assert min(_dif(a, b), _dif(b, c), _dif(a, c)) > 1


def test_borda_sem_meio_tom_e_fundo_opaco():
    alfa = reactor.quadros("speaking", N)[5].getchannel("A")
    assert {v for _, v in alfa.getcolors()} == {0, 255}
    assert alfa.getpixel((N // 2, N // 2)) == 255 and alfa.getpixel((0, 0)) == 0


def test_follow_e_o_mesmo_que_ouvindo():
    assert _dif(reactor.quadros("follow", N)[3], reactor.quadros("hearing", N)[3]) == 0


def test_faixa_do_texto_fica_escura():
    for q in reactor.quadros("starting", N)[::8]:
        faixa = q.convert("L").crop((N // 3, int(N * 0.82), N * 2 // 3, int(N * 0.9)))
        assert ImageStat.Stat(faixa).mean[0] < 50


def test_apagado_e_discreto():
    cinza, mascara = reactor.apagado(N)
    aceso = reactor.quadros("hearing", N)[12].convert("L")
    apagado = reactor.colorir(cinza, "#2f9bff").convert("L")
    assert cinza.size == mascara.size == (N, N)
    assert ImageStat.Stat(apagado).mean[0] < 0.35 * ImageStat.Stat(aceso).mean[0]


def test_tabela_vai_do_preto_a_cor_e_ao_branco():
    t = reactor.tabela(0x5F)
    assert (t[0], t[reactor.COR_CHEIA], t[255]) == (0, 0x5F, 255)
