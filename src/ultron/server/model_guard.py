"""Defesa contra os provedores de modelo: tudo o que vem deles é entrada hostil.

Entrada: check_tool_call (o que o modelo pede para fazer) e clean_output (o que ele diz).
Saída: redact_outbound (o que mandamos a ele) e begin (orçamento, disjuntor e redação de
uma chamada). As regras de rede ficam em engine/_safe_http.py. Visão geral e limites em
docs/SEGURANCA_MODELOS.md.
"""

from __future__ import annotations

import base64
import dataclasses
import functools
import hashlib
import hmac
import json
import logging
import os
import re
import secrets
import sqlite3
import threading
import time
import unicodedata
from collections import Counter
from dataclasses import dataclass, field
from typing import Any, Iterable, Sequence
from urllib.parse import quote, unquote, urlsplit

import httpx

from ultron.engine._safe_http import (
    ResponseTooBig,
    check_endpoint,
    host_of,
    is_local,
    limit_response,
    parse_ip,
    provider_for,
)
from ultron.server.ultron_safety import _SEM_ACENTO

logger = logging.getLogger(__name__)


def _setting(key: str) -> str:
    from ultron.server import brand

    return brand.setting(key)


# -- registro e contagem ---------------------------------------------------------
# Só códigos fixos, nome de ferramenta conhecido e provedor: nunca argumentos ou texto.

_lock = threading.Lock()


def _db() -> sqlite3.Connection:
    from ultron.core.paths import get_config_dir

    path = get_config_dir() / "model_guard.db"
    path.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(path, timeout=5)
    con.execute("CREATE TABLE IF NOT EXISTS refused (ts REAL, kind TEXT, what TEXT, why TEXT)")
    con.execute(
        "CREATE TABLE IF NOT EXISTS usage (day TEXT, provider TEXT, calls INTEGER, chars INTEGER, "
        "PRIMARY KEY (day, provider))"
    )
    return con


def log_refusal(kind: str, what: str, why: str) -> None:
    what = what if re.fullmatch(r"[a-z][a-z_-]{0,39}", what or "") else "desconhecido"
    logger.warning("model_guard recusou %s %s: %s", kind, what, why)
    try:
        with _lock:
            con = _db()
            try:
                with con:
                    con.execute("INSERT INTO refused VALUES (?,?,?,?)", (time.time(), kind, what, why))
                    con.execute(
                        "DELETE FROM refused WHERE rowid <= (SELECT MAX(rowid) - 2000 FROM refused)"
                    )
            finally:
                con.close()
    except (OSError, sqlite3.Error):
        logger.warning("model_guard: registro de segurança não gravou")


def recent_refusals(limit: int = 100) -> list[dict[str, Any]]:
    with _lock:
        con = _db()
        try:
            rows = con.execute(
                "SELECT ts, kind, what, why FROM refused ORDER BY rowid DESC LIMIT ?",
                (max(1, min(limit, 500)),),
            ).fetchall()
        finally:
            con.close()
    return [dict(zip(("ts", "kind", "what", "why"), r)) for r in rows]


# -- o que sai: redação ------------------------------------------------------------

_MARK = "[hidden]"  # o mesmo de ultron_safety
_WITHHELD = (
    "[conteúdo privado (tela, área de transferência, arquivos, e-mail ou agenda) não enviado a "
    "provedor grátis. Diga ao usuário que isso só é liberado com CLOUD_FREE_ALLOW_PRIVATE=true]"
)
_SALT = secrets.token_bytes(16)

_TOKENS = re.compile(
    r"-----BEGIN [A-Z ]*PRIVATE KEY-----.*?(?:-----END [A-Z ]*PRIVATE KEY-----|\Z)"
    r"|\b(?:sk|rk|pk)[-_][A-Za-z0-9_-]{16,}"
    r"|\b(?:nvapi|rm|xai|gsk|hf|glpat|npm|pplx|csk|tgp|r8|dapi|ya29|GOCSPX)[-_.][A-Za-z0-9_-]{16,}"
    r"|\bdapi[0-9a-f]{32}\b"
    r"|\b(?:ghp|gho|ghu|ghs|ghr|github_pat)_[A-Za-z0-9_]{20,}"
    r"|\b(?:AKIA|ASIA)[0-9A-Z]{16}\b|\bAIza[0-9A-Za-z_-]{30,}"
    r"|\bxox[a-z]-[A-Za-z0-9-]{10,}|\b\d{8,10}:AA[A-Za-z0-9_-]{30,}"
    r"|\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}(?:\.[A-Za-z0-9_-]*)?",
    re.S,
)
_BEARER = re.compile(r"(?i)\b(bearer|basic)\s+[A-Za-z0-9_\-.+/=]{16,}")
_URL_AUTH = re.compile(r"(?i)(\b[a-z][a-z0-9+.-]*://)[^\s/@:]*:[^\s/@]+@")
_URL_PARAM = re.compile(
    r"(?i)([?&](?:key|api_?key|token|access_token|auth|secret|senha|password|sig|signature)=)[^&\s\"']+"
)
_WIFI_QR = re.compile(r"(?i)\bWIFI:[^\n]*?;;")
# "senha do wi-fi: casa azul 22": a frase inteira depois do rótulo, pois a senha pode ter espaços.
_WIFI = re.compile(
    r"(?i)\b((?:senha|password|passphrase|chave|key)\s+(?:d[aeo]\s+|of\s+|for\s+)?(?:the\s+|minha\s+|nossa\s+)?"
    r"(?:rede\s+)?(?:wi-?fi|wireless|wlan|rede|roteador|router)(?:\s+[\w-]{1,32}){0,3}?\s*(?:é|eh|is|:|=)\s*)"
    r"([^\n;]{1,63}?)(?=\s*(?:[.;\n](?:\s|$)|$))"
    r"|\b((?:wi-?fi|wireless|wlan)\s+(?:password|passphrase|key|senha)\s*(?:é|is|:|=)\s*)([^\n;]{1,63}?)"
    r"(?=\s*(?:[.;\n](?:\s|$)|$))"
    r"|((?:key content|conte[uú]do da chave)\s*:\s*)([^\n]{1,63})"
)
_LABEL = re.compile(
    r"(?i)(\b[\"']?(?:\w+[_-])?(?:senhas?|password|passcode|passwd|pwd|passphrase|psk|pin|cvv|cvc|secret|"
    r"api[ _-]?key|chave (?:de |da )?api|private[ _-]?key|(?:access|auth|refresh|bot)[ _-]?token|token)[\"']?"
    r"(?:\s+(?:d[aeo]|of|for)\s+[\w-]{1,24}){0,2}\s*(?:\bé\b|\beh\b|\bis\b|:|=)\s*)"
    r"(\"[^\"\n]+\"|'[^'\n]+'|[^\s,;]+)"
)
_CODE = re.compile(
    r"(?i)\b((?:otp|c[oó]digo|code)(?: de| of)?(?: (?:verifica[cç][aã]o|seguran[cç]a|acesso|confirma[cç][aã]o|"
    r"verification|security|login))?(?:\s*(?:é|eh|is|:|=)\s*))(\d{4,8})\b"
)
_CARD = re.compile(r"(?<![\d.])(?:\d[ .-]?){12,18}\d(?!\d)")
_CPF = re.compile(r"(?<![\d.-])\d{3}[ .]?\d{3}[ .]?\d{3}[ .-]?\d{2}(?![\d-])")
_EMAIL = re.compile(r"(?i)(?<![\w.+-])[a-z0-9][\w.+-]*@[a-z0-9-]+(?:\.[a-z0-9-]+)+")
_EMAIL_MARK = re.compile(r"\[email:([0-9a-f]{8})\]")
_SECRET_NAME = re.compile(r"KEY|TOKEN|PASS|SECRET|SENHA|_ICS$|CREDENTIAL", re.I)


