"""Wake word: always-on offline listening for "Hey Orbi" (own Orbi, off by default).

Engine: openWakeWord (free, offline, runs on the CPU, ~4% of one core) with our custom-trained
`hey_orbi.onnx` model + Silero VAD gating (`vad_threshold=0.45`) + 2-frame confirmation (~160 ms)
to eliminate stray noise and false triggers. Nothing leaves the PC until after "Hey Orbi" is heard.
"""
from pathlib import Path
import threading
import time

RATE = 16000
CHUNK = 1280                 # 80 ms, the frame size openWakeWord wants
MODEL = "hey_orbi"
MODEL_PATH = Path(__file__).with_name("hey_orbi.onnx")
PROFILE_PATH = Path(__file__).with_name("wake_profile.json")
VAD_THRESHOLD = 0.45
CONSECUTIVE_FRAMES = 2       # require 2 back-to-back 80 ms frames above threshold
SENSITIVITY = {"low": 0.7, "normal": 0.5, "high": 0.3}   # score needed to wake (lower = wakes easier)
_profile_cache = {"loaded": False, "mean": None, "count": 0}


def _load_profile():
    import json
    import numpy as np
    if _profile_cache["loaded"]:
        return _profile_cache["mean"], _profile_cache["count"]
    _profile_cache["loaded"] = True
    try:
        data = json.loads(PROFILE_PATH.read_text(encoding="utf-8"))
        embs = data.get("embeddings") or []
        if embs:
            arr = np.asarray(embs, dtype=np.float32)
            mean = arr.mean(axis=0)
            norm = float(np.linalg.norm(mean))
            _profile_cache["mean"] = (mean / norm) if norm > 1e-6 else None
            _profile_cache["count"] = len(embs)
            return _profile_cache["mean"], len(embs)
    except Exception:
        pass
    _profile_cache["mean"] = None
    _profile_cache["count"] = 0
    return None, 0


def profile_count() -> int:
    return _load_profile()[1]


def clear_profile() -> None:
    try:
        if PROFILE_PATH.exists():
            PROFILE_PATH.unlink()
    except Exception:
        pass
    _profile_cache.update({"loaded": True, "mean": None, "count": 0})


def _extract_embedding(model):
    import numpy as np
    try:
        feat = model.preprocessor.get_features(16)
        vec = np.asarray(feat, dtype=np.float32).reshape(-1)
        norm = float(np.linalg.norm(vec))
        return (vec / norm) if norm > 1e-6 else None
    except Exception:
        return None


def save_embedding(vec) -> int:
    import json
    if vec is None:
        return profile_count()
    embs = []
    try:
        if PROFILE_PATH.exists():
            embs = (json.loads(PROFILE_PATH.read_text(encoding="utf-8")) or {}).get("embeddings") or []
    except Exception:
        embs = []
    embs.append([round(float(x), 5) for x in vec.tolist()])
    embs = embs[-50:]  # keep newest 50 samples
    PROFILE_PATH.write_text(json.dumps({"embeddings": embs}), encoding="utf-8")
    _profile_cache["loaded"] = False
    return _load_profile()[1]


def _cosine_sim(a, b) -> float:
    if a is None or b is None or a.shape != b.shape:
        return 0.0
    import numpy as np
    return float(np.dot(a, b))


def available() -> tuple[bool, str]:
    """(ok, reason). ok = the engine is installed and hey_orbi.onnx is present."""
    import importlib.util
    if importlib.util.find_spec("openwakeword") is None or importlib.util.find_spec("onnxruntime") is None:
        return False, "not installed (pip install openwakeword)"
    if not MODEL_PATH.is_file():
        return False, f"model file missing ({MODEL_PATH.name})"
    return True, ""


def ensure_models() -> None:
    """Ensure openWakeWord's shared speech-embedding & Silero VAD ONNX models exist."""
    import os
    import openwakeword
    from openwakeword import utils
    folder = os.path.join(os.path.dirname(openwakeword.__file__), "resources", "models")
    need = ("melspectrogram.onnx", "embedding_model.onnx", "silero_vad.onnx")
    if not all(os.path.exists(os.path.join(folder, n)) for n in need):
        utils.download_models(model_names=[])


