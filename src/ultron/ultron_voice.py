"""The assistant's voice: an Edge neural voice, natural by default, with an optional metallic effect.

Used by the desktop app, the HUD (/v1/ultron/speak) and Telegram voice notes.
ponytail: plain numpy/scipy filters (comb + doubling + ring mod), no DSP library.
Tune with ULTRON_VOICE / ULTRON_PITCH / ULTRON_RATE / ULTRON_FX (0 = natural, 1 = robot, 2 = heavy).
"""

from __future__ import annotations

import asyncio
import base64
import io
import logging
import os
import re
import threading
import time
from collections import OrderedDict

import numpy as np

logger = logging.getLogger(__name__)


def _ajuste(chave: str) -> str:
    from ultron.server import brand

    return brand.setting(chave)


_INGLES = _ajuste("HOME_ASSISTANT_LANGUAGE") == "en"
VOICE = "en-US-ChristopherNeural" if _INGLES else "pt-BR-FranciscaNeural"  # sem escolha
RESERVA = VOICE  # quando a voz do Google nao pode falar
PITCH = os.environ.get("ULTRON_PITCH", "+0Hz")
RATE = os.environ.get("ULTRON_RATE", "+0%")
# Hindi (Devanagari) read by an English voice comes out mangled: it gets a Hindi voice.
HINDI_VOICE = os.environ.get("ULTRON_HINDI_VOICE", "hi-IN-MadhurNeural")
# Hindi in Latin letters ("haan sir, koi aur baat") too: the model often writes it that
# way, and the Hindi voice reads it far better (Whisper check: 0.97 vs 0.78 match).
# ponytail: a word list, not a language model; grow it from what Ultron actually says.
_HINGLISH = set(
    "hai hain tha thi nahi nahin kya kyun kyon haan aur toh bhi abhi kuch koi baat kar karo "
    "karna karenge karunga raha rahi rahe gaya gayi bolo batao theek thik accha acha aap tum "
    "mujhe aapka aapki aapko kaise kaisa kab kahan yeh woh mein ka ki ke ko se ne lekin "
    "kyunki bahut zyada thoda thodi chahiye sakta sakte hoga hogi baad pehle aaj kal".split()
)


def is_hindi(text: str) -> bool:
    """Devanagari, or mostly Hindi words written in Latin letters."""
    if re.search("[\u0900-\u097f]", text):
        return True
    words = re.findall(r"[a-z]+", text.lower())
    hits = sum(w in _HINGLISH for w in words)
    return hits >= 2 and hits >= 0.25 * len(words)


def fx(audio: np.ndarray, sr: int, amount: float | None = None) -> np.ndarray:
    """Metallic resonance + a second, slightly late voice + a faint digital buzz."""
    k = float(os.environ.get("ULTRON_FX", "0")) if amount is None else amount
    x = audio.mean(axis=1) if audio.ndim > 1 else audio
    x = x.astype(np.float32)
    if k <= 0:
        return x
    from scipy.signal import butter, lfilter
    d = int(sr * 0.0085)  # ~118 Hz comb = hollow metal-mask ring
    a = np.zeros(d + 1)
    a[0], a[d] = 1.0, -0.5
    comb = lfilter([1.0], a, x)
    late = np.concatenate([np.zeros(int(sr * 0.021), np.float32), x])[
        : len(x)
    ]  # layered "many voices"
    b, a2 = butter(2, 260 / (sr / 2))
    low = lfilter(b, a2, x)
    t = np.arange(len(x)) / sr
    ring = x * np.sin(2 * np.pi * 46 * t)
    y = x + k * (0.32 * comb + 0.28 * late + 0.55 * low + 0.12 * ring)
    peak = float(np.max(np.abs(y))) or 1.0
    return (y / peak * 0.9).astype(np.float32)


def warm() -> None:
    """Import the voice libraries in the background so the first reply isn't late.

    scipy.signal alone took ~40 s to import on a busy PC, and the HUD waited on
    it before speaking the first sentence after every server start.
    """

    def load() -> None:
        import edge_tts  # noqa: F401
        import scipy.signal  # noqa: F401
        import soundfile  # noqa: F401

    threading.Thread(target=load, name="ultron-voice-warm", daemon=True).start()


# --- voz do Google (ULTRON_VOICE=gemini:Sulafat) -------------------------------------
# Mais natural, mas precisa de GEMINI_API_KEY e tem limite de uso. Sem chave, sem limite
# ou sem resposta, a fala sai na hora pela voz reserva: ela nunca fica muda por isso.
GEMINI = "gemini:"
_GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models/{}:generateContent"
_CURTA = 60  # frases ate este tamanho ficam guardadas na memoria ("Pode falar.")
_guardadas: OrderedDict[tuple[str, str, str], bytes] = OrderedDict()
_ESTADO = {"pausa": 0.0, "reserva": False}


def _modelo() -> str:
    return _ajuste("ULTRON_GEMINI_TTS_MODEL") or "gemini-3.8-flash-lite-tts"


def _descansa(segundos: float, motivo: str) -> None:
    _ESTADO["pausa"] = time.monotonic() + segundos
    logger.warning("Voz do Google fora por %d s (%s); usando a reserva", segundos, motivo)


