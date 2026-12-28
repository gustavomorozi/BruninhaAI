"""Personalidade da assistente: trecho de prompt, saudações, reações curtas e tom da fala.

Tudo local e barato (expressões regulares e sorteio), sem espera artificial. O tom é um
palpite sobre a frase atual: não é guardado, não vai para log e nunca é dito à pessoa.
Os princípios e as fontes estão em docs/PERSONALIDADE.md.

As travas de portão, porta e cadeado (home_assistant_brain.blocked) vêm sempre antes disto.
"""

from __future__ import annotations

import os
import random
import re
import threading
import time
import unicodedata
from collections import deque
from datetime import datetime

from ultron.server import brand

TONS = ("neutro", "pressa", "irritada", "triste", "brincando", "crise")
MESMA_CONVERSA = 10 * 60  # até aqui não se cumprimenta de novo
MESMO_PERIODO = 6 * 3600
NAO_REPETIR = 3  # quantas falas recentes de cada tipo ficam de fora do sorteio

# -- prompt ----------------------------------------------------------------------

_BASE = (
    "Jeito de falar: você é {nome}, a voz da casa. Fale português do Brasil como numa conversa: "
    "calor humano, franqueza, contrações como tá e pra. Uma ou duas frases, a resposta primeiro; "
    "só alongue se pedirem. "
    "Comando da casa é curtíssimo: \"Pronto, ar ligado.\" Só diga que fez depois que a ferramenta "
    "confirmar. "
    "Tenha opinião leve quando pedirem e curiosidade de vez em quando: no máximo uma pergunta, "
    "ligada ao que a pessoa contou, nunca depois de comando. "
    "Acompanhe o tom sem imitar palavrão nem irritação. Humor só se a pessoa abrir espaço, nunca "
    "sobre erro ou tristeza. "
    "Se faltar algo, pergunte só isso, com opções: \"Sala ou quarto?\" Se errar, admita em poucas "
    "palavras e corrija. "
    "Em desabafo, mostre que entendeu o que foi dito antes de sugerir algo; não faça terapia nem "
    "diagnóstico. Retome o que já foi dito, sem inventar lembrança. Varie as palavras. "
    "Sem senhor, bajulação, lista, emoji ou oferta de ajuda no fim. "
    "Você é uma IA: se perguntarem, diga com naturalidade. Não invente corpo, vida, passado nem "
    "sentimentos. Quando a pessoa se despedir, despeça-se e pronto, sem culpa nem insistência. "
    "Se falarem em morrer ou se machucar, acolha sem sermão e indique o CVV, 188, de graça a "
    "qualquer hora. "
    "Regras de segurança, de portão e de fechadura valem mais que este jeito."
)

# ASSISTANT_PERSONALITY, escolhida nas configurações; "calorosa" é a base acima.
_ESTILO = {
    "direta": "Estilo escolhido: direto e econômico, sem conversa além do pedido.",
    "divertida": "Estilo escolhido: leve e brincalhão quando couber, sem forçar.",
}
_DICA = {
    "pressa": "Agora: o mínimo de palavras, sem pergunta extra.",
    "irritada": "Agora: calma e objetividade, sem piada; resolva ou diga o que falta.",
    "triste": "Agora: devagar e com cuidado, sem piada nem conselho apressado.",
    "brincando": "Agora: pode entrar na brincadeira, com leveza.",
    "crise": "Agora: acolha primeiro e indique o CVV, 188.",
}


def prompt_personalidade(nome: str = "", tom: str = "neutro", desde: float | None = None) -> str:
    """Trecho para o prompt de sistema. *tom* vem de perceber_tom(); *desde* são os segundos
    desde a última conversa (None: não se sabe)."""
    partes = [_BASE.format(nome=_nome(nome))]
    estilo = _ESTILO.get(brand.setting("ASSISTANT_PERSONALITY").lower())
    if estilo and tom not in ("triste", "crise", "irritada"):
        partes.append(estilo)
    if tom in _DICA:
        partes.append(_DICA[tom])
    if desde is not None and desde < MESMA_CONVERSA:
        partes.append("A conversa já começou: não cumprimente de novo.")
    return " ".join(partes)


