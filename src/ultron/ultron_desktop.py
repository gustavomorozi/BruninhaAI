"""Ultron desktop app: a tray icon that keeps Ultron running in the background
and always listening for the assistant's name.

She answers to ASSISTANT_NAME and ASSISTANT_WAKE_ALIASES (and their usual misspellings).

Run:  .venv\\Scripts\\pythonw.exe -m ultron.ultron_desktop
(the tray menu can also make it start with Windows).

Privacy by design:
- Microphone audio never leaves this PC. The name check and the
  transcription (faster-whisper) both run locally. Only the sentence you say
  to the assistant is sent, as text, to its server on 127.0.0.1. Talk that is not
  addressed to her (ultron.chamado) is dropped at once and never logged.
- After a reply she listens for a follow-up for a few seconds only
  (ASSISTANT_FOLLOW_UP_S), so nearby conversation isn't answered.
- "Private voice" in the tray speaks with the offline Windows voice, so reply
  text isn't sent to Microsoft's online neural voice either.
- The mic pauses while the HUD page is listening (no double answers), and
  "Listening" in the tray turns it off completely.
"""

from __future__ import annotations

import collections
import ctypes
import difflib
import functools
import json
import logging
import os
import queue
import re
import socket
import subprocess
import sys
import threading
import time
import uuid
import webbrowser
from pathlib import Path
from urllib.parse import urlparse

import httpx
import numpy as np

from ultron import chamado, voice_id
from ultron.core.paths import get_config_dir
from ultron.server import brand

ROOT = Path(__file__).resolve().parents[2]
HOME_DIR = get_config_dir()
KEYS = HOME_DIR / "cloud-keys.env"
SETTINGS = HOME_DIR / "desktop.json"
API = "http://127.0.0.1:8000"
HUD_PORT = 5173  # ensure_services moves API/HUD to free ports if other apps hold these
HUD = "http://localhost:5173/ultron"  # vite binds IPv6 localhost; 127.0.0.1 gives a network error
SR = 16000
CHUNK = 1280  # 80 ms
NOWIN = getattr(subprocess, "CREATE_NO_WINDOW", 0)
RUN_KEY = r"Software\Microsoft\Windows\CurrentVersion\Run"

log = logging.getLogger("ultron.desktop")

_DEFAULTS = {
    "listening": True,
    "private_voice": False,
    "mic": "",
    "voice": "",  # "" = Ultron voice
    "wake_threshold": 0.5,
    "follow_up_s": 8,
    "pause_s": 0.8,
}
# What Whisper "hears" in noise (EN and PT). The polite ones count when said to her.
_POLITE = re.compile(r"^\W*(obrigad[oa]|tchau|valeu|at[eé] (mais|logo)|thank you|bye)\W*$", re.I)
_HALLUCINATION = re.compile(
    r"^\W*(thank you|thanks for watching|you|bye|\.+|okay|(muito )?obrigad[oa]( por assistir.{0,20})?|tchau( tchau)?|"
    r"valeu|e a[ií]|at[eé] (mais|logo|a pr[oó]xima)|legendas? .{0,60}|transcri[cç][aã]o .{0,60}|"
    r"inscreva-se.{0,30}|(est(ou|[aá]) )?on[ -]?line|m[uú]sica|aplausos|risos|a+h*|h?u+m+)\W*$",
    re.I,
)
# The words that just stop the voice.
_STOP = re.compile(
    r"^\W*(j[aá] )?(stop|wait|enough|quiet|shut up|cancel|ruko|bas|chup|para|pare|parar|chega|espera|espere|"
    r"sil[eê]ncio|cala a boca|cancel[ae]r?|(fi(ca|que) )?quiet[ao]|par[ae] de falar|deixa pra l[aá])"
    r"(\W+(por favor|a[ií]|j[aá]))?\W*$",
    re.I,
)

def _option(key: str, default: str = "") -> str:
    """An ASSISTANT_* option as it is now: the file wins over what was loaded at start."""
    return brand._from_file(key) or brand.setting(key) or default


def _on_off(key: str, default: bool) -> bool:
    return _option(key, "1" if default else "0").lower() in ("1", "true", "yes", "on", "sim")


def _number(key: str, default: float) -> float:
    try:
        return max(0.0, float(_option(key, str(default))))
    except ValueError:
        return default


def _tr(pt: str, en: str) -> str:
    """The person's language (HOME_ASSISTANT_LANGUAGE): Portuguese unless it is English."""
    return en if _option("HOME_ASSISTANT_LANGUAGE").lower().startswith("en") else pt


def follow_up_seconds(s: dict) -> float:
    """After a reply, how long she keeps listening without her name (0: always needs it)."""
    return min(60.0, _number("ASSISTANT_FOLLOW_UP_S", s["follow_up_s"]))


def _names() -> tuple[str, tuple[str, ...]]:
    """(name, aliases), read each time: a new name needs no restart."""
    extra = (brand._valid(a) for a in _option("ASSISTANT_WAKE_ALIASES").split(","))
    return brand.name(), tuple(a for a in extra if a)


def _log_text(label: str, text: str) -> None:
    """What was heard is private: it reaches the log only with ASSISTANT_DEBUG_TRANSCRIPTS=1."""
    if _on_off("ASSISTANT_DEBUG_TRANSCRIPTS", False):
        log.info("%s: %r", label, text.strip()[:200])


_VIRTUAL = re.compile(
    r"virtual|oculus|vad|stereo mix|sound mapper|hands-free|cable|voicemeeter", re.I
)


# -- settings / environment --------------------------------------------------------


def load_settings() -> dict:
    try:
        s = {**_DEFAULTS, **json.loads(SETTINGS.read_text(encoding="utf-8"))}
        if s["voice"] == "en-GB-RyanNeural":  # the old Ultron voice -> Ultron's
            s["voice"] = ""
        return s
    except (OSError, ValueError):
        return dict(_DEFAULTS)


def save_settings(s: dict) -> None:
    SETTINGS.write_text(json.dumps(s, indent=1), encoding="utf-8")


def load_env() -> None:
    """Same environment as 'Start Ultron.cmd' (keys stay in memory, never logged)."""
    for k, v in {
        "OMNIROUTE_SERVER_HOST": "127.0.0.1",
        "ULTRON_NUM_CTX": "8192",
        "ULTRON_NUM_GPU": "999",
        "UV_NO_SYNC": "1",
    }.items():
        os.environ.setdefault(k, v)
    os.environ["PATH"] += os.pathsep + r"C:\Program Files\eSpeak NG"
    try:
        for line in KEYS.read_text(encoding="utf-8-sig").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                if v.strip():
                    os.environ[k.strip()] = v.strip()
    except OSError:
        log.warning("No key file at %s", KEYS)


def _port_open(port: int) -> bool:
    # "localhost" resolves to both ::1 and 127.0.0.1, so this sees a server
    # bound to either family. Vite (the HUD) binds IPv6 localhost only, so a
    # 127.0.0.1-only check would wrongly report it down and open a dead URL.
    try:
        socket.create_connection(("localhost", port), 0.5).close()
        return True
    except OSError:
        return False


_CHILDREN: list[subprocess.Popen] = []


def _is_ultron(port: int) -> bool:
    try:
        return (
            "available"
            in httpx.get(f"http://127.0.0.1:{port}/v1/speech/health", timeout=2).json()
        )
    except (httpx.HTTPError, ValueError, TypeError):
        return False


def _is_hud(port: int) -> bool:
    try:
        page = httpx.get(f"http://localhost:{port}/", timeout=2).text
        # The page ships with the default title and takes the chosen one when it opens.
        titles = (brand.DEFAULT_PRODUCT, brand.product_name(), brand.name())
        return any(f"<title>{t}</title>" in page for t in titles)
    except httpx.HTTPError:
        return False


def _pick_port(first: int, ours, env: str) -> int:
    """`first`, unless another app already holds it: then the next free port. `env` pins it."""
    if os.environ.get(env, "").isdigit():
        return int(os.environ[env])
    for port in range(first, first + 10):
        if not _port_open(port) or ours(port):
            return port
    return first


def _api_port() -> int:
    return _pick_port(8000, _is_ultron, "ULTRON_API_PORT")


def _uses_local_omniroute() -> bool:
    """False when OMNIROUTE_URL points elsewhere or ULTRON_PROVIDER skips OmniRoute."""
    if os.environ.get("ULTRON_PROVIDER"):
        return False
    url = urlparse(os.environ.get("OMNIROUTE_URL", "http://127.0.0.1:20128"))
    return url.hostname in ("127.0.0.1", "localhost", "::1") and url.port == 20128


def _omniroute_owns_port(port: int = 20128) -> bool:
    """Whether every program listening on the port is OmniRoute (a Node.js process).
    One we can't inspect (another user's, or run as administrator) counts as no."""
    import psutil

    try:
        pids = {
            c.pid
            for c in psutil.net_connections("tcp")
            if c.status == "LISTEN" and c.laddr and c.laddr.port == port
        }
        for pid in pids:
            proc = psutil.Process(pid or 0)
            if not proc.name().lower().startswith("node"):
                return False
            if "omniroute" not in " ".join(proc.cmdline()).lower():
                return False
    except (psutil.Error, OSError):
        return False
    return bool(pids)


def _guard_omniroute_key() -> None:
    """Withhold the OmniRoute key from the programs started next when a stranger
    already answers on its port. An OMNIROUTE_URL set by the owner is trusted as is.

    ponytail: checked once, at start-up. A program that takes the port later, or a
    server started without this app, isn't covered (see docs/PRIVACIDADE.md)."""
    if (
        os.environ.get("OMNIROUTE_API_KEY")
        and not os.environ.get("OMNIROUTE_URL")
        and _uses_local_omniroute()
        and _port_open(20128)
        and not _omniroute_owns_port()
    ):
        del os.environ["OMNIROUTE_API_KEY"]
        log.warning(
            "Port 20128 is not answered by a program recognized as OmniRoute: its key "
            "was not used. If it is yours, set OMNIROUTE_URL=http://127.0.0.1:20128"
        )


def _stt_language() -> str:
    return os.environ.get("ULTRON_STT_LANGUAGE", "").strip().lower() or "en"


SERVICES_LOG_MAX = 5_000_000
_SERVER: subprocess.Popen | None = None  # the server this app started last


def _services_log():  # noqa: ANN202
    """The children's log, open to append. A big one becomes .old first: errors repeated
    for hours once made it 65 MB, and every write to it cost disk and antivirus time."""
    path = HOME_DIR / "desktop-services.log"
    try:
        if path.stat().st_size > SERVICES_LOG_MAX:
            path.replace(path.with_suffix(".old.log"))
    except OSError:
        pass  # not there yet, or a running child still holds it
    return open(path, "ab")


def retry_wait(failures: int) -> int:
    """Seconds before trying to start again: each try loads the whole server, and trying
    without a pause for hours heats a small computer up."""
    return min(300, 15 * 2 ** (failures - 1))


