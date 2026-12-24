"""Desenha o ícone do app: uma esfera de rede, como a da tela, nas cores prontas. Só gera os XML de res/.

python android/ci/icone.py [previa.png]   (a prévia precisa do Pillow)
"""
import math
import random
import re
import sys
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
TEMA = (RES.parent / "java/ai/bruninha/app/ui/Tema.kt").read_text(encoding="utf8")
PADRAO = re.search(r'COR_PADRAO = "(#\w{6})"', TEMA)[1]
# As mesmas de Tema.kt, para não haver duas listas.
CORES = {n: c or PADRAO for n, c in re.findall(r'"(\w+)" to (?:"(#\w{6})"|COR_PADRAO)', TEMA.split("val CORES", 1)[1].split("\n)", 1)[0])}
C, R = 54, 24  # centro e raio, na grade de 108 do ícone adaptativo


def mistura(a, b, t):
    x, y = (int(a[1:], 16), int(b[1:], 16))
    return "#%06X" % sum(round((x >> s & 255) * (1 - t) + (y >> s & 255) * t) << s for s in (16, 8, 0))


def esfera():
    """Icosaedro dividido uma vez, um pouco torto para parecer vivo: (linhas de trás, do meio, da frente, nós)."""
    f = (1 + 5 ** 0.5) / 2
    v = [(-1, f, 0), (1, f, 0), (-1, -f, 0), (1, -f, 0), (0, -1, f), (0, 1, f), (0, -1, -f), (0, 1, -f), (f, 0, -1), (f, 0, 1), (-f, 0, -1), (-f, 0, 1)]
    faces = [(0, 11, 5), (0, 5, 1), (0, 1, 7), (0, 7, 10), (0, 10, 11), (1, 5, 9), (5, 11, 4), (11, 10, 2), (10, 7, 6), (7, 1, 8),
             (3, 9, 4), (3, 4, 2), (3, 2, 6), (3, 6, 8), (3, 8, 9), (4, 9, 5), (2, 4, 11), (6, 2, 10), (8, 6, 7), (9, 8, 1)]
    meio, arestas = {}, set()

    def entre(a, b):
        k = (min(a, b), max(a, b))
        if k not in meio:
            meio[k] = len(v)
            v.append(tuple((x + y) / 2 for x, y in zip(v[a], v[b])))
        return meio[k]

    for a, b, c in faces:
        d, e, g = entre(a, b), entre(b, c), entre(c, a)
        for t in ((a, d, g), (d, b, e), (g, e, c), (d, e, g)):
            arestas |= {tuple(sorted((t[i], t[i - 1]))) for i in range(3)}
    sorte = random.Random(7)
    pts = []
    for x, y, z in v:
        n = math.sqrt(x * x + y * y + z * z)
        r = R * sorte.uniform(0.86, 1.06) / n
        x, y, z = x * r, y * r, z * r
        for (s, c) in [(math.sin(0.5), math.cos(0.5))]:
            y, z = y * c - z * s, y * s + z * c
        for (s, c) in [(math.sin(0.35), math.cos(0.35))]:
            x, z = x * c + z * s, -x * s + z * c
        pts.append((C + x, C + y, z))
    grupos = ([], [], [])
    for a, b in sorted(arestas):
        z = (pts[a][2] + pts[b][2]) / 2
        grupos[0 if z < -5 else 1 if z < 9 else 2].append((pts[a][:2], pts[b][:2]))
    return grupos, [p for p in pts if p[2] > 4]


GRUPOS, NOS = esfera()
ARCOS = [(-62, 74), (58, 48), (150, 92)]  # começo e tamanho, em graus
RA = 31


def ponta(g):
    return C + RA * math.cos(math.radians(g)), C + RA * math.sin(math.radians(g))


def linhas(g):
    return "".join("M%.1f,%.1fL%.1f,%.1f" % (*a, *b) for a, b in g)


def bola(x, y, r):
    return f"M{x - r:.1f},{y:.1f}a{r},{r} 0 1,0 {2 * r:.1f},0a{r},{r} 0 1,0 {-2 * r:.1f},0"


def brilho(r, paradas):
    itens = "".join(f'\n                <item android:offset="{o}" android:color="{c}" />' for o, c in paradas)
    return f'''    <path android:pathData="{bola(C, C, r)}">
        <aapt:attr name="android:fillColor">
            <gradient android:type="radial" android:centerX="{C}" android:centerY="{C}" android:gradientRadius="{r}">{itens}
            </gradient>
        </aapt:attr>
    </path>
'''


