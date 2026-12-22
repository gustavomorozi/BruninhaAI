"""Agente de conversa do Home Assistant como cerebro do Ultron.

O login do modelo fica no HA; aqui so se usa a API de conversa do proprio HA.
Endereco e token vem de HOME_ASSISTANT_URL e HOME_ASSISTANT_TOKEN: nunca vao para o log.

Tarefas do computador (abrir app, clicar, ler tela, e-mail, lembretes do Ultron) seguem
no caminho antigo, que tem as ferramentas. Se o HA ou o Haiku falhar, ask() devolve
None e o Ultron responde com o modelo de sempre.
"""

from __future__ import annotations

import logging
import os
import re
import time

import httpx

logger = logging.getLogger(__name__)

AGENT = os.environ.get("HOME_ASSISTANT_AGENT", "conversation.home_assistant")
_STATE = {"on": os.environ.get("ULTRON_HAIKU", "1").strip() != "0", "down": 0.0}
_CONV: dict[str, tuple[str, float]] = {}  # conversa do Ultron -> (id no HA, hora)
CONV_SECONDS = 300

_ON = re.compile(
    r"(?:usa|use|usar|volta(?:r)? (?:pro|para o)|liga|ativa|ative)\s+(?:o\s+)?(?:claude\s+)?(?:haiku|raiku|haico|claude)\W*",
    re.I,
)
_OFF = re.compile(
    r"(?:(?:usa|use|usar|volta(?:r)? (?:pro|para o))\s+(?:o\s+)?modelo\s+(?:gr[aá]tis|gratuito|normal|antigo)"
    r"|(?:desliga|desativa|desative|para de usar)\s+(?:o\s+)?(?:claude\s+)?(?:haiku|raiku|haico|claude))\W*",
    re.I,
)
# "pergunta pro Haiku ..." vale mesmo com ele desligado.
_ASKED = re.compile(
    r"^\W*(?:pergunt[ae]|ped[ei]|pe[cç]a)\s+(?:pro|para o|ao)\s+(?:claude\s+)?(?:haiku|raiku|haico|claude)\W*(?:se\s+)?(.+)$",
    re.I | re.S,
)
# So o Ultron sabe fazer: as ferramentas do PC ficam com ele.
_PC_ONLY = re.compile(
    r"\b(computador|notebook|pc|tela|navegador|chrome|edge|aba|abas|site|p[aá]gina|janela|"
    r"aplicativo|programa|arquivo|arquivos|pasta|[aá]rea de transfer[eê]ncia|e-?mails?|"
    r"lembrete|lembretes|me lembr\w+|lembr[ae] que|bateria|processador|c[aâ]mera|webcam|brilho|"
    r"seu nome|quem [eé] voc[eê]|que modelo|qual(?:is)? (?:os )?modelos?)\b",
    re.I,
)
# Regra da casa: IA nunca opera o portao. So a frase exata na Bruninha faz isso.
_PORTAO = re.compile(
    r"\b(port[aã]o\w*|port[aã]ozinho|port[oõ]es|garage[mn]\w*|cadeados?|destranc\w*)", re.I
)
# Continuacoes da conversa do portao no HA: so o lado, so um codigo numerico, ou "porta".
_LADO = re.compile(r"\b(esquerd[oa]|direit[oa])\b", re.I)
_PORTA = re.compile(r"\bportas?\b", re.I)
_ENCHE = set(
    "hey olá ola oi ei ok jarvis bruninha ultron por favor pode poderia você voce me o a os as "
    "de do da ao à no na pelo pela pro pra para mim lado lá la aí ali e é código codigo senha "
    "abre abrir abra abriu abri fecha fechar feche então entao sim".split()
)
_NUMERO = set(
    "zero um uma dois duas três tres quatro cinco seis meia sete oito nove dez onze doze treze "
    "quatorze catorze quinze dezesseis dezessete dezoito dezenove vinte trinta quarenta cinquenta "
    "sessenta setenta oitenta noventa cem cento duzentos trezentos quatrocentos quinhentos "
    "seiscentos setecentos oitocentos novecentos mil".split()
)


def _do_portao(text: str) -> bool:
    """True para qualquer frase que o HA possa entender como portao ou parte dele."""
    if _PORTAO.search(text) or (_PORTA.search(text) and re.search(r"\b(abr|fech|tranc)", text, re.I)):
        return True
    words = re.findall(r"[a-zà-ú]+|\d+", text.lower())
    rest = [w for w in words if w not in _ENCHE]
    if rest and all(_LADO.fullmatch(w) or w in _NUMERO or w.isdigit() for w in rest):
        return True
    if re.search(r"\b(aba|abas|navegador|janela|tela|site)\b", text, re.I):
        return False
    return bool(_LADO.search(text) and re.search(r"\b(abr|fech|tranc)", text, re.I))


def blocked_screen(text: str) -> str | None:
    """Trava dos cliques e textos na tela: so o nome do portao (numeros sao normais ali)."""
    return blocked("portão") if _PORTAO.search(text or "") else None


# Coisas da casa vao para o Haiku mesmo com verbo de PC ("desliga a TV", "pausa o projetor").
_CASA = re.compile(
    r"\b(luz|luzes|l[aâ]mpadas?|tv|televis[aã]o|ar condicionado|ar-condicionado|o ar|projetor|"
    r"fitas?|neon|tomadas?|aspirador|rob[oô]|android tv|btv|modo cinema|impressoras?|piscina|bomba)\b",
    re.I,
)