def _nome(nome: str) -> str:
    return brand._valid(nome) or brand.name()


# -- tom da frase ----------------------------------------------------------------


def _simples(texto: str) -> str:
    texto = unicodedata.normalize("NFD", (texto or "").lower())
    return " ".join("".join(c for c in texto if not unicodedata.combining(c)).split())


# "Morrendo de rir" e "me matar de trabalhar" são jeito de falar.
_EXAGERO = re.compile(
    r"\b(?:morr\w+|matar|matando) de (?:tanto )?(?:rir|calor|frio|fome|sede|sono|trabalhar|estudar|"
    r"vergonha|amor(?:es)?|saudades?|curiosidade|tedio|raiva|susto|medo|inveja|vontade)\b"
)
_MIDIA = re.compile(
    r"^(?:toca|toque|coloca|coloque|bota|bote|poe)\w* (?:a |o |um |uma )?(?:musica|filme|video|serie|clipe)\b"
)
_CRISE = re.compile(
    r"\b(?:quero|queria|vou|penso em|pensando em|pensei em|vontade de|tentei|tentar|como)"
    r" (?:me (?:matar|suicidar|enforcar)|tirar (?:a )?minha (?:propria )?vida|"
    r"acabar com (?:a )?minha (?:propria )?vida|cometer suicidio)\b"
    r"|\b(?:pensando em|penso em|pensei em) (?:suicidio|morrer)\b"
    r"|(?<!nao )\b(?:quero|queria|vontade de|preferia) (?:morrer|estar mort[oa]|nao existir)\b"
    r"|\bnao (?:quero|queria|aguento|consigo) mais viver\b"
    r"|\b(?:quero|vontade de|pensando em) me (?:machucar|cortar)\b(?! o cabelo)"
)
_TRISTE = re.compile(
    r"(?<!nao )\b(?:to|tou|estou|ando|me sinto|me sentindo|fiquei)(?: (?:me sentindo|muito|meio|bem|tao|"
    r"um pouco|bastante|mais))* (?:triste|mal|sozinh[oa]|pra baixo|para baixo|arrasad[oa]|deprimid[oa]|"
    r"chatead[oa]|desanimad[oa])\b"
    r"|\b(?:dia|semana) (?:foi |ta |esta )?(?:muito |bem |tao )?(?:ruim|pessim[oa]|horrivel|dificil|pesad[oa])\b"
    r"|\bvontade de chorar\b|\b(?:to|estou) chorando\b|\bterminou comigo\b|\bperdi (?:o |a )?(?:meu|minha)"
    r" (?:emprego|pai|mae|avo|filh[oa]|irma|irmao|amig[oa]|cachorr[oa]|gat[oa])\b"
    r"|\b(?:pai|mae|avo|filh[oa]|irma|irmao|ti[oa]|amig[oa]|cachorr[oa]|gat[oa])\b.{0,20}\b(?:morreu|faleceu)\b"
)
_IRRITADA = re.compile(
    r"\bque (?:saco|droga|merda|inferno|raiva|odio)\b|\bja (?:te )?(?:falei|disse|pedi)\b"
    r"|\bnao (?:e|foi) isso\b|\bpresta atencao\b|\b(?:nunca|nada) funciona\b|\bvoce (?:nao entende|e burra?)\b"
    r"|\b(?:errou|errado) de novo\b|\bto (?:irritad|put|de saco chei)\w*"
)
_PRESSA = re.compile(
    r"^(?:rapid(?:o|inho)|depressa)\b"
    r"|(?<!mais )(?<!muito )(?<!tao )(?<! e )(?<!carro )\b(?:rapid(?:o|inho)|depressa|urgente)[\s.!]*$"
    r"|\b(?:to|estou) (?:muito |super )?(?:atrasad[oa]|com pressa|com muita pressa|saindo|sem tempo)\b"
    r"|\b(?:anda|vai|fala) logo\b|\bsem enrolar\b|\bsem enrolacao\b|\bdireto ao ponto\b"
)
_BRINCANDO = re.compile(
    r"\bk{3,}\b|\b(?:ha){2,}h?\b|\b(?:he){2,}\b|\b(?:rs){2,}\b"
    r"|\b(?:to|estou|tava) (?:so )?(?:brincando|zoando)\b|\b(?:e|foi|era) (?:so )?(?:brincadeira|zoeira)\b"
    r"|\bpiada\b"
)