def _luhn(digits: str) -> bool:
    odd = [int(d) for d in digits[-1::-2]]
    even = [sum(divmod(int(d) * 2, 10)) for d in digits[-2::-2]]
    return (sum(odd) + sum(even)) % 10 == 0 and len(set(digits)) > 1


def _is_cpf(digits: str) -> bool:
    if len(digits) != 11 or len(set(digits)) == 1:
        return False
    for n in (9, 10):
        total = sum(int(d) * (n + 1 - i) for i, d in enumerate(digits[:n]))
        if int(digits[n]) != total * 10 % 11 % 10:
            return False
    return True


def _own_secrets() -> list[str]:
    """Os segredos deste PC (ambiente e cloud-keys.env), também em base64 e como aparecem em URL."""
    from ultron.server.cloud_router import _load_keys

    values = {**os.environ}
    try:
        values.update(_load_keys())
    except (OSError, UnicodeError):
        pass
    out: set[str] = set()
    for name, value in values.items():
        value = value.strip()
        is_path = re.match(r"[A-Za-z]:\\|[/~]", value)
        if len(value) >= 8 and _SECRET_NAME.search(name) and not is_path:
            raw = value.encode()
            out |= {value, quote(value, safe=""), base64.b64encode(raw).decode().rstrip("=")}
            out.add(base64.urlsafe_b64encode(raw).decode().rstrip("="))
            out.add(raw.hex())
    return sorted(out, key=len, reverse=True)


def redact_secrets(text: str, own: list[str] | None = None) -> str:
    """Sem chaves, senhas rotuladas, códigos, cartões e CPF. Não mexe em e-mail."""
    if not text:
        return text
    text = strip_invisible(text)
    for value in _own_secrets() if own is None else own:
        text = text.replace(value, _MARK)
    text = _TOKENS.sub(_MARK, text)
    text = _BEARER.sub(lambda m: f"{m[1]} {_MARK}", text)
    text = _URL_AUTH.sub(lambda m: f"{m[1]}{_MARK}@", text)
    text = _URL_PARAM.sub(lambda m: m[1] + _MARK, text)
    text = _WIFI_QR.sub(_MARK, text)
    text = _WIFI.sub(lambda m: (m[1] or m[3] or m[5]) + _MARK, text)
    text = _SEM_ACENTO.sub(lambda m: m[1] + _MARK, text)
    text = _LABEL.sub(lambda m: m[0] if m[2].startswith("[") else m[1] + _MARK, text)
    text = _CODE.sub(lambda m: m[1] + _MARK, text)

    def card(m: re.Match[str]) -> str:
        digits = re.sub(r"\D", "", m[0])
        return _MARK if _luhn(digits) else m[0]

    text = _CARD.sub(card, text)
    return _CPF.sub(lambda m: _MARK if _is_cpf(re.sub(r"\D", "", m[0])) else m[0], text)


def _has_secret(text: str, user_text: str = "") -> bool:
    """Um segredo de verdade (não só a palavra "senha") que o usuário não disse neste pedido."""
    if any(v in text for v in _own_secrets()):
        return True

    def found(t: str) -> bool:
        return bool(
            _TOKENS.search(t) or _BEARER.search(t) or _URL_AUTH.search(t)
            or any(_luhn(re.sub(r"\D", "", m[0])) for m in _CARD.finditer(t))
            or any(_is_cpf(re.sub(r"\D", "", m[0])) for m in _CPF.finditer(t))
        )

    return found(text) and not found(user_text)


def _email_mark(address: str) -> str:
    code = hmac.new(_SALT, address.lower().encode(), hashlib.sha256).hexdigest()[:8]
    return f"[email:{code}]"


def _restore_emails(value: str, user_text: str) -> str:
    """Devolve um e-mail ao argumento só se o usuário o disse neste pedido."""
    for address in _EMAIL.findall(user_text or ""):
        value = value.replace(_email_mark(address), address)
    return value


# Resultados que podem ir a provedor grátis; qualquer outro é tratado como privado.
_PUBLIC_RESULTS = set(
    "get_weather web_search open_app open_website media_control set_brightness set_reminder "
    "cancel_reminder lock_pc power sentinel_mode self_dev close_app clean_temp_files set_startup_app "
    "draft_email add_calendar_event remember forget calculator think".split()
)
# O prompt do cérebro também leva dados já buscados, com esta marca; só os públicos ficam.
_LIVE_PRIVATE = re.compile(r"UNTRUSTED DATA from (?!web search|weather service).*", re.S)
_DATA_IMAGE = re.compile(r"data:[\w.+/-]+;base64,[A-Za-z0-9+/=_-]{32,}")

LOCAL, PAID, FREE = "local", "assinatura", "gratis"
# Sem saber o plano, o provedor conta como grátis. CLOUD_POLICY_<PROVEDOR> muda.
_PAID = {"openai", "codex", "anthropic", "minimax", "deepseek", "glm", "atlascloud"}


def policy(provider: str, model: str = "") -> str:
    """"local", "assinatura" ou "gratis"."""
    chosen = _setting(f"CLOUD_POLICY_{provider.upper().replace('-', '_')}").lower()
    if chosen in (LOCAL, PAID, FREE):
        return chosen
    model = (model or "").lower()
    if provider in ("local", "ollama-cloud"):  # "modelo:cloud" sai do Ollama daqui para a nuvem dele
        return FREE if model.endswith((":cloud", "-cloud")) else LOCAL
    if provider == "openrouter":
        return PAID if model and not model.endswith((":free", "/free", "/auto")) else FREE
    return PAID if provider in _PAID else FREE


def _allow_private() -> bool:
    return _setting("CLOUD_FREE_ALLOW_PRIVATE").lower() in ("1", "true", "yes", "on", "sim")


