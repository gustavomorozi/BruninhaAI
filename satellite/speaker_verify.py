"""Speaker verification: compare a voice clip against an enrolled owner profile.

Model: WeSpeaker ResNet34 (VoxCeleb) exported to ONNX by sherpa-onnx, run on CPU with onnxruntime.
Features: Kaldi-style fbank (80 mel bins, 16 kHz, 25 ms / 10 ms, povey window, pre-emphasis 0.97,
no dither), implemented in numpy so no extra dependency is needed (kaldi-native-fbank has no
reliable Windows wheel), followed by per-utterance mean normalisation (CMN) as WeSpeaker does.
Input waveform stays on the int16 scale (the model metadata says normalize_samples=0).

Everything public is failure tolerant: on any error it returns None and logs at DEBUG.
"""
import logging
import os
import threading
import wave

import numpy as np

logger = logging.getLogger('haassist.speaker')

SAMPLE_RATE = 16000
DEFAULT_MODEL = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'models', 'speaker',
                             'wespeaker_en_voxceleb_resnet34.onnx')

_FRAME_LEN = 400    # 25 ms
_FRAME_SHIFT = 160  # 10 ms
_NFFT = 512
_NMEL = 80
_mel_cache = None
_window_cache = None


def _mel_banks():
    global _mel_cache
    if _mel_cache is not None:
        return _mel_cache
    low, high = 20.0, SAMPLE_RATE / 2.0

    def mel(f):
        return 1127.0 * np.log(1.0 + f / 700.0)

    mel_low, mel_high = mel(low), mel(high)
    delta = (mel_high - mel_low) / (_NMEL + 1)
    fft_freqs = np.arange(_NFFT // 2) * (SAMPLE_RATE / _NFFT)
    fft_mel = mel(fft_freqs)
    bins = np.zeros((_NMEL, _NFFT // 2), dtype=np.float32)
    for i in range(_NMEL):
        left = mel_low + i * delta
        center = left + delta
        right = center + delta
        up = (fft_mel - left) / (center - left)
        down = (right - fft_mel) / (right - center)
        bins[i] = np.maximum(0.0, np.minimum(up, down))
    _mel_cache = np.pad(bins, ((0, 0), (0, 1)))  # Nyquist column = 0, like Kaldi
    return _mel_cache


def compute_fbank(samples: np.ndarray) -> np.ndarray:
    """Kaldi-compatible fbank of int16-scale float samples -> (frames, 80), mean-normalised."""
    global _window_cache
    x = np.asarray(samples, dtype=np.float32)
    if len(x) < _FRAME_LEN:
        raise ValueError('audio too short')
    n = 1 + (len(x) - _FRAME_LEN) // _FRAME_SHIFT
    idx = np.arange(_FRAME_LEN)[None, :] + _FRAME_SHIFT * np.arange(n)[:, None]
    frames = x[idx]
    frames = frames - frames.mean(axis=1, keepdims=True)
    prev = np.concatenate([frames[:, :1], frames[:, :-1]], axis=1)
    frames = frames - 0.97 * prev
    if _window_cache is None:
        w = (0.5 - 0.5 * np.cos(2 * np.pi * np.arange(_FRAME_LEN) / (_FRAME_LEN - 1))) ** 0.85
        _window_cache = w.astype(np.float32)
    frames = frames * _window_cache
    spec = np.abs(np.fft.rfft(frames, n=_NFFT, axis=1)) ** 2
    feats = np.log(np.maximum(spec.astype(np.float32) @ _mel_banks().T, np.finfo(np.float32).eps))
    return (feats - feats.mean(axis=0, keepdims=True)).astype(np.float32)


def read_wav_int16(path: str) -> np.ndarray:
    with wave.open(path, 'rb') as w:
        if w.getsampwidth() != 2:
            raise ValueError('expected 16-bit wav')
        ch = w.getnchannels()
        data = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16)
        if ch > 1:
            data = data.reshape(-1, ch)[:, 0]
        if w.getframerate() != SAMPLE_RATE:
            raise ValueError(f'expected {SAMPLE_RATE} Hz wav, got {w.getframerate()}')
    return data


class SpeakerVerifier:
    def __init__(self, model_path: str = None):
        self.model_path = model_path or DEFAULT_MODEL
        self._session = None
        self._lock = threading.Lock()
        self.profile = None

    # -- model -------------------------------------------------------------
    def _get_session(self):
        """Lazy, one-time model load (thread safe). Returns None if unavailable."""
        if self._session is not None:
            return self._session
        with self._lock:
            if self._session is None:
                try:
                    import onnxruntime as ort
                    opts = ort.SessionOptions()
                    opts.intra_op_num_threads = 1
                    opts.inter_op_num_threads = 1
                    self._session = ort.InferenceSession(
                        self.model_path, sess_options=opts, providers=['CPUExecutionProvider'])
                except Exception as e:
                    logger.debug('Speaker model load failed: %s', e)
                    return None
        return self._session

    def embed(self, audio_int16):
        """L2-normalised embedding of 16 kHz int16 audio, or None on error."""
        try:
            sess = self._get_session()
            if sess is None:
                return None
            feats = compute_fbank(np.asarray(audio_int16).astype(np.float32))
            out = sess.run(None, {sess.get_inputs()[0].name: feats[None]})[0][0]
            norm = np.linalg.norm(out)
            return (out / norm).astype(np.float32) if norm > 0 else None
        except Exception as e:
            logger.debug('Speaker embed failed: %s', e)
            return None

    # -- profile -----------------------------------------------------------
    def enroll(self, wavs, save_path: str = None):
        """Mean of normalised embeddings of the given wav paths (renormalised). Optionally saves .npy."""
        try:
            embs = []
            for p in wavs:
                e = self.embed(read_wav_int16(p))
                if e is not None:
                    embs.append(e)
            if not embs:
                return None
            prof = np.mean(embs, axis=0)
            prof = (prof / np.linalg.norm(prof)).astype(np.float32)
            self.profile = prof
            if save_path:
                np.save(save_path, prof)
            return prof
        except Exception as e:
            logger.debug('Speaker enroll failed: %s', e)
            return None

    def load_profile(self, path: str) -> bool:
        try:
            prof = np.load(path).astype(np.float32).reshape(-1)
            n = np.linalg.norm(prof)
            self.profile = prof / n if n > 0 else None
            return self.profile is not None
        except Exception as e:
            logger.debug('Speaker profile load failed: %s', e)
            self.profile = None
            return False

    def score(self, audio_int16):
        """Cosine similarity between the clip and the profile, or None on any problem."""
        try:
            if self.profile is None:
                return None
            e = self.embed(audio_int16)
            if e is None:
                return None
            return float(np.dot(e, self.profile))
        except Exception as e:
            logger.debug('Speaker score failed: %s', e)
            return None
