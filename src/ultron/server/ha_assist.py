"""What the user chose in Home Assistant Assist: agent, speech-to-text and device names.

Read from HA itself, so a change there applies here without a restart. Nothing is written
to disk; the token is never logged or returned.
"""

from __future__ import annotations

import io
import json
import logging
import re
import threading
import time
import unicodedata
import wave
from typing import Any

import httpx

from ultron.server import brand

logger = logging.getLogger(__name__)

LOCAL_AGENT = "conversation.home_assistant"
PIPELINE_SECONDS = 60
NAMES_SECONDS = 600
STT_SECONDS = 8
NO_LIST = "Não consegui ler o pipeline do Assist no Home Assistant; usando o agente padrão."
_CACHE: dict[str, tuple[float, Any]] = {}
_CONTROLLABLE = set(
    "light switch cover fan climate media_player vacuum scene script input_boolean humidifier "
    "water_heater valve lawn_mower todo timer".split()
)


def access() -> tuple[str, str] | None:
    url = brand.setting("HOME_ASSISTANT_URL").rstrip("/")
    token = brand.setting("HOME_ASSISTANT_TOKEN")
    if not token or not re.match(r"https?://[^/]", url, re.I):
        return None
    return url, token


def _ws(url: str, token: str, types: list[str]) -> list[Any]:
    """The result of each WebSocket command; None where HA refused it (no permission)."""
    from websockets.sync.client import connect

    address = re.sub(r"^http", "ws", url, flags=re.I) + "/api/websocket"
    with connect(address, open_timeout=3, close_timeout=1, max_size=16 * 1024 * 1024) as ws:
        ws.recv(timeout=5)  # auth_required
        ws.send(json.dumps({"type": "auth", "access_token": token}))
        if json.loads(ws.recv(timeout=5)).get("type") != "auth_ok":
            raise PermissionError("token refused")
        out = []
        for number, kind in enumerate(types, 1):
            ws.send(json.dumps({"id": number, "type": kind}))
            while (reply := json.loads(ws.recv(timeout=5))).get("id") != number:
                pass
            out.append(reply.get("result") if reply.get("success") else None)
    return out


def _cached(key: str, seconds: float, read):  # noqa: ANN001, ANN202
    found = access()
    if found is None:
        return None
    key = f"{key} {found[0]} {hash(found[1])}"
    hit = _CACHE.get(key)
    if hit and time.monotonic() - hit[0] < seconds:
        return hit[1]
    try:
        value = read(*found)
    except Exception as exc:  # noqa: BLE001 - never the token or the text
        logger.warning("Home Assistant: leitura falhou (%s)", type(exc).__name__)
        value = None
    _CACHE[key] = (time.monotonic(), value)
    return value


def pipeline() -> dict[str, str]:
    """The preferred Assist pipeline: agent, stt_engine, stt_language and a warning."""

    def read(url: str, token: str) -> dict[str, str] | None:
        data = _ws(url, token, ["assist_pipeline/pipeline/list"])[0]
        if not data:
            return None
        chosen = next(p for p in data["pipelines"] if p["id"] == data.get("preferred_pipeline"))
        agent = chosen.get("conversation_engine") or LOCAL_AGENT
        return {
            "agent": LOCAL_AGENT if agent == "homeassistant" else agent,
            "stt_engine": chosen.get("stt_engine") or "",
            "stt_language": chosen.get("stt_language") or "",
            "warning": "",
        }

    found = _cached("pipeline", PIPELINE_SECONDS, read)
    return found or {"agent": LOCAL_AGENT, "stt_engine": "", "stt_language": "", "warning": NO_LIST}


def _fixed_agent() -> str:
    value = brand.setting("HOME_ASSISTANT_AGENT")
    return "" if value.lower() == "auto" else value


def agent() -> str:
    """HOME_ASSISTANT_AGENT; "auto" (the default) follows the pipeline chosen in HA."""
    return _fixed_agent() or pipeline()["agent"]


_HOUSE: dict = {"at": -1e9, "chosen": "", "names": {}, "stt": "", "busy": False}


