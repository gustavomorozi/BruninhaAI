"""Papel de parede na cor da assistente, com o Windows simulado."""

from __future__ import annotations

import json

import pytest

pytest.importorskip("PIL")
from PIL import Image  # noqa: E402

from ultron import papel, reactor  # noqa: E402

AZUL, ROSA = "#2f9bff", "#ff5fb0"


@pytest.fixture
def win(monkeypatch, tmp_path):
    """Um Windows de mentira: registro em dict e a lista de papeis aplicados."""
    original = tmp_path / "ferias.jpg"
    Image.new("RGB", (8, 8), "red").save(original)
    reg = {
        "WallPaper": str(original),
        "WallpaperStyle": "6",
        "TileWallpaper": "0",
        "EnabledState": 1,
    }
    aplicados: list[str] = []

    def definir(imagem):
        aplicados.append(imagem)
        reg["WallPaper"] = imagem
        return True

    monkeypatch.setenv("ASSISTANT_WALLPAPER", "1")
    monkeypatch.setenv("ASSISTANT_WALLPAPER_DIR", str(tmp_path / "papel"))
    monkeypatch.setattr(papel, "_tem_tela", lambda: True)
    monkeypatch.setattr(papel, "_tamanho_da_tela", lambda: (300, 200))
    monkeypatch.setattr(papel, "_ler", lambda chave, nome: reg.get(nome))
    monkeypatch.setattr(
        papel, "_gravar", lambda chave, nome, valor: reg.update({nome: valor})
    )
    monkeypatch.setattr(papel, "_definir", definir)
    return reg, aplicados, original, tmp_path / "papel"


@pytest.mark.parametrize("valor", ["", "0", "nao"])
def test_desligado_nao_faz_nada(win, monkeypatch, valor):
    monkeypatch.setenv("ASSISTANT_WALLPAPER", valor)
    monkeypatch.setattr(papel.brand, "_from_file", lambda key: "")
    assert papel.aplicar_papel(AZUL) is False
    assert win[1] == [] and not win[3].exists()


def test_aplica_e_desliga_os_destaques(win):
    reg, aplicados, _, onde = win
    assert papel.aplicar_papel(ROSA.upper()) is True
    (feito,) = onde.glob("papel-ff5fb0-300x200-*.jpg")
    assert aplicados == [str(feito)]
    assert (reg["WallpaperStyle"], reg["EnabledState"]) == ("10", 0)


def test_guarda_o_anterior_uma_vez_e_restaura(win):
    reg, aplicados, original, onde = win
    papel.aplicar_papel(AZUL)
    papel.aplicar_papel(ROSA)
    assert json.loads((onde / "anterior.json").read_text("utf-8"))["imagem"] == str(
        original
    )
    assert papel.restaurar_papel() is True
    assert aplicados[-1] == str(original)
    assert (reg["WallpaperStyle"], reg["EnabledState"]) == ("6", 1)
    assert papel.restaurar_papel() is False  # nada mais a restaurar


def test_restaura_da_copia_se_o_original_sumiu(win):
    _, aplicados, original, onde = win
    papel.aplicar_papel(AZUL)
    original.unlink()
    assert papel.restaurar_papel() is True
    assert aplicados[-1] == str(onde / "anterior.jpg")


def test_reaproveita_a_imagem(win, monkeypatch):
    papel.aplicar_papel(AZUL)
    monkeypatch.setattr(reactor, "papel", lambda *a: pytest.fail("gerou de novo"))
    assert papel.aplicar_papel(AZUL) is True


@pytest.mark.parametrize(
    "cor", ["", "azul", "#fff", "#12345g", "../../x", "#2f9bff\n", None]
)
def test_cor_invalida_nao_troca(win, cor):
    assert papel.aplicar_papel(cor) is False
    assert win[1] == []


def test_erro_do_windows_nao_vaza(win, monkeypatch):
    def quebra(imagem):
        raise OSError("sem tela")

    monkeypatch.setattr(papel, "_definir", quebra)
    assert papel.aplicar_papel(AZUL) is False


def test_cache_tem_limite(win, monkeypatch):
    monkeypatch.setattr(papel, "_MAX_CACHE", 2)
    for cor in ("#111111", "#222222", "#333333"):
        papel.aplicar_papel(cor)
    assert len(list(win[3].glob("papel-*.jpg"))) == 2


@pytest.mark.parametrize("tela", [(900, 600), (1280, 720), (1280, 800), (1680, 720)])
def test_circulo_fica_nas_medidas_exportadas(tmp_path, tela):
    larg, alt = tela
    im = Image.open(papel.gerar(ROSA, tela, tmp_path)).convert("RGB")
    assert im.size == tela
    cx, cy = reactor.CENTRO_X * larg, reactor.CENTRO_Y * alt
    cinza = im.convert("L")
    r = reactor.RAIO * alt

    def brilho(a, b):
        import math

        pontos = [
            cinza.getpixel((round(cx + d * math.cos(g)), round(cy + d * math.sin(g))))
            for d in (a * r + (b - a) * r * i / 9 for i in range(10))
            for g in (math.radians(k) for k in range(0, 360, 2))
        ]
        return sum(pontos) / len(pontos)

    # Os aneis aparecem na medida exportada; fora deles so ha o fundo, que escurece.
    assert brilho(0.55, 1.0) > 1.15 * brilho(1.03, 1.15)
    # O meio fica vazio e discreto: o orbe so aparece ali quando alguem chama.
    q = 0.35 * r  # dentro do anel menor (0,56 do raio)
    meio = im.crop((round(cx - q), round(cy - q), round(cx + q), round(cy + q)))
    assert max(alto for _, alto in meio.getextrema()) < 90
    # Lado dos icones quase preto.
    assert max(im.resize((20, 10)).getpixel((1, 5))) < 25


def test_arte_nova_nao_reaproveita_a_imagem_velha(win, monkeypatch, tmp_path):
    papel.aplicar_papel(AZUL)
    nova = tmp_path / "arte.py"
    nova.write_text("outra")
    monkeypatch.setattr(reactor, "__file__", str(nova))
    papel.aplicar_papel(AZUL)
    assert win[1][0] != win[1][1]