def ensure_services() -> bool:
    """Start OmniRoute and the Ultron server (hidden) unless already running. True when up."""
    global API, HUD, HUD_PORT, _SERVER
    out = _services_log()  # lives as long as the children
    omni = Path(os.environ.get("APPDATA", "")) / "npm" / "omniroute.cmd"
    _guard_omniroute_key()
    # Sem o omniroute.cmd, quem o liga e outra tarefa do Windows: so espera a porta abaixo.
    if _uses_local_omniroute() and not _port_open(20128) and omni.exists():
        log.info("Starting OmniRoute")
        _CHILDREN.append(
            subprocess.Popen(
                [str(omni), "--no-open"],  # nosemgrep
                cwd=Path.home(),
                stdout=out,
                stderr=out,
                creationflags=NOWIN,
            )
        )
    port = _api_port()
    API = f"http://127.0.0.1:{port}"
    HUD_PORT = _pick_port(5173, _is_hud, "ULTRON_HUD_PORT")
    HUD = f"http://localhost:{HUD_PORT}/ultron"
    if (port, HUD_PORT) != (8000, 5173):
        log.info(
            "Default ports are used by another app; using API %d, HUD %d",
            port,
            HUD_PORT,
        )
    # The server runs straight from Ultron's own Python: `ultron gui` would start it
    # through `uv`, which isn't installed everywhere ("uv is required"), so the HUD
    # alone goes through `ultron gui --no-server`.
    # One that is still loading (a slow computer) gets more time, not a second one beside it.
    if not _port_open(port) and (_SERVER is None or _SERVER.poll() is not None):
        log.info("Starting the server")
        _SERVER = subprocess.Popen(
            [str(ROOT / ".venv" / "Scripts" / "python.exe"), "-m", "ultron.cli"]
            + ["serve", "--port", str(port)],
            cwd=ROOT,
            stdout=out,
            stderr=out,
            creationflags=NOWIN,
        )
        _CHILDREN.append(_SERVER)
    if not _is_hud(HUD_PORT):
        log.info("Starting the HUD")
        _CHILDREN.append(
            subprocess.Popen(
                [
                    str(ROOT / ".venv" / "Scripts" / "python.exe"),
                    "-m",
                    "ultron.cli",
                    "gui",
                    "--no-browser",
                    "--no-server",
                    "--api-port",
                    str(port),
                    "--frontend-port",
                    str(HUD_PORT),
                ],
                cwd=ROOT,
                stdout=out,
                stderr=out,
                creationflags=NOWIN,
            )
        )
    for _ in range(180):
        if (not _uses_local_omniroute() or _port_open(20128)) and _port_open(port):
            return True
        if _SERVER is not None and _SERVER.poll() is not None and not _port_open(port):
            log.warning("The server closed by itself (code %s)", _SERVER.returncode)
            return False
        time.sleep(1)
    log.warning("Services did not come up in time")
    return _port_open(port)


def stop_server() -> None:
    """Stop Ultron's own server on its port (to load new code), whoever started it."""
    import psutil

    port = int(API.rsplit(":", 1)[1])
    for c in psutil.net_connections("tcp"):
        if c.laddr and c.laddr.port == port and c.status == "LISTEN" and c.pid:
            try:
                proc = psutil.Process(c.pid)
                if "ultron.cli" in " ".join(proc.cmdline()):  # never another app's
                    for parent in proc.parents():  # the venv launcher above it
                        if "ultron.cli" in " ".join(parent.cmdline()):
                            parent.terminate()
                    for child in proc.children(recursive=True):  # e.g. a self-dev agent
                        child.terminate()
                    proc.terminate()
            except psutil.Error:
                pass


def stop_services() -> None:
    import psutil

    for p in _CHILDREN:
        try:
            for c in psutil.Process(p.pid).children(recursive=True):
                c.terminate()
            p.terminate()
        except psutil.Error:
            pass


def _autostart_entries() -> list[str]:
    """Names of the Windows start-up values that launch this app, under any product name."""
    import winreg

    found = []
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            for i in range(winreg.QueryInfoKey(k)[1]):
                name, value, _ = winreg.EnumValue(k, i)
                if "ultron.ultron_desktop" in str(value):
                    found.append(name)
    except OSError:
        pass
    return found


def set_autostart(on: bool) -> None:
    import winreg

    old = _autostart_entries()
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
        for name in old:
            winreg.DeleteValue(k, name)
        if on:
            exe = ROOT / ".venv" / "Scripts" / "pythonw.exe"
            command = f'"{exe}" -m ultron.ultron_desktop'
            winreg.SetValueEx(k, brand.product_name(), 0, winreg.REG_SZ, command)


def autostart_on() -> bool:
    return bool(_autostart_entries())


# -- presence ------------------------------------------------------------------------------


def report_state(state: str) -> None:
    """Tell the API our voice state, so the humanoid look in the Ultron window follows it."""

    def post():
        try:
            httpx.post(f"{API}/v1/ultron/presence", json={"state": state}, timeout=2)
        except Exception:
            pass

    threading.Thread(target=post, daemon=True).start()


# -- voice out ------------------------------------------------------------------------

# PortAudio is reset after a mic error; playback must not run while that happens.
AUDIO_LOCK = threading.Lock()


def _words(text: str) -> list[str]:
    return [w for w in re.findall(r"[\w']+", text.lower()) if len(w) > 2]


def is_echo(heard: str, said: list[str]) -> bool:
    """Most of what was heard is words Ultron just spoke."""
    words, spoken = _words(heard), set(_words(" ".join(said)))
    return len(words) >= 2 and sum(w in spoken for w in words) >= 0.7 * len(words)


def is_barge_in(heard: str, said: list[str]) -> bool:
    """The user talking over Ultron: 3+ real words, under 30% of them its own. Whisper
    invents words from short noise ("I'm sorry, I'm sorry"), so two isn't enough."""
    words, spoken = _words(heard), set(_words(" ".join(said)))
    return len(words) >= 3 and sum(w in spoken for w in words) < 0.3 * len(words)


class Mouth:
    """Speaks sentences in order on its own thread; stop() cuts it off at once."""

    def __init__(self, settings: dict):
        self.s = settings
        self.q: queue.Queue[tuple[int, str]] = queue.Queue()
        # Sentences are synthesized one ahead of playback, so there's no gap between them.
        self.ready: queue.Queue[tuple[int, str, object]] = queue.Queue()
        self.gen = 0
        self.busy = False
        self.making = False  # a sentence is being synthesized
        self.last_spoke = 0.0
        self.said: collections.deque = collections.deque(maxlen=16)  # (time, sentence)
        self._sapi = None
        from ultron import ultron_voice

        ultron_voice.warm()  # so the first reply isn't held up by scipy's import
        threading.Thread(target=self._synth, daemon=True, name="ultron-voice").start()
        threading.Thread(target=self._loop, daemon=True, name="ultron-mouth").start()

    def say(self, text: str) -> None:
        text = brand.say(text)  # both voices (online and Windows) get the chosen name
        if re.search(r"[a-z0-9]", text, re.I):
            self.q.put((self.gen, text))

    def stop(self) -> None:
        import sounddevice as sd

        self.gen += 1
        sd.stop()
        if self._sapi is not None:
            try:
                self._sapi.Speak("", 3)  # SVSFlagsAsync | SVSFPurgeBeforeSpeak
            except Exception:
                pass

    def echo(self, heard: str) -> bool:
        """True when the mic only caught Ultron's own recent words (the desktop mic has no echo cancelling)."""
        return is_echo(heard, [t for at, t in self.said if time.time() - at < 20])

    @property
    def speaking(self) -> bool:
        return self.busy or self.making or not self.q.empty() or not self.ready.empty()

    def _edge(self, text: str) -> np.ndarray | None:
        from ultron import ultron_voice

        return ultron_voice.synth(text, self.s.get("voice") or None)

    def _local(self, text: str, gen: int) -> None:
        import comtypes.client

        if self._sapi is None:
            self._sapi = comtypes.client.CreateObject("SAPI.SpVoice")
        self._sapi.Speak(text, 1)  # async
        while gen == self.gen and not self._sapi.WaitUntilDone(100):
            pass

    def _synth(self) -> None:
        while True:
            gen, text = self.q.get()
            if gen != self.gen:
                continue
            self.making = True
            audio = None
            if not self.s["private_voice"]:
                try:
                    audio = self._edge(text)
                except Exception as exc:
                    log.warning(
                        "Online voice failed (%s); using the offline voice",
                        type(exc).__name__,
                    )
            self.ready.put((gen, text, audio))
            self.making = False

    def _loop(self) -> None:
        import comtypes
        import sounddevice as sd

        from ultron.server import pronuncia

        comtypes.CoInitialize()
        while True:
            gen, text, audio = self.ready.get()
            if gen != self.gen:
                continue
            self.busy = True
            falada = pronuncia.falada(text)
            self.said.append((time.time(), text))
            if falada != text:  # o microfone pode ouvir do jeito falado
                self.said.append((time.time(), falada))
            try:
                if gen == self.gen:
                    if audio is not None:
                        with AUDIO_LOCK:
                            sd.play(*audio)
                            sd.wait()
                    else:
                        self._local(falada, gen)
            except Exception:
                log.warning("Speaking failed", exc_info=True)
            finally:
                self.busy = False
                self.last_spoke = time.time()


# -- brain --------------------------------------------------------------------------------


def _persona(text: str) -> str:
    from ultron.engine.openai_compat_engines import OmniRouteEngine

    text = brand.say(OmniRouteEngine._persona(text))
    creator = os.environ.get("ULTRON_CREATOR", "").strip()
    if creator:  # swapped in on this PC only, right before speaking
        text = re.sub(
            r"\bcreated by (my|your) creator\b",
            f"created by {creator}",
            text,
            flags=re.I,
        )
    return text


_SYSTEM = (
    "You are {name}, the user's personal AI assistant, created by your creator. "
    "Your manner is calm, confident, precise and warm, and always loyal and helpful to the user. "
    "You are speaking out loud: answer in one to three short sentences, no lists or markdown."
)


class _Prompt:
    def __get__(self, obj, cls) -> str:  # noqa: ANN001
        return _SYSTEM.replace("{name}", brand.name())