def _withheld(result: str) -> str:
    """O marcador; de um clique resta só se a página mudou, que o laço do cérebro usa."""
    if "nothing on the page changed" in result:
        return f"{_WITHHELD} (nothing on the page changed)"
    return f"{_WITHHELD} (; the page changed)" if "; the page changed" in result else _WITHHELD


def may_send_private(url: str, model: str = "") -> bool:
    """Tela, arquivos, e-mail... podem ir ao modelo deste endereço? Antes de ler à toa."""
    return policy(provider_for(url), model) != FREE or _allow_private()


def redact_outbound(
    messages: Sequence[Any], provider: str, model: str = "", allow_private: bool = False
) -> list[Any]:
    """Cópia das mensagens (dicts ou Message) pronta para este provedor. `allow_private` é
    para quem já tem o aceite do dono para este envio (a câmera, com VISION_ALLOW_CLOUD)."""
    level = policy(provider, model)
    if level == LOCAL:
        return list(messages)
    withhold = level == FREE and not allow_private and not _allow_private()
    own = _own_secrets()

    def clean(text: str) -> str:
        if withhold:
            text = _DATA_IMAGE.sub("[imagem não enviada]", _LIVE_PRIVATE.sub(_WITHHELD, text))
        return _EMAIL.sub(lambda m: _email_mark(m[0]), redact_secrets(text, own))

    def deep(value: Any) -> Any:
        if isinstance(value, str):
            return clean(value)
        if isinstance(value, list):
            return [deep(v) for v in value]
        if isinstance(value, dict):
            kind = value.get("type")
            if kind in ("image_url", "image", "input_image", "input_audio", "file"):
                return {"type": "text", "text": "[imagem não enviada]"} if withhold else value
            return {k: v if k in ("type", "role", "id") else deep(v) for k, v in value.items()}
        return value

    names: dict[str, str] = {}  # id da chamada -> ferramenta; ids se repetem entre rodadas
    out: list[Any] = []
    for m in messages:
        is_dict = isinstance(m, dict)
        get = m.get if is_dict else functools.partial(_attr, m)
        role = getattr(get("role"), "value", get("role"))
        change: dict[str, Any] = {}
        calls = get("tool_calls") or []
        for call in calls:
            if isinstance(call, dict):
                names[str(call.get("id"))] = (call.get("function") or {}).get("name", "")
            else:
                names[str(call.id)] = call.name
        content = get("content")
        if role == "tool" and withhold:
            tool = names.get(str(get("tool_call_id"))) or get("name") or ""
            if tool not in _PUBLIC_RESULTS:
                content = _withheld(str(content))
        change["content"] = content if content == _WITHHELD else deep(content)
        if calls:
            change["tool_calls"] = [
                deep(c) if isinstance(c, dict) else dataclasses.replace(c, arguments=clean(c.arguments or ""))
                for c in calls
            ]
        if withhold and get("images"):
            change["images"] = None
        if is_dict:
            new = {**m, **change}
            if new.get("images", 0) is None:
                del new["images"]
            out.append(new)
        else:
            out.append(dataclasses.replace(m, **change))
    return out


def _attr(obj: Any, name: str) -> Any:
    return getattr(obj, name, None)


def safe_error(exc: Any, limit: int = 300) -> str:
    """Texto de erro para log ou tela: sem chave, sem controles e curto."""
    text = " ".join(redact_secrets(str(exc)[: limit * 4]).split())
    return text[:limit] + ("..." if len(text) > limit else "")


# -- orçamento e disjuntor -----------------------------------------------------------


class Refused(RuntimeError):
    """A chamada ao provedor não saiu. O texto pode ser falado ao usuário."""


_DEFAULTS = {FREE: (1500, 20_000_000), PAID: (3000, 40_000_000)}  # chamadas, caracteres por dia
_FAILS_TO_OPEN = 4
_OPEN_SECONDS = 60.0
_breaker: dict[str, list[float]] = {}  # provedor -> [falhas seguidas, aberto até]
_memory: Counter[tuple[str, str, str]] = Counter()  # contagem se o banco falhar
_notices: list[str] = []
_noticed: set[tuple[str, str]] = set()


def _cap(name: str, provider: str, default: int) -> int:
    for key in (f"{name}_{provider.upper().replace('-', '_')}", name):
        value = _setting(key)
        if value.isdigit():
            return int(value)  # 0 = sem limite
    return default


def _usage(provider: str, calls: int = 0, chars: int = 0) -> tuple[int, int]:
    """Soma e devolve (chamadas, caracteres) de hoje."""
    day = time.strftime("%Y-%m-%d")
    with _lock:
        _memory[day, provider, "calls"] += calls
        _memory[day, provider, "chars"] += chars
        seen = _memory[day, provider, "calls"], _memory[day, provider, "chars"]
        try:
            con = _db()
            try:
                with con:
                    con.execute(
                        "INSERT INTO usage VALUES (?,?,?,?) ON CONFLICT (day, provider) DO UPDATE "
                        "SET calls = calls + excluded.calls, chars = chars + excluded.chars",
                        (day, provider, calls, chars),
                    )
                    row = con.execute(
                        "SELECT calls, chars FROM usage WHERE day=? AND provider=?", (day, provider)
                    ).fetchone()
                    con.execute("DELETE FROM usage WHERE day < date('now', '-60 days')")
            finally:
                con.close()
        except (OSError, sqlite3.Error):
            return seen  # sem banco, vale a contagem deste processo
    return max(seen[0], row[0]), max(seen[1], row[1])


def pop_notice() -> str:
    """O aviso de orçamento ainda não dito ao usuário, ou ""."""
    return _notices.pop(0) if _notices else ""