def threshold(cfg) -> float:
    return SENSITIVITY.get(str(cfg.get("wake_sensitivity", "normal")), 0.5)


class WakeListener:
    """Background thread: reads the mic in 80 ms chunks and calls on_wake() when it hears "Hey Orbi".

    paused() is asked every chunk: while it says True (Orbi is recording, thinking or speaking) the mic is
    closed, so Orbi never wakes itself and the talk-key recording has the mic to itself."""

    def __init__(self, mic_index, on_wake, paused=lambda: False, cfg=None, on_error=None):
        self.mic_index = mic_index
        self.on_wake = on_wake
        self.paused = paused
        self.cfg = cfg or {}
        self.on_error = on_error
        self.running = False
        self.listening = False      # True while the mic is open and waiting for "Hey Orbi" (for the UI)
        self._thread = None
        self._model = None

    def start(self) -> None:
        if self.running:
            return
        self.running = True
        self._thread = threading.Thread(target=self._run, daemon=True, name="wake-word")
        self._thread.start()

    def stop(self) -> None:
        self.running = False
        if self._thread:
            self._thread.join(2)
        self._thread = None
        self.listening = False

    # ------------------------------------------------------------------ thread
    def _load(self):
        ensure_models()
        from openwakeword.model import Model
        return Model(wakeword_models=[str(MODEL_PATH)], inference_framework="onnx", vad_threshold=VAD_THRESHOLD)

    def _run(self):
        try:
            import numpy as np
            import pyaudio
            self._model = self._load()
        except Exception as e:
            self.running = False
            if self.on_error:
                self.on_error(f"wake word engine failed to start: {e}")
            return
        pa = pyaudio.PyAudio()
        stream = None
        quiet_until = 0.0
        hits = 0
        try:
            while self.running:
                if self.paused():
                    if stream is not None:
                        stream = self._close(stream)
                    quiet_until = time.time() + 0.8    # let Orbi's own voice / the room settle first
                    hits = 0
                    time.sleep(0.1)
                    continue
                if stream is None:
                    try:
                        stream = pa.open(format=pyaudio.paInt16, channels=1, rate=RATE, input=True,
                                         input_device_index=self.mic_index, frames_per_buffer=CHUNK)
                    except Exception as e:
                        if self.on_error:
                            self.on_error(f"wake word: could not open the microphone: {e}")
                        time.sleep(3)
                        continue
                    self._model.reset()
                    hits = 0
                    self.listening = True
                try:
                    data = stream.read(CHUNK, exception_on_overflow=False)
                except Exception:
                    stream = self._close(stream)
                    hits = 0
                    time.sleep(0.5)
                    continue
                score = float(self._model.predict(np.frombuffer(data, dtype=np.int16)).get(MODEL, 0.0))
                thr = threshold(self.cfg)
                matched = score >= thr
                if not matched and self.cfg.get("wake_use_voice_profile", True) and score >= max(0.18, thr - 0.22):
                    mean_emb, cnt = _load_profile()
                    if cnt >= 3 and mean_emb is not None:
                        emb = _extract_embedding(self._model)
                        if _cosine_sim(emb, mean_emb) >= 0.78:
                            matched = True
                if matched and time.time() >= quiet_until:
                    hits += 1
                else:
                    hits = 0
                if hits >= CONSECUTIVE_FRAMES:
                    hits = 0
                    if self.cfg.get("wake_auto_learn", False) and score >= thr:
                        emb = _extract_embedding(self._model)
                        if emb is not None:
                            save_embedding(emb)
                    stream = self._close(stream)     # free the mic for the command recording right away
                    self._model.reset()
                    quiet_until = time.time() + 1.5
                    try:
                        self.on_wake()
                    except Exception:
                        pass
        finally:
            if stream is not None:
                self._close(stream)
            try:
                pa.terminate()
            except Exception:
                pass
            self.listening = False

    def _close(self, stream):
        self.listening = False
        try:
            stream.stop_stream()
            stream.close()
        except Exception:
            pass
        return None