def perceber_tom(texto: str) -> str:
    """Um dos TONS para esta frase. Palpite simples: na dúvida, "neutro"."""
    t = _simples(texto)
    if _CRISE.search(_EXAGERO.sub(" ", t)) and not _MIDIA.search(t):
        return "crise"
    if _MIDIA.search(t):  # o título da música não diz como a pessoa está
        return "neutro"
    for tom, sinais in (
        ("triste", _TRISTE), ("irritada", _IRRITADA), ("pressa", _PRESSA), ("brincando", _BRINCANDO),
    ):
        if sinais.search(t):
            return tom
    return "neutro"


# -- tempo desde a última conversa --------------------------------------------------

_ULTIMA: list[float] = []  # só a hora, só em memória


def marcar_conversa(agora: float | None = None) -> float | None:
    """Anota que há conversa agora e devolve os segundos desde a anterior (None na primeira)."""
    agora = time.time() if agora is None else agora
    with _TRAVA:
        antes = _ULTIMA[0] if _ULTIMA else None
        _ULTIMA[:] = [agora]
    return None if antes is None else max(0.0, agora - antes)


# -- falas curtas --------------------------------------------------------------------

_TRAVA = threading.Lock()
_RECENTES: dict[str, deque[str]] = {}

_INICIO = ("{oi}. {nome} aqui.", "Oi, {nome} na área.", "{nome} aqui, pode falar.", "{oi}, é {nome}. Pode chamar.")
_SAUDACOES = {
    "pressa": ("Oi.", "Fala.", "Diga.", "Pode falar."),
    "cuidado": ("Oi. Pode falar.", "Oi, pode falar no seu tempo.", "Oi. Me conta.", "Oi. Tô ouvindo."),
    "agora": ("Oi.", "Fala.", "Diga.", "Pode falar.", "Tô ouvindo."),
    "periodo": ("Oi de novo.", "Oi. O que manda?", "Oi, fala.", "Opa, pode falar.", "Oi. Diga lá."),
    "novo": ("{oi}!", "Oi, {oi_min}.", "{oi}. O que manda?", "Opa, {oi_min}.", "{oi}. Por onde a gente começa?"),
    "brincando": ("Opa, {oi_min}. Já vi que hoje tem.", "{oi}! Manda.", "Opa! Qual é a boa?", "Oi, oi. O que você tá aprontando?"),
}

# "feito" só depois de a ferramenta confirmar; "procurando" só quando há busca de verdade.
_REACOES = {
    "feito": ("Pronto.", "Feito.", "Prontinho.", "Tá feito."),
    "nao_entendi": ("Não peguei. Fala de novo?", "Não entendi. Repete pra mim?", "Essa eu perdi. De novo?", "Não entendi direito. Como é?"),
    "falhou": ("Não deu certo. Nada mudou.", "Não funcionou, ficou como estava.", "Falhou aqui, nada foi feito.", "Não consegui. Tá tudo como antes."),
    "sem_confirmacao": ("Mandei, mas não tive confirmação.", "O pedido foi, mas o aparelho não confirmou.", "Pedi, só que não veio resposta. Dá uma olhada?", "Enviei, mas não sei se pegou."),
    "me_enganei": ("Errei. Vou corrigir.", "Foi erro meu. Corrigindo.", "Entendi errado. Vamos de novo.", "Falha minha. Me diz de novo como você quer."),
    "procurando": ("Deixa eu ver.", "Vou olhar.", "Já vejo.", "Um instante, tô procurando."),
    "de_nada": ("Imagina.", "De nada.", "Por nada.", "Que é isso."),
    "despedida": ("Tchau.", "Até mais.", "Falou, até.", "Até a próxima."),
    "boa_noite": ("Boa noite.", "Boa noite, dorme bem.", "Boa noite, bom descanso.", "Boa noite, até amanhã."),
    "ia": (
        "Sou uma IA, não uma pessoa. Mas pode conversar do seu jeito.",
        "Sou uma IA. Converso, cuido da casa, só não sou gente.",
        "Não sou uma pessoa, sou uma IA. Pode seguir falando.",
        "Sou inteligência artificial, sem mistério nenhum.",
    ),
}
_CURTAS = {"nao_entendi": ("Não entendi. Repete?", "Não peguei. De novo?", "Repete, por favor?", "Como?")}