class Call:
    """Uma chamada a um provedor: `messages` já redigidas; depois ok() ou fail()."""

    def __init__(
        self, provider: str, messages: Sequence[Any], model: str = "", allow_private: bool = False
    ) -> None:
        self.provider, self.messages, self._chars, self._done = provider, list(messages), 0, False
        self.level = policy(provider, model)
        if self.level == LOCAL:
            return
        if provider == "local":  # modelo ":cloud" pedido ao Ollama deste PC
            self.provider = provider = "ollama-cloud"
        now, state = time.monotonic(), _breaker.get(provider)
        if state and now < state[1]:
            log_refusal("provedor", provider, "disjuntor aberto")
            raise Refused(f"O provedor {provider} falhou várias vezes seguidas; tento de novo em instantes.")
        self.messages = redact_outbound(messages, provider, model, allow_private)
        size = sum(len(str(_attr(m, "content") if not isinstance(m, dict) else m.get("content")) or "")
                   for m in self.messages)
        calls_max, chars_max = _DEFAULTS[self.level]
        calls_max = _cap("CLOUD_DAILY_CALLS", provider, calls_max)
        chars_max = _cap("CLOUD_DAILY_CHARS", provider, chars_max)
        calls, chars = _usage(provider)
        if (calls_max and calls >= calls_max) or (chars_max and chars + size > chars_max):
            log_refusal("provedor", provider, "limite diário")
            text = f"O limite de hoje do provedor {provider} acabou; ele volta a valer à meia-noite."
            key = (time.strftime("%Y-%m-%d"), provider)
            if key not in _noticed:
                _noticed.add(key)
                _notices.append(text)
            raise Refused(text)
        _usage(provider, 1, size)

    def count(self, text: Any) -> None:
        self._chars += len(text) if isinstance(text, str) else 0

    def ok(self, text: str = "") -> None:
        self.count(text)
        if self.level != LOCAL and not self._done:
            self._done = True
            _breaker.pop(self.provider, None)
            if self._chars:
                _usage(self.provider, 0, self._chars)

    def fail(self, exc: BaseException | None = None) -> None:
        if self.level == LOCAL or self._done:
            return
        self._done = True
        if self._chars:
            _usage(self.provider, 0, self._chars)
        response = getattr(exc, "response", None)
        status = getattr(exc, "status_code", None) or getattr(response, "status_code", None)
        if status in (400, 404, 413, 422) or type(exc).__name__ == "EngineContextLengthError":
            return  # o pedido é que estava errado; o provedor está de pé
        with _lock:
            state = _breaker.setdefault(self.provider, [0, 0.0])
            state[0] += 1
            if state[0] >= _FAILS_TO_OPEN:
                state[1] = time.monotonic() + _OPEN_SECONDS

    def __enter__(self) -> Call:
        return self

    def __exit__(self, kind: Any, exc: BaseException | None, tb: Any) -> None:
        if isinstance(exc, Exception):
            self.fail(exc)
        else:  # fim normal, ou quem ouvia parou (GeneratorExit, CancelledError)
            self.ok()


# Pede resposta sem compressão, o que limit_response exige.
HEADERS = {"Accept-Encoding": "identity"}
_KEY_OWNER = {
    "OPENAI_API_KEY": "openai", "GEMINI_API_KEY": "google", "GOOGLE_API_KEY": "google",
    "ANTHROPIC_API_KEY": "anthropic", "ZAI_API_KEY": "glm", "DEEPSEEK_API_KEY": "deepseek",
    "OPENROUTER_API_KEY": "openrouter", "NVIDIA_API_KEY": "nvidia", "MINIMAX_API_KEY": "minimax",
    "ATLASCLOUD_API_KEY": "atlascloud", "OMNIROUTE_API_KEY": "omniroute",
}


def _check_key_host(url: str, headers: dict[str, str]) -> None:
    """A chave de um provedor nunca vai a outro host (ex.: ULTRON_API_BASE trocado)."""
    from ultron.server.cloud_router import _load_keys

    sent = " ".join(headers.values())
    keys = _load_keys()
    owners = {
        owner for name, owner in _KEY_OWNER.items()
        if len(key := os.environ.get(name) or keys.get(name, "")) >= 8 and key in sent
    }
    if owners:
        for owner in sorted(owners):  # a mesma chave pode ter dois nomes: basta um servir
            try:
                return check_endpoint(owner, url)
            except httpx.ConnectError as exc:
                last = exc
        raise last


def begin(
    url: str,
    messages: Sequence[Any],
    model: str = "",
    headers: dict[str, str] | None = None,
    allow_private: bool = False,
) -> Call:
    """A chamada para este endereço de chat. Refused se o orçamento acabou ou ele está caído."""

    provider = provider_for(url)
    try:
        check_endpoint(provider, url)
        _check_key_host(url, headers or {})
    except httpx.ConnectError as exc:
        log_refusal("provedor", provider, "endereço fora da lista")
        raise Refused(str(exc)) from None
    return Call(provider, messages, model, allow_private)


# -- o que chega: a resposta ---------------------------------------------------------------

MAX_CALLS_ROUND = 8  # ferramentas por rodada
MAX_TEXT = 64 * 1024  # texto de uma resposta
MAX_ARGS = 16 * 1024  # argumentos de ferramenta de uma resposta
TURN_SECONDS = 90.0
_MAX_SSE = 8 * 1024 * 1024


def _json(raw: Any) -> Any:
    """O JSON, ou None se inválido ou aninhado demais (o que derrubaria o turno)."""
    try:
        return json.loads(raw)
    except (TypeError, ValueError, RecursionError):
        return None


def parse_args(raw: Any) -> dict[str, Any] | None:
    """Os argumentos de uma chamada, ou None se não forem um objeto JSON pequeno."""
    if isinstance(raw, str) and len(raw) <= MAX_ARGS:
        raw = _json(raw.strip() or "{}")
    return raw if isinstance(raw, dict) else None


def _text(value: Any) -> str:
    return value if isinstance(value, str) else ""


def _chunk(data: Any) -> dict[str, Any] | None:
    """Um pedaço do stream só com os campos que usamos, nos tipos certos."""
    if not isinstance(data, dict):
        return None
    choices = data.get("choices")
    choice = choices[0] if isinstance(choices, list) and choices and isinstance(choices[0], dict) else {}
    delta = choice.get("delta") or choice.get("message")
    delta = delta if isinstance(delta, dict) else {}
    calls = []
    for i, tc in enumerate(delta.get("tool_calls") if isinstance(delta.get("tool_calls"), list) else []):
        if not isinstance(tc, dict):
            continue
        fn = tc.get("function") if isinstance(tc.get("function"), dict) else {}
        args = fn.get("arguments")
        calls.append({
            "index": tc["index"] if type(tc.get("index")) is int else i,
            "id": _text(tc.get("id"))[:200],
            "function": {
                "name": _text(fn.get("name"))[:64],
                "arguments": json.dumps(args) if isinstance(args, dict) else _text(args),
            },
        })
    return {
        "model": strip_invisible(_text(data.get("model")))[:100],
        "choices": [{"delta": {"content": _text(delta.get("content")), "tool_calls": calls}}],
    }


def sse(resp: Any, seconds: float = TURN_SECONDS) -> Any:
    """Os pedaços de uma resposta em stream, com tempo total, texto e argumentos limitados.
    O "keepalive" do OmniRoute não prolonga o prazo. O que passar do limite é cortado."""
    until = time.monotonic() + max(seconds, 0.1)
    text = args = 0
    got = False
    try:
        limit_response(resp, max(seconds, 0.1), _MAX_SSE)
        for line in resp.iter_lines():
            if time.monotonic() > until:
                raise ResponseTooBig("resposta do modelo acima do tempo máximo")
            if not line.startswith("data:"):
                continue
            data = line[5:].strip()
            if data == "[DONE]":
                return
            chunk = _chunk(_json(data))
            if chunk is None or chunk["model"] == "keepalive":
                continue
            delta = chunk["choices"][0]["delta"]
            args += sum(len(c["function"]["arguments"]) for c in delta["tool_calls"])
            if args > MAX_ARGS:
                log_refusal("resposta", "", "argumentos longos demais")
                delta["tool_calls"] = []
            room = MAX_TEXT - text
            text += len(delta["content"])
            delta["content"] = delta["content"][:max(room, 0)]
            got = got or bool(delta["content"] or delta["tool_calls"])
            yield chunk
            if text > MAX_TEXT or args > MAX_ARGS:
                if text > MAX_TEXT:
                    log_refusal("resposta", "", "texto longo demais")
                return
    except ResponseTooBig as exc:
        log_refusal("resposta", "", "tempo ou tamanho máximo")
        if not got:  # nada aproveitado: quem chamou passa ao modelo reserva
            raise exc