class Brain:
    SYSTEM = _Prompt()

    def __init__(self, mouth: Mouth):
        self.mouth = mouth
        self.history: list[dict] = []
        self.busy = False  # an answer is on its way

    @classmethod
    def system_prompt(cls) -> str:
        reply_language = os.environ.get("ULTRON_REPLY_LANGUAGE", "").strip()
        if not reply_language:
            return cls.SYSTEM
        return f"{cls.SYSTEM} Always reply in {reply_language}, whatever language the request is in."

    def ask(self, text: str) -> str:
        self.busy = True
        try:
            return self._ask(text)
        finally:
            self.busy = False

    def _ask(self, text: str) -> str:
        self.history.append({"role": "user", "content": text})
        messages = [
            {"role": "system", "content": self.system_prompt()},
            {"role": "user", "content": "Who are you, and are you made by NVIDIA?"},
            {
                "role": "assistant",
                "content": f"I am {brand.name()}, an Artificial Intelligence created by your creator.",
            },
            *self.history[-12:],
        ]
        gen = self.mouth.gen
        full = pending = ""
        try:
            with httpx.stream(
                "POST",
                f"{API}/v1/ultron/reply/stream",
                timeout=180,
                json={"conversation_id": "desktop", "messages": messages},
            ) as r:
                r.raise_for_status()
                for delta in r.iter_text():
                    if gen != self.mouth.gen:  # interrupted
                        break
                    full += delta
                    pending += delta
                    while m := re.match(r"^([\s\S]*?[.!?…।])(\s+)", pending):
                        self.mouth.say(_persona(m.group(1)))
                        pending = pending[m.end() :]
        except Exception as exc:
            log.warning("Brain request failed: %s", exc)
            full = full or "Não consegui falar com o meu servidor agora."
            pending = pending or full
        if gen == self.mouth.gen:
            self.mouth.say(_persona(pending))
        # History goes back to the cloud, so it keeps "my creator" (no name).
        self.history.append({"role": "assistant", "content": full.strip()})
        return full


# -- ears ------------------------------------------------------------------------------------


def pick_mic(wanted: str) -> int | None:
    import sounddevice as sd

    mme = next(i for i, h in enumerate(sd.query_hostapis()) if h["name"] == "MME")
    mics = [
        (i, d["name"])
        for i, d in enumerate(sd.query_devices())
        if d["max_input_channels"] > 0 and d["hostapi"] == mme
    ]
    if wanted:
        hit = next((i for i, n in mics if wanted.lower() in n.lower()), None)
        if hit is not None:
            return hit
    default = sd.default.device[0]
    if (
        default is not None
        and default >= 0
        and not _VIRTUAL.search(sd.query_devices(default)["name"])
    ):
        return default
    return next((i for i, n in mics if not _VIRTUAL.search(n)), None)


def list_mics() -> list[str]:
    import sounddevice as sd

    mme = next(i for i, h in enumerate(sd.query_hostapis()) if h["name"] == "MME")
    return [
        d["name"]
        for d in sd.query_devices()
        if d["max_input_channels"] > 0
        and d["hostapi"] == mme
        and not _VIRTUAL.search(d["name"])
    ]


# "Learn my voice" said to these ears records it here, with the mic that listens; the lines
# to read are shown, never spoken (by ear it learned the assistant's own prompts).
_LEARN = re.compile(
    r"\b(learn|train on|record|set up|remember) my voice\b"
    r"|\b(aprend[ae]r?|grav[ae]r?|cadastr[ae]r?|reconhe[cç][ae]r?) (a )?minha voz\b",
    re.I,
)
FRAME_S = CHUNK / SR  # 0.08 s: silences are counted in audio, not on the clock


