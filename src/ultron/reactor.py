"""O nucleo de energia da assistente: aneis, laminas em volta e um orbe de linhas.

Desenho proprio. A animacao e montada em tons de cinza, so com Pillow, e colorida no fim;
o papel de parede repete o fundo da tela dela e usa numpy:

    quadros("hearing", 520, "#2f9bff")  # 48 quadros RGBA, laco sem emenda
    papel("#2f9bff", 2736, 1824)        # o papel de parede, sem o orbe

A borda do disco nao tem meio-tom na transparencia: a janela do Windows usa uma cor
transparente, e pixel misturado com ela apareceria como uma franja.
"""

from __future__ import annotations

import math
import random
from functools import lru_cache

from PIL import Image, ImageChops, ImageDraw, ImageFilter

# Onde a cena fica na tela. A janela da animacao usa as mesmas medidas.
CENTRO_X = 0.5  # fracao da LARGURA
CENTRO_Y = 0.445  # fracao da ALTURA: o centro dos aneis na tela da assistente
RAIO = 0.27  # do anel de fora, fracao da ALTURA
DIAMETRO = 0.387  # onde fica a animacao, fracao da ALTURA

# raio, largura, traco, espaco e opacidade: os <circle> de .jv-rings
_ANEIS = (
    (192, 9, 1.4, 5.3, 0.55),
    (192, 16, 2.5, 98, 1.0),
    (172, 2.5, 290, 70, 1.0),
    (156, 7, 38, 13, 0.3),
    (140, 1.5, 210, 230, 1.0),
    (124, 3, 60, 120, 0.8),
    (112, 1, 9999, 0, 0.5),
)
_FORCA_ANEIS = 0.22

QUADROS = 48
LAMINAS = 12
COR_CHEIA = 160  # cinza em que a cor esta pura; dai ate 255 ela vai para o branco
CINZA = "#8d96a3"  # iniciando ou com o microfone desligado

_GOMOS = 6  # o orbe se repete a cada 60 graus: girar um gomo fecha o laco
_ORBE = 0.46  # raios como fracao do raio do disco
_LAMINA = (0.655, 0.835)

# estado: (passos das laminas por laco, giros do orbe em gomos, piso de brilho)
_RITMO = {
    "idle": (1, 1, 0.45),
    "hearing": (1, 1, 0.80),
    "thinking": (-3, 2, 0.62),
    "speaking": (2, 1, 0.85),
}


def tabela(canal: int) -> list[int]:
    """Cinza -> um canal: preto, cor pura em COR_CHEIA, branco em 255."""
    saida = []
    for v in range(256):
        if v <= COR_CHEIA:
            saida.append(round(canal * (v / COR_CHEIA) ** 2))
        else:
            t = (v - COR_CHEIA) / (255 - COR_CHEIA)
            saida.append(round(canal + (255 - canal) * t))
    return saida


def colorir(cinza: Image.Image, cor: str) -> Image.Image:
    """A imagem "L" na *cor* ("#rrggbb")."""
    canais = (cinza.point(tabela(int(cor[i : i + 2], 16))) for i in (1, 3, 5))
    return Image.merge("RGB", tuple(canais))


