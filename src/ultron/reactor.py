"""O nucleo de energia da assistente: aneis, laminas em volta e um orbe de linhas.

Desenho proprio. A animacao e montada em tons de cinza, so com Pillow, e colorida no fim;
o papel de parede vem das camadas de ``papel_reator`` (render proprio) e usa numpy:

    quadros("hearing", 520, "#2f9bff")  # 48 quadros RGBA, laco sem emenda
    papel("#2f9bff", 2736, 1824)        # o papel de parede, com o reator adormecido

A borda do disco nao tem meio-tom na transparencia: a janela do Windows usa uma cor
transparente, e pixel misturado com ela apareceria como uma franja.
"""

from __future__ import annotations

import math
import random
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

# Onde a cena fica na tela. A janela da animacao usa as mesmas medidas.
CENTRO_X = 0.675  # fracao da LARGURA
CENTRO_Y = 0.4945  # fracao da ALTURA
RAIO = 0.355  # do corpo do reator, fracao da ALTURA
DIAMETRO = 520 / 1824  # do miolo, onde fica a animacao, fracao da ALTURA

_CAMADAS = Path(__file__).with_name("papel_reator")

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
    """O papel de parede inteiro: o reator de cobre, adormecido, com a luz na *cor*.

    As camadas de ``papel_reator`` sao luz e metal separados: a cor entra so na luz.
    """
    import numpy as np  # so aqui: o resto do modulo vive sem ele

    f32 = np.float32
    esc = altura / 1824
    tam = 2 * round(520 * esc / 2)  # o miolo
    lado = 2 * round(1440 * esc / 2)  # o corpo inteiro
    x0 = round(CENTRO_X * largura - tam / 2)
    y0 = round(CENTRO_Y * altura - tam / 2)
    cx, cy = x0 + tam // 2, y0 + tam // 2

    def abrir(nome: str, n: int, modo: str = "L"):
        with Image.open(_CAMADAS / nome) as im:
            im = im.convert(modo)
            if im.height != n:
                im = im.resize((im.width * n // im.height, n), Image.Resampling.LANCZOS)
            return np.asarray(im)

    def colar(a):
        """O quadrado *a* centrado no reator, numa tela preta."""
        alvo = np.zeros((altura, largura) + a.shape[2:], f32)
        m = a.shape[0] // 2
        t, b = max(cy - m, 0), min(cy + m, altura)
        e, d = max(cx - m, 0), min(cx + m, largura)
        alvo[t:b, e:d] = a[t - cy + m : b - cy + m, e - cx + m : d - cx + m]
        return alvo

    def suave(a: float, b: float, v):
        t = np.clip((v - a) / (b - a), 0, 1)
        return t * t * (3 - 2 * t)

    def linear(v):
        return np.where(v <= 0.04045, v / 12.92, ((v + 0.055) / 1.055) ** 2.4)

    def srgb(v):
        v = np.clip(v, 0, 1)
        alto = 1.055 * np.maximum(v, 1e-7) ** (1 / 2.4) - 0.055
        return np.where(v <= 0.0031308, v * 12.92, alto)

    tom = linear(np.array([int(cor[i : i + 2], 16) for i in (1, 3, 5)]) / 255) ** 1.12
    tom = tom / (tom @ [0.2126, 0.7152, 0.0722] + 1e-6) ** 0.35 * 0.95

    def luz(e):
        """Luz branca -> luz na cor pedida, que estoura para o branco."""
        e = np.maximum(e, 0)
        pico = e.max(-1, keepdims=True)
        forca = e * (tom + 0.004).astype(f32) * f32(1.25) + f32(0.16) * e * pico**2
        return 1 - np.exp(-forca)

    def estudio(m):
        return 1 - np.exp(-np.maximum(m, 0) * f32(0.682))

    def camada_de_luz(nome: str):
        return (abrir(nome, lado, "RGB").astype(f32) / 255) ** 3 * f32(8)

    y, x = np.mgrid[:altura, :largura].astype(f32)
    r = np.hypot(x + f32(0.5) - cx, y + f32(0.5) - cy) / f32(esc)
    dentro = colar(abrir("solido.png", lado).astype(f32) / 255)

    # A luz do anel espalhada no ar; a esquerda, dos icones, fica quase preta.
    halo = colar(_halo(abrir("brilho.png", 180), altura)) * 0.15
    halo *= suave(-0.02, 0.42, x / largura)
    halo *= (1 - 0.86 * dentro) * suave(262, 330, r)

    anel = camada_de_luz("corpo_anel.jpg")
    # Adormecido, o gas brilha mais no meio do tubo do que nas beiradas.
    meio = np.minimum(anel.max(-1, keepdims=True) / 5.5, 1.15) ** 2
    anel *= f32(0.35) + f32(0.95) * meio
    e = colar(anel * f32(0.085) + camada_de_luz("corpo_interno.jpg") * f32(0.10))
    e += halo[..., None].astype(f32)
    metal = (abrir("corpo_estudio.jpg", lado, "RGB").astype(f32) / 255) ** 2 * f32(1.5)
    fundo = np.array([0.0007, 0.0009, 0.0014], f32) * (1 - dentro[..., None])
    img = srgb(1 - (1 - luz(e)) * (1 - estudio(colar(metal))) * (1 - fundo))
    g = np.random.default_rng(3)  # um grao leve: sem ele o degrade vira faixas
    grao = g.random((altura, largura, 1), f32) - g.random((altura, largura, 1), f32)
    img = np.clip(img * 255 + 0.5 + grao * 1.3, 0, 255).astype(np.uint8)

    # O miolo: a imagem traz a luz na metade esquerda e o metal na direita.
    par = abrir("dormindo.png", tam) / 255
    brilho = luz(8 * par[:, :tam, None] ** 3 * np.ones(3))
    brilho = linear(srgb(brilho))
    metal = estudio(1.5 * par[:, tam:, None] ** 2) * [0.97, 0.985, 1.03]
    miolo = (srgb(1 - (1 - brilho) * (1 - metal)) * 255 + 0.5).astype(np.uint8)
    y, x = np.mgrid[:tam, :tam]
    disco = np.hypot(x + 0.5 - tam / 2, y + 0.5 - tam / 2) * 520 / tam <= 257
    img[y0 : y0 + tam, x0 : x0 + tam][disco] = miolo[disco]
    return Image.fromarray(img)


def _halo(brilho, altura: int):
    """O brilho (1/8 do tamanho) desfocado em quatro larguras, em ponto flutuante."""
    import numpy as np

    def borrar(a, s: float):  # gaussiano por tres medias, sem degraus
        n = max(1, round((math.sqrt(4 * s * s + 1) - 1) / 2))
        for eixo in (0, 1):
            for _ in range(3):
                a = np.moveaxis(a, eixo, 0)
                z = np.zeros((n + 1,) + a.shape[1:], np.float32)
                c = np.cumsum(np.concatenate([z, a, z[1:]]), 0, dtype=np.float64)
                a = (c[2 * n + 1 :] - c[: -2 * n - 1]) / (2 * n + 1)
                a = np.moveaxis(a.astype(np.float32), 0, eixo)
        return a

    b = np.pad(brilho.astype(np.float32) / 255, (1600 - 720) // 8)
    pesos = ((0.55, 14), (0.60, 48), (0.85, 130), (0.6, 300))
    h = sum(p * borrar(b, s / 8) for p, s in pesos)
    lado = 2 * round(1600 * altura / 1824)
    grande = Image.fromarray(h.astype(np.float32))
    return np.asarray(grande.resize((lado, lado), Image.Resampling.BICUBIC))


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
