"""Capture of lost wake word calls and of command audio, without recording everything.

Why: the wake word model sometimes misses the first tries ("name ... name ... name!") and
the voice check needs real command audio from the real microphone to be calibrated. Those clips are the
most valuable training/calibration data, but recording all day is not acceptable.

How (privacy): audio is kept ONLY in a RAM ring buffer (last HA_PREROLL_SECONDS). Nothing touches the disk
until a trigger happens:

* wake word detected    -> ``preroll/<date>_<time>_pre.wav``  (the pre-roll + ~4 s after the trigger)
* score between HA_NEARMISS_LOW and the threshold -> ``nearmiss/<date>_<time>_<score>.wav`` (~6 s,
  10 s debounce, at most HA_NEARMISS_MAX_PER_HOUR per hour)
* speaker verification ran -> ``speaker/<date>_<time>_<score>.wav`` (the command audio that was scored)

Scores in file names are integer percent (``031`` = 0.31). Files live in ``<config dir>/detections`` and
never leave this computer. preroll/nearmiss older than HA_CAPTURE_RETENTION_DAYS (7) and speaker older
than HA_SPEAKER_RETENTION_DAYS (14) are deleted, and the three folders together are capped at
HA_CAPTURE_MAX_GB (2): the oldest files go first. HA_CAPTURE_ENABLED=false turns everything off.

Threading: ``push``/``trigger`` run on the audio thread and only copy a small array; all disk work happens
on one background thread (never the event loop, never the audio thread).
"""
import collections
import os
import queue
import threading
import time
import wave

import numpy as np

import utils

logger = utils.setup_logger()

SAMPLE_RATE = 16000
_ON = ('true', '1', 'yes', 'y', 't')
SUBDIRS = ('preroll', 'nearmiss', 'speaker')


def _flag(key, default):
    return str(utils.get_env(key, default)).strip().lower() in _ON


def enabled():
    return _flag('HA_CAPTURE_ENABLED', 'true')


def capture_folder():
    import detection_clips
    return detection_clips.default_folder()


class _Writer:
    """One background thread that writes wav files and keeps the folders small."""

    def __init__(self, folder, retention_days=7.0, speaker_days=14.0, max_gb=2.0):
        self.folder = str(folder)
        self.retention_days = retention_days
        self.speaker_days = speaker_days
        self.max_bytes = int(max_gb * 1024 ** 3)
        self._queue = queue.Queue(maxsize=16)
        self._thread = None
        self._lock = threading.Lock()
        self._writes = 0
        self._last_prune = 0.0

    def submit(self, kind, audio, name):
        try:
            self._queue.put_nowait((kind, audio, name))
        except queue.Full:
            logger.debug('Capture skipped: writer is busy')
            return False
        with self._lock:
            if self._thread is None or not self._thread.is_alive():
                self._thread = threading.Thread(target=self._run, name='call-capture', daemon=True)
                self._thread.start()
        return True

    def flush(self, timeout=5.0):
        end = time.time() + timeout
        while time.time() < end:
            if self._queue.unfinished_tasks == 0:
                return True
            time.sleep(0.01)
        return False

    def _run(self):
        while True:
            try:
                item = self._queue.get(timeout=10)
            except queue.Empty:
                return                       # restarted by the next submit
            try:
                self._write(*item)
                self._writes += 1
                if self._writes % 25 == 1 or time.time() - self._last_prune > 3600:
                    self.prune()
            except Exception as e:
                logger.warning(f'Could not save captured audio: {e}')
            finally:
                self._queue.task_done()

    def _write(self, kind, audio, name):
        folder = os.path.join(self.folder, kind)
        os.makedirs(folder, exist_ok=True)
        path = os.path.join(folder, name)
        tmp = path + '.tmp'                  # collectors only look at *.wav: no half-written files
        with wave.open(tmp, 'wb') as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(SAMPLE_RATE)
            w.writeframes(np.asarray(audio, np.int16).tobytes())
        os.replace(tmp, path)
        return path

    def prune(self, now=None):
        """Delete files past retention, then the oldest ones until under the disk cap."""
        now = time.time() if now is None else now
        self._last_prune = now
        files = []
        for kind in SUBDIRS:
            folder = os.path.join(self.folder, kind)
            if not os.path.isdir(folder):
                continue
            days = self.speaker_days if kind == 'speaker' else self.retention_days
            for f in os.listdir(folder):
                if not (f.endswith('.wav') or f.endswith('.tmp')):
                    continue
                p = os.path.join(folder, f)
                try:
                    st = os.stat(p)
                except OSError:
                    continue
                if now - st.st_mtime > days * 86400:
                    self._remove(p)
                else:
                    files.append((st.st_mtime, st.st_size, p))
        total = sum(s for _, s, _ in files)
        for _, size, p in sorted(files):
            if total <= self.max_bytes:
                break
            if self._remove(p):
                total -= size

    @staticmethod
    def _remove(path):
        try:
            os.remove(path)
            return True
        except OSError:
            return False


_WRITER = None
_WRITER_LOCK = threading.Lock()


def get_writer():
    global _WRITER
    with _WRITER_LOCK:
        if _WRITER is None:
            _WRITER = _Writer(
                capture_folder(),
                retention_days=utils.get_env('HA_CAPTURE_RETENTION_DAYS', 7.0, float),
                speaker_days=utils.get_env('HA_SPEAKER_RETENTION_DAYS', 14.0, float),
                max_gb=utils.get_env('HA_CAPTURE_MAX_GB', 2.0, float))
        return _WRITER


