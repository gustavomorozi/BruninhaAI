"""Name of the assistant and local settings, read from the same keys file the server loads.

ASSISTANT_PRODUCT_NAME, ASSISTANT_NAME and ASSISTANT_WAKE_ALIASES (commas) come from
the environment or from cloud-keys.env. An invalid name falls back to the default.
"""

from __future__ import annotations

import hashlib
import os
import re
import tempfile
import threading
import time
import unicodedata
from typing import Any

DEFAULT_PRODUCT = "BruninhaAI"
DEFAULT_NAME = "Bruninha"


def setting(key: str) -> str:
    """One setting: the process environment, else cloud-keys.env. Never raises.

    A key erased in the file ("KEY=") stays erased: an old one left in the Windows
    environment must not go to the new address.
    """
    value = os.environ.get(key, "").strip()
    if value and key.endswith(("_TOKEN", "_KEY")) and _erased(key):
        return ""
    return value or _from_file(key)


_READ: tuple = (None, "")  # the settings file as last read: what it was, and its text
# Seconds a process may go without looking at the file at all. 0 where it is also written (the
# server); the tray, that only reads it, sets 1: even asking "did it change?" costs the disk.
CALM_S = 0.0
_LOOKED: list = [-1e9, ""]


def _file_text() -> str:
    """The settings file's text, looked at again at most every CALM_S seconds."""
    now = time.monotonic()
    if CALM_S and 0 <= now - _LOOKED[0] < CALM_S:
        return _LOOKED[1]
    try:
        text = _fresh_text()
    except OSError:  # no file yet: the same as an empty one
        text = ""
    _LOOKED[:] = [now, text]
    return text


def _fresh_text() -> str:
    """cloud-keys.env. The tray asks for names and options many times a second, so the file
    is read again only when it changed (or did a moment ago: two writes can share a clock tick)."""
    global _READ
    from ultron.core.paths import get_config_dir

    path = get_config_dir() / "cloud-keys.env"
    info = path.stat()
    mark = (str(path), info.st_mtime_ns, info.st_size)
    if _READ[0] != mark:
        text = path.read_text(encoding="utf-8-sig")
        if abs(time.time() - info.st_mtime) < 2:
            return text
        _READ = (mark, text)
    return _READ[1]


def _erased(key: str) -> bool:
    try:
        text = _file_text()
    except Exception:  # noqa: BLE001 - no file: nothing was erased
        return False
    found = [v.strip().strip("\"'") for k, s, v in (x.partition("=") for x in text.splitlines()) if s and k.strip() == key]
    return bool(found) and not found[-1]


def _from_file(key: str) -> str:
    value = ""
    try:
        text = _file_text()
    except Exception:  # noqa: BLE001 - a bad settings folder must not hide its own error
        return ""
    for line in text.splitlines():
        k, sep, v = line.strip().partition("=")
        if sep and k.strip() == key:
            v = v.strip()
            value = v[1:-1] if len(v) >= 2 and v[0] == v[-1] and v[0] in "\"'" else v
    return value.strip()


def _valid(text: str) -> str:
    """The name, tidied, if it is 2 to 24 letters, digits and spaces; else ""."""
    text = " ".join(unicodedata.normalize("NFC", text).split())
    ok = 2 <= len(text) <= 24 and all(c.isalpha() or c.isdecimal() or c == " " for c in text)
    return text if ok else ""


def product_for(who: str) -> str:
    """The program's name that goes with an assistant's: Luna -> LunaAI."""
    return _valid(f"{who.replace(' ', '')}AI") or who


# The names can change while things run: the file wins over what a process loaded at start.
def product_name() -> str:
    key = "ASSISTANT_PRODUCT_NAME"
    saved = _valid(_from_file(key) or setting(key))
    # The project's own name is only a default: another assistant gets her own.
    return saved if saved and saved != DEFAULT_PRODUCT else product_for(name())


def name() -> str:
    key = "ASSISTANT_NAME"
    return _valid(_from_file(key) or setting(key)) or DEFAULT_NAME


# What must stay as written: code, URLs, paths, addresses, file names and the credit
# to the base project.
_SELF = re.compile(
    r"(```.*?```|`[^`]*`|\S*(?://|\\|@)\S*|\S*/\.?\w\S*|\S+\.[a-z]{2,4}\b\S*"
    r"|(?:base|sobre o|baseado no|based on|built on) OpenUltron)"
    r"|(?<![\w-])(?-i:OpenUltron|OpenJarvis|Ultron|ULTRON|Jarvis|JARVIS)(?![\w-])",
    re.I | re.S,
)


