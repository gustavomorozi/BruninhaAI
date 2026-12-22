"""Voice identification: the assistant answers only its owner's voice.

Optional (ASSISTANT_ONLY_MY_VOICE). The owner reads three lines; the assistant keeps
a voiceprint (the average speaker embedding) in ~/.openjarvis/voiceid/. After that
every request is compared with it, and other voices (its own echo, the TV,
other people) are refused.

A voiceprint belongs to a microphone: one made in the window scored 0.02 to 0.10 on the
same person heard by another mic. So each one is saved under the mic that recorded it.
With the setting absent, an existing voiceprint keeps the check on.

Model: WeSpeaker ResNet34 trained on VoxCeleb (CC BY 4.0), run with onnxruntime.
Input is 80-band Kaldi-style log-mel filterbanks, computed here with numpy.
Without the model or a voiceprint, everyone is let through (the feature is off).
"""

from __future__ import annotations

import hashlib
import logging
import os
from functools import lru_cache
from pathlib import Path

import numpy as np

from ultron.core.paths import get_config_dir
from ultron.server import brand

log = logging.getLogger("ultron.voice_id")
DIR = get_config_dir() / "voiceid"
MODEL = DIR / "voxceleb_resnet34_LM.onnx"
PRINT = DIR / "owner.npy"
# Owner scored 0.36-0.54 live (enrolled in the window, heard by the desktop mic);
# other voices ~0.1. ponytail: one global threshold; tune with ULTRON_VOICE_ID.
THRESHOLD = float(os.environ.get("ULTRON_VOICE_ID", "0.3"))
MIN_SECONDS = 0.8  # shorter clips ("yes", "stop") can't be judged: let them through
SR = 16000
# Read-aloud lines for learning a voice, like phone assistants use.
LINES = [
    f"{brand.DEFAULT_NAME}, como está o tempo hoje?",
    f"{brand.DEFAULT_NAME}, abra meu e-mail e leia a última mensagem.",
    f"{brand.DEFAULT_NAME}, marque um timer de dez minutos e me lembre de me alongar.",
]


def lines() -> list[str]:
    """LINES with the chosen name. A voice print is of the voice, not the words."""
    return [line.replace(brand.DEFAULT_NAME, brand.name()) for line in LINES]


@lru_cache(maxsize=1)
def _mel_bank() -> np.ndarray:
    """Kaldi's 80 triangular mel filters over 256 FFT bins (20 Hz to 8 kHz)."""

    def mel(f):
        return 1127.0 * np.log(1.0 + np.asarray(f) / 700.0)

    edges = np.linspace(mel(20.0), mel(SR / 2), 82)
    bins = mel(np.arange(256) * SR / 512)
    lo, mid, hi = edges[:-2, None], edges[1:-1, None], edges[2:, None]
    up = (bins - lo) / (mid - lo)
    down = (hi - bins) / (hi - mid)
    return np.maximum(0.0, np.minimum(up, down))  # (80, 256)


def fbank(audio: np.ndarray) -> np.ndarray:
    """(frames, 80) log-mel features, mean-normalized, like Kaldi/WeSpeaker."""
    x = audio.astype(np.float64) * 32768.0
    n = 1 + (len(x) - 400) // 160
    frames = x[np.arange(400)[None, :] + 160 * np.arange(n)[:, None]]
    frames -= frames.mean(axis=1, keepdims=True)
    frames[:, 1:] -= 0.97 * frames[:, :-1].copy()
    frames[:, 0] *= 0.03
    window = (0.5 - 0.5 * np.cos(2 * np.pi * np.arange(400) / 399)) ** 0.85
    power = np.abs(np.fft.rfft(frames * window, 512)) ** 2
    feats = np.log(np.maximum(power[:, :256] @ _mel_bank().T, 1.19e-7))
    return (feats - feats.mean(axis=0)).astype(np.float32)


URL = (
    "https://huggingface.co/Wespeaker/wespeaker-voxceleb-resnet34-LM"
    "/resolve/main/voxceleb_resnet34_LM.onnx"
)
SHA256 = "7bb2f06e9df17cdf1ef14ee8a15ab08ed28e8d0ef5054ee135741560df2ec068"


