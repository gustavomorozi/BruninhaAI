"""Portoes, trancas e fechaduras por voz. Desligado por padrao; quem liga e a pessoa, nos ajustes.

Em nenhum modo uma IA decide ou aciona: a frase vai uma unica vez ao agente local do Home
Assistant (conversation.home_assistant) e, se ele nao a reconhecer, nada acontece. So vale
no proprio PC. ASSISTANT_LOCKS:

- vazio: tudo recusado.
- "frase": so a frase completa do portao passa, com uma palavra-chave que apenas o Home
  Assistant conhece e confere. Aqui ela nao fica guardada.
- "tudo": o pedido passa depois de um "sim" falado.
"""

from __future__ import annotations

import logging
import os
import re
import threading
import time

import httpx

logger = logging.getLogger(__name__)

NAO_BATEU = "A casa não reconheceu esse pedido, então não fiz nada."
FALTA = "Para o portão, diga a frase completa, com o lado e a palavra-chave."
SEM_RESPOSTA = "Mandei o pedido do portão, mas a casa não confirmou. Confira antes de repetir."
ESPERE = "Muitas tentativas erradas no portão. Espere dez minutos ou use o aplicativo da casa."
_NOME = re.compile(r"\bport(?:[aã]o|[aã]ozinho)\b", re.I)
_VERBO = re.compile(r"\b(?:abr(?:e|ir|a|iu|i)|fech(?:a|ar|e))\b", re.I)
_LADO = re.compile(r"\b(?:esquerd[oa]|direit[oa])\b", re.I)
_NEGA = re.compile(r"\b(?:n[aã]o|nunca|nem|sem|se|quando|como|depois|ontem|amanh[aã])\b", re.I)
QUAL = "Qual dos dois portões?"  # sem dizer os lados: a resposta não pode parecer eco dela
CHAVE = "E a palavra-chave?"
DEIXEI = "Certo, não mexi no portão."
_DESISTE = re.compile(r"^\W*(?:n[aã]o|cancela\w*|deixa|esquece|para|nada)\b", re.I)
ESPERA = 45  # segundos para completar o pedido
_SIM = re.compile(r"^\W*(?:sim|confirm[oa]|pode|isso)(?:\W+(?:sim|confirmo|pode|abrir|fechar|por favor))*\W*$", re.I)
_ACAO = re.compile(r"\b(?:re)?(?:abr(?:e|ir|a|iu|i)|fech(?:a|ar|e|ou)|(?:des)?tranc(?:a|ar|ou|ue)|(?:des)?trav(?:a|ar|ou|e))\b", re.I)
_PERGUNTA = re.compile(r"\b(?:est[aá]|t[aá]|ficou|estado|situa[cç][aã]o)\b", re.I)
_pendente: dict[str, tuple[str, float]] = {}
_erros: list[float] = []
_trava = threading.Lock()


def modo() -> str:
    """"frase", "tudo" ou "" (desligado, tambem para qualquer valor desconhecido)."""
    valor = os.environ.get("ASSISTANT_LOCKS", "").strip().lower()
    return valor if valor in ("frase", "tudo") else ""


def ligado() -> bool:
    return bool(modo())


def completa(texto: str) -> bool:
    """Verbo, portao, um lado e mais alguma coisa curta (a palavra-chave, que so o HA conhece)."""
    from ultron.server.home_assistant_brain import _ENCHE

    if len(texto) > 120 or _NEGA.search(texto):
        return False
    if not (_NOME.search(texto) and _VERBO.search(texto) and len(_LADO.findall(texto)) == 1):
        return False
    resto = [
        p
        for p in re.findall(r"[^\W_]+", texto.lower())
        if p not in _ENCHE and not (_NOME.fullmatch(p) or _VERBO.fullmatch(p) or _LADO.fullmatch(p))
    ]
    return 1 <= len(resto) <= 6


def aguarda(conv: str) -> bool:
    """Ela perguntou o lado ou a palavra-chave e a resposta ainda vale."""
    dito = _pendente.get(conv)
    return bool(dito and time.monotonic() - dito[1] < ESPERA)


def _junta(antes: str, texto: str) -> str:
    """O pedido em partes vira a frase que a casa conhece: verbo, lado e o que foi dito como palavra-chave."""
    verbo = _VERBO.search(antes)
    lados = _LADO.findall(f"{antes} {texto}")
    if not verbo or len(lados) != 1:
        return f"{antes} {texto}"
    chave = _LADO.sub(" ", texto)
    chave = re.sub(r"\b(?:a )?(?:palavra[ -]?chave|senha|c[oó]digo)\b", " ", chave, flags=re.I)
    chave = re.sub(r"^\W*(?:(?:o|a|do|da|no|na|lado|[eé]|bruninha)\b\W*)+", "", chave, flags=re.I).split()
    meio = len(chave) // 2
    if meio and chave[:meio] == chave[meio:] and len("".join(chave[:meio])) >= 4:
        chave = chave[:meio]  # disse duas vezes seguidas
    acao = "fechar" if verbo[0].lower().startswith("fech") else "abrir"
    lado = "esquerdo" if lados[0].lower().startswith("e") else "direito"
    return " ".join([acao, "o portão", lado, *chave])