def say(text: str, who: str = "") -> str:
    """*text* as the person hears or reads it: the built-in names become the chosen one."""
    who = who or name()
    return _SELF.sub(lambda m: m[1] or who, str(text))


def label(text: str) -> str:
    """say() for titles, menus and messages: the product name."""
    return say(text, product_name())


def spoken(items):  # noqa: ANN001, ANN201
    """say() over a streamed reply, holding a tail that may still become a built-in name."""
    held = ""
    for item in items:
        if not isinstance(item, str):
            if held:
                yield say(held)
                held = ""
            yield item
            continue
        held += item
        tail = re.search(r"[A-Za-z]*$", held)[0]
        keep = len(tail) if tail and any(
            n.startswith(tail.lower()) for n in ("ultron", "jarvis", "openultron", "openjarvis")
        ) else 0
        if re.search(r"(?:base|sobre o|baseado no|based on|built on) OpenUltron$", held, re.I):
            keep = 0  # the credit, whole: keep its context
        if ready := held[: len(held) - keep]:
            yield say(ready)
        held = held[len(held) - keep :]
    if held:
        yield say(held)


def can_be_name(text: str) -> bool:
    """A valid name that is not a word people say all the time (it would keep waking)."""
    from ultron.server import home_assistant_brain as h

    new = _valid(text)
    common = {h._plain(w) for w in (h._ENCHE | h._NUMERO | h._ORDEM | h._CONFIRMA | h._CURTA)}
    common |= set(
        "sim nao para pare parar stop ok okay cancela cancelar sair chega silencio esquerda "
        "direita esquerdo direito ligar desliga desligar manda enviar apagar ajuda volume".split()
    )
    common -= {"bruninha", "ultron", "jarvis"}
    return bool(new) and not h._names_gate(new) and not any(
        w in common or w.isdigit() or h._LADO.fullmatch(w) for w in h._plain(new).split()
    )


_RENAME = re.compile(
    r"^\W*(?:(?:o\s+)?seu\s+nome\s+(?:agora\s+)?(?:é|será|vai\s+ser|passa\s+a\s+ser)(?:\s+agora)?"
    r"|(?:eu\s+)?(?:quero|vou)\s+(?:passar\s+a\s+)?(?:te|lhe)\s+chamar\s+de"
    r"|(?:muda|mude|troca|troque)\s+(?:o\s+)?(?:seu|teu)\s+nome\s+(?:para|pra)"
    r"|(?:a\s+partir\s+de\s+agora\s+)?voc[eê]\s+(?:agora\s+)?se\s+chama)\s+([^?]+?)[\s.!,]*$",
    re.I,
)


def asked_rename(said: str) -> str | None:
    """The new name in "seu nome agora é X" / "quero te chamar de X", else None."""
    m = _RENAME.match(unicodedata.normalize("NFC", said))
    return " ".join(w[:1].upper() + w[1:] for w in m[1].split()) if m else None


_SAVING = threading.RLock()


def write_keys(values: dict[str, str]) -> None:
    """Replace or add these lines in cloud-keys.env, atomically; every other line stays as it
    is. The running process sees the new values at once. Callers validate them first."""
    from ultron.core.paths import get_config_dir

    if any(not v.isprintable() for v in values.values()):
        raise ValueError("line breaks and control characters are not allowed")
    with _SAVING:
        path = get_config_dir() / "cloud-keys.env"
        path.parent.mkdir(parents=True, exist_ok=True)
        lines = path.read_bytes().decode("utf-8").splitlines(keepends=True) if path.exists() else []
        end = "\r\n" if any(x.endswith("\r\n") for x in lines) else "\n"
        left = dict(values)
        for i, line in enumerate(lines):
            key = line.lstrip("\ufeff").partition("=")[0].strip()
            if key in values:
                bom = "\ufeff" if line.startswith("\ufeff") else ""
                lines[i] = f"{bom}{key}={values[key]}{end}"
                left.pop(key, None)
        if left and lines and not lines[-1].endswith(("\n", "\r")):
            lines[-1] += end
        lines += [f"{k}={v}{end}" for k, v in left.items()]
        handle, temp = tempfile.mkstemp(dir=path.parent, prefix=".keys-")
        try:
            with os.fdopen(handle, "wb") as f:
                f.write("".join(lines).encode("utf-8"))
                f.flush()
                os.fsync(f.fileno())
            os.replace(temp, path)
        finally:
            if os.path.exists(temp):
                os.unlink(temp)
        for key, value in values.items():
            if value:
                os.environ[key] = value
            else:
                os.environ.pop(key, None)