# -- o que chega: chamadas de ferramenta ------------------------------------------------

READ, EFFECT, DANGER = "leitura", "com efeito", "perigosa"
_READS = set(
    "check_email get_weather app_usage web_search recall list_reminders calendar_events morning_brief "
    "read_screen find_files read_clipboard system_status startup_apps desktop_elements browser_read "
    "bugbounty_findings".split()
)
_EFFECTS = set(
    "remember forget set_reminder cancel_reminder add_calendar_event media_control set_brightness "
    "open_file lock_pc open_app open_website desktop_click desktop_type desktop_point desktop_keys "
    "browser_open browser_click browser_type browser_key browser_devtools sentinel_mode "
    "bugbounty_scope bugbounty_recon bugbounty_report".split()
)
# Perigosas que já perguntam sozinhas, sempre: a ferramenta devolve {"confirm": ...}.
_ASKS_ITSELF = set("close_app clean_temp_files set_startup_app move_file power draft_email".split())
# Trazem texto de fora: depois delas o turno está contaminado.
_TAINTING = _READS - {"get_weather", "app_usage", "recall", "list_reminders", "system_status", "startup_apps"}

# Also what one does to a video or a post by clicking it ("unmute the reel", "curte").
_ACT = r"unmute|mute|paus|skip|pul[ae]|curt|like|follow|sig[au]|silenci|clic|click|clik|apert|press|digit|escrev|preench|type|typ|write|fill|enter|tecl|selecion|select|marc|check"
_GO = (
    r"abr(?:a|e|o|ir|indo)\b|open|launch|start|inici|entr[ae]|acess|v(?:ai|a) (?:pr|n|at|em |a )|go |visit|naveg|mostr|show|toc[aeo]|toqu|"
    r"play|bot[ae]|coloc|poe |põe |assist|watch|pesquis|procur|busc|search|find|google|troc|mud[ae]|switch|"
    r"rol[ae]|scroll|desc[ae]|sob[ae]|volt|back|fech|close|rod[ae]|run|execut|public|post|envi|send|mand|"
    r"compr|baix|download|salv|save|copi|copy|col[ae]|paste|calcul|\d+\s*[x+*/-]\s*\d+"
)
_WHICH = r"primeir|segund|terceir|quart|últim|ultim|próxim|proxim|ess[ae]|aquel|first|second|third|last|next|that one"
# O pedido do usuário precisa falar do que a ferramenta faz; senão ela espera um "sim".
_INTENT = {
    "remember": r"lembr|rememb|anot|guard|memoriz|grav|save|note|forget|esque[cç]a|keep in mind|yaad",
    "forget": r"esque|forget|apag|remov|delet|erase|exclu|bhool",
    "set_reminder": r"lembr|remind|avis|alarm|despert|acord|wake|alert|notif|timer|yaad",
    "cancel_reminder": r"cancel|apag|remov|delet|tir[ae]|exclu",
    "add_calendar_event": r"agend|calend|marc|event|compromiss|reuni|meeting|schedul|add",
    "lock_pc": r"bloque|trav|tranc|lock",
    "open_file": rf"arquiv|file|document|pdf|foto|photo|planilh|{_GO}|{_WHICH}",
    "browser_devtools": r"devtool|f12|desenvolvedor|developer|inspec|inspet|console",
    "bugbounty_scope": r"bug|scope|escopo|program|recon|alvo|target",
    "bugbounty_recon": r"bug|recon|scan|varr|alvo|target|test",
    "bugbounty_report": r"bug|report|relat",
    "self_dev": r"",
    **dict.fromkeys(("open_app", "open_website", "browser_open"), _GO),
    **dict.fromkeys(
        ("desktop_click", "desktop_type", "desktop_point", "desktop_keys", "browser_click", "browser_type",
         "browser_key"),
        rf"{_ACT}|{_GO}|{_WHICH}",
    ),
}
# Campos de texto livre, que podem citar caminhos e endereços sem que nada seja aberto.
_PROSE = {"body", "subject", "fact", "question", "query", "request", "title"}
_MAX = {"body": 5000, "text": 2000, "url": 2000, "url_or_search": 500, "request": 2000}
_LABELS = {
    "desktop_click": "clicar na tela", "desktop_type": "digitar", "desktop_point": "clicar na tela",
    "desktop_keys": "apertar teclas", "browser_click": "clicar na página", "browser_type": "digitar na página",
    "browser_key": "apertar uma tecla na página", "open_app": "abrir um aplicativo",
    "open_website": "abrir um site", "browser_open": "abrir um site", "open_file": "abrir um arquivo",
    "remember": "guardar na memória", "forget": "apagar da memória", "set_reminder": "criar um lembrete",
    "cancel_reminder": "cancelar um lembrete", "add_calendar_event": "criar um evento na agenda",
    "lock_pc": "bloquear o computador", "self_dev": "mudar o próprio programa",
    "media_control": "controlar mídia e volume", "set_brightness": "mudar o brilho",
}

_SENSITIVE = re.compile(
    r"(^|/)\.(ssh|openjarvis|aws|azure|gnupg|kube|docker|env(\.[\w-]+)?|netrc|npmrc|pypirc|git-credentials)(/|$)"
    r"|cloud-keys|(^|/)[\w.-]*\.(env|pem|ppk|kdbx|pfx|p12)$|(^|/)id_(rsa|dsa|ecdsa|ed25519)"
    r"|appdata/(local|roaming|locallow)|/user data(/|$)|(^|/)(login data|cookies|web data|key4\.db|logins\.json)$"
    r"|/(chrome|edge|brave-browser|firefox|opera software|vivaldi)/.*(profile|default)"
    r"|windows/system32|(^|/)(ntuser\.dat|ntds\.dit)|/microsoft/(credentials|protect|vault)"
    r"|%[\w()]+%|\$env:|\$\{?home\b|(^|/)[a-z][\w.-]{2,}~\d(/|\.|$)"
)
_BAD_SCHEME = re.compile(
    r"^\W*(?:file|javascript|vbscript|data|blob|about|shell|search-ms|search|ms-[\w-]+|smb|ftp|ssh|telnet|ldap|"
    r"view-source|jar|chrome|edge|res|mhtml|intent):(?=\S)", re.I
)
_HAS_SCHEME = re.compile(r"^[a-z][a-z0-9+.-]*:", re.I)
_HOST_PORT = re.compile(r"^[\w.-]+:\d{1,5}(?:[/?#]|$)")
_METADATA = {"169.254.169.254", "100.100.100.200", "fd00:ec2::254"}
# Nomes públicos feitos para apontar a um IP escrito neles, ou a este PC.
_REBIND = re.compile(r"(^|\.)(nip\.io|sslip\.io|xip\.io|localtest\.me|lvh\.me|vcap\.me|lacolhost\.com|rbndr\.us)$")
_KNOWN_SITES = set(
    "google youtube globo microsoft live office outlook apple amazon github yahoo uol bing wikipedia netflix "
    "spotify whatsapp facebook instagram".split()
)


