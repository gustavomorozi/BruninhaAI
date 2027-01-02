"""Ultron data-leak guard and action log.

redact() runs on every tool result before it reaches the cloud model, and on
everything written to the action log. It hides API keys, tokens, private keys,
card numbers, OTP / verification codes and "password: ..." style values, plus
the exact values of this PC's own secret environment variables (OWASP LLM02
sensitive information disclosure). ponytail: pattern-based, so an unusual
secret format can slip through; the fixed value list covers our own keys.
"""

from __future__ import annotations

import json
import os
import re
import sqlite3
import threading
import time
from typing import Any

from ultron.core.paths import get_config_dir

HIDDEN = "[hidden]"

_PATTERNS = [
    re.compile(
        r"-----BEGIN [A-Z ]*PRIVATE KEY-----.*?(-----END [A-Z ]*PRIVATE KEY-----|$)",
        re.S,
    ),
    re.compile(
        r"\b(?:sk|rk|pk)-[A-Za-z0-9_-]{16,}"
    ),  # OpenAI / OpenRouter / Stripe style
    re.compile(r"\bnvapi-[A-Za-z0-9_-]{20,}"),
    re.compile(r"\brm-[A-Za-z0-9_-]{16,}"),
    re.compile(r"\b(?:ghp|gho|ghu|ghs|github_pat)_[A-Za-z0-9_]{20,}"),
    re.compile(r"\bAKIA[0-9A-Z]{16}\b"),
    re.compile(r"\bAIza[0-9A-Za-z_-]{35}\b"),
    re.compile(r"\bxox[abpr]-[A-Za-z0-9-]{10,}"),
    re.compile(r"\b\d{8,10}:AA[A-Za-z0-9_-]{30,}"),  # Telegram bot token
    re.compile(
        r"\beyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}"
    ),  # JWT
]
# "password: hunter2", "PIN is 4821", "api key = abc..."
_LABELLED = re.compile(
    r"(?i)\b(password|passcode|passwd|pwd|pin|cvv|cvc|secret|api[ _-]?key|access[ _-]?token|auth[ _-]?token)"
    r"(\s*(?:is|:|=|-)\s*)([^\s&]+)"
)
# "Your OTP is 482913", "verification code: 5521"
_OTP = re.compile(
    r"(?i)\b(otp|one[- ]time|verification|security|login|sign[- ]?in|auth\w*|confirmation)\b"
    r"([^.\n\d]{0,40}?)\b(\d{4,8})\b"
)
# Portuguese typed without the accent: "e" for "é" (speech-to-text does it too).
_SEM_ACENTO = re.compile(
    r"(?i)\b((?:(?:senhas?|password|pin)(?:\s+d[aeo]\s+[\w-]+){0,2}|c[oó]digo(?:\s+de\s+\w+)?)\s+e\s+)"
    r"(?!(?:o|a|os|as|um|uma|de|do|da|que|depois|muito|para|pra|"
    r"n[aã]o|se|como|quando|meu|minha|seu|sua|eu|ele|ela|usu[aá]rio|login|e-?mail|nome|senha|c[oó]digo|chave)\b)(?![\[<])([^\s,;]+)"
)
# Cookie / Set-Cookie headers, and session cookies outside one.
_COOKIE_HEADER = re.compile(r"(?im)^([ \t]*(?:set-)?cookie[ \t]*:[ \t]*).*$")
_COOKIE_PAIR = re.compile(
    r"(?i)\b(sessionid|session_id|sid|hsid|ssid|apisid|sapisid|__secure-[a-z0-9_-]+|"
    r"xs|s|nid|launch_token|connect\.sid|csrf_token|csrftoken|_gh_sess|"
    r"__requestverificationtoken)(\s*=\s*)([^;&\s\"']+)"
)
_COOKIE_TOKEN = re.compile(r"[A-Za-z0-9._~+/=-]+")
_BEARER = re.compile(r"(?i)\b(bearer[ \t]+)([A-Za-z0-9._~+/=-]{8,})")
_AUTH_HEADER = re.compile(r"(?im)^([ \t]*authorization[ \t]*:[ \t]*)(.+)$")
_CARD = re.compile(r"\b(?:\d[ -]?){12,18}\d\b")


def _luhn(digits: str) -> bool:
    total, alt = 0, False
    for ch in reversed(digits):
        d = int(ch)
        if alt:
            d = d * 2 - 9 if d > 4 else d * 2
        total, alt = total + d, not alt
    return total % 10 == 0


def _is_cookie_value(value: str) -> bool:
    """A token with letters and digits, or long and opaque: not the 5 in "s = 5"."""
    if not _COOKIE_TOKEN.fullmatch(value):
        return False
    mixed = any(c.isdigit() for c in value) and any(c.isalpha() for c in value)
    return mixed or len(value) >= 16


def _looks_like_credential(value: str) -> bool:
    """A token, not a word ("bearer certificates"): a digit, mixed case, or very long."""
    return (
        any(c.isdigit() for c in value)
        or value not in (value.lower(), value.upper())
        or len(value) >= 32
    )