def desenho(cor):
    """cor None = uma cor só, para o ícone temático e para o atalho, que são pintados depois."""
    so = cor is None
    base = "#FFFFFF" if so else cor
    claro = base if so else mistura(base, "#FFFFFF", 0.55)
    x = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Gerado por android/ci/icone.py -->\n'
    x += '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:aapt="http://schemas.android.com/aapt"\n'
    x += '    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
    if not so:
        x += brilho(38, [(0, "#66" + base[1:]), (0.55, "#26" + base[1:]), (1, "#00" + base[1:])])
    for g, alfa, larg, c in zip(GRUPOS, (0.28, 0.6, 1), (0.6, 0.75, 0.95), (base, base, claro)):
        x += f'    <path android:pathData="{linhas(g)}" android:strokeColor="{c}" android:strokeAlpha="{alfa}" android:strokeWidth="{larg}" android:strokeLineCap="round" />\n'
    x += f'    <path android:pathData="{"".join(bola(a, b, 1.1) for a, b, _ in NOS)}" android:fillColor="{claro}" />\n'
    arcos = "".join("M%.1f,%.1fA%d,%d 0 0,1 %.1f,%.1f" % (*ponta(a), RA, RA, *ponta(a + t)) for a, t in ARCOS)
    x += f'    <path android:pathData="{arcos}" android:strokeColor="{base}" android:strokeAlpha="0.85" android:strokeWidth="1.6" android:strokeLineCap="round" />\n'
    if so:
        x += f'    <path android:pathData="{bola(C, C, 5)}" android:fillColor="#FFFFFF" />\n'
    else:
        x += brilho(13, [(0, "#FFFFFFFF"), (0.28, "#F2" + claro[1:]), (1, "#00" + base[1:])])
    return x + "</vector>\n"


def previa(destino):
    from PIL import Image, ImageDraw, ImageFilter
    e = 12
    folha = Image.new("RGB", (len(CORES) * 230, 330), "#3A4048")
    for i, cor in enumerate(CORES.values()):
        im = Image.new("RGBA", (108 * e, 108 * e), "#05080D")
        def luz(r, alfa, c, borra):
            m = Image.new("L", im.size, 0)
            ImageDraw.Draw(m).ellipse([(C - r) * e, (C - r) * e, (C + r) * e, (C + r) * e], fill=alfa)
            im.paste(Image.new("RGBA", im.size, c), (0, 0), m.filter(ImageFilter.GaussianBlur(borra * e)))
        luz(23, 85, cor, 8)
        claro = mistura(cor, "#FFFFFF", 0.55)
        d = ImageDraw.Draw(im)
        for g, alfa, larg, c in zip(GRUPOS, (0.28, 0.6, 1), (0.6, 0.75, 0.95), (cor, cor, claro)):
            for a, b in g:
                d.line([a[0] * e, a[1] * e, b[0] * e, b[1] * e], fill=mistura("#05080D", c, alfa), width=round(larg * e))
        for x, y, _ in NOS:
            d.ellipse([(x - 1.1) * e, (y - 1.1) * e, (x + 1.1) * e, (y + 1.1) * e], fill=claro)
        for a, t in ARCOS:
            d.arc([(C - RA) * e, (C - RA) * e, (C + RA) * e, (C + RA) * e], a, a + t, fill=cor, width=round(1.6 * e))
        luz(6, 255, claro, 3)
        luz(3, 255, "#FFFFFF", 1)
        im = im.crop((18 * e, 18 * e, 90 * e, 90 * e))
        m = Image.new("L", im.size, 0)
        ImageDraw.Draw(m).rounded_rectangle([0, 0, *im.size], im.width * 0.27, fill=255)
        for lado, y in ((200, 15), (72, 238)):
            folha.paste(im.resize((lado, lado), Image.LANCZOS), (i * 230 + 115 - lado // 2, y), m.resize((lado, lado), Image.LANCZOS))
    folha.save(destino)


if __name__ == "__main__":
    if len(sys.argv) > 1:
        previa(sys.argv[1])
    else:
        for nome, cor in CORES.items():
            (RES / f"drawable/icone_{nome.lower()}.xml").write_text(desenho(cor), encoding="utf8", newline="\n")
        (RES / "drawable/icone.xml").write_text(desenho(None), encoding="utf8", newline="\n")