def house_stt() -> str:
    """O reconhecimento de fala do HA, se for ele que esta em uso (lido por house_brain)."""
    return _HOUSE["stt"] if access() else ""


def name_of(who: str) -> str:
    """O modelo real por tras de um agente do HA; sem isso, o nome dele la."""
    return _HOUSE.get("models", {}).get(who) or _HOUSE["names"].get(who) or who.split(".", 1)[-1].replace("_", " ").strip().capitalize()


def house_brain(answered: str = "") -> dict | None:
    """Qual cerebro cuida da casa: quem respondeu por ultimo ou, antes disso, o escolhido no HA.

    Nunca espera a rede (a tela pergunta toda hora): devolve o que ja sabe e atualiza por fora.
    """
    if access() is None:
        return None
    if time.monotonic() - _HOUSE["at"] > 60 and not _HOUSE["busy"]:
        _HOUSE["busy"] = True
        threading.Thread(target=_read_house, daemon=True).start()
    who = answered or _HOUSE["chosen"]
    if not who:
        return None
    name = name_of(who)
    return {"agent": who, "name": name, "reserve": bool(_HOUSE["chosen"]) and who != _HOUSE["chosen"]}


def _real_models(entities: list, devices: list) -> dict[str, str]:
    """entity_id -> modelo exato (ex.: gemini-3.5-flash-lite), do cadastro de aparelhos do HA."""
    by_id = {d.get("id"): d.get("model") for d in devices or []}
    return {
        e["entity_id"]: str(by_id.get(e.get("device_id")) or "")
        for e in entities or []
        if e["entity_id"].split(".")[0] in ("conversation", "stt", "tts")
    }


def _read_house() -> None:
    try:
        url, token = access()
        chosen = agent()
        kinds = ["config/entity_registry/list", "config/device_registry/list"]
        _HOUSE["models"] = _real_models(*_ws(url, token, kinds))
        r = httpx.get(f"{url}/api/states", headers={"Authorization": f"Bearer {token}"}, timeout=8)
        r.raise_for_status()
        _HOUSE["names"] = {
            s["entity_id"]: str((s.get("attributes") or {}).get("friendly_name") or "")
            for s in r.json()
            if s["entity_id"].startswith("conversation.")
        }
        _HOUSE["chosen"] = chosen
        ear = stt_engine()
        _HOUSE["stt"] = _HOUSE["models"].get(ear) or ear
    except Exception as exc:  # noqa: BLE001 - so a tela depende disto; nunca o token nem o texto
        logger.warning("Home Assistant: nome do assistente nao lido (%s)", type(exc).__name__)
    finally:
        _HOUSE.update(at=time.monotonic(), busy=False)


def plain(text: str) -> str:
    text = unicodedata.normalize("NFD", str(text).lower())
    return "".join(c for c in text if not unicodedata.combining(c)).strip()


def house_names() -> set[str]:
    """Names of the devices and rooms HA exposes to Assist (memory only, never sent out)."""

    def read(url: str, token: str) -> set[str]:
        exposed, entities, areas, states = _ws(url, token, [
            "homeassistant/expose_entity/list", "config/entity_registry/list",
            "config/area_registry/list", "get_states",
        ])
        shown = None
        if exposed:  # admin only; without it, anything controllable counts
            shown = {k for k, v in exposed["exposed_entities"].items() if v.get("conversation")}

        def wanted(entity_id: str) -> bool:
            if shown is not None:
                return entity_id in shown
            return entity_id.split(".")[0] in _CONTROLLABLE

        names: list[Any] = []
        for state in states or []:
            if wanted(state.get("entity_id", "")):
                names.append((state.get("attributes") or {}).get("friendly_name"))
        for entry in entities or []:
            if wanted(entry.get("entity_id", "")):
                names += [entry.get("name"), *(entry.get("aliases") or [])]
        for area in areas or []:
            names += [area.get("name"), *(area.get("aliases") or [])]
        return {plain(n) for n in names if n}

    return _cached("names", NAMES_SECONDS, read) or set()