def conversa(conv: str, texto: str, acesso: tuple[str, str] | None) -> str | None:
    """A resposta dela, ou None se a fala nao e do portao."""
    if modo() == "tudo":
        return _liberado(conv, texto, acesso)
    return _com_frase(conv, texto, acesso)


def _liberado(conv: str, texto: str, acesso: tuple[str, str] | None) -> str | None:
    """Modo "tudo": pergunta de estado vai direto; ordem espera o "sim"."""
    from ultron.server.home_assistant_brain import _names_gate

    esperava = aguarda(conv)
    antes = _pendente.pop(conv, ("", 0.0))[0]
    if esperava and _SIM.match(texto):
        return _manda(antes, acesso)
    if not _names_gate(texto):
        return DEIXEI if esperava and _DESISTE.search(texto) else None
    texto = re.sub(r"\s+", " ", texto).strip()
    if len(texto) > 120:
        return None
    if _ACAO.search(texto) and not _NEGA.search(texto):
        _pendente[conv] = (texto, time.monotonic())
        return f"Você pediu: {texto.rstrip('.!? ')}. Confirma?"
    return _manda(texto, acesso) if _PERGUNTA.search(texto) and not _ACAO.search(texto) else None


def _com_frase(conv: str, texto: str, acesso: tuple[str, str] | None) -> str | None:
    """Modo "frase". Junta o pedido dito em partes."""
    from ultron.server.home_assistant_brain import _PORTAO

    esperava = aguarda(conv)
    antes = _pendente.pop(conv, ("", 0.0))[0]
    juntar = False
    if not _PORTAO.search(texto):
        if not esperava:
            return None
        if _DESISTE.search(texto):
            return DEIXEI
        if len(texto.split()) > 6:  # mudou de assunto
            return None
        juntar = True
    texto = re.sub(r"(?<!\d)[.,!?;:]+|[.,!?;:]+(?!\d)", " ", texto)  # o ponto de cada parte
    texto = re.sub(r"\s+", " ", texto).strip()
    # codigo dito digito por digito: "4, 5 6" e a transcricao "4 para 5" viram um numero so
    texto = re.sub(r"(?<!\d)\d(?:[\s,.-]+(?:(?:para|e)\s+)?\d(?!\d))+", lambda m: re.sub(r"\D", "", m[0]), texto)
    texto = re.sub(r"(?<!\d)(\d{4,})(?:[\s,.-]*\1)+(?!\d)", r"\1", texto)
    if juntar:
        texto = _junta(antes, texto)
    if completa(texto):
        return pede(texto, acesso)
    if _NEGA.search(texto) or not (_NOME.search(texto) and _VERBO.search(texto)):
        return FALTA
    lados = len(_LADO.findall(texto))
    if lados > 1 or len(texto) > 120:
        return FALTA
    _pendente[conv] = (texto, time.monotonic())
    return CHAVE if lados else QUAL


def pede(texto: str, acesso: tuple[str, str] | None) -> str:
    """Repassa a frase uma vez, sem repetir nem tentar outro caminho."""
    return _manda(texto, acesso) if completa(texto) else FALTA


def _manda(texto: str, acesso: tuple[str, str] | None) -> str:
    if not acesso:
        return "Não consegui falar com a casa, então não mexi no portão."
    with _trava:
        agora = time.monotonic()
        _erros[:] = [t for t in _erros if agora - t < 600]
        if len(_erros) >= 5:
            return ESPERE
        host, token = acesso
        try:
            r = httpx.post(
                f"{host}/api/conversation/process",
                json={"text": texto.strip(), "language": "pt-BR", "agent_id": "conversation.home_assistant"},
                headers={"Authorization": f"Bearer {token}"},
                timeout=httpx.Timeout(12, connect=2.0),
            )
            r.raise_for_status()
            resposta = r.json().get("response") or {}
        except httpx.ConnectError:
            return "Não consegui falar com a casa, então não mexi no portão."
        except Exception as exc:  # noqa: BLE001
            logger.warning("Portao: sem confirmacao (%s)", type(exc).__name__)
            return SEM_RESPOSTA
        if resposta.get("response_type") == "error":
            _erros.append(agora)
            return NAO_BATEU
    fala = ((resposta.get("speech") or {}).get("plain") or {}).get("speech") or ""
    return fala.strip() or "Feito."