def stt_threads(cores: int | None = None) -> int:
    """Half of the logical cores, at most 4: hearing must not take the whole PC."""
    return max(1, min(4, (cores or os.cpu_count() or 2) // 2))


def stt_model() -> str:
    """ULTRON_DESKTOP_STT; the ".en" models only know English."""
    model = os.environ.get("ULTRON_DESKTOP_STT", "").strip() or "base.en"
    return model if _stt_language() == "en" else model.removesuffix(".en")


class Closed(Exception):
    """Listening was switched off, or another microphone was chosen."""


class Mic:
    """The microphone as 80 ms chunks. A callback fills a short queue, so words said while
    a model works aren't lost, and what is older than BACKLOG falls off by itself."""

    BACKLOG = round(4 / FRAME_S)

    def __init__(self, dev: int | None, stop=lambda: False):  # noqa: ANN001
        import sounddevice as sd

        self.stop = stop
        self.q: collections.deque = collections.deque(maxlen=self.BACKLOG)
        self.ready = threading.Condition()
        self.stream = sd.InputStream(
            samplerate=SR, channels=1, dtype="int16", blocksize=CHUNK, device=dev,
            callback=self._heard,
        )

    def _heard(self, data, _frames, _time, _status) -> None:  # noqa: ANN001
        with self.ready:
            self.q.append(data[:, 0].copy())
            self.ready.notify()

    def __enter__(self) -> Mic:
        self.stream.start()
        return self

    def __exit__(self, *_exc) -> None:
        self.stream.close()

    def read(self) -> np.ndarray:
        if self.stop():  # also in the middle of a sentence, which is dropped
            raise Closed
        with self.ready:
            if not self.ready.wait_for(lambda: self.q, timeout=3):
                raise OSError("the microphone stopped sending audio")
            return self.q.popleft()

    def clear(self) -> None:
        """Forget what was said while we were busy: late answers help nobody."""
        with self.ready:
            self.q.clear()


def _level(chunk: np.ndarray) -> float:
    return float(np.sqrt(np.mean(chunk.astype(np.float32) ** 2)))


def _audio(frames: list) -> np.ndarray:
    """Whisper's float audio, plus 0.25 s of silence: it mishears clipped endings."""
    joined = np.concatenate(frames).astype(np.float32) / 32768.0
    return np.concatenate([joined, np.zeros(SR // 4, np.float32)])


def quick(model, audio: np.ndarray, hint: str = "") -> tuple[str, float, float]:  # noqa: ANN001
    """(text, log-probability, chance of no speech) in one greedy pass.

    Whisper always listens to 30 s, mostly padding. Encoding only the seconds that were
    said gave the same names on real recordings 4 to 6 times faster (HP, 2 cores)."""
    import ctranslate2
    from faster_whisper.tokenizer import Tokenizer

    size = min(3000, max(600, len(audio) // 160 + 100))  # frames of 10 ms: at least 6 s
    feats = model.feature_extractor(audio)[:, :size]
    feats = np.pad(feats, ((0, 0), (0, size - feats.shape[1])))
    said = ctranslate2.StorageView.from_array(np.ascontiguousarray(feats[None], np.float32))
    tokens = Tokenizer(
        model.hf_tokenizer, model.model.is_multilingual, task="transcribe",
        language=_stt_language(),
    )
    prompt = model.get_prompt(tokens, [], without_timestamps=True, hotwords=hint or None)
    out = model.model.generate(
        model.model.encode(said, to_cpu=False), [prompt], beam_size=1,
        max_length=min(448, len(prompt) + 16 + 8 * (len(audio) // SR)),
        suppress_blank=True, return_scores=True, return_no_speech_prob=True,
    )[0]
    text = tokens.decode([t for t in out.sequences_ids[0] if t < tokens.eot])
    return text.strip(), out.scores[0], out.no_speech_prob


OUVIDO = {"texto": ""}  # the last words written, still to be shown on the screen


def show_heard(called: bool = False) -> None:
    """Tell the window what was understood, so the person sees why she didn't answer. It only
    goes to this PC's server, which keeps it in memory for seconds and never in a file."""
    text, OUVIDO["texto"] = OUVIDO["texto"].strip()[:120], ""
    if not text:
        return

    def send() -> None:
        try:
            httpx.post(f"{API}/v1/ultron/ouvido", json={"texto": text, "nome": called}, timeout=3)
        except Exception:
            pass

    threading.Thread(target=send, daemon=True).start()


def sure(text: str, logprob: float, silence: float, floor: float = -1.0) -> bool:
    """Whisper believes in what it wrote: noise gives words with a low probability, a high
    chance of "no speech", or the same thing over and over."""
    words = _words(text)
    if not words or len(words) >= 6 and len(set(words)) < 0.4 * len(words):
        return False
    return logprob > floor and not (silence > 0.6 and logprob < -0.6)


def has_speech(audio: np.ndarray) -> bool:
    """Silero's quick check, so bangs and music don't cost a Whisper run."""
    try:
        from faster_whisper.vad import VadOptions, get_speech_timestamps

        return bool(get_speech_timestamps(audio, VadOptions(threshold=0.35)))
    except Exception:  # an odd version must not make it deaf
        return True


def sounds_like(text: str, name: str) -> bool:
    """One of the first words is close to *name*, as Whisper spells it when nobody helps."""
    alvo = "".join(_words(name))
    return any(
        len(w) > 3 and difflib.SequenceMatcher(None, w, alvo).ratio() >= 0.5 for w in _words(text)[:4]
    )


AGAIN_S = 45.0  # "I didn't get it" is said aloud at most once in this long


def room_noise(frames: list, noise: float) -> float:
    """The noise of the room after a capture. Speech has gaps, so its quiet moments show the
    room; a fan or a mic turned up has none, and then that level is the new silence. Without
    this a steady noise over the bar was taken for speech forever."""
    if len(frames) < 25:  # 2 s: too short to tell
        return noise
    return max(noise, float(np.percentile([_level(c) for c in frames], 20)))


class Ears:
    """Hears everything, answers only when called.

    A tiny model, nudged towards the name, is a cheap filter that never decides: it can
    invent the name in noise. A call counts only when the larger model writes it too, and ultron.chamado reads the sentence as said *to* her. Anything
    else is dropped right there: no log, no server, no reaction."""

    WAIT = 6.0  # called by name alone: seconds to start the sentence

    def __init__(self, app: UltronApp):
        self.app = app
        self.restart = threading.Event()
        self.teach = threading.Event()  # record the owner's voice now
        self.mic_name = ""
        self.refused_at = 0.0
        self.again_at = -AGAIN_S

    def _models(self):
        from faster_whisper import WhisperModel

        threads = stt_threads()
        wake = WhisperModel("tiny", device="cpu", compute_type="int8", cpu_threads=threads)
        stt = WhisperModel(stt_model(), device="cpu", compute_type="int8", cpu_threads=threads)
        return wake, stt

    @staticmethod
    def suspects(wake, audio: np.ndarray) -> bool:
        """The tiny model, told to expect the name: False means it surely wasn't said."""
        if not has_speech(audio):
            return False
        t = time.time()
        heard = quick(wake, audio, hint=brand.name())[0]
        maybe = chamado.tem_nome(chamado.corrigir(heard, *_names()), *_names())
        log.info(
            "Burst %.1fs, maybe the name: %s, %.1fs to check",
            len(audio) / SR, "yes" if maybe else "no", time.time() - t,
        )
        _log_text("Burst", heard)
        OUVIDO["texto"] = heard
        return maybe

    @staticmethod
    def write(stt, audio: np.ndarray, called: bool | None = False) -> tuple[str, bool]:
        """(what the larger model wrote, is it sure of it). *called*: False, no name needed;
        None, the filter heard the name and this one has to agree; True, already confirmed.

        Without the hint the larger model almost never spells the name (2 real calls in 43),
        so it gets the hint too: what protects is that both agree and that it is sure. A last
        look without the hint makes sure it wasn't a Bruna turned into Bruninha by it."""
        t = time.time()
        extra = os.environ.get("ULTRON_STT_HOTWORDS", "").strip()
        hint = "" if called is False else brand.name()
        text, logprob, silence = quick(stt, audio, f"{hint} {extra}".strip())
        # The name can also be among the extra words: this look has to be without any hint of it.
        extra = " ".join(w for w in extra.split() if _words(w) != _words(brand.name()))
        if len(re.findall(rf"\b{re.escape(brand.name())}\b", text, re.I)) >= 3:
            # Told to expect the name, Whisper writes it over and over: for a short real call,
            # but also in noise and in pure silence, with a high score. Without the hint a real
            # one still sounds like the name ("Brominha", "Brania"); noise does not.
            plain, score, quiet = quick(stt, audio, extra)
            spelled = chamado.tem_nome(chamado.corrigir(plain, *_names()), *_names())
            if spelled or not sounds_like(plain, brand.name()):
                text, logprob, silence = plain, score, quiet
            called = called or False  # that second look is already done
        if hint:
            text = chamado.uma_vez(chamado.corrigir(text, *_names()), hint)
        named = chamado.tem_nome(text, *_names())
        # Real recordings: invented names score under -0.95, spoken ones nearly always above.
        good = sure(text, logprob, silence, floor=-0.9 if called is None else -1.0)
        if called is None and (good or not named):
            plain, logprob, silence = quick(stt, audio, extra)
            if named and chamado.outro_nome(plain, *_names()):
                text, named = plain, False
            elif not named:  # the hint sometimes makes it skip the name instead
                again = chamado.corrigir(plain, *_names())
                if chamado.tem_nome(again, *_names()):
                    text, named, good = again, True, sure(plain, logprob, silence)
        log.info(
            "Heard %.1fs, name: %s, sure: %s, %.1fs to write",
            len(audio) / SR, "yes" if named else "no", "yes" if good else "no", time.time() - t,
        )
        _log_text("Heard", text)
        OUVIDO["texto"] = text
        return text, good

    def run(self) -> None:
        import sounddevice as sd

        while True:
            BOOT["step"] = _tr("carregando o ouvido", "loading my hearing")
            try:
                wake, stt = self._models()
                break
            except Exception:
                log.exception("Speech models failed to load; retrying in 60 s")
                self.app.set_state("error")
                self.app.boot_failed(_tr(
                    "Não consegui carregar o ouvido. Confira a internet.",
                    "I couldn't load my hearing. Check the internet.",
                ))
                time.sleep(60)
        if voice_id.only_mine():
            threading.Thread(target=self._check_voice_id, daemon=True).start()
        BOOT["step"] = _tr("abrindo o microfone", "opening the microphone")
        while True:
            if self.app.deaf:
                # Listening is off: the microphone is closed, not just ignored.
                self.app.ready = True
                self.app.set_state("speaking" if self.app.mouth.speaking else "paused")
                time.sleep(0.3)
                continue
            self.restart.clear()
            try:
                dev = pick_mic(self.app.s["mic"])
                self.mic_name = sd.query_devices(dev, "input")["name"]
                with Mic(dev, lambda: self.app.deaf or self.restart.is_set()) as mic:
                    log.info("Listening on %s", self.mic_name)
                    mic.read()  # the first sound is the proof that it works
                    self.app.ready = True
                    self._loop(mic, wake, stt)
            except Closed:
                log.info("Microphone closed")
            except Exception:
                log.warning("Microphone error; retrying in 5 s", exc_info=True)
                self.app.set_state("error")
                self.app.boot_failed(_tr(
                    "Não consegui abrir o microfone.", "I couldn't open the microphone."
                ))
                time.sleep(5)
                # A dead stream (device reset, sleep, a mic unplugged) leaves PortAudio in a bad
                # state; reopening on top of it can corrupt memory and kill the app. Start it fresh.
                try:
                    with AUDIO_LOCK:
                        sd._terminate()
                        sd._initialize()
                except Exception:
                    log.warning("Audio reset failed", exc_info=True)

    def _check_voice_id(self) -> None:
        """The owner asked for their voice only: say so when that can't work yet."""
        if not voice_id._prints():
            self.app.notice("Para ouvir só você, grave a sua voz no menu perto do relógio.", 12)
        elif not voice_id.ensure_model():
            self.app.notice("Não consegui baixar o que reconhece a sua voz.", 12)

    def _loop(self, mic: Mic, wake, stt) -> None:
        mouth = self.app.mouth
        noise = 300.0
        # The 0.4 s before the trigger: the soft start of a name is under the loudness bar,
        # and Whisper hears nothing without it.
        pre: collections.deque = collections.deque(maxlen=5)
        while True:
            chunk = mic.read()
            if self.teach.is_set():
                self._teach(mic, noise)
                continue
            if self.app.hud_listening:
                pre.clear()
                # The window listens now, and must know when it hears her own voice.
                self.app.set_state("speaking" if self.app.mouth.speaking else "paused")
                continue
            level = _level(chunk)
            follow = (
                self.app.conversing
                and not mouth.speaking
                and time.time() - mouth.last_spoke < follow_up_seconds(self.app.s)
            )
            # While she talks (and for the room's echo just after) her own voice reaches the
            # mic, so only a much louder voice counts.
            if level > max(noise * (6 if self._echoing() else 3), 1000):
                frames = [*pre, chunk]
                pre.clear()
                if follow:
                    self.app.set_state("hearing")
                    self._capture(mic, frames, noise, 20)
                    self._answer(mic, stt, frames, noise, called=False)
                    mic.clear()
                else:
                    OUVIDO["texto"] = ""
                    self._overhear(mic, wake, stt, frames, noise)
                    if self.app.deaf or self._echoing(1.5) or self._own_voice(OUVIDO["texto"]):
                        OUVIDO["texto"] = ""  # switched off meanwhile, or it was her own voice
                    show_heard()
                if not self._echoing(1.5):  # her own voice is not the room
                    noise = room_noise(frames, noise)
            else:
                pre.append(chunk)
                noise = noise * 0.98 + level * 0.02 if not mouth.speaking else noise
                self.app.set_state(
                    "speaking" if mouth.speaking
                    else "thinking" if self.app.brain.busy
                    else "follow" if follow
                    else "idle"
                )

    def _echoing(self, tail: float = 0.6) -> bool:
        mouth = self.app.mouth
        return mouth.speaking or time.time() - mouth.last_spoke < tail

    def _own_voice(self, text: str) -> bool:
        """She said her own name ("Bruninha aqui"): even that one word, heard back, is hers."""
        said = [t for at, t in self.app.mouth.said if time.time() - at < 20]
        words, spoken = _words(text), set(_words(" ".join(said)))
        return bool(words) and sum(w in spoken for w in words) >= 0.7 * len(words)

    def _capture(
        self, mic: Mic, frames: list, noise: float, limit: float,
        pause: float | None = None, wait: float | None = None,
    ) -> tuple[bool, bool]:
        """Add chunks to *frames* until a pause, *limit* seconds or, with *wait*, that long
        without a voice. Returns (somebody spoke, it ended in silence)."""
        pause = self.app.s["pause_s"] if pause is None else pause
        spoke, quiet = wait is None, 0.0
        # Staying in needs a lower bar than getting in: a quiet mic dips mid-word.
        bar = max(noise * 1.8, 250)
        for _ in range(round(limit / FRAME_S)):
            chunk = mic.read()
            frames.append(chunk)
            if _level(chunk) > bar:
                spoke, quiet = True, 0.0
            else:
                quiet += FRAME_S
            if quiet >= (pause if spoke else wait):
                return spoke, True
        return spoke, False

    def _overhear(self, mic: Mic, wake, stt, frames: list, noise: float) -> None:
        """Somebody is talking in the room. Is it with her?"""
        app, mouth = self.app, self.app.mouth
        echoing = self._echoing(1.5)
        _, ended = self._capture(mic, frames, noise, 1.6, pause=0.48)
        if sum(_level(c) > max(noise * 1.8, 250) for c in frames) < 2:
            return  # a click, not a word
        audio = _audio(frames)
        echoing = echoing or self._echoing(1.5)  # she may have started meanwhile
        if self.suspects(wake, audio):
            text, good = self.write(stt, audio, called=None)
            mine, request = chamado.dirigida_a_mim(text, *_names())
            hers = echoing and self._own_voice(text) and not _STOP.match(request)
            if good and mine and not hers:
                self._called(mic, stt, frames, noise, (text, good) if ended else None)
                mic.clear()
                return
        elif mouth.speaking and app.conversing and has_speech(audio):
            # Talking over her answer needs no name, but it must be you and be words.
            text, good = self.write(stt, audio)
            said = [t for at, t in mouth.said if time.time() - at < 20]
            if good and is_barge_in(text, said) and voice_id.is_owner(audio, self.mic_name):
                log.info("Barge-in")
                mouth.stop()
                app.set_state("hearing")
                self._capture(mic, frames, noise, 20)
                self._answer(mic, stt, frames, noise, called=False)
                mic.clear()
                return
        if ended:
            return
        # A longer sentence: her name may come at the end ("que horas são, Bruninha?").
        self._capture(mic, frames, noise, 10)
        audio = _audio(frames)
        if self.suspects(wake, audio):
            self._answer(mic, stt, frames, noise, called=None)
            mic.clear()

    def _called(self, mic: Mic, stt, frames: list, noise: float, written: tuple | None) -> None:
        """Her name, confirmed: from here on it shows. *written*: the text, if the person
        already stopped talking."""
        show_heard(called=True)
        self.app.mouth.stop()
        self.app.set_state("hearing")
        if written:  # said and done, or just taking a breath
            more, _ = self._capture(mic, frames, noise, 20, wait=self.app.s["pause_s"])
            written = None if more else written
        else:
            self._capture(mic, frames, noise, 20)
        self._answer(mic, stt, frames, noise, called=True, written=written)

    def _answer(
        self, mic: Mic, stt, frames: list, noise: float, called: bool | None,
        written: tuple | None = None,
    ) -> None:
        """Write the sentence down and hand it over, if it is for her. *called*: True, the
        name was confirmed; False, a follow-up (no name needed); None, still to be seen."""
        app = self.app
        if called is not None:
            app.set_state("thinking")
        audio = _audio(frames)
        text, good = written or self.write(stt, audio, called=called)
        if self.app.deaf or not good and not called:
            return
        named = chamado.tem_nome(text, *_names())
        mine, request = chamado.dirigida_a_mim(text, *_names())
        if named and not mine or not named and called is None:
            return  # about her, not to her; or the name was never there
        if not named:
            request = text
        if app.mouth.echo(text) and not _STOP.match(request):
            log.info("Ignored: her own voice")
            return
        if _STOP.match(request):
            app.mouth.stop()
            app.conversing = False
            return
        if not voice_id.is_owner(audio, self.mic_name):
            self._refuse(spoken=named or bool(called))
            return
        if called is None:  # her name came late in the sentence: now it shows
            app.mouth.stop()
            app.set_state("hearing")
        if named and not request or called and not text:
            self._wait_sentence(mic, stt, noise)
            return
        if not good:
            self._say_again()
        elif _HALLUCINATION.match(request) and not (named and _POLITE.match(request)):
            return
        else:
            self._deliver(request, audio)

    def _wait_sentence(self, mic: Mic, stt, noise: float) -> None:
        """Only her name: show that she is listening and wait."""
        app = self.app
        app.set_state("hearing")
        if not app.orb_on():  # nothing to see: say it
            app.mouth.say("Sim?")
            app.conversing = True
            return
        frames: list = []
        spoke, _ = self._capture(mic, frames, noise, 20, wait=self.WAIT)
        if not spoke or not has_speech(audio := _audio(frames)):
            return
        app.set_state("thinking")
        text, good = self.write(stt, audio)
        if app.deaf:
            return
        if not voice_id.is_owner(audio, self.mic_name):
            self._refuse(spoken=True)
        elif not good:
            self._say_again()
        elif _STOP.match(text) or _HALLUCINATION.match(text):
            return
        elif chamado.tem_nome(text, *_names()):
            mine, request = chamado.dirigida_a_mim(text, *_names())
            if mine and request:
                self._deliver(request, audio)
        else:
            self._deliver(text, audio)

    def _say_again(self) -> None:
        from ultron.server import personalidade

        # Once is help, over and over is noise calling her: then she keeps quiet.
        if time.monotonic() - self.again_at < AGAIN_S:
            self.again_at = time.monotonic()
            self.app.conversing = False
            return
        self.again_at = time.monotonic()
        self.app.mouth.say(personalidade.reacao("nao_entendi"))
        self.app.conversing = True

    def _refuse(self, spoken: bool) -> None:
        """Not the owner. Said aloud only to someone who called her, and not over and over:
        the TV must not keep her talking."""
        log.info("Refused: not the owner's voice")
        app = self.app
        app.conversing = False
        text = _tr("Não reconheci sua voz.", "I didn't recognize your voice.")
        if not voice_id.learned_here(self.mic_name):
            app.notice(text + "\n" + _tr(
                "Grave-a neste microfone pelo menu perto do relógio.",
                "Record it with this microphone, from the menu near the clock.",
            ), 6)
        else:
            app.notice(text, 4)
        if spoken and time.time() - self.refused_at > 30:
            self.refused_at = time.time()
            app.mouth.say(text)

    def _deliver(self, request: str, audio: np.ndarray) -> None:
        app = self.app
        OUVIDO["texto"] = ""  # it was for her: the answer shows it
        if _LEARN.search(request):
            # Replacing a voiceprint that guards her takes the owner, for sure.
            score = voice_id.score(audio, self.mic_name) if voice_id.active() else 1.0
            if score is None or score < voice_id.THRESHOLD:
                self._refuse(spoken=True)
            else:
                self.teach.set()
            return
        app.conversing = True
        app.brain.busy = True
        threading.Thread(target=app.brain.ask, args=(request,), daemon=True).start()

    def _teach(self, mic: Mic, noise: float) -> None:
        """Record the owner reading three lines, with this very microphone."""
        app = self.app
        self.teach.clear()
        app.mouth.stop()
        app.notice("Preparando para gravar a sua voz…", 60)
        try:
            if not voice_id.ensure_model():
                raise RuntimeError("voice model unavailable")
            clips = []
            for i, line in enumerate(voice_id.lines(), 1):
                # Without the name: the window may be listening too, and would answer.
                line = chamado.dirigida_a_mim(line, *_names())[1] or line
                for _ in range(3):
                    app.notice(f"{i} de 3. Leia em voz alta:\n{line}", 30)
                    app.set_state("hearing")
                    mic.clear()
                    frames: list = []
                    spoke, _ = self._capture(mic, frames, noise, 12, pause=1.2, wait=12)
                    clip = np.concatenate(frames).astype(np.float32) / 32768.0
                    if spoke and voice_id._speech_seconds(clip) >= 1.5 and has_speech(clip):
                        clips.append(clip)
                        break
                else:
                    app.notice("Não ouvi direito. A sua voz não foi gravada.", 6)
                    return
            voice_id.enroll(clips, self.mic_name)
        except Exception:
            log.warning("Voice enrolment failed", exc_info=True)
            app.notice("Não consegui gravar a sua voz.", 6)
            return
        finally:
            mic.clear()
            app.set_state("idle")
        app.notice(
            "Pronto, gravei a sua voz." if voice_id.only_mine()
            else "Pronto. Para eu ouvir só você, ligue “Só a minha voz” nas Configurações.",
            8,
        )


# -- HUD window + floating widget ------------------------------------------------------------------

def _browser() -> Path | None:
    """Chrome, else Edge, wherever this PC has it."""
    roots = [os.environ.get(k) for k in ("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")]
    for exe in ("Google/Chrome/Application/chrome.exe", "Microsoft/Edge/Application/msedge.exe"):
        for root in filter(None, roots):
            if (path := Path(root) / exe).is_file():
                return path
    return None


def _hud_profile() -> Path:
    """The window's own browser profile: its microphone permission lives there."""
    return HOME_DIR / "janela"


@functools.lru_cache(maxsize=256)
def _runs_hud(pid: int) -> bool:
    """Whether that browser process was opened with the window's profile."""
    import psutil

    try:
        return str(_hud_profile()).lower() in " ".join(psutil.Process(pid).cmdline()).lower()
    except (psutil.Error, OSError):
        return False


def _is_hud_title(title: str) -> bool:
    """Titled with the product name, plus " · estado" while it talks."""
    return title.partition(" · ")[0] in (brand.product_name(), brand.name())


def _hud_window() -> int:
    """The open window of the assistant, or 0. Known by its title; while the page loads, or
    right after a new name, by the browser profile only it uses."""
    from ctypes import wintypes

    user32, found, others = ctypes.windll.user32, [], []

    def check(hwnd, _):  # noqa: ANN001
        cls = ctypes.create_unicode_buffer(64)
        user32.GetClassNameW(hwnd, cls, 64)
        if cls.value != "Chrome_WidgetWin_1" or not user32.IsWindowVisible(hwnd):
            return True
        title = ctypes.create_unicode_buffer(128)
        user32.GetWindowTextW(hwnd, title, 128)
        if _is_hud_title(title.value):
            found.append(hwnd)
        elif title.value:
            pid = wintypes.DWORD()
            user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
            if _runs_hud(pid.value):
                others.append(hwnd)
        return True

    proc = ctypes.WINFUNCTYPE(ctypes.c_bool, wintypes.HWND, wintypes.LPARAM)(check)
    user32.EnumWindows(proc, 0)
    return (found + others + [0])[0]


def _hud_connected() -> bool:
    """The window's browser is talking to the page's server or to the API."""
    import psutil

    ports = {HUD_PORT, int(API.rsplit(":", 1)[1])}
    return any(
        c.raddr and c.raddr.port in ports and c.status == "ESTABLISHED" and c.pid and _runs_hud(c.pid)
        for c in psutil.net_connections("tcp")
    )


class Watch:
    """The window went blank (its server restarted, for instance): without a connection for
    60 s while the server is fine, close it and open it again. Only that window, never while
    somebody is using the PC, and at most every 5 minutes."""

    LOST, AGAIN = 60, 300

    def __init__(self) -> None:
        self.lost: float | None = None
        self.last = -1e9

    def check(self, now: float) -> None:
        hwnd = _hud_window()
        if not hwnd or _hud_connected() or not _is_hud(HUD_PORT):
            self.lost = None
            return
        self.lost = now if self.lost is None else self.lost
        idle = (ctypes.windll.kernel32.GetTickCount() - ScreenWake._last_input() & 0xFFFFFFFF) / 1000
        if now - self.lost < self.LOST or now - self.last < self.AGAIN or idle < self.LOST:
            return
        self.lost, self.last = None, now
        log.warning("The window lost its connection: opening it again")
        ctypes.windll.user32.PostMessageW(hwnd, 0x0010, 0, 0)  # WM_CLOSE
        for _ in range(20):
            if not _hud_window():
                break
            time.sleep(0.5)
        open_hud()

    def run(self) -> None:
        while True:
            time.sleep(4)  # a page at rest talks for 5 s every half minute
            try:
                self.check(time.time())
            except Exception:
                log.warning("Window check failed", exc_info=True)


_OPENING = threading.Lock()  # one window: a second click waits for the first


def open_hud(starting: bool = False) -> None:
    """Open the HUD in its own app window (no tabs, no address bar) once the web server
    is up, or bring the one already open to the front. *starting*: the program has just begun,
    and a window left from before is maximized too."""
    if hwnd := _hud_window():
        user32 = ctypes.windll.user32
        if user32.IsIconic(hwnd):  # only then: it would also shrink a maximized window
            user32.ShowWindow(hwnd, 9)  # SW_RESTORE
        # Windows only lets a background app raise a window right after a key press.
        user32.keybd_event(0x12, 0, 0, 0)  # Alt down
        user32.keybd_event(0x12, 0, 2, 0)  # Alt up
        user32.SetForegroundWindow(hwnd)
        if starting and _on_off("ASSISTANT_WINDOW_MAX", True):
            threading.Thread(target=_maximize, args=(hwnd,), daemon=True).start()
        return

    def go():
        if not _OPENING.acquire(blocking=False):
            return
        try:
            _launch_hud()
        except Exception:
            log.warning("Couldn't open the window", exc_info=True)
        finally:
            _OPENING.release()

    threading.Thread(target=go, daemon=True, name="ultron-open-hud").start()


def _maximize(hwnd: int, tries: int = 12) -> bool:
    """Chrome reopens an app window at its last size, --start-maximized or not, and may do it a
    moment after showing it: insist until it has stayed maximized for a second."""
    user32, held = ctypes.windll.user32, 0
    for _ in range(tries):
        if user32.IsZoomed(hwnd):
            held += 1
            if held == 3:
                return True
        else:
            held = 0
            user32.ShowWindow(hwnd, 3)  # SW_SHOWMAXIMIZED
        time.sleep(0.5)
    return False


def _launch_hud() -> None:
    # Wait for the assistant's own HUD. Another app (e.g. a different vite site) may hold
    # the default port, so check the page itself, not just that the port is open.
    for _ in range(300):
        env = os.environ.get("ULTRON_HUD_PORT", "")
        ports = [int(env)] if env.isdigit() else range(5173, 5183)
        if port := next((p for p in ports if _is_hud(p)), None):
            break
        time.sleep(1)
    else:
        log.warning("The web page did not come up: window not opened")
        return
    url = f"http://localhost:{port}/ultron?app=1"  # app=1: the page can float
    exe = _browser()
    if exe is None:
        webbrowser.open(url)
        return
    if _hud_window():  # Windows brought it back meanwhile
        return
    subprocess.Popen(  # fixed exe paths, arg list, no shell (semgrep false positive)
        [
            str(exe), f"--app={url}", "--start-maximized", f"--user-data-dir={_hud_profile()}",
            "--autoplay-policy=no-user-gesture-required",
            # With the display off or the window covered, it must neither sleep nor stop hearing.
            "--disable-background-timer-throttling", "--disable-renderer-backgrounding",
            "--disable-backgrounding-occluded-windows", "--no-first-run",
            "--no-default-browser-check", "--hide-crash-restore-bubble", "--force-dark-mode",
            # The title bar: a very dark shade of the chosen colour.
            "--install-autogenerated-theme=" + ",".join(str(2 + c * 6 // 100) for c in brand.rgb()),
            "--disable-features=Translate,CalculateNativeWinOcclusion,IntensiveWakeUpThrottling",
        ],  # nosemgrep
        creationflags=NOWIN,
    )
    for _ in range(40):  # hold the lock until it shows, so nobody opens a second one
        if hwnd := _hud_window():
            if _on_off("ASSISTANT_WINDOW_MAX", True) and not _maximize(hwnd):
                log.warning("The window did not stay maximized")
            return
        time.sleep(0.5)


_HUD_RECT: list[int] = []  # where the HUD window was before it floated, and if maximized


def float_hud(on: bool) -> None:
    """Vision mode while Ultron works on the PC: shrink the HUD window to a small camera
    that stays on top of every app (drag it by its title bar), then put it back."""
    from ctypes import wintypes

    user32, hwnd = ctypes.windll.user32, _hud_window()
    if not hwnd or on == bool(_HUD_RECT):
        return
    flags = 0x0010 | 0x0040  # SWP_NOACTIVATE | SWP_SHOWWINDOW: never steal focus
    pos = (
        ctypes.WINFUNCTYPE(  # typed, so HWND_TOPMOST (-1) reaches Windows as a pointer
            wintypes.BOOL,
            wintypes.HWND,
            wintypes.HWND,
            *[ctypes.c_int] * 4,
            wintypes.UINT,
        )(("SetWindowPos", user32))
    )
    if on:
        r = wintypes.RECT()
        user32.GetWindowRect(hwnd, ctypes.byref(r))
        _HUD_RECT[:] = [r.left, r.top, r.right - r.left, r.bottom - r.top, bool(user32.IsZoomed(hwnd))]
        user32.ShowWindow(hwnd, 4)  # SW_SHOWNOACTIVATE: un-maximize first
        work = wintypes.RECT()
        user32.SystemParametersInfoW(0x30, 0, ctypes.byref(work), 0)  # SPI_GETWORKAREA
        k = user32.GetDpiForSystem() / 96
        w, h = round(400 * k), round(290 * k)
        x, y = work.right - w - round(16 * k), work.bottom - h - round(16 * k)
        pos(hwnd, -1, x, y, w, h, flags)  # HWND_TOPMOST
    else:
        pos(hwnd, -2, *_HUD_RECT[:4], flags)  # HWND_NOTOPMOST
        if _HUD_RECT[4]:
            user32.ShowWindow(hwnd, 3)  # SW_SHOWMAXIMIZED
        _HUD_RECT.clear()


# The browser says its state in the window title (frontend/src/lib/titulo.ts).
_TITLE_STATES = {"ouvindo": "hearing", "pensando": "thinking", "falando": "speaking"}


def title_state(title: str) -> str:
    """"hearing", "thinking", "speaking" or "" as the HUD window's title says."""
    return _TITLE_STATES.get(title.rpartition(" · ")[2], "") if _is_hud_title(title) else ""


def hud_state(hwnd: int) -> str:
    if not hwnd:
        return ""
    title = ctypes.create_unicode_buffer(128)
    ctypes.windll.user32.GetWindowTextW(hwnd, title, 128)
    return title_state(title.value)


BOOT = {"step": "", "error": ""}  # what start-up is doing, for the orb
BOOT_SECONDS = 180
BOOT_ERROR_S = 60  # how long a failure stays on screen; the tray icon keeps it


def orb_view(
    state: str, heard_by_browser: str, hud_front: bool, ready: bool, waited: float,
    error: str = "", error_age: float = 0.0,
) -> tuple[str, str]:
    """(look, words) for the orb: "hearing", "thinking", "speaking", "boot" or "hide"."""
    if not ready:
        if error:
            return ("thinking", error) if error_age < BOOT_ERROR_S else ("hide", "")
        if hud_front:  # the window has its own opening: never two at once
            return "hide", ""
        step = BOOT["step"] if waited < BOOT_SECONDS else _tr(
            "Está demorando mais que o normal", "This is taking longer than usual"
        )
        return "boot", f"{_tr('Iniciando', 'Starting')}\n{step}"
    look = {"follow": "hearing"}.get(state, state)
    look = look if look in ("hearing", "thinking", "speaking") else heard_by_browser
    return ("hide", "") if not look or hud_front else (look, "")


def orb_place(
    screen: tuple[int, int, int, int], k: float, position: str, paper: bool, percent: float = 100
) -> tuple[int, int, int]:
    """(size, x, y) of the orb on a *screen* (left, top, width, height); *k* is its scale.
    Over the assistant's wallpaper, "centro" is the middle of the rings drawn there, and at their scale."""
    from ultron import reactor

    left, top, sw, sh = screen
    # The drawing fills three quarters of its picture: this fits the wallpaper's rings.
    size = sh * reactor.DIAMETRO * 14 / 13 if paper else 280 * k
    size = min(max(64, round(size * min(max(percent, 25), 300) / 100)), sw, sh)
    if position in ("canto", "direita", "esquerda"):
        x = left if position == "esquerda" else left + sw - size
        return size, x, top + max(0, sh - size - round(56 * k))  # above the taskbar
    cx, cy = (reactor.CENTRO_X, reactor.CENTRO_Y) if paper or position == "papel" else (0.5, 0.5)
    return size, left + round(sw * cx - size / 2), top + round(sh * cy - size / 2)


def monitors() -> list[tuple[tuple[int, int, int, int], float]]:
    """((left, top, width, height), scale) of each monitor in real pixels, the main one first."""
    from ctypes import wintypes as w

    found = []
    call = ctypes.WINFUNCTYPE(ctypes.c_int, w.HMONITOR, w.HDC, ctypes.POINTER(w.RECT), w.LPARAM)

    def each(handle, _dc, rect, _data):  # noqa: ANN001
        r, dpi = rect.contents, ctypes.c_uint(96)
        try:
            ctypes.windll.shcore.GetDpiForMonitor(
                w.HMONITOR(handle), 0, ctypes.byref(dpi), ctypes.byref(ctypes.c_uint())
            )
        except (AttributeError, OSError):
            pass
        found.append(((r.left, r.top, r.right - r.left, r.bottom - r.top), dpi.value / 96))
        return 1

    ctypes.windll.user32.EnumDisplayMonitors(None, None, call(each), 0)
    return sorted(found, key=lambda m: m[0][:2] != (0, 0))  # Windows puts the main one at 0,0


def pick_monitor(screens: list, wanted: str, mouse: tuple[int, int]):  # noqa: ANN201
    """ASSISTANT_ORB_MONITOR: "" is the main one, "mouse" the one in use, or 2, 3..."""
    if wanted == "mouse":
        for screen in screens:
            left, top, sw, sh = screen[0]
            if left <= mouse[0] < left + sw and top <= mouse[1] < top + sh:
                return screen
    if wanted.isdigit() and 1 <= int(wanted) <= len(screens):
        return screens[int(wanted) - 1]
    return screens[0]


class Orbe:
    """The transparent animation runs in its own process (ultron.orbe), so speech
    recognition in this one can't make it stutter. It ends when this one does."""

    def __init__(self) -> None:
        self.proc: subprocess.Popen | None = None
        self.sent: dict = {}
        self.tried = 0.0

    def tell(self, **wish) -> None:
        """Send what changed. Started at the first need, and again if it dies."""
        if self.proc is None or self.proc.poll() is not None:
            if wish.get("state") == "hide" or time.time() - self.tried < 5:
                return
            self.tried, self.sent = time.time(), {}
            with open(HOME_DIR / "orbe.log", "wb") as out:
                self.proc = subprocess.Popen(
                    [sys.executable, "-m", "ultron.orbe"],
                    stdin=subprocess.PIPE, stdout=out, stderr=out, creationflags=NOWIN,
                )
        news = {k: v for k, v in wish.items() if self.sent.get(k) != v}
        if news:
            try:
                self.proc.stdin.write((json.dumps(news) + "\n").encode())
                self.proc.stdin.flush()
                self.sent.update(news)
            except OSError:
                self.proc = None

    def close(self) -> None:
        if self.proc is not None:
            try:
                self.proc.stdin.close()
            except OSError:
                pass


class Display:
    """Is the monitor on? Windows tells (power setting notifications, no window needed)."""

    def __init__(self) -> None:
        self.on: bool | None = None  # None: not known
        try:
            self._subscribe()
        except Exception:
            log.warning("Can't follow the display's state", exc_info=True)

    def _subscribe(self) -> None:
        from ctypes import wintypes

        call = ctypes.WINFUNCTYPE(ctypes.c_ulong, ctypes.c_void_p, ctypes.c_ulong, ctypes.c_void_p)

        class Params(ctypes.Structure):
            _fields_ = [("callback", call), ("context", ctypes.c_void_p)]

        def changed(_context, _kind, setting):  # noqa: ANN001
            # POWERBROADCAST_SETTING: GUID (16 bytes), length (4), then 0 off, 1 on, 2 dimmed
            if setting:
                self.on = ctypes.c_ulong.from_address(setting + 20).value != 0
            return 0

        self._kept = Params(call(changed), None)  # must outlive the subscription
        guid = (ctypes.c_ubyte * 16).from_buffer_copy(
            uuid.UUID("6fe69556-704a-47a0-8f24-c28d936fda47").bytes_le  # GUID_CONSOLE_DISPLAY_STATE
        )
        handle = wintypes.HANDLE()
        error = ctypes.windll.powrprof.PowerSettingRegisterNotification(
            guid, 2, ctypes.byref(self._kept), ctypes.byref(handle)
        )
        if error:
            raise OSError(error, "PowerSettingRegisterNotification")


TALK_GAP_S = 1.5  # between hearing, thinking and speaking there are short silences


class Conversation:
    """Tells the house when a conversation begins and when it is over, whichever microphone
    heard it (this program's or the window's), so it can pause the music meanwhile."""

    def __init__(self) -> None:
        self.on, self.last = False, 0.0

    def update(self, talking: bool, now: float) -> None:
        if talking:
            self.last = now
        if talking == self.on or (self.on and now - self.last < TALK_GAP_S):
            return
        self.on = talking
        from ultron.server import home_assistant_brain

        home_assistant_brain.notify_conversation(talking)


class ScreenWake:
    """ASSISTANT_SCREEN_WAKE=1: turn a dark display on when called, and off again
    ASSISTANT_SCREEN_OFF_S (15) seconds after the conversation, only if it was dark before
    and nobody touched the PC since."""

    def __init__(self) -> None:
        self.busy, self.ended, self.kept = False, 0.0, 0.0
        self.woke_at: float | None = None  # when we lit it; None: it wasn't us
        self.input: int | None = None  # the last input then, our own nudge included
        self.display: Display | None = None

    @staticmethod
    def _last_input() -> int:
        class Info(ctypes.Structure):
            _fields_ = [("size", ctypes.c_uint), ("tick", ctypes.c_uint)]

        info = Info(8, 0)
        ctypes.windll.user32.GetLastInputInfo(ctypes.byref(info))
        return info.tick

    def _dark(self) -> bool:
        return self.display is not None and self.display.on is False

    def _keep_on(self) -> None:
        ctypes.windll.kernel32.SetThreadExecutionState(0x2)  # ES_DISPLAY_REQUIRED, once

    def _on(self) -> None:
        user32 = ctypes.windll.user32
        user32.mouse_event(1, 1, 0, 0, 0)  # a real nudge is what wakes a dark monitor
        user32.mouse_event(1, -1, 0, 0, 0)

    def _off(self) -> None:
        ctypes.windll.user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2)  # SC_MONITORPOWER off

    def update(self, active: bool, now: float) -> None:
        if not _on_off("ASSISTANT_SCREEN_WAKE", False):
            self.busy, self.woke_at = False, None
            return
        if self.display is None:
            self.display = Display()
        if active and now - self.kept > 20:
            self.kept = now
            self._keep_on()
        if active and not self.busy and self._dark():
            self._on()
            self.woke_at, self.input = now, None
        if self.busy and not active:
            self.ended = now
        self.busy = active
        if self.woke_at is None:
            return
        if self.input is None:
            if now - self.woke_at > 0.5:  # our nudge has been counted by now
                self.input = self._last_input()
        elif self._last_input() != self.input:
            self.woke_at = None  # somebody is there: the display is theirs again
        elif not active and now - self.ended >= _number("ASSISTANT_SCREEN_OFF_S", 15):
            self.woke_at = None
            self._off()


class Widget:
    """What floats on the screen: the orb, only while the assistant is starting, listening,
    thinking or speaking, and Pilot mode's pill."""

    KEY = "#010203"  # this colour is see-through on Windows (the pill)

    def __init__(self, app: UltronApp):
        import tkinter as tk

        self.app = app
        user32 = ctypes.windll.user32
        self.k = user32.GetDpiForSystem() / 96  # same look at any display scale
        self.root = tk.Tk()
        self.root.withdraw()
        self.tick, self.wake, self.orb, self.place = 0, ScreenWake(), Orbe(), {}
        self.conversation = Conversation()
        self.hud, self.heard, self.front, self.looked, self.checked = 0, "", False, 0.0, 0.0
        self._pill_init(tk, user32.GetSystemMetrics(0))
        self._frame()

    def _layout(self) -> None:
        """Size, place and colour of the orb from the settings and the screens, as they are now."""
        from ctypes import wintypes

        from ultron import papel

        mouse = wintypes.POINT()
        ctypes.windll.user32.GetCursorPos(ctypes.byref(mouse))
        screens = monitors()
        if not screens:
            return
        wanted = _option("ASSISTANT_ORB_MONITOR").lower()
        screen, k = pick_monitor(screens, wanted, (mouse.x, mouse.y))
        size, x, y = orb_place(
            screen, k, _option("ASSISTANT_ORB_POSITION", "centro").lower(),
            papel.ligado() and screen == screens[0][0], _number("ASSISTANT_ORB_SIZE", 100),
        )
        self.place = {"size": size, "x": x, "y": y, "color": brand.color()}

    def _pill_init(self, tk, sw: int) -> None:  # noqa: ANN001
        """Pilot mode's pill (drawn by pilot_pill): top centre, see-through to clicks."""
        from ultron import pilot_pill

        self.pill_k = self.k
        w, h = round(pilot_pill.W * self.pill_k), round(pilot_pill.H * self.pill_k)
        self.pill = tk.Toplevel(self.root)
        self.pill.overrideredirect(True)
        self.pill.attributes("-topmost", True, "-transparentcolor", self.KEY)
        self.pill.configure(bg=self.KEY)
        self.pill_label = tk.Label(self.pill, bg=self.KEY, bd=0, highlightthickness=0)
        self.pill_label.pack()
        self.pill.geometry(f"{w}x{h}+{(sw - w) // 2}+{round(10 * self.pill_k)}")
        self.pill.withdraw()
        self.pill_shown = False
        self.pill_last: tuple = ()
        self.pill.update_idletasks()
        user32 = ctypes.windll.user32
        hwnd = user32.GetParent(self.pill.winfo_id())
        ex = user32.GetWindowLongW(hwnd, -20)  # GWL_EXSTYLE: layered, click-through
        user32.SetWindowLongW(hwnd, -20, ex | 0x80000 | 0x20)

    def _pill_frame(self) -> None:
        from PIL import ImageTk

        from ultron import pilot_pill

        status, info = self.app.pilot, self.app.pilot_info
        if bool(status) != self.pill_shown:
            (self.pill.deiconify if status else self.pill.withdraw)()
            self.pill_shown = bool(status)
        if not status:
            return
        working = pilot_pill.mood(status) == "busy" and status != "ready"
        secs = (
            time.time() - info["since"] if working and info["since"] else info["took"]
        )
        frame = (status, info["step"], round(secs, 1), self.tick if working else 0)
        if frame == self.pill_last:  # idle: nothing moves, nothing to draw
            return
        self.pill_last = frame
        self.pill.attributes("-topmost", True)
        img = pilot_pill.render(status, info["step"], secs, self.tick, self.pill_k)
        self.pill_img = ImageTk.PhotoImage(img)  # kept: Tk drops unreferenced images
        self.pill_label.configure(image=self.pill_img)

    def _frame(self):
        if self.app.done:
            self.orb.close()
            self.root.destroy()
            return
        try:
            self._draw(time.time())
        except Exception:  # one bad frame must not end the loop
            log.exception("Drawing failed")
        self.root.after(70 if self.app.pilot else 100, self._frame)

    def _draw(self, now: float) -> None:
        app = self.app
        self.tick += 1
        self._pill_frame()
        if now - self.looked >= 0.2:  # the browser's state, five times a second
            self.looked = now
            self.hud = _hud_window()
            self.heard = hud_state(self.hud)
            self.open = bool(self.hud) and not ctypes.windll.user32.IsIconic(self.hud)
            self.front = bool(self.hud) and ctypes.windll.user32.GetForegroundWindow() == self.hud
        if now - self.checked >= 1:  # name, colour, place: no restart needed
            self.checked = now
            self._layout()
            app.refresh()
        look, words = orb_view(
            app.state or "starting", self.heard, self.front or (not app.ready and self.open), app.ready, now - app.started,
            BOOT["error"], now - app.failed_at,
        )
        talking = app.state in ("hearing", "thinking", "speaking", "follow") or bool(self.heard)
        self.wake.update(app.ready and talking, now)
        self.conversation.update(app.ready and talking, now)
        if now < app.note[1]:
            look, words = "hearing" if look == "hide" else look, app.note[0]
        if look == "hide" or not app.orb_on():
            self.orb.tell(state="hide")
        else:
            self.orb.tell(state=look, text=words, **self.place)

    def run(self):
        self.root.mainloop()


# -- tray app -----------------------------------------------------------------------------------


def mic_off() -> bool:
    """Listening switched off by the person, here or in the window. It survives a restart."""
    try:
        return bool(json.loads((HOME_DIR / "escuta.json").read_text(encoding="utf-8"))["desligada"])
    except (OSError, ValueError, KeyError, TypeError):
        return False


def house_event(active: bool) -> None:
    """A conversation began (her name was confirmed) or ended: the house may dim its lights
    (HOME_ASSISTANT_EVENT_LISTENING / _DONE). Returns at once; nothing without a house."""
    from ultron.server import home_assistant_brain

    home_assistant_brain.notify_listening(active)
    if active and os.environ.get("ULTRON_SCREEN_WAKE_FILE"):

        def wake():  # an outside program that darkens the display: now, not at the reply
            try:
                httpx.post(f"{API}/v1/ultron/tela", timeout=2)
            except httpx.HTTPError:
                pass

        threading.Thread(target=wake, daemon=True, name="ultron-tela").start()


class UltronApp:
    @property
    def COLORS(self) -> dict:  # noqa: N802 - the chosen colour; problems stay distinct
        base = brand.rgb()
        light = tuple(min(255, c + 70) for c in base)
        return {
            "idle": base,
            "follow": light,
            "hearing": light,
            "thinking": tuple((c + 255) // 2 for c in base),
            "speaking": base,
            "paused": (110, 110, 110),
            "error": (210, 30, 90),
            "starting": (110, 110, 110),
        }

    @property
    def TIPS(self) -> dict:  # noqa: N802 - read at each state change, so a new name shows
        product, name = brand.product_name(), brand.name()
        return {
            "idle": f'{product}: diga "{name}"',
            "follow": f"{product}: pode continuar falando",
            "hearing": f"{product}: ouvindo",
            "thinking": f"{product}: pensando",
            "speaking": f"{product}: falando",
            "paused": f"{product}: microfone deste ouvido desligado",
            "error": f"{product}: problema no microfone (veja o desktop.log)",
            "starting": f"{product}: iniciando",
        }

    def __init__(self):
        self.started = time.time()
        self.s = load_settings()
        self.mouth = Mouth(self.s)
        self.brain = Brain(self.mouth)
        self.ears = Ears(self)
        self.hud_listening = False
        self.pilot = ""  # Pilot mode's status while it is on ("" = off)
        self.pilot_info = {"step": 0, "since": 0.0, "took": 0.0}
        self.conversing = False
        self.mic_off = mic_off()
        self.state = ""
        self.icon = None
        self.done = False
        self.ready = False  # True once it can really hear (ends the start-up animation)
        self.failed_at = 0.0  # when start-up failed, for the orb
        self.note = ("", 0.0)  # words for the orb, and until when
        self.talking = False  # a conversation is going on (for the house's lights)
        self.look: tuple = ()  # name and colour the tray icon was drawn with

    def _image(self, rgb):
        from PIL import Image, ImageDraw

        img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        d = ImageDraw.Draw(img)
        d.ellipse((4, 4, 60, 60), outline=rgb + (255,), width=6)
        d.ellipse((22, 22, 42, 42), fill=rgb + (255,))
        return img

    def set_state(self, state: str) -> None:
        if state == self.state or self.icon is None:
            return
        self.state = state
        report_state(state)
        self.icon.icon = self._image(self.COLORS[state])
        self.icon.title = self.TIPS[state]
        if state == "hearing" and not self.talking:
            self.talking = True
            house_event(True)
        elif self.talking and state in ("idle", "paused", "error"):
            self.talking = False
            house_event(False)

    @property
    def deaf(self) -> bool:
        return self.mic_off or not self.s["listening"]

    def _switch_listening(self, *_args) -> None:
        """Listening off (or on), here and in the window: one switch, kept on disk."""
        self.mic_off = not self.deaf
        self.s["listening"] = True  # the older switch, only of this ear
        save_settings(self.s)
        if self.mic_off:
            self.mouth.stop()
            self.conversing = False
        path = HOME_DIR / "escuta.json"
        temp = path.with_suffix(".tmp")
        temp.write_text(json.dumps({"desligada": self.mic_off}), encoding="utf-8")
        temp.replace(path)

    def _teach(self, *_args) -> None:
        if self.deaf:
            self.notice(_tr("Ligue a escuta antes de gravar a sua voz.", "Turn listening on first."), 6)
        else:
            self.ears.teach.set()

    def refresh(self) -> None:
        """A new name or colour shows in the tray without a restart."""
        look = (brand.name(), brand.product_name(), brand.color())
        if self.icon is None or not self.state or look == self.look:
            return
        self.look = look
        self.icon.icon = self._image(self.COLORS[self.state])
        self.icon.title = self.TIPS[self.state]
        self.icon.update_menu()

    def orb_on(self) -> bool:
        """The orb may show: ASSISTANT_ORB, and the choice in the tray menu."""
        return _on_off("ASSISTANT_ORB", True) and self.s.get("widget", True)

    def notice(self, text: str, seconds: float) -> None:
        """Words under the orb for a while; as a Windows notification when it is off."""
        self.note = (text, time.time() + seconds)
        if not self.orb_on() and self.icon is not None:
            self.icon.notify(text[:250], brand.product_name())

    def boot_failed(self, text: str) -> None:
        """Start-up is stuck: say it once, on screen and aloud. It goes on trying."""
        if self.ready or BOOT["error"] == text:
            return
        BOOT["error"], self.failed_at = text, time.time()
        if self.icon is not None:
            self.icon.notify(text, brand.product_name())
        self.mouth.say(text)

    def _events(self) -> None:
        """Speak reminders / morning brief and pause while the HUD listens."""
        vision = False
        display = Display()  # the window can't tell that the monitor is off: we do
        while True:
            self.mic_off = mic_off()  # the window's button writes it too
            try:
                params: dict = {"client": "desktop"}
                if display.on is not None:
                    params["tela"] = display.on
                d = httpx.get(f"{API}/v1/ultron/events", params=params, timeout=5).json()
                self.hud_listening = bool(d.get("hud_listening"))
                vision = bool(d.get("vision_on"))
                float_hud(vision and bool(d.get("vision_mini")))
                self.pilot = (
                    (d.get("pilot_status") or "ready") if d.get("pilot_on") else ""
                )
                self.pilot_info = {
                    k: d.get(f"pilot_{k}") or 0 for k in ("step", "since", "took")
                }
                if d.get("restart_at", 0) > self.started:  # "Ultron, restart yourself"
                    self._restart()
                for ev in d.get("events", []):
                    if (
                        time.time() - ev.get("ts", 0) < 600
                    ):  # don't read out stale reminders
                        self.mouth.say(_persona(ev["text"]))
                        if self.icon is not None:
                            self.icon.notify(brand.say(ev["text"])[:250], brand.product_name())
            except Exception:
                pass
            # the float and Pilot's pill follow quickly
            time.sleep(1 if vision or self.pilot else 2)

    def _restart(self) -> None:
        """Finish speaking, stop the services this app started, and exit: the watchdog
        starts a fresh copy, which starts the server again on the current code.
        ponytail: a server this app didn't start keeps running its old code."""
        end = time.time() + 15
        while self.mouth.speaking and time.time() < end:
            time.sleep(0.2)
        log.info("Restarting on request")
        stop_services()
        stop_server()
        os._exit(3)  # nonzero: the watchdog restarts us

    def _set_pilot(self, on: bool) -> None:
        try:
            r = httpx.post(f"{API}/v1/ultron/pilot", params={"on": on}, timeout=5)
            self.pilot = ("ready" if r.json().get("on") else "") if r.is_success else ""
            self.mouth.say(r.json().get("say", ""))
        except Exception:
            log.warning("Couldn't switch Pilot mode", exc_info=True)

    def _toggle(self, key: str):
        def fn(_icon, _item):
            self.s[key] = not self.s[key]
            save_settings(self.s)

        return fn

    def _set_mic(self, name: str):
        def fn(_icon, _item):
            self.s["mic"] = name
            save_settings(self.s)
            self.ears.restart.set()

        return fn

    def menu(self):
        import pystray
        from pystray import MenuItem as Item

        mics = [
            Item(
                n,
                self._set_mic(n),
                checked=lambda _i, n=n: self.s["mic"] == n,
                radio=True,
            )
            for n in list_mics()
        ]
        return pystray.Menu(
            Item(lambda _i: f"Abrir {brand.product_name()}", lambda *_: open_hud(), default=True),
            Item(
                "Orbe na tela",
                lambda *_: self.toggle_widget(),
                checked=lambda _i: self.orb_on(),
                enabled=lambda _i: _on_off("ASSISTANT_ORB", True),
            ),
            Item(
                lambda _i: f'Ouvindo ("{brand.name()}")',
                self._switch_listening,
                checked=lambda _i: not self.deaf,
            ),
            Item(
                "Voz local (sem internet, robótica)",
                self._toggle("private_voice"),
                checked=lambda _i: self.s["private_voice"],
            ),
            Item("Microfone", pystray.Menu(*mics)),
            Item("Gravar a minha voz (3 frases)", self._teach),
            Item(
                "Iniciar com o Windows",
                lambda *_: set_autostart(not autostart_on()),
                checked=lambda _i: autostart_on(),
            ),
            Item(
                "Modo piloto (eu controlo o PC)",
                lambda *_: self._set_pilot(not self.pilot),
                checked=lambda _i: bool(self.pilot),
            ),
            pystray.Menu.SEPARATOR,
            Item(
                "Sobre",
                lambda *_: webbrowser.open(
                    "https://github.com/codeWithNitish01/OpenUltron"
                ),
            ),
            Item(lambda _i: f"Sair do {brand.product_name()}", self.quit),
        )

    def toggle_widget(self) -> None:
        self.s["widget"] = not self.s.get("widget", True)
        save_settings(self.s)

    def quit(self, icon, _item) -> None:
        self.mouth.stop()
        stop_services()
        self.done = True
        icon.stop()

    def _boot(self) -> None:
        from ultron.server import personalidade

        self.set_state("starting")
        BOOT["step"] = _tr("ligando o servidor", "starting the server")
        failures = 0
        while not ensure_services():
            self.boot_failed(_tr(
                "Não consegui ligar o servidor. Continuo tentando.",
                "I couldn't start the server. Still trying.",
            ))
            failures += 1
            time.sleep(retry_wait(failures))
        BOOT["error"] = ""
        threading.Thread(target=self._events, daemon=True, name="ultron-events").start()
        threading.Thread(target=self.ears.run, daemon=True, name="ultron-ears").start()
        threading.Thread(target=Watch().run, daemon=True, name="ultron-watch").start()
        # The greeting comes only when it can really hear: the voice models take a while.
        while not (self.ready or self.done):
            time.sleep(0.2)
        if not (self.done or self.deaf):
            log.info("Ready in %.0f s", time.time() - self.started)
            self.mouth.say(personalidade.saudacao(brand.name(), inicio=True))

    def run(self) -> None:
        import pystray

        self.icon = pystray.Icon(
            "ultron",
            self._image(self.COLORS["starting"]),
            f"{brand.product_name()}: iniciando",
            self.menu(),
        )
        threading.Thread(target=self._boot, daemon=True, name="ultron-boot").start()
        self.icon.run_detached()  # tray runs in the background; the widget needs the main thread
        Widget(self).run()


def watchdog() -> None:
    """Run the app in a child process and start it again if it crashes.

    The audio and tray libraries are native code; a crash there (Windows heap corruption)
    can't be caught in Python. Quit from the tray exits with 0 and ends this too.
    """
    args = [a for a in sys.argv[1:] if a != "--child"]
    crashes: list[float] = []
    while True:
        rc = subprocess.call(
            [sys.executable, "-m", "ultron.ultron_desktop", "--child", *args],
            creationflags=NOWIN,  # never a black console window
        )
        if rc == 0:
            return
        now = time.time()
        crashes = [t for t in crashes if now - t < 300] + [now]
        log.error("Desktop app exited with code %#x; restarting", rc & 0xFFFFFFFF)
        if len(crashes) > 5:  # crashing over and over: stop instead of looping forever
            log.error("Desktop app keeps crashing; giving up")
            return
        time.sleep(3)


def main() -> None:
    HOME_DIR.mkdir(exist_ok=True)
    logging.basicConfig(
        filename=HOME_DIR / "desktop.log",
        level=logging.INFO,
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )
    logging.getLogger("httpx").setLevel(logging.WARNING)  # no line per 4-second poll
    if "--child" not in sys.argv:
        watchdog()
        return
    # One copy only (a second one would answer every question twice).
    ctypes.windll.kernel32.CreateMutexW(None, False, "Local\\UltronDesktop")
    if ctypes.windll.kernel32.GetLastError() == 183:  # ERROR_ALREADY_EXISTS
        if "--open" in sys.argv:  # already running: the shortcut just opens the window
            open_hud()
            time.sleep(3)
        return
    brand.CALM_S = 1.0  # this process only reads the settings, many times a second
    try:  # draw the orb at real pixels (sharp) instead of letting Windows stretch it
        ctypes.windll.shcore.SetProcessDpiAwareness(2)
    except Exception:
        pass
    load_env()
    open_hud(starting=True)  # always show the window with the orb, also after a restart
    try:
        UltronApp().run()
    except Exception:
        log.exception("Desktop app crashed")
        raise


if __name__ == "__main__":
    if "--check" in sys.argv:  # quick self-check, no mic or tray
        assert chamado.dirigida_a_mim(f"{brand.name()}, que horas são?", *_names()) == (True, "que horas são?")
        assert not chamado.dirigida_a_mim(f"falei com a {brand.name()} ontem", *_names())[0]
        assert _HALLUCINATION.match("Thank you.") and not _HALLUCINATION.match(
            "thank you for the help"
        )
        assert _STOP.match("stop") and not _STOP.match("stop the music")
        print("mic:", pick_mic(""), list_mics())
        print("desktop checks ok")
    else:
        main()
