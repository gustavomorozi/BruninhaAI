"""Foi comigo? Decide se uma frase ouvida foi dita à assistente ou só perto dela.

Ela se comporta como alguém na sala: ouve sempre e só responde quando a chamam pelo nome.

    dirigida_a_mim("Bruninha, acende a luz", "Bruninha")  # (True, "acende a luz")
    dirigida_a_mim("a Bruninha é legal", "Bruninha")      # (False, "")

Só regras de texto, sem modelo e sem guardar nada. A tela repete as mesmas regras em TypeScript.
"""

from __future__ import annotations

import re
import unicodedata
from collections.abc import Iterable
from difflib import SequenceMatcher
from functools import lru_cache

# -- nome ------------------------------------------------------------------------


def plano(texto: str) -> tuple[str, str]:
    """(texto em NFC, o mesmo em minúsculas e sem acento), do mesmo tamanho: uma posição
    achada no segundo vale no primeiro."""
    texto = unicodedata.normalize("NFC", texto or "")
    return texto, "".join(unicodedata.normalize("NFD", c)[0].lower()[:1] or c for c in texto)


def _uma_troca(p: str) -> Iterable[str]:
    """Erros comuns de transcrição, um por vez. Nunca mexe na última vogal: Bruninha não
    pode virar Bruninho, nem chegar perto de Bruna."""
    for de, para in (("nh", "ni n nj lh h"), ("lh", "li l")):
        for novo in para.split() if de in p else ():
            yield p.replace(de, novo)
    if "nh" in p:  # "Brunhinha"
        yield re.sub(r"n(?=[aeiou])", "nh", p, count=1)
    for a, b in ("bp", "dt", "cg", "fv"):  # o som inicial, com e sem voz
        if p[0] in a + b:
            yield (b if p[0] == a else a) + p[1:]
    yield re.sub(r"([bcdfgptv])r([aeiou])", r"\1\2r", p, count=1)  # "Burninha"
    if m := re.search(r"[eiou]", p[: max(2, len(p) // 2)]):  # "Broninha"
        yield p[: m.start()] + {"u": "o", "o": "u", "e": "i", "i": "e"}[m[0]] + p[m.end() :]
    if p[0] == "h":
        yield p[1:]
    yield p + "s"


def variantes(nome: str) -> list[str]:
    """Como o reconhecimento de fala costuma escrever *nome*, já sem acento. Nomes curtos
    ("Lia") só ganham outra grafia: trocar um som deles daria outra palavra ("dia", "leia")."""
    p = " ".join(plano(nome)[1].split())
    if not p:
        return []
    saida = [p]
    for de, para in (("y", "i"), ("ph", "f"), ("th", "t"), ("w", "v"), ("k", "c")):
        saida.append(p.replace(de, para))
    if len(p.replace(" ", "")) >= 6:
        saida += _uma_troca(p)
    elif "i" in p[:-1]:
        saida.append(p.replace("i", "y"))
    return list(dict.fromkeys(saida))


@lru_cache(maxsize=16)
def _regex(nomes: tuple[str, ...]) -> re.Pattern[str]:
    def solta(v: str) -> str:  # letra repetida e nome composto junto também valem
        partes = (re.sub(r"(.)\1*", lambda m: re.escape(m[1]) + "+", w) for w in v.split())
        return r"[\s\-]*".join(partes)

    todas = {v for n in nomes for v in variantes(n)}
    ordem = sorted(todas, key=lambda v: (-len(v), v))
    return re.compile(r"(?<!\w)(?:" + ("|".join(map(solta, ordem)) or r"(?!)") + r")(?!\w)")


def tem_nome(texto: str, nome: str, apelidos: Iterable[str] = ()) -> bool:
    """O nome aparece em qualquer lugar da frase."""
    return bool(_regex((nome, *apelidos)).search(plano(texto)[1]))


def _primos(nome: str) -> set[str]:
    """Outros nomes que o diminutivo esconde: Bruninha não atende por Bruna nem Bruno."""
    base = re.sub(r"z?inh[ao]$", "", nome)
    if base == nome:
        return set()
    outro = nome[:-1] + ("o" if nome[-1] == "a" else "a")
    return {base + f + s for f in ("", "a", "o", "ao", "e") for s in ("", "s")} | {outro}


def _parecida(texto: str, nomes: tuple[str, ...], corte: float) -> tuple[int, int] | None:
    """Onde está a palavra (ou o par de palavras) que mais soa como um dos nomes."""
    achadas = [(m[0], m.start(), m.end()) for m in re.finditer(r"\w+", plano(texto)[1])]
    melhor, onde = corte, None
    for alvo in (plano(n)[1].replace(" ", "") for n in nomes):
        if len(alvo) < 6:  # num nome curto, quase tudo é parecido
            continue
        primos = _primos(alvo)
        for p, i, f in achadas + [
            (a[0] + b[0], a[1], b[2])
            for a, b in zip(achadas, achadas[1:], strict=False)
            if a[0] not in primos and b[0] not in primos
        ]:
            nota = SequenceMatcher(None, alvo, p).ratio()
            if nota >= melhor and p not in primos:
                melhor, onde = nota + 1e-6, (i, f)
    return onde


def outro_nome(texto: str, nome: str, apelidos: Iterable[str] = ()) -> bool:
    """O texto traz um primo do nome (Bruna, Bruno) e não o nome."""
    nomes = (nome, *apelidos)
    primos = set().union(*(_primos(plano(n)[1].replace(" ", "")) for n in nomes))
    return bool(primos & set(re.findall(r"\w+", plano(texto)[1]))) and not tem_nome(
        texto, nome, nomes[1:]
    )


def uma_vez(texto: str, nome: str) -> str:
    """Com a dica, o Whisper às vezes repete: "Bruninha, Bruninha" vira um nome só, e
    "Bruninha, apaga a luz. Bruninha, apaga a l" vira um pedido só."""
    n = re.escape(nome)
    texto = re.sub(rf"\b{n}(?:\W+{n}\b)+", nome, texto, flags=re.I)
    partes = re.split(rf"(?=\b{n}\b)", texto.strip(), flags=re.I)
    partes = [x for x in partes if x.strip()]
    planas = [" ".join(re.findall(r"\w+", plano(x)[1])) for x in partes]
    if len(partes) > 1 and all(planas[0].startswith(x) for x in planas[1:]):
        return partes[0].strip()
    return texto


def corrigir(texto: str, nome: str, apelidos: Iterable[str] = ()) -> str:
    """O texto com o nome no lugar da palavra que soa quase igual ("Bruninda, acende a luz").
    Só para quando outro sinal já indicou que o nome foi dito."""
    nomes = (nome, *apelidos)
    if tem_nome(texto, nome, nomes[1:]):
        return texto
    texto = unicodedata.normalize("NFC", texto or "")
    onde = _parecida(texto, nomes, 0.66)
    return texto[: onde[0]] + nome + texto[onde[1] :] if onde else texto


# -- chamado ou citação ------------------------------------------------------------

# Antes do nome, só chamam a atenção: "ei Bruninha".
_CHAMA = r"(?:ei|oi|ola|opa|alo|hey|hi|he|ok|okay|o|oh|ah|psiu|e ai|entao|escuta|olha|por favor)"
_SO_CHAMA = re.compile(rf"\W*(?:{_CHAMA}\b\W*)*")
_CUMPRIMENTO = re.compile(r"\W*(?:(?:oi|ola|opa)\W+)?(?:bom dia|boa tarde|boa noite)\W*")
_ARTIGO = re.compile(r"(?:^|\W)(?:a|as|os|uma?)\s*$")
# Palavra logo antes que faz do nome uma citação: "falei com a Bruninha", "ela é Bruninha".
_CITA = re.compile(
    r"(?<!\w)(?:as?|os?|uma?|d[aeo]s?|n[ao]s?|em|com|sem|pr[ao]|para|pel[ao]|por|sobre|que|se|e|eh|era|foi|"
    r"ou|nem|sou|minha|meu|nossa|sua|tua|essa|esta|aquela|tal|tia|dona|nome|chama|chamo|chamad[ao]|chamei|"
    r"falei|falou|falar|disse|dizer|digo|gritei|escrevi|gosto|igual|como|ela|ele|entre|ate|so|vi|ouvi)\s*$"
)
_ORDEM = re.compile(
    r"\W*(?:(?:por favor|agora|entao|me|ja|voce|vc|pode|podes|poderia|consegue|da pra|da para|sera que)\b\W*)*"
    r"(?:(?:des)?lig(?:a|ue|ar)|acend(?:e|a|er)|apag(?:a|ue|ar)|abr(?:e|a|ir)|fech(?:a|e|ar)|"
    r"aument(?:a|e|ar)|abaix(?:a|e|ar)|baix(?:a|e|ar)|diminu(?:i|a|ir)|coloc(?:a|ar)|coloque|poe|ponha|"
    r"por|bot(?:a|e|ar)|toc(?:a|ar)|toque|paus(?:a|e|ar)|par(?:a|e|ar)|continu(?:a|e|ar)|volt(?:a|e|ar)|"
    r"mand(?:a|e|ar)|envi(?:a|e|ar)|mostr(?:a|e|ar)|diz(?:er)?|diga|fal(?:a|e|ar)|cont(?:a|e|ar)|"
    r"expli(?:ca|que|car)|lembr(?:a|e|ar)|marc(?:a|ar)|marque|anot(?:a|e|ar)|cri(?:a|e|ar)|faz(?:er)?|faca|"
    r"busc(?:a|ar)|busque|procur(?:a|e|ar)|pesquis(?:a|e|ar)|calcul(?:a|e|ar)|traduz(?:a|ir)?|le|leia|ler|"
    r"(?:des)?ativ(?:a|e|ar)|avis(?:a|e|ar)|acord(?:a|e|ar)|cancel(?:a|e|ar)|repet(?:e|ir)|repita|"
    r"escrev(?:e|a|er)|respond(?:e|a|er)|troc(?:a|ar)|troque|mud(?:a|e|ar)|deix(?:a|e|ar)|tir(?:a|e|ar)|"
    r"agend(?:a|e|ar)|cham(?:a|e|ar)|ajud(?:a|e|ar)|esper(?:a|e|ar)|chega|silencio|quiet[ao]|"
    r"tranc(?:a|ar)|tranque|reinici(?:a|e|ar)|minimiz(?:a|e|ar)|maximiz(?:a|e|ar)|"
    r"quero|queria|preciso|vamos|obrigad[ao]|valeu|tchau|bom dia|boa tarde|boa noite|proxim[ao]|tudo bem)\b"
)
_PERGUNTA = re.compile(
    r"\W*(?:e\s+)?(?:que (?:horas?|dia)|qual|quais|quant[ao]s?|quem|onde|cade|por ?que|o que|oque|"
    r"como (?:e|esta|ta|vai|faz|faco|eu|se|foi|ficou)|quando (?:e|vai|foi|eu)|"
    r"vai (?:chover|fazer|ter|esfriar|esquentar)|e (?:verdade|possivel)|tem como|sera que|voce)\b"
)
# Perguntas que começam como quem fala dela ("tem", "é", "está") e o reconhecimento do navegador
# entrega sem vírgula nem "?". Só o que está aqui passa; na dúvida ela fica quieta.
_SEM_PONTO = re.compile(
    r"\s*(?:(?:e|eh) (?:feriado|verdade|possivel)|(?:esta|ta) (?:chovendo|frio|quente|calor)|"
    r"tem (?:como|alguem|algo|algum(?:a|as|ns)?|e-?mails?|mensage(?:m|ns)|compromissos?|reuni(?:ao|oes)|"
    r"lembretes?|recados?|avisos?|notificac(?:ao|oes)))\b"
)
# Logo depois do nome e sem vírgula: alguém falando dela.
# "Bruninha me escuta", sozinho, e um pedido; com mais palavras, e alguem falando dela.
_ME_ESCUTA = re.compile(
    r"\W*(?:me (?:escuta|escute|ouve|ouca)|fica (?:me )?(?:ouvindo|escutando)|"
    r"presta atencao(?: em mim)?)(?: (?:aqui|ai|so|um pouco))*\W*"
)
_FALA_DELA = re.compile(
    r"\s*(?:nao\s+|ja\s+|tambem\s+|so\s+|nunca\s+|sempre\s+|ainda\s+|me\s+|se\s+|te\s+)*(?:e|eh|foi|era|esta|"
    r"ta|tava|estava|tem|tinha|vai|vem|ia|fica|fez|disse|quer|queria|sabe|pode|veio|mora|gosta|parece|"
    r"nao|que|do|da|dos|das|dela|dele|com|entende|funciona|ouve|escuta|responde|sao|foram|"
    r"(?!valeu\b|estou\b)\w{2,}(?:ou|eu|iu)|\w{2,}(?:ava|aram|eram|iram))\b"
)
_FIM_EDUCADO = re.compile(r"\W*(?:(?:por favor|ta(?: bom)?|ne|hein|viu|por gentileza|obrigad[ao])\W*)?$")
_PONTA = " \t\r\n,.;:!…-–—\"'“”"


MAIOR_FALA = 2000  # caracteres; uma fala de verdade fica bem abaixo


def dirigida_a_mim(texto: str, nome: str, apelidos: Iterable[str] = ()) -> tuple[bool, str]:
    """(foi comigo?, o pedido sem o nome). O pedido vem vazio quando só chamaram."""
    texto, p = plano((texto or "")[:MAIOR_FALA])  # o resto so custaria tempo
    quem = _regex((nome, *apelidos))
    for m in quem.finditer(p):
        pedido = _chamado(texto, p, m.start(), m.end())
        if pedido is not None:
            return True, _sem_nome_nas_pontas(pedido, quem)
    return False, ""


def _chamado(texto: str, p: str, i: int, f: int) -> str | None:
    """O pedido, se o nome em p[i:f] é um chamado; None se é só citação."""
    # A frase do nome começa depois do último ponto: o que veio antes era outra conversa.
    corte = max(p.rfind(c, 0, i) for c in ".!?;…\n") + 1
    antes, depois = p[corte:i], p[f:]
    virgula_antes = bool(re.search(r"[,:–—-]\s*$", antes))
    virgula_depois = bool(re.match(r"\s*[,:!?.…–—-]", depois))
    pergunta = p.rstrip().endswith("?")
    nada_depois = bool(_FIM_EDUCADO.fullmatch(depois))

    # "Acende a luz. Bruninha.": a transcrição pôs ponto onde havia vírgula.
    if nada_depois and not antes.strip() and corte > 1:
        frase = max(p.rfind(c, 0, corte - 1) for c in ".!?;…\n") + 1
        if _pede(p[frase:corte]):
            return texto[frase:corte]

    if _SO_CHAMA.fullmatch(antes) or _CUMPRIMENTO.fullmatch(antes):  # no começo
        if nada_depois:
            return texto[corte:i] if _CUMPRIMENTO.fullmatch(antes) else ""
        sem_ponto = _PERGUNTA.match(depois) or _SEM_PONTO.match(depois) or _ME_ESCUTA.fullmatch(depois)
        if virgula_depois or pergunta or sem_ponto or not _FALA_DELA.match(depois):
            return texto[f:]
        return None
    if _ARTIGO.search(antes) and _SO_CHAMA.fullmatch(_ARTIGO.sub("", antes)):  # "A Bruninha..."
        if virgula_depois and _pede(depois) or _PERGUNTA.match(depois):
            return texto[f:]
        return None
    if _CITA.search(antes):
        return None
    if nada_depois:  # no fim: "que horas são, Bruninha?"
        if virgula_antes or pergunta or _pede(antes):
            return texto[corte:i].rstrip(_PONTA) + ("?" if pergunta else "")
        return None
    # No meio: "acende a luz, Bruninha, por favor" ou "tá calor Bruninha liga o ar".
    if virgula_antes and virgula_depois and _pede(antes):
        return texto[corte:i].rstrip(_PONTA) + " " + texto[f:].lstrip(_PONTA)
    return texto[f:] if _pede(depois) else None


def _pede(p: str) -> bool:
    return bool(_ORDEM.match(p) or _PERGUNTA.match(p) or _ME_ESCUTA.fullmatch(p))


def _sem_nome_nas_pontas(pedido: str, quem: re.Pattern[str]) -> str:
    """"Bruninha, Bruninha, acende a luz, Bruninha" vira "acende a luz"."""
    pedido = pedido.lstrip(_PONTA + "?").rstrip(_PONTA)
    while m := quem.match(plano(pedido)[1]):
        pedido = pedido[m.end() :].lstrip(_PONTA + "?")
    for m in list(quem.finditer(plano(pedido)[1]))[-1:]:
        if not pedido[m.end() :].strip(_PONTA + "?") and pedido[: m.start()].rstrip().endswith(","):
            pedido = pedido[: m.start()].rstrip(_PONTA)
    return pedido