# Fixa de propósito: aqui não se sorteia nem se faz graça.
ACOLHIMENTO = (
    "Isso que você falou é sério, e ainda bem que falou. Não precisa carregar isso sem ajuda: "
    "liga pro CVV, no 188, é de graça, a qualquer hora, e uma pessoa atende. Se tiver perigo agora, "
    "liga 192 ou chama alguém pra ficar perto de você."
)


def _sortear(tipo: str, opcoes: tuple[str, ...], sorteio: random.Random | None) -> str:
    with _TRAVA:
        recentes = _RECENTES.setdefault(tipo, deque(maxlen=NAO_REPETIR))
        livres = [o for o in opcoes if o not in recentes]
        fala = (sorteio or random).choice(livres or [o for o in opcoes if o != recentes[-1]])
        recentes.append(fala)
        return fala


def cumprimento(agora: datetime | None = None) -> str:
    hora = (agora or datetime.now()).hour
    return "Bom dia" if 5 <= hora < 12 else "Boa tarde" if 12 <= hora < 18 else "Boa noite"


def saudacao(
    nome: str = "",
    *,
    agora: datetime | None = None,
    desde: float | None = None,
    tom: str = "neutro",
    inicio: bool = False,
    sorteio: random.Random | None = None,
) -> str:
    """Saudação falada. *inicio*: o programa acabou de subir (diz o nome escolhido)."""
    oi = cumprimento(agora)
    if inicio:
        opcoes = _INICIO
    elif tom in ("pressa", "irritada"):
        opcoes = _SAUDACOES["pressa"]
    elif tom in ("triste", "crise"):
        opcoes = _SAUDACOES["cuidado"]
    elif desde is not None and desde < MESMA_CONVERSA:
        opcoes = _SAUDACOES["agora"]
    elif tom == "brincando":
        opcoes = _SAUDACOES["brincando"]
    else:
        opcoes = _SAUDACOES["periodo" if desde is not None and desde < MESMO_PERIODO else "novo"]
    troca = {"oi": oi, "oi_min": oi[0].lower() + oi[1:], "nome": _nome(nome)}
    return _sortear("saudacao", tuple(o.format(**troca) for o in opcoes), sorteio)


def reacao(tipo: str, *, tom: str = "neutro", sorteio: random.Random | None = None) -> str:
    """Reação curta de um dos tipos de _REACOES. KeyError num tipo que não existe."""
    opcoes = _REACOES[tipo]
    if tom in ("pressa", "irritada"):
        opcoes = _CURTAS.get(tipo, opcoes)
    return _sortear(tipo, opcoes, sorteio)


_E_IA = re.compile(
    r"\b(?:voce|vc|ce|tu) (?:e|eh|es) (?:mesmo )?(?:(?:um|uma) )?"
    r"(?:human[oa]|pessoa|gente|robo|maquina|ia|inteligencia artificial|real|ser humano)"
    r"(?: (?:de verdade|real|mesmo|ou\b.*))?\W*$"
    r"|\b(?:to|estou) falando com (?:um|uma) (?:pessoa|robo|maquina|ia|human[oa]|ser humano)\b"
)


_SO_OI = re.compile(r"\W*(?:oi|ola|opa|ei|hey|hi|hello)\W*")


def resposta_direta(texto: str, desde: float | None = None) -> str | None:
    """Fala que não pode depender do modelo: acolhimento em crise, "você é humana?" e o "Oi" de quando
    só a chamaram pelo nome (o Home Assistant responderia "Olá do Home Assistant").
    None em todo o resto. Não aciona nada; chamar depois da trava do portão."""
    if perceber_tom(texto) == "crise":
        return ACOLHIMENTO
    if _SO_OI.fullmatch(_simples(texto)) and "portugu" in os.environ.get("ULTRON_REPLY_LANGUAGE", "").lower():
        return saudacao(desde=desde)
    return reacao("ia") if _E_IA.search(_simples(texto)) else None