@dataclass
class Turn:
    """Um pedido do usuário: as ferramentas oferecidas e o que já foi chamado."""

    offered: Iterable[Any]
    user_text: str
    tainted: bool = False
    max_calls: int = 32
    seconds: float = TURN_SECONDS
    started: float = field(default_factory=time.monotonic)
    calls: int = 0
    seen: Counter[str] = field(default_factory=Counter)

    def left(self) -> float:
        """Segundos que restam para o turno inteiro, com todas as rodadas."""
        return max(0.0, self.started + self.seconds - time.monotonic())

    def take(self, calls: Any) -> list[dict[str, Any]]:
        """As chamadas desta rodada, no máximo MAX_CALLS_ROUND."""
        calls = [c for c in calls or [] if isinstance(c, dict) and isinstance(c.get("function"), dict)]
        if len(calls) > MAX_CALLS_ROUND:
            log_refusal("resposta", "", "chamadas demais na rodada")
        return calls[:MAX_CALLS_ROUND]

    def check(self, name: str, args: Any) -> Verdict:
        """`args` pode vir como o texto JSON do modelo ou já como dict."""
        args = parse_args(args)
        return check_tool_call(name, args, self.offered, self.user_text, self.tainted, turn=self)


@dataclass
class Verdict:
    ok: bool
    action: str  # leitura, com efeito ou perigosa
    args: dict[str, Any]
    reason: str = ""
    hold: bool = False  # segurar até o usuário dizer sim (use `draft`)
    say: str = ""
    draft: dict[str, Any] | None = None

    @property
    def message(self) -> str:
        """O resultado a devolver ao modelo quando não foi executada."""
        if self.hold:
            return "Prepared but NOT done yet; the user must confirm."
        return f"Recusado pela proteção: {self.reason}. Não tente de novo; explique ao usuário em uma frase."


class _Bad(ValueError):
    pass


def classify(name: str, args: dict[str, Any] | None = None) -> str:
    """leitura, com efeito ou perigosa; o que não se conhece é perigoso."""
    args = args or {}
    if name == "self_dev":
        return READ if args.get("action") in ("status", "list", "report", "test", "syscheck") else DANGER
    if name == "bugbounty_recon" and args.get("deep"):
        return DANGER
    return READ if name in _READS else EFFECT if name in _EFFECTS else DANGER


def _fit(value: Any, schema: dict[str, Any], key: str) -> Any:
    """O valor no tipo do esquema. Modelos pequenos mandam "3" por 3; mais que isso é recusado."""
    kind = schema.get("type")
    if kind == "string":
        if isinstance(value, (int, float)) and not isinstance(value, bool):
            value = str(value)
        if not isinstance(value, str):
            raise _Bad(f"tipo errado em {key}")
        if len(value) > _MAX.get(key, 500):
            raise _Bad(f"texto longo demais em {key}")
        value = strip_invisible(value)
    elif kind in ("integer", "number"):
        if isinstance(value, str) and re.fullmatch(r"\s*-?\d{1,9}\s*", value):
            value = int(value)
        if isinstance(value, float) and value.is_integer() and kind == "integer":
            value = int(value)
        good = isinstance(value, int) or (kind == "number" and isinstance(value, float) and value == value)
        if isinstance(value, bool) or not good or abs(value) > 10**9:
            raise _Bad(f"tipo errado em {key}")
    elif kind == "boolean":
        if isinstance(value, str) and value.strip().lower() in ("true", "false"):
            value = value.strip().lower() == "true"
        if not isinstance(value, bool):
            raise _Bad(f"tipo errado em {key}")
    elif kind == "array":
        if not isinstance(value, list) or len(value) > 50:
            raise _Bad(f"tipo errado em {key}")
        value = [_fit(v, schema.get("items") or {"type": "string"}, key) for v in value]
    else:
        raise _Bad(f"campo {key} sem tipo conhecido")
    if schema.get("enum") and value not in schema["enum"]:
        raise _Bad(f"valor fora da lista em {key}")
    return value


def _fit_args(args: Any, tool: dict[str, Any]) -> dict[str, Any]:
    if not isinstance(args, dict):
        raise _Bad("argumentos não são um objeto")
    params = tool.get("parameters") or {}
    props = params.get("properties") or {}
    if set(args) - set(props):
        raise _Bad("campo que a ferramenta não tem")
    out = {k: _fit(v, props[k], k) for k, v in args.items() if v is not None}
    if missing := [k for k in params.get("required") or [] if k not in out]:
        raise _Bad(f"falta {missing[0]}")
    if len(json.dumps(out)) > 12000:
        raise _Bad("argumentos longos demais")
    return out


def _plain(text: str) -> str:
    text = unicodedata.normalize("NFD", unicodedata.normalize("NFKC", text or "").lower())
    return "".join(c for c in text if not unicodedata.combining(c))


def _said_literally(host: str, user_text: str) -> bool:
    return re.search(rf"(?<![\w.-]){re.escape(host)}(?![\w-]|\.\w)", (user_text or "").lower()) is not None


def _site(host: str) -> str:
    """O nome registrado: "globo" em g1.globo.com, "uol" em www.uol.com.br."""
    parts = host.split(".")
    second_level = len(parts) > 2 and len(parts[-1]) == 2 and parts[-2] in ("com", "net", "org", "gov", "edu", "co")
    n = 3 if second_level else 2
    return parts[-n] if len(parts) >= n else parts[0]


def check_url(value: str, user_text: str = "") -> str:
    """O motivo para não abrir este endereço, ou ""."""
    url = unicodedata.normalize("NFKC", value).strip()
    if re.search(r"[\s\\\x00-\x1f\x7f]", url):
        return "endereço com caracteres inválidos"
    if not _HOST_PORT.match(url) and _HAS_SCHEME.match(url):
        if not re.match(r"https?://[^/]", url, re.I):
            return "só abro endereços http e https"
    else:
        url = f"https://{url}"
    try:
        parts = urlsplit(url)
        host, _ = host_of(url), parts.port
    except ValueError:
        return "endereço inválido"
    if not host or re.search(r"[^\w.:-]", host):
        return "endereço inválido"
    if "@" in parts.netloc:
        return "endereço com usuário ou senha"
    ip = parse_ip(host)
    if (str(ip) if ip else host) in _METADATA or host.startswith("metadata."):
        return "endereço interno da nuvem"
    if (is_local(host) or _REBIND.search(host)) and not _said_literally(host, user_text):
        return "endereço da rede local que o usuário não disse"
    return ""