def _env_secrets() -> list[str]:
    words = (
        "KEY",
        "TOKEN",
        "PASSWORD",
        "SECRET",
        "_ICS",
    )  # _ICS: the private calendar address
    return sorted(
        {
            v
            for k, v in os.environ.items()
            if any(w in k.upper() for w in words) and len(v.strip()) >= 8
        },
        key=len,
        reverse=True,
    )


def redact(text: str) -> str:
    if not text:
        return text
    from ultron.server import model_guard

    # Portuguese labels, CPF, Wi-Fi passwords and our keys in base64 or URLs.
    text = model_guard.redact_secrets(text)
    for value in _env_secrets():
        text = text.replace(value, HIDDEN)
    for pat in _PATTERNS:
        text = pat.sub(HIDDEN, text)
    text = _COOKIE_HEADER.sub(lambda m: f"{m.group(1)}{HIDDEN}", text)
    for pat, real in ((_COOKIE_PAIR, _is_cookie_value), (_BEARER, _looks_like_credential)):
        text = pat.sub(
            lambda m, real=real: m.group(0)[: m.start(m.lastindex) - m.start()] + HIDDEN
            if real(m.group(m.lastindex))
            else m.group(0),
            text,
        )
    text = _AUTH_HEADER.sub(lambda m: f"{m.group(1)}{HIDDEN}", text)
    text = _SEM_ACENTO.sub(lambda m: f"{m.group(1)}{HIDDEN}", text)
    text = _LABELLED.sub(lambda m: f"{m.group(1)}{m.group(2)}{HIDDEN}", text)
    text = _OTP.sub(lambda m: f"{m.group(1)}{m.group(2)}{HIDDEN}", text)

    def card(m: re.Match[str]) -> str:
        digits = re.sub(r"\D", "", m.group(0))
        return HIDDEN if 13 <= len(digits) <= 19 and _luhn(digits) else m.group(0)

    return _CARD.sub(card, text)


def looks_secret(text: str) -> bool:
    from ultron.server.model_guard import strip_invisible

    return redact(text) != strip_invisible(text)


# -- action log ----------------------------------------------------------------

DB_PATH = get_config_dir() / "ultron.db"
_lock = threading.Lock()


def db() -> sqlite3.Connection:
    DB_PATH.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(DB_PATH, timeout=10)
    con.executescript(
        """
        CREATE TABLE IF NOT EXISTS actions (ts REAL, channel TEXT, tool TEXT, args TEXT, result TEXT);
        CREATE TABLE IF NOT EXISTS memory (id INTEGER PRIMARY KEY, fact TEXT UNIQUE, ts REAL);
        CREATE TABLE IF NOT EXISTS reminders (id INTEGER PRIMARY KEY, due REAL, text TEXT, done INTEGER DEFAULT 0);
        CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT);
        """
    )
    return con


def log_action(channel: str, tool: str, args: Any, result: str) -> None:
    row = (
        time.time(),
        channel,
        tool,
        redact(json.dumps(args, ensure_ascii=False))[:500],
        redact(str(result))[:500],
    )
    with _lock, db() as con:
        con.execute("INSERT INTO actions VALUES (?,?,?,?,?)", row)
        # ponytail: keep the last 5000 rows; older ones are dropped.
        con.execute(
            "DELETE FROM actions WHERE rowid <= (SELECT MAX(rowid) - 5000 FROM actions)"
        )


def recent_actions(limit: int = 100) -> list[dict[str, Any]]:
    with _lock, db() as con:
        rows = con.execute(
            "SELECT ts, channel, tool, args, result FROM actions ORDER BY rowid DESC LIMIT ?",
            (max(1, min(limit, 500)),),
        ).fetchall()
    return [dict(zip(("ts", "channel", "tool", "args", "result"), r)) for r in rows]


if __name__ == "__main__":
    os.environ["DEMO_API_KEY"] = "zzzz-my-own-key-value-123"
    cases = {
        "key sk-or-v1-abcdefghijklmnopqrstuvwx end": "sk-or",
        "nvapi-AbCdEfGhIjKlMnOpQrStUvWx12": "nvapi",
        "bot 1234567890:AAHabcdefghijklmnopqrstuvwxyz0123456": "AAH",
        "Your OTP is 482913, valid 10 minutes": "482913",
        "verification code: 5521": "5521",
        "my password: hunter2!": "hunter2",
        "card 4111 1111 1111 1111 exp": "4111",
        "env zzzz-my-own-key-value-123 here": "zzzz",
        "Seu código de verificação é 482913": "482913",
        "Código de acesso: 5521": "5521",
        "senha: hunter2x": "hunter2x",
        "Sua senha é Abacate99": "Abacate99",
        "CPF 529.982.247-25": "529",
    }
    for raw, gone in cases.items():
        out = redact(raw)
        assert gone not in out and HIDDEN in out, (raw, out)
    for safe in (
        "Meeting at 10:30 on 12 March 2026",
        "Order 1234567812345678 shipped",
        "It's 24 degrees in Pune",
    ):
        assert redact(safe) == safe, (safe, redact(safe))
    print("redaction ok")