def _google(text: str, nome: str) -> bytes | None:
    """O audio do Google (WAV), ou None para falar pela reserva."""
    modelo = _modelo()
    ficha = (modelo, nome, text.strip())
    if ficha in _guardadas:
        _guardadas.move_to_end(ficha)
        return _guardadas[ficha]
    chave = _ajuste("GEMINI_TTS_API_KEY") or _ajuste("GEMINI_API_KEY")
    if not chave or time.monotonic() < _ESTADO["pausa"]:
        return None
    import httpx

    try:
        r = httpx.post(
            _GEMINI_URL.format(modelo),
            headers={"x-goog-api-key": chave},
            json={
                "contents": [{"parts": [{"text": text}]}],
                "generationConfig": {
                    "responseModalities": ["AUDIO"],
                    "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": nome}}},
                },
            },
            timeout=httpx.Timeout(min(30, 8 + len(text) / 25), connect=3),
        )
        if r.status_code == 429:
            _descansa(3600 if "PerDay" in r.text else 60, "limite de uso")
            return None
        r.raise_for_status()
        dado = r.json()["candidates"][0]["content"]["parts"][0]["inlineData"]
        som = base64.b64decode(dado["data"])
        if not som.startswith(b"RIFF"):  # PCM puro, 24 kHz
            som = wav_bytes(np.frombuffer(som[: len(som) // 2 * 2], np.int16), 24000)
    except (httpx.HTTPError, ValueError, LookupError, TypeError) as exc:
        _descansa(60, type(exc).__name__)  # so o tipo: a mensagem pode trazer o pedido
        return None
    _guarda(ficha, som)
    return som


def _guarda(ficha: tuple[str, str, str], som: bytes) -> None:
    if len(ficha[2]) <= _CURTA:
        _guardadas[ficha] = som
        while len(_guardadas) > 64:
            _guardadas.popitem(last=False)


def em_uso() -> str:
    """O nome real da voz que esta falando agora, para a tela."""
    voz = _ajuste("ULTRON_VOICE") or VOICE
    if not voz.startswith(GEMINI):
        return voz
    return f"{RESERVA} (reserva)" if _ESTADO["reserva"] else f"{_modelo()} \u00b7 {voz[len(GEMINI):]}"


def synth(text: str, voice: str | None = None, cru: bool = False) -> tuple[np.ndarray, int]:
    """Text -> (mono float32 audio with the Ultron effect, sample rate). Needs internet.

    *cru*: o texto ja e o jeito de falar, sem passar pela lista de pronuncia."""
    import edge_tts
    import soundfile as sf

    from ultron.server import brand, pronuncia

    text = brand.say(text)  # last step before the voice
    if not cru:
        text = pronuncia.falada(text)

    escolhida = voice or _ajuste("ULTRON_VOICE") or VOICE
    if escolhida.startswith(GEMINI):
        som = _google(text, escolhida[len(GEMINI) :])
        _ESTADO["reserva"] = som is None
        if som is not None:
            data, sr = sf.read(io.BytesIO(som), dtype="float32")
            return fx(data, sr), sr
        escolhida = RESERVA

    async def grab() -> bytes:
        buf = b""
        async for chunk in edge_tts.Communicate(
            text,
            HINDI_VOICE if is_hindi(text) else escolhida,
            rate=RATE,
            pitch=PITCH,
        ).stream():
            if chunk["type"] == "audio":
                buf += chunk["data"]
        return buf

    ficha = ("edge", escolhida, text.strip())  # "Luz ligada." se repete o dia todo: sai na hora
    if ficha in _guardadas:
        _guardadas.move_to_end(ficha)
        data, sr = sf.read(io.BytesIO(_guardadas[ficha]), dtype="float32")
        return fx(data, sr), sr
    try:
        got = asyncio.run(grab())
    except edge_tts.exceptions.NoAudioReceived:  # comes and goes: the next try usually works
        got = b""
    got = got or asyncio.run(grab())
    data, sr = sf.read(io.BytesIO(got), dtype="float32")
    _guarda(ficha, got)  # so depois de lido: audio estragado nao fica guardado
    return fx(data, sr), sr


def wav_bytes(
    audio: np.ndarray, sr: int, fmt: str = "WAV", subtype: str | None = None
) -> bytes:
    import soundfile as sf

    out = io.BytesIO()
    sf.write(out, audio, sr, format=fmt, subtype=subtype)
    return out.getvalue()


if __name__ == "__main__":
    from ultron.server import brand

    import sys

    sr = 24000
    tone = np.sin(2 * np.pi * 220 * np.arange(sr) / sr).astype(np.float32) * 0.5
    y = fx(tone, sr, 1)
    assert (
        y.shape == tone.shape and np.max(np.abs(y)) <= 0.91 and not np.allclose(y, tone)
    )
    assert np.allclose(fx(tone, sr, 0), tone)
    assert is_hindi("Haan, sir, Vishal sir ne kiya hai. Koi aur baat?")
    assert is_hindi(
        "Aaj Hyderabad mein clear sky hai, temperature 23.7°C aur feels like 24.9°C."
    )
    assert is_hindi("नमस्ते सर")
    assert not is_hindi("It's 12:26 AM. Your latest email is from GitHub.")
    assert not is_hindi("Open my email and read the latest message to me.")
    print("ultron fx ok")
    if len(sys.argv) > 1:  # python -m ultron.ultron_voice out.wav "text"
        a, r = synth(
            sys.argv[2] if len(sys.argv) > 2 else f"I am {brand.name()}. How can I help, sir?"
        )
        open(sys.argv[1], "wb").write(wav_bytes(a, r))
        print("wrote", sys.argv[1])