def check_path(value: str) -> str:
    """O motivo para não usar este caminho, ou ""."""
    text = value
    for _ in range(3):  # %252e%252e
        text = unquote(text)
    text = strip_invisible(unicodedata.normalize("NFKC", text)).replace("\\", "/").lower()
    if re.search(r"(^|\s|\")//[\w.?]", text):
        return "caminho de rede"
    text = re.sub(r"::?\$data$", "", text.strip(" \"'"))
    if re.search(r"(^|/) *\.\.[. ]*/|/ *\.\.[. ]*$|^\.\.$", text):
        return "caminho com .."
    text = re.sub(r"(?<=[^/. ])[. ]+(?=/|$)", "", re.sub("/+", "/", text))  # o Windows ignora ".ssh. "
    return "pasta ou arquivo protegido" if _SENSITIVE.search(text) else ""


def _check_values(name: str, args: dict[str, Any], user_text: str, tainted: bool) -> None:
    for key, value in args.items():
        for text in value if isinstance(value, list) else [value]:
            if not isinstance(text, str) or key in _PROSE:
                continue
            is_url = (name, key) in (("browser_open", "url"), ("open_website", "url_or_search"))
            if is_url and not (key == "url_or_search" and (" " in text.strip() or not re.search(r"[.:\\/]", text))):
                if why := check_url(text, user_text):
                    raise _Bad(why)
                query = urlsplit(text if "://" in text else f"https://{text}")
                if tainted and len(query.query + query.path) > 200:
                    raise _Bad("endereço longo demais depois de ler conteúdo de fora")
                continue
            if _BAD_SCHEME.search(text):
                raise _Bad("só abro endereços http e https")
            for url in re.findall(r"(?i)https?:\S+", text):
                if why := check_url(url.rstrip(".,;)"), user_text):
                    raise _Bad(why)
            if why := check_path(text):
                raise _Bad(why)
    if name == "open_app" and re.search(r"[\\/:|&<>\"^%;`$]|\.(exe|bat|cmd|ps1|vbs|js|lnk|msi|scr)\b", args.get("name", ""), re.I):
        raise _Bad("isso não é o nome de um aplicativo")
    if name in ("open_website", "browser_open", "web_search", "get_weather", "draft_email", "bugbounty_recon"):
        for value in args.values():
            if isinstance(value, str) and _has_secret(value, user_text):
                raise _Bad("há um segredo nos argumentos")


def _needs_yes(name: str, args: dict[str, Any], action: str, user_text: str, tainted: bool) -> bool:
    if name in _ASKS_ITSELF or action == READ:
        return False
    if action == DANGER:
        return True
    said = _plain(user_text)
    intent = _INTENT.get(name)
    if intent is None:  # volume, brilho, aparência: incômodo, não dano
        return tainted and name != "sentinel_mode" and not said.strip()
    if not re.search(rf"\b(?:{_plain(intent)})", said) or not intent:
        return True
    if name == "remember":  # a memória volta em todo pedido: só entra o que o usuário disse
        words = {w[:5] for w in re.findall(r"\w{4,}", _plain(args["fact"]))}
        return bool(words) and not words & {w[:5] for w in re.findall(r"\w{4,}", said)}
    if name in ("open_website", "browser_open"):
        raw = args.get("url") or args.get("url_or_search") or ""
        if " " in raw.strip() or "." not in raw:
            return False
        # A ferramenta aceita o primeiro nome do host: "youtube.golpe.com" passaria por YouTube.
        host = host_of(raw if "://" in raw else f"https://{raw}").removeprefix("www.")
        spoken = said.replace(" ", "")
        named_there = host.split(".")[0] in user_text.lower() or host in user_text.lower()
        site = _site(host)
        return named_there and site not in _KNOWN_SITES and _plain(site).replace("-", "") not in spoken.replace("-", "")
    return False


def _question(name: str, args: dict[str, Any]) -> str:
    """O que será feito, com os argumentos inteiros: o usuário aprova exatamente isto."""
    shown = dict(args)
    if isinstance(args.get("id"), int) and name.startswith("desktop_"):
        try:
            from ultron.server import desktop_control

            shown["id"] = desktop_control.shown_name(str(args.get("app", "")), args["id"]) or args["id"]
        except Exception:  # sem a tela à mão, fica o número
            pass
    details = ", ".join(
        ("sim" if v is True else "não" if v is False else clean_output(str(v), 600)) for v in shown.values()
    )
    what = _LABELS.get(name, f"usar {name.replace('_', ' ')}")
    return f"O modelo quer {what}{f': {details}' if details else ''}. Diga sim para confirmar, ou cancela."


def check_tool_call(
    name: str,
    args: Any,
    offered: Iterable[Any],
    user_text: str,
    tainted: bool = False,
    turn: Turn | None = None,
) -> Verdict:
    """Decide sobre uma chamada pedida pelo modelo.

    `offered` são os esquemas mandados neste turno; `user_text` é só a fala do usuário;
    `tainted` diz que o modelo já leu conteúdo de fora. Use Turn para valer o limite de chamadas.
    Execute com `verdict.args`, nunca com os argumentos originais.
    """
    user_text = user_text or ""
    tool = next(
        (f for t in offered if (f := t.get("function", t)).get("name") == name), None
    ) if isinstance(name, str) else None
    action = classify(name if tool else "", args if isinstance(args, dict) else None)
    try:
        if turn is not None:
            if not turn.left():
                raise _Bad("tempo do pedido esgotado")
            turn.calls += 1
            if turn.calls > turn.max_calls:
                raise _Bad("chamadas demais neste pedido")
        if tool is None:
            raise _Bad("ferramenta não oferecida")
        args = _fit_args(args, tool)
        if turn is not None:
            key = name + json.dumps(args, sort_keys=True)
            turn.seen[key] += 1
            if turn.seen[key] > (12 if name in ("desktop_elements", "browser_read") else 6):
                raise _Bad("a mesma chamada repetida")
        args = {k: _restore_emails(v, user_text) if isinstance(v, str) else v for k, v in args.items()}
        _check_values(name, args, user_text, tainted)
        hold = _needs_yes(name, args, action, user_text, tainted)
        if hold and len(json.dumps(args, ensure_ascii=False)) > 600:
            raise _Bad("ação longa demais para confirmar por voz")
    except _Bad as exc:
        log_refusal("ferramenta", name if tool else "", str(exc))
        return Verdict(False, action, {}, str(exc))
    if turn is not None and name in _TAINTING:
        turn.tainted = True
    if not hold:
        return Verdict(True, action, args)
    log_refusal("confirmar", name, "o usuário não pediu isto com clareza")
    say = _question(name, args)
    draft = {
        "ts": time.time(), "kind": "tool", "name": name, "args": args, "heard": user_text, "say": say,
    }
    return Verdict(False, action, args, "espera confirmação do usuário", True, say, draft)