# ---------------------------------------------------------------------- end of the command
class EndOfSpeech:
    """Decides when a wake-word command is finished (no key to release): after you stop talking for a moment,
    or when nothing is said at all. Feed it the mic level (0..1) about every 20 ms."""

    def __init__(self, silence=1.2, no_speech=5.0, longest=20.0, loud=0.08):
        self.silence, self.no_speech, self.longest, self.loud = silence, no_speech, longest, loud
        self.start = time.time()
        self.last_loud = None

    def update(self, level, now=None) -> str:
        """'' = keep recording, 'done' = command finished, 'nothing' = nothing was said."""
        now = time.time() if now is None else now
        if level >= self.loud:
            self.last_loud = now
        if now - self.start >= self.longest:
            return "done" if self.last_loud else "nothing"
        if self.last_loud is None:
            return "nothing" if now - self.start >= self.no_speech else ""
        return "done" if now - self.last_loud >= self.silence else ""


def beep(kind="wake") -> None:
    """Short sound: wake, draft, sent, cancel, or nothing. Never blocks."""
    try:
        import winsound
        path = Path(__file__).with_name(f"wake_{kind}.wav")
        if not path.exists():
            table = {
                "wake": (880, 1320),
                "draft": (740, 990),
                "sent": (1046, 1318),
                "cancel": (520, 330),
            }
            _make_beep(path, table.get(kind, (660, 440)))
        winsound.PlaySound(str(path), winsound.SND_FILENAME | winsound.SND_ASYNC | winsound.SND_NODEFAULT)
    except Exception:
        pass


def _make_beep(path, notes):
    import math
    import struct
    import wave
    rate, part = 22050, 0.07
    frames = bytearray()
    for f in notes:
        n = int(rate * part)
        for i in range(n):
            fade = min(1.0, i / 300, (n - i) / 300)
            frames += struct.pack("<h", int(9000 * fade * math.sin(2 * math.pi * f * i / rate)))
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(bytes(frames))


class WakeTuner:
    """Interactive tuner: listens continuously for 'Hey Orbi', saves voice embeddings, and plays a beep on each capture."""

    def __init__(self, mic_index, on_saved=None, on_error=None):
        self.mic_index = mic_index
        self.on_saved = on_saved
        self.on_error = on_error
        self.running = False
        self._thread = None

    def start(self) -> None:
        if self.running:
            return
        self.running = True
        self._thread = threading.Thread(target=self._run, daemon=True, name="wake-tuner")
        self._thread.start()

    def stop(self) -> None:
        self.running = False
        if self._thread:
            self._thread.join(2)
        self._thread = None

    def _run(self):
        try:
            import numpy as np
            import pyaudio
            ensure_models()
            from openwakeword.model import Model
            model = Model(wakeword_models=[str(MODEL_PATH)], inference_framework="onnx", vad_threshold=VAD_THRESHOLD)
        except Exception as e:
            self.running = False
            if self.on_error:
                self.on_error(str(e))
            return
        pa = pyaudio.PyAudio()
        stream = None
        try:
            time.sleep(0.25)  # give WakeListener a moment to release the mic
            stream = pa.open(format=pyaudio.paInt16, channels=1, rate=RATE, input=True,
                             input_device_index=self.mic_index, frames_per_buffer=CHUNK)
            quiet_until = 0.0
            hits = 0
            while self.running:
                try:
                    data = stream.read(CHUNK, exception_on_overflow=False)
                except Exception:
                    break
                score = float(model.predict(np.frombuffer(data, dtype=np.int16)).get(MODEL, 0.0))
                if time.time() < quiet_until:
                    continue
                if score >= 0.18:
                    hits += 1
                else:
                    hits = 0
                if hits >= 2 or score >= 0.28:
                    hits = 0
                    emb = _extract_embedding(model)
                    cnt = save_embedding(emb)
                    model.reset()
                    beep("wake")
                    quiet_until = time.time() + 1.0
                    if self.on_saved:
                        try:
                            self.on_saved(cnt)
                        except Exception:
                            pass
        except Exception as e:
            if self.on_error:
                self.on_error(str(e))
        finally:
            if stream is not None:
                try:
                    stream.stop_stream()
                    stream.close()
                except Exception:
                    pass
            try:
                pa.terminate()
            except Exception:
                pass
            self.running = False