def ensure_model() -> bool:
    """Ensure the cached model matches its pinned checksum, downloading if needed."""
    import httpx

    try:
        if MODEL.exists():
            if hashlib.sha256(MODEL.read_bytes()).hexdigest() == SHA256:
                return True
            log.warning(
                "Cached voice model didn't match its checksum; downloading again"
            )
            MODEL.unlink()

        DIR.mkdir(parents=True, exist_ok=True)
        tmp = MODEL.with_suffix(".part")
        r = httpx.get(URL, follow_redirects=True, timeout=120)
        r.raise_for_status()
        tmp.write_bytes(r.content)
        if hashlib.sha256(tmp.read_bytes()).hexdigest() != SHA256:
            tmp.unlink()
            log.warning("Voice model download didn't match its checksum")
            return False
        tmp.replace(MODEL)
        return True
    except Exception as exc:
        log.warning("Voice model download failed: %s", exc)
        return False


@lru_cache(maxsize=1)
def _session():
    import onnxruntime as ort

    options = ort.SessionOptions()
    options.intra_op_num_threads = max(1, min(4, (os.cpu_count() or 2) // 2))
    return ort.InferenceSession(
        str(MODEL), options, providers=["CPUExecutionProvider"]
    )


def embed(audio: np.ndarray) -> np.ndarray:
    """Unit-length 256-number voiceprint of one clip (16 kHz float audio)."""
    out = _session().run(None, {"feats": fbank(audio)[None]})[0][0]
    return out / np.linalg.norm(out)


def _print_of(mic: str = "") -> Path:
    """The voiceprint file of a mic: "" is the assistant's window (the browser's mic)."""
    if not mic:
        return PRINT
    return PRINT.with_name(f"owner-{hashlib.sha1(mic.encode()).hexdigest()[:10]}.npy")


def _prints() -> list[Path]:
    return sorted(PRINT.parent.glob("owner*.npy"))


def enroll(clips: list[np.ndarray], mic: str = "") -> None:
    """Save the owner's voiceprint for *mic*: the average of a few clips of them talking."""
    mean = np.mean([embed(c) for c in clips], axis=0)
    path = _print_of(mic)
    path.parent.mkdir(parents=True, exist_ok=True)
    np.save(path, mean / np.linalg.norm(mean))
    _load.cache_clear()


def forget() -> bool:
    """Delete every voiceprint (everyone is heard again). True if there was one."""
    found = _prints()
    for path in found:
        path.unlink(missing_ok=True)
    _load.cache_clear()
    return bool(found)


@lru_cache(maxsize=4)
def _load(path: Path, _changed: int) -> np.ndarray:
    return np.load(path)


def _owner(mic: str = "") -> np.ndarray | None:
    """The voiceprint made with *mic*; without one, any other, so a check that is on
    never lets everybody in. Read again when the file changes (the window's server and
    the tray app are two processes)."""
    for path in (_print_of(mic), PRINT, *_prints()):
        try:
            return _load(path, path.stat().st_mtime_ns)
        except OSError:
            continue
    return None


_owner.cache_clear = _load.cache_clear


def only_mine() -> bool:
    """ASSISTANT_ONLY_MY_VOICE; when it was never set, on if a voiceprint exists."""
    key = "ASSISTANT_ONLY_MY_VOICE"
    value = (brand._from_file(key) or brand.setting(key)).lower()
    return value in ("1", "true", "yes", "on", "sim") if value else bool(_prints())


def learned_here(mic: str) -> bool:
    """A voiceprint made with this very microphone exists."""
    return _print_of(mic).exists()


def active() -> bool:
    return only_mine() and MODEL.exists() and _owner() is not None


def _speech_seconds(audio: np.ndarray) -> float:
    """Seconds of actual voice: a short "yes" in a 1.5 s clip is mostly silence, and
    judging the silence rejected the owner. ponytail: 20 ms frames above 15% of the
    loudest frame; a VAD model if this misjudges noisy rooms."""
    frames = audio[: len(audio) // 320 * 320].reshape(-1, 320)
    if not len(frames):
        return 0.0
    rms = np.sqrt((frames.astype(np.float64) ** 2).mean(axis=1))
    return float((rms > 0.15 * rms.max()).sum() * 0.02) if rms.max() > 0 else 0.0


def score(audio: np.ndarray, mic: str = "") -> float | None:
    """Similarity to the owner (about -1..1), or None when it can't be judged."""
    if not active() or _speech_seconds(audio) < MIN_SECONDS:
        return None
    return float(embed(audio) @ _owner(mic))


def is_owner(audio: np.ndarray, mic: str = "") -> bool:
    """True unless voice ID is on and this clearly isn't the owner speaking."""
    try:
        s = score(audio, mic)
    except Exception as exc:  # a broken model must never make it deaf
        log.warning("Voice ID failed: %s", exc)
        return True
    if s is not None:
        log.info("Voice ID score %.2f (threshold %.2f)", s, THRESHOLD)
    return s is None or s >= THRESHOLD