def _stamp(now):
    return time.strftime('%Y%m%d_%H%M%S', time.localtime(now))


def _pct(score):
    return f'{int(round(float(score) * 100)):03d}'


class CallCapture:
    """RAM ring buffer plus trigger handling for one microphone."""

    def __init__(self, writer, preroll_seconds=30.0, post_seconds=4.0, nearmiss_low=0.15,
                 nearmiss_pre=4.0, nearmiss_post=2.0, nearmiss_debounce=10.0, nearmiss_per_hour=60,
                 sample_rate=SAMPLE_RATE):
        self.writer = writer
        self.sample_rate = sample_rate
        self.post = int(post_seconds * sample_rate)
        self.nearmiss_low = nearmiss_low
        self.nearmiss_pre = int(nearmiss_pre * sample_rate)
        self.nearmiss_post = int(nearmiss_post * sample_rate)
        self.nearmiss_debounce = nearmiss_debounce
        self.nearmiss_per_hour = nearmiss_per_hour
        self._ring = np.zeros(max(int(preroll_seconds * sample_rate), self.nearmiss_pre), np.int16)
        self._filled = 0
        self._pos = 0
        self._pending = []                   # [kind, audio parts, samples still to collect, file name]
        self._lock = threading.Lock()
        self._last_near = -1e9
        self._near_times = collections.deque()

    # -- audio thread --------------------------------------------------------
    def push(self, chunk):
        chunk = np.asarray(chunk, np.int16)
        n = len(chunk)
        size = len(self._ring)
        done = []
        with self._lock:
            if n >= size:
                self._ring[:] = chunk[-size:]
                self._pos, self._filled = 0, size
            else:
                end = self._pos + n
                if end <= size:
                    self._ring[self._pos:end] = chunk
                else:
                    first = size - self._pos
                    self._ring[self._pos:] = chunk[:first]
                    self._ring[:n - first] = chunk[first:]
                self._pos = end % size
                self._filled = min(size, self._filled + n)
            for item in self._pending:
                item[1].append(chunk.copy())
                item[2] -= n
                if item[2] <= 0:
                    done.append(item)
            for item in done:
                self._pending.remove(item)
        for kind, parts, _, name in done:
            self.writer.submit(kind, np.concatenate(parts), name)

    def _tail(self, samples):
        """Last ``samples`` of the ring in order (caller holds the lock)."""
        samples = min(samples, self._filled)
        if samples <= 0:
            return np.zeros(0, np.int16)
        size = len(self._ring)
        start = (self._pos - samples) % size
        if start + samples <= size:
            return self._ring[start:start + samples].copy()
        return np.concatenate([self._ring[start:], self._ring[:self._pos]])

    def _start(self, kind, pre_samples, post_samples, name):
        with self._lock:
            self._pending.append([kind, [self._tail(pre_samples)], post_samples, name])

    def on_detection(self, score=None, now=None):
        """A real wake word detection: keep the whole pre-roll plus a few seconds after."""
        now = time.time() if now is None else now
        with self._lock:
            if any(p[0] == 'preroll' for p in self._pending):
                return False                 # a burst of detections is one clip
            if self._filled < self.sample_rate:
                return False
        self._start('preroll', len(self._ring), self.post, f'{_stamp(now)}_pre.wav')
        return True

    def on_scores(self, predictions, selected, threshold, now=None):
        """Near miss: best selected score in [nearmiss_low, threshold). Debounced and rate limited."""
        best = 0.0
        for name, score in predictions.items():
            if (not selected or name in selected) and score > best:
                best = float(score)
        if not (self.nearmiss_low <= best < threshold):
            return False
        mono = time.monotonic()
        if mono - self._last_near < self.nearmiss_debounce:
            return False
        while self._near_times and mono - self._near_times[0] > 3600:
            self._near_times.popleft()
        if len(self._near_times) >= self.nearmiss_per_hour:
            return False
        self._last_near = mono
        self._near_times.append(mono)
        now = time.time() if now is None else now
        self._start('nearmiss', self.nearmiss_pre, self.nearmiss_post, f'{_stamp(now)}_{_pct(best)}.wav')
        return True


def from_env():
    """A CallCapture unless HA_CAPTURE_ENABLED=false."""
    if not enabled():
        return None
    try:
        cap = CallCapture(
            get_writer(),
            preroll_seconds=utils.get_env('HA_PREROLL_SECONDS', 30.0, float),
            nearmiss_low=utils.get_env('HA_NEARMISS_LOW', 0.15, float),
            nearmiss_per_hour=utils.get_env('HA_NEARMISS_MAX_PER_HOUR', 60, int))
        logger.info(f'Call capture active: RAM pre-roll {len(cap._ring) / SAMPLE_RATE:.0f}s, near miss from '
                    f'{cap.nearmiss_low}, speaker audio {_flag("HA_SPEAKER_SAVE_AUDIO", "true")}, '
                    f'folder {cap.writer.folder}')
        return cap
    except Exception as e:
        logger.warning(f'Could not enable call capture: {e}')
        return None


def save_speaker_audio(audio, score, now=None):
    """Queue the command audio that the speaker check scored. Safe from any thread; never blocks."""
    try:
        if score is None or not enabled() or not _flag('HA_SPEAKER_SAVE_AUDIO', 'true'):
            return False
        now = time.time() if now is None else now
        return get_writer().submit('speaker', np.asarray(audio, np.int16).copy(), f'{_stamp(now)}_{_pct(score)}.wav')
    except Exception as e:
        logger.debug(f'Speaker audio not saved: {e}')
        return False