def save(new_name: str, new_product: str = "", new_color: str = "") -> dict[str, Any]:
    """Store the names in cloud-keys.env (atomically; other lines untouched). ValueError
    when a name is not acceptable."""
    if not can_be_name(new_name):
        raise ValueError("name not allowed")
    if new_product and not _valid(new_product):
        raise ValueError("product name not allowed")
    if new_color and not _hex(new_color):
        raise ValueError("color must be #rrggbb")
    with _SAVING:
        fresh = _valid(new_name)
        values = {"ASSISTANT_NAME": fresh}
        old, product = name(), product_name()
        if new_product:
            values["ASSISTANT_PRODUCT_NAME"] = _valid(new_product)
        elif product in (old, product_for(old)):  # it followed the name: keep following
            values["ASSISTANT_PRODUCT_NAME"] = product_for(fresh)
        if new_color:
            values["ASSISTANT_COLOR"] = _hex(new_color)
        write_keys(values)
    return public()


DEFAULT_COLOR = "#2f9bff"


def _hex(value: str) -> str:
    value = str(value).strip().lower()
    return value if re.fullmatch(r"#[0-9a-f]{6}", value) else ""


def color() -> str:
    """The colour of the orb, tray icon and screen (ASSISTANT_COLOR), "#rrggbb"."""
    key = "ASSISTANT_COLOR"
    return _hex(_from_file(key) or setting(key)) or DEFAULT_COLOR


def rgb() -> tuple[int, int, int]:
    value = color()
    return int(value[1:3], 16), int(value[3:5], 16), int(value[5:], 16)


def audio_tag() -> str:
    """Folder for cached speech: audio made under another name is never replayed."""
    return "n-" + hashlib.sha1(name().encode("utf-8")).hexdigest()[:10]


def variants(word: str) -> list[str]:
    """Spellings speech-to-text may write for a name: no accents, no spaces, soft sounds."""
    low = word.lower()
    plain = "".join(
        c for c in unicodedata.normalize("NFD", low) if not unicodedata.combining(c)
    )
    out = [low, plain, plain.replace(" ", "")]
    for old, new in (("nh", "ni"), ("lh", "li"), ("ph", "f"), ("y", "i")):
        if old in plain:
            out.append(plain.replace(old, new))
    return list(dict.fromkeys(out))


def wake_aliases() -> list[str]:
    """Every spelling that calls the assistant: the name, the user's aliases, variants."""
    extra = [_valid(a) for a in setting("ASSISTANT_WAKE_ALIASES").split(",")]
    return list(dict.fromkeys(v for w in (name(), *extra) if w for v in variants(w)))


def name_pattern(*more: str) -> str:
    """Regex group matching any wake spelling (longest first), plus `more`."""
    words = sorted({*wake_aliases(), *more}, key=lambda w: (-len(w), w))
    return "(?:" + "|".join(r"\s+".join(map(re.escape, w.split())) for w in words) + ")"


def strip_vocative(said: str) -> str:
    """"Bruninha, volume em 40" or "sim, Bruninha" without the name, so commands match."""
    who = name_pattern()
    text = re.sub(
        rf"^\W*(?:(?:hey|oi|ei|ok|okay|ol[aá])\b\W*)?{who}\b[\s,.!?:;]*",
        "",
        said,
        flags=re.I,
    )
    text = re.sub(rf"\s*,\s*{who}(?=[\s.!?]*$)", "", text, flags=re.I)
    return text if text.strip() else said


def internal_name(said: str) -> str:
    """"reinicia a <name>" and "navegador da <name>" read as the built-in "ultron" commands."""
    who = name_pattern("ultron")
    said = re.sub(
        rf"\b(reinici(?:a|e|ar))\s+(?:(?:o|a)\s+)?{who}\b", r"\1 o ultron", said, flags=re.I
    )
    said = re.sub(rf"\b(restart|reboot|reload)\s+{who}\b", r"\1 ultron", said, flags=re.I)
    return re.sub(rf"\bnavegador\s+d[oae]\s+{who}\b", "navegador do ultron", said, flags=re.I)


def public() -> dict[str, Any]:
    """What GET /v1/assistant/brand returns: names only, never a secret."""
    return {"product_name": product_name(), "name": name(), "wake_aliases": wake_aliases(), "color": color()}