def quadros(
    estado: str, tamanho: int, cor: str = "#2f9bff", faixa: bool = False
) -> list[Image.Image]:
    """O laco de um estado. *faixa* escurece o lugar do texto, a 86% da altura."""
    estado = {"follow": "hearing", "error": "idle"}.get(estado, estado)
    if estado in ("starting", "paused"):
        cor, faixa, estado = CINZA, faixa or estado == "starting", "idle"
    passo, giro, piso = _RITMO[estado]
    pecas = _pecas(tamanho)
    c = tamanho / 2
    tabelas = [tabela(int(cor[i : i + 2], 16)) for i in (1, 3, 5)]
    saida = []
    for i in range(QUADROS):
        f = i / QUADROS
        forca = _pulso(estado, f)
        img = pecas["fundo"].copy()

        laminas = pecas["laminas"][i * passo % QUADROS]
        if estado == "thinking":  # uma luz corre a roda
            luz = pecas["cometa"][i].resize(img.size, Image.Resampling.BILINEAR)
            laminas = ImageChops.multiply(laminas, luz)
        else:
            laminas = laminas.point(_ganho(piso + (1 - piso) * forca))
        img = ImageChops.add(img, laminas)

        for raio, brilho in _ondas(estado, f, forca):
            _anel(img, c, raio * c, brilho, max(1, tamanho // 170))

        # O brilho e o orbe ficam no miolo: so esse quadrado e refeito.
        lado = pecas["brilho"].width
        x = (tamanho - lado) // 2
        caixa = (x, x, x + lado, x + lado)
        miolo = ImageChops.add(
            img.crop(caixa), pecas["brilho"].point(_ganho(0.45 + 0.55 * forca))
        )
        orbe = pecas["orbe"][i * giro % QUADROS]
        d = 2 * round(_ORBE * c * (0.80 + 0.20 * forca))
        orbe = orbe.resize((d, d), Image.Resampling.BILINEAR, reducing_gap=1.0)
        cheio = Image.new("L", (lado, lado))
        cheio.paste(orbe, ((lado - d) // 2, (lado - d) // 2))
        img.paste(ImageChops.add(miolo, cheio), caixa)

        if faixa:
            img = ImageChops.multiply(img, pecas["faixa"])
        saida.append(
            Image.merge("RGBA", (*(img.point(t) for t in tabelas), pecas["mascara"]))
        )
    return saida


def papel(cor: str, largura: int, altura: int) -> Image.Image:
    """O papel de parede: o fundo da tela da assistente, com a grade e os aneis, sem o orbe.

    As medidas e as cores sao as do CSS da tela (UltronPage.tsx: .jv, .jv-grid, .jv-rings).
    O meio fica vazio: a animacao aparece ali quando alguem chama.
    """
    import numpy as np  # so aqui: o resto do modulo vive sem ele

    f32 = np.float32
    tom = np.array([int(cor[i : i + 2], 16) for i in (1, 3, 5)], f32)
    y, x = np.mgrid[:altura, :largura].astype(f32) + f32(0.5)
    u, v = x / largura, y / altura

    # O degrade: elipse ate o canto mais longe, como o radial-gradient do navegador.
    d = np.hypot((u - 0.5) / 0.5, (v - 0.45) / 0.55) / f32(math.sqrt(2))
    centro = tom * f32(0.14) + np.array([0x16, 0x06, 0x20], f32) * f32(0.86)
    fundo = np.array([0x07, 0x03, 0x0A], f32)
    perto = np.clip(d / 0.55, 0, 1)[..., None]
    longe = np.clip((d - 0.55) / 0.45, 0, 1)[..., None]
    img = (centro * (1 - perto) + fundo * perto) * (1 - longe)

    # A grade, que some para as beiradas.
    k = altura / 912
    passo, traco = 56 * k, max(1, round(k))
    linha = 1 - (1 - 0.06 * ((x - 0.5) % passo < traco)) * (1 - 0.06 * ((y - 0.5) % passo < traco))
    d = np.hypot(u - 0.5, v - 0.5) * f32(math.sqrt(2))
    linha = (linha * np.clip((0.75 - d) / 0.5, 0, 1))[..., None]
    img = img * (1 - linha) + tom * linha

    # Os aneis, desenhados grandes e reduzidos: as bordas saem lisas.
    lado = 2 * round(RAIO * altura) + 8
    e = 3 * RAIO * altura / 200  # uma unidade do desenho de 400 x 400
    c = 3 * lado / 2
    soma = np.zeros((lado, lado), f32)
    for raio, largo, cheio, vazio, forca in _ANEIS:
        um = Image.new("L", (3 * lado, 3 * lado))
        lapis = ImageDraw.Draw(um)
        fora = (raio + largo / 2) * e
        caixa = (c - fora, c - fora, c + fora, c + fora)
        onde, volta = 0.0, 2 * math.pi * raio
        while onde < volta:
            fim = min(onde + cheio, volta)
            lapis.arc(caixa, onde / raio * 180 / math.pi, fim / raio * 180 / math.pi,
                      fill=255, width=max(1, round(largo * e)))
            onde += cheio + vazio
        um = np.asarray(um.resize((lado, lado), Image.Resampling.BOX), f32) * f32(forca / 255)
        soma = 1 - (1 - soma) * (1 - um)
    x0, y0 = round(CENTRO_X * largura - lado / 2), round(CENTRO_Y * altura - lado / 2)
    e0, t0 = max(0, x0), max(0, y0)
    e1, t1 = min(largura, x0 + lado), min(altura, y0 + lado)
    anel = (soma[t0 - y0 : t1 - y0, e0 - x0 : e1 - x0] * f32(_FORCA_ANEIS))[..., None]
    img[t0:t1, e0:e1] = img[t0:t1, e0:e1] * (1 - anel) + tom * anel

    g = np.random.default_rng(3)  # um grao leve: sem ele o degrade vira faixas
    grao = g.random((altura, largura, 1), f32) - g.random((altura, largura, 1), f32)
    return Image.fromarray(np.clip(img + 0.5 + grao * f32(0.8), 0, 255).astype(np.uint8))


def apagado(tamanho: int) -> tuple[Image.Image, Image.Image]:
    """O reator desligado, em cinza, e a mascara do disco (as duas em "L")."""
    s = 3
    g = tamanho * s
    c = g / 2
    img = _radial(tamanho, 48, 22).resize((g, g), Image.Resampling.BICUBIC)
    d = ImageDraw.Draw(img)
    fio = max(s, round(g / 330))
    for k in range(LAMINAS):
        d.polygon(_lamina(c, k), fill=52, outline=112, width=fio)
    _tracos(d, c, 80, fio)
    for raio, v in ((0.985, 125), (0.885, 80), (0.60, 104), (0.55, 72)):
        _anel(img, c, raio * c, v, fio)
    # O orbe parado, so um sinal dele.
    orbe = _orbe(round(_ORBE * g), 0).point(_ganho(0.55))
    x = round(c - orbe.width / 2)
    caixa = (x, x, x + orbe.width, x + orbe.width)
    img.paste(ImageChops.lighter(img.crop(caixa), orbe), caixa)
    mascara = Image.new("L", (g, g))
    ImageDraw.Draw(mascara).ellipse((s, s, g - s - 1, g - s - 1), fill=255)
    menor = (tamanho, tamanho)
    suave = Image.Resampling.LANCZOS
    return img.resize(menor, suave), mascara.resize(menor, suave)


def _pulso(estado: str, f: float) -> float:
    """O brilho no instante *f* do laco, de 0 a 1. So frequencias inteiras."""
    a = 2 * math.pi * f
    if estado == "speaking":  # irregular, como fala
        v = math.sin(3 * a) + 0.7 * math.sin(5 * a + 1) + 0.5 * math.sin(8 * a + 2)
        return min(1.0, max(0.0, 0.5 + 0.33 * v))
    vezes = {"idle": 1, "hearing": 2, "thinking": 3}[estado]
    return 0.5 - 0.5 * math.cos(vezes * a)


def _ondas(estado: str, f: float, forca: float) -> list[tuple[float, int]]:
    """Aneis que correm: para dentro ao ouvir, para fora ao falar. (raio, cinza)"""
    if estado == "hearing":
        fases = [(f + k / 2) % 1 for k in range(2)]
        return [(0.60 - 0.36 * p, round(150 * math.sin(math.pi * p))) for p in fases]
    if estado == "speaking":
        fases = [(2 * f + k / 3) % 1 for k in range(3)]
        topo = 110 + 90 * forca
        return [(0.24 + 0.36 * p, round(topo * math.sin(math.pi * p))) for p in fases]
    return []


@lru_cache(maxsize=1)
def _pecas(n: int) -> dict:
    """O que se repete entre os quadros e entre os estados, para um tamanho."""
    s = 2
    g = n * s
    c = g / 2
    menor, suave = (n, n), Image.Resampling.LANCZOS

    fundo = _radial(n, 92, 40).resize((g, g), Image.Resampling.BICUBIC)
    d = ImageDraw.Draw(fundo)
    fio = max(s, round(g / 260))
    _tracos(d, c, 120, fio)
    for raio, v, w in ((0.885, 118, 1), (0.60, 190, 2), (0.55, 120, 1)):
        _anel(fundo, c, raio * c, v, fio * w)
    _anel(fundo, c, 0.985 * c, 175, fio * 2)
    fundo = fundo.resize(menor, suave)

    roda = Image.new("L", (g, g))
    d = ImageDraw.Draw(roda)
    for k in range(LAMINAS):
        d.polygon(_lamina(c, k), fill=105, outline=170, width=fio)
    roda = roda.resize(menor, suave)
    halo = roda.filter(ImageFilter.GaussianBlur(n / 45)).point(_ganho(0.55))
    roda = ImageChops.add(roda, halo)
    grau = 360 / LAMINAS / QUADROS
    bil = Image.Resampling.BILINEAR

    # Um cometa: claro na cabeca, apagando atras dela.
    m = max(16, n // 4)  # e so uma sombra suave: pequena basta
    cometa = Image.new("L", (m, m))
    d = ImageDraw.Draw(cometa)
    for k in range(180):
        d.pieslice((-m, -m, 2 * m, 2 * m), 2 * k, 2 * k + 3, fill=_cauda(k / 180))
    cometa = cometa.filter(ImageFilter.GaussianBlur(m / 60))

    lado = 2 * round(0.60 * n / 2)
    brilho = _radial(lado, 175, 0, 2.2)
    faixa = Image.new("L", (n, n), 255)
    y, alto, largo = 0.86 * n, 0.075 * n, 0.33 * n
    caixa = (n / 2 - largo, y - alto, n / 2 + largo, y + alto)
    ImageDraw.Draw(faixa).rounded_rectangle(caixa, alto, fill=70)
    mascara = Image.new("L", (g, g))
    ImageDraw.Draw(mascara).ellipse((s, s, g - s - 1, g - s - 1), fill=255)
    return {
        "fundo": fundo,
        "laminas": [roda.rotate(-grau * i, bil) for i in range(QUADROS)],
        "cometa": [cometa.rotate(-360 * i / QUADROS) for i in range(QUADROS)],
        "orbe": [_orbe(round(_ORBE * n * 1.5), i / QUADROS) for i in range(QUADROS)],
        "brilho": brilho,
        "faixa": faixa.filter(ImageFilter.GaussianBlur(n / 50)),
        "mascara": mascara.resize(menor, suave).point([0] * 128 + [255] * 128),
    }


def _cauda(t: float) -> int:
    return round(70 + 185 * t**3)


def _ganho(k: float) -> list[int]:
    return [min(255, round(v * k)) for v in range(256)]


def _radial(n: int, centro: int, borda: int, curva: float = 1.0) -> Image.Image:
    """Disco de luz: *centro* no meio, *borda* na beirada."""
    # radial_gradient do Pillow: 0 no meio, 255 a 128 px dele.
    g = Image.radial_gradient("L").resize((n, n), Image.Resampling.BICUBIC)
    return g.point(
        [round(borda + (centro - borda) * (1 - v / 255) ** curva) for v in range(256)]
    )


def _anel(img: Image.Image, c: float, r: float, v: int, w: int) -> None:
    """Soma um anel fino, sem apagar o que ja e mais claro."""
    if v <= 0:
        return
    x = max(0, math.floor(c - r))
    caixa = (x, x, img.width - x, img.height - x)
    parte = img.crop(caixa)
    m = Image.new("L", parte.size)
    k0, k1 = c - r - x, c + r - x
    ImageDraw.Draw(m).ellipse((k0, k0, k1, k1), outline=v, width=w)
    img.paste(ImageChops.lighter(parte, m), caixa)


def _tracos(d: ImageDraw.ImageDraw, c: float, v: int, w: int) -> None:
    for k in range(72):
        a = math.radians(5 * k)
        r0, r1 = (0.905 if k % 6 else 0.89) * c, 0.945 * c
        x, y = math.cos(a), math.sin(a)
        d.line((c + x * r0, c + y * r0, c + x * r1, c + y * r1), fill=v, width=w)


def _lamina(c: float, k: int) -> list[tuple[float, float]]:
    """Uma lamina curva e inclinada, como a de um obturador."""
    vao = 360 / LAMINAS
    r0, r1 = _LAMINA
    fora = [(r1, vao * (0.30 + 0.72 * t / 8)) for t in range(9)]
    dentro = [(r0, vao * (0.72 - 0.66 * t / 8)) for t in range(9)]
    pontos = []
    for r, a in fora + dentro:
        g = math.radians(a + vao * k)
        pontos.append((c + r * c * math.cos(g), c + r * c * math.sin(g)))
    return pontos


@lru_cache(maxsize=1)
def _malha() -> tuple[list, list]:
    """Nos e fios do orbe: um gomo sorteado (semente fixa), repetido em volta."""
    rnd = random.Random(11)
    gomo = []
    for k in range(17):
        y = 1 - 2 * (k + 0.5) / 17
        gomo.append(
            (y, rnd.random() * 2 * math.pi / _GOMOS, 0.86 + 0.14 * rnd.random())
        )
    for _ in range(4):
        gomo.append((rnd.uniform(-0.8, 0.8), rnd.random(), 0.45))
    nos = []
    for y, a, r in gomo:
        q = math.sqrt(1 - y * y)
        for g in range(_GOMOS):
            b = a + 2 * math.pi * g / _GOMOS
            nos.append((r * q * math.cos(b), r * y, r * q * math.sin(b)))
    fios = set()
    for i, p in enumerate(nos):
        perto = sorted((math.dist(p, o), j) for j, o in enumerate(nos) if j != i)
        fios.update((min(i, j), max(i, j)) for _, j in perto[:4])
    return nos, sorted(fios)


def _orbe(n: int, f: float) -> Image.Image:
    """O orbe de linhas em *n* pixels, no instante *f* de um gomo."""
    nos, fios = _malha()
    img = Image.new("L", (n, n))
    d = ImageDraw.Draw(img)
    a = 2 * math.pi / _GOMOS * f
    ca, sa, ci, si = math.cos(a), math.sin(a), math.cos(0.42), math.sin(0.42)
    c, raio = n / 2, n * 0.42
    pontos = []
    for x, y, z in nos:
        x, z = x * ca + z * sa, z * ca - x * sa
        y, z = y * ci - z * si, y * si + z * ci
        p = 3.2 / (3.2 - z)
        pontos.append((c + x * raio * p, c + y * raio * p, z))
    w = max(1, round(n / 170))
    frente = sorted((pontos[i][2] + pontos[j][2], i, j) for i, j in fios)
    for z, i, j in frente:
        v = round(88 + 46 * (z / 2 + 1))
        d.line((*pontos[i][:2], *pontos[j][:2]), fill=v, width=w)
    for x, y, z in pontos:
        r = w * (1.0 + 0.7 * (z + 1))
        d.ellipse((x - r, y - r, x + r, y + r), fill=round(140 + 57 * (z + 1)))
    return img