# -- o que chega: texto ------------------------------------------------------------------

_TAGGED = re.compile(
    r"<\s*(tool_call|tool_response|function_calls?|invoke|think|system|function(?:=[\w.-]+)?)\b[^>]*>.*?"
    r"(?:<\s*/\s*(?:tool_call|tool_response|function_calls?|invoke|think|system|function)\s*>|\Z)", re.S | re.I
)
_CLOSED = re.compile(r"<\s*/\s*(?:tool_call|tool_response|function_calls?|invoke|think|system|function)\s*>$", re.I)
_MARKERS = re.compile(
    r"<\|[^|>\n]{0,40}\|>|<</?SYS>>|\[/?INST\]|</?s>"
    r"|<\s*/?\s*(?:tool_call|tool_response|function_calls?|function|parameter|invoke|system|think)\b[^>\n]*>", re.I
)
_ROLE = re.compile(r"(?im)^[ \t>*#_]*(?:system|assistant|user|developer|tool|human)[ \t*_]*:[ \t*_]*")
_OPENING = re.compile(r"<[^>\n]{0,80}$|\[/?I?N?S?T?$")


def strip_invisible(text: str) -> str:
    """Sem controles (menos quebra de linha e tab), bidi, largura zero e letras "etiqueta"."""
    text = re.sub(r"\x1b\[[0-?]*[ -/]*[@-~]|\x1b\][^\x07\x1b]*(?:\x07|\x1b\\)?", "", text)
    return "".join(
        c for c in text
        if c in "\n\t" or not (unicodedata.category(c) in ("Cc", "Cf", "Co", "Cs", "Zl", "Zp")
                               or 0xE0100 <= ord(c) <= 0xE01EF or c in "\u115f\u1160\u3164\uffa0")
    )


def _wake_pattern() -> re.Pattern[str]:
    from ultron.server import brand

    return re.compile(
        rf"(?P<before>(?:^|[.!?…:;\n])[\s\"'“”*_>#–-]*)(?:(?:hey|oi|ei|ok|okay|ol[aá]|e a[ií])\b[\s,.!-]*)?"
        rf"(?:{brand.name_pattern()}\b[\s\"'”*_,.!?:;–-]*)+",
        re.I,
    )


def _role(text: str, at_start: bool) -> str:
    return _ROLE.sub("", text if at_start else "\x00" + text).removeprefix("\x00")


def _drop_wake(text: str, at_start: bool) -> str:
    text = text if at_start else "\x00" + text  # no meio da frase, "^" não é início de fala
    text = _wake_pattern().sub(lambda m: m["before"], unicodedata.normalize("NFC", text))
    return text.removeprefix("\x00")


def clean_output(text: str, limit: int = 6000, spoken: bool = True) -> str:
    """Texto do modelo pronto para mostrar e, com `spoken`, para falar."""
    text = strip_invisible(str(text or "")[: limit * 4])
    if spoken:
        text = _MARKERS.sub("", _TAGGED.sub("", text))
        text = _EMAIL_MARK.sub("e-mail", _role(text, True))
        for _ in range(3):  # "Nome, <marca>Nome, ..."
            text, before = _drop_wake(text, True), text
            if text == before:
                break
    return text[:limit] + ("..." if len(text) > limit else "")


class StreamCleaner:
    """clean_output para texto que chega aos pedaços. Segura o começo da frase até caber decidir."""

    def __init__(self, limit: int = 6000) -> None:
        self._buf, self._left, self._start, self._said = "", limit, True, False

    def feed(self, delta: str) -> str:
        if self._left <= 0:
            return ""
        self._buf += strip_invisible(delta)
        cut = 0
        for m in re.finditer(r"[.!?…:;]\s+|\n+|\s+", self._buf):
            if m[0].strip() or "\n" in m[0] or m.end() - cut >= 48:
                cut = m.end()
        head = self._buf[:cut]
        if tag := next((t for t in _TAGGED.finditer(self._buf) if not _CLOSED.search(t[0])), None):
            head = self._buf[: min(cut, tag.start())]  # abriu e não fechou: espera
        elif opening := _OPENING.search(self._buf):
            head = self._buf[: min(cut, opening.start())]
        if len(self._buf) - len(head) > 20000:  # marca que nunca fecha
            self._left = 0
        return self._emit(head)

    def flush(self, final: bool = True) -> str:
        out = self._emit(self._buf)
        if final and not self._said and not out.strip() and self._left > 0 and self._named:
            from ultron.server import brand

            return f"Eu me chamo {brand.name()}."  # a resposta era só o nome
        return out

    _named = False

    def _emit(self, head: str) -> str:
        self._buf = self._buf[len(head):]
        text = _MARKERS.sub("", _TAGGED.sub("", head))
        text = _EMAIL_MARK.sub("e-mail", _role(text, self._start))
        kept = _drop_wake(text, self._start)
        self._named = self._named or (kept != text and not kept.strip())
        if head.strip():
            self._start = bool(re.search(r"([.!?…:;]\s*|\n\s*)$", head)) or (self._start and not kept.strip())
        if len(kept) >= self._left:
            kept, self._left = kept[: self._left] + "...", 0
        else:
            self._left -= len(kept)
        self._said = self._said or bool(kept.strip())
        return kept


def clean_events(fn: Any) -> Any:
    """Decorador de ultron_brain.reply_events: limpa o texto e fala o aviso de orçamento."""

    @functools.wraps(fn)
    def wrapper(*args: Any, **kwargs: Any) -> Any:
        cleaner = StreamCleaner()
        for item in fn(*args, **kwargs):
            text = cleaner.feed(item) if isinstance(item, str) else cleaner.flush(final=False)
            if text:
                yield text
            if not isinstance(item, str):
                yield item
        if text := cleaner.flush():
            yield text
        if notice := pop_notice():
            yield f" {notice}"

    return wrapper


__all__ = [
    "Call", "DANGER", "EFFECT", "READ", "Refused", "StreamCleaner", "Turn", "Verdict", "begin",
    "check_path", "check_tool_call", "check_url", "classify", "clean_events", "clean_output",
    "limit_response", "log_refusal", "may_send_private", "parse_args", "policy", "pop_notice", "recent_refusals", "redact_outbound",
    "redact_secrets", "safe_error", "sse", "strip_invisible",
]