def climate_limits() -> dict[str, tuple[float, float]]:
    """name -> (min_temp, max_temp) of each climate device, as HA reports them."""

    def read(url: str, token: str) -> dict[str, tuple[float, float]]:
        out = {}
        for state in _ws(url, token, ["get_states"])[0] or []:
            attrs = state.get("attributes") or {}
            low, high = attrs.get("min_temp"), attrs.get("max_temp")
            if state.get("entity_id", "").startswith("climate.") and low is not None and high is not None:
                out[plain(attrs.get("friendly_name") or state["entity_id"])] = (float(low), float(high))
        return out

    return _cached("climate", NAMES_SECONDS, read) or {}


def location(engine: str) -> str:
    """"local", "nuvem" or "desconhecido", from the engine's name."""
    name = engine.lower()
    if name == LOCAL_AGENT or re.search(r"faster|whisper_local|vosk|piper|ollama|local|speech_to_phrase", name):
        return "local"
    if re.search(r"cloud|google|gemini|generative|openai|chatgpt|claude|anthropic|azure|deepgram|groq|openrouter", name):
        return "nuvem"
    return "local" if re.fullmatch(r"(stt\.)?whisper", name) else "desconhecido"


def stt_engine() -> str:
    """The pipeline's speech-to-text engine, "" when HA's is not to be used."""
    if access() is None or brand.setting("HOME_ASSISTANT_STT").lower() in ("0", "off", "false"):
        return ""
    engine = pipeline()["stt_engine"]
    return engine if re.fullmatch(r"[\w.-]+", engine) else ""


def _wav16k(audio: bytes) -> bytes:
    """16 kHz mono 16-bit WAV, what /api/stt takes."""
    try:
        with wave.open(io.BytesIO(audio)) as w:
            if (w.getframerate(), w.getnchannels(), w.getsampwidth()) == (16000, 1, 2):
                return audio
    except (wave.Error, EOFError):
        pass
    import numpy as np
    from faster_whisper.audio import decode_audio

    clip = decode_audio(io.BytesIO(audio), sampling_rate=16000)
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setframerate(16000)
        w.setnchannels(1)
        w.setsampwidth(2)
        w.writeframes((np.clip(clip, -1, 1) * 32767).astype("<i2").tobytes())
    return out.getvalue()


def transcribe(audio: bytes) -> tuple[str, str] | None:
    """(text, language) from the pipeline's STT, or None: use this PC's backend."""
    engine = stt_engine()
    if not engine:
        return None
    url, token = access()
    language = pipeline()["stt_language"] or brand.setting("HOME_ASSISTANT_LANGUAGE") or "pt-BR"
    try:
        r = httpx.post(
            f"{url}/api/stt/{engine}",
            content=_wav16k(audio),
            headers={
                "Authorization": f"Bearer {token}",
                "Content-Type": "audio/wav",
                "X-Speech-Content": "format=wav; codec=pcm; sample_rate=16000; bit_rate=16; "
                f"channel=1; language={language}",
            },
            timeout=httpx.Timeout(STT_SECONDS, connect=2.0),
        )
        r.raise_for_status()
        data = r.json()
        if data.get("result") != "success":
            return None
        return str(data.get("text") or "").strip(), language
    except Exception as exc:  # noqa: BLE001 - any failure falls back
        logger.warning("STT do Home Assistant falhou (%s)", type(exc).__name__)
        return None


def engines() -> dict[str, Any] | None:
    """For the screen: what is doing the listening and the talking. No secrets."""
    if access() is None:
        return None
    talker = agent()
    ear = stt_engine()
    return {
        "conversation": {
            "backend": "home_assistant",
            "engine": talker,
            "location": location(talker),
            "source": "fixed" if _fixed_agent() else "auto",
            "warning": None if _fixed_agent() else pipeline()["warning"] or None,
        },
        "stt": {"backend": "home_assistant", "engine": ear, "location": location(ear)} if ear else None,
    }