_QUEM = re.compile(
    r"^\W*(?:(?:bruninha|ultron)\W+)?(?:quem [eé] voc[eê]|qual (?:[eé] )?(?:o )?seu nome|"
    r"quem (?:te|lhe) (?:criou|fez)|como voc[eê] se chama)\W*$",
    re.I,
)


def command(said: str) -> str | None:
    """Liga ou desliga o Haiku por voz; devolve a fala, ou None se nao for isso."""
    if _QUEM.search(said):
        return "Sou a Bruninha, a assistente da casa. Respondo perguntas, cuido da casa e mexo no computador."
    text = re.sub(r"^\W*(?:ultron\W+)?(?:por favor\W+)?", "", said.strip(), flags=re.I)
    if _OFF.fullmatch(text):
        _STATE["on"] = False
        return "Certo, senhor. Voltei para o modelo grátis."
    if _ON.fullmatch(text):
        _STATE.update(on=True, down=0.0)
        return "Certo, senhor. Vou responder com o Haiku."
    return None


def pick(said: str, pc_task: bool) -> str | None:
    """A pergunta a mandar para o Haiku, ou None se for trabalho do proprio Ultron."""
    m = _ASKED.match(re.sub(r"^\W*ultron\W+", "", said.strip(), flags=re.I))
    if m:
        return m[1].strip()
    if not _STATE["on"]:
        return None
    if _CASA.search(said) and not re.search(r"\b(computador|notebook|pc|site|aba)\b", said, re.I):
        return said.strip()
    if pc_task or _PC_ONLY.search(said):
        return None
    return said.strip() or None


def blocked(question: str) -> str | None:
    if _do_portao(question):
        return "O portão eu não opero por aqui, senhor. Use o aplicativo da casa."
    return None


def _access() -> tuple[str, str] | None:
    url = os.environ.get("HOME_ASSISTANT_URL", "").strip().rstrip("/")
    token = os.environ.get("HOME_ASSISTANT_TOKEN", "").strip()
    return (url, token) if url and token else None


def _local_ha(host: str, token: str, question: str) -> str | None:
    """Frases fixas da casa (automacoes por voz do HA), como a Bruninha faz: na hora e
    sem gastar o Haiku. None quando o HA nao reconhece a frase."""
    try:
        r = httpx.post(
            f"{host}/api/conversation/process",
            json={
                "text": question,
                "language": "pt-BR",
                "agent_id": "conversation.home_assistant",
            },
            headers={"Authorization": f"Bearer {token}"},
            timeout=httpx.Timeout(12, connect=2.0),
        )
        r.raise_for_status()
        response = r.json().get("response") or {}
    except Exception as exc:  # noqa: BLE001
        logger.warning("Frases do HA falharam (%s)", type(exc).__name__)
        return None
    if response.get("response_type") == "error":
        return None
    speech = ((response.get("speech") or {}).get("plain") or {}).get("speech") or ""
    logger.warning("Frase fixa do HA atendida")
    return speech.strip() or "Feito."


def ask(conv: str, question: str) -> str | None:
    """Resposta falada do Haiku, ou None para o Ultron usar o modelo de sempre."""
    if time.monotonic() < _STATE["down"]:
        return None
    access = _access()
    if access is None:
        logger.warning("Haiku: acesso ao HA nao encontrado")
        return None
    host, token = access
    if _do_portao(question):  # segunda trava: nunca sai daqui para o HA
        return None
    local = _local_ha(host, token, question)
    if local:
        return local
    body = {"text": question, "language": "pt-BR", "agent_id": AGENT}
    old = _CONV.get(conv)
    if old and time.time() - old[1] < CONV_SECONDS:
        body["conversation_id"] = old[0]
    started = time.monotonic()
    try:
        r = httpx.post(
            f"{host}/api/conversation/process",
            json=body,
            headers={"Authorization": f"Bearer {token}"},
            timeout=httpx.Timeout(25, connect=2.0),
        )
        r.raise_for_status()
        data = r.json()
        response = data.get("response") or {}
        speech = (
            ((response.get("speech") or {}).get("plain") or {}).get("speech") or ""
        ).strip()
        if response.get("response_type") == "error" or not speech:
            raise ValueError("o agente respondeu com erro ou vazio")
    except Exception as exc:  # noqa: BLE001 - qualquer falha cai no modelo de sempre
        _STATE["down"] = time.monotonic() + 30
        logger.warning("Haiku falhou (%s); usando o modelo de sempre", type(exc).__name__)
        return None
    if data.get("conversation_id"):
        _CONV[conv] = (data["conversation_id"], time.time())
    logger.warning("Haiku respondeu em %.1fs", time.monotonic() - started)
    return speech


if __name__ == "__main__":  # autoteste sem rede
    assert command("Ultron, usa o haiku") and _STATE["on"]
    assert command("usa o modelo grátis") and not _STATE["on"]
    assert pick("Quem descobriu o Brasil?", False) is None
    assert pick("pergunta pro Haiku quem descobriu o Brasil", False) == "quem descobriu o Brasil"
    assert command("volta para o haiku")
    assert pick("Quem descobriu o Brasil?", False)
    assert pick("abre o youtube", True) is None
    assert pick("o que tem na minha tela", False) is None
    assert pick("me lembra de beber água", False) is None
    assert pick("liga a luz do quarto", False)
    assert blocked("abre o portão esquerdo") and not blocked("que horas o mercado fecha")
    assert pick("desliga a TV", True) and pick("pausa o projetor", True)
    assert pick("abre a aba da tv", True) is None
    assert blocked("fecha os portões") and blocked("destranca o cadeado")
    assert command("o haiku é um poema japonês") is None
    print("ok")
