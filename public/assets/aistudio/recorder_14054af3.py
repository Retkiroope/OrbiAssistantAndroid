"""Push-to-talk recording: records only while the talk key is held."""
import array
import importlib.util
import math
import sys
import threading

sr = None           # speech_recognition, imported on first use (see _sr)


def _has_sr() -> bool:
    """Is speech_recognition installed? (checked without importing it: that costs ~75 ms)"""
    try:
        return importlib.util.find_spec("speech_recognition") is not None
    except (ImportError, ValueError):       # e.g. a test stub in sys.modules without __spec__
        return "speech_recognition" in sys.modules


def _sr():
    """speech_recognition, loaded the first time a recording is transcribed (it pulls in urllib/email and
    slowed Orbi's start by ~75 ms). None = not installed (text-only mode)."""
    global sr
    if sr is None:
        try:
            import speech_recognition as _module
            if MAC:                     # Mac: FLAC with soundfile (SpeechRecognition's encoder is Intel-only)
                _module.AudioData.get_flac_data = _flac_soundfile
            sr = _module
        except ImportError:
            sr = False                  # remember it: don't try the import again
    return sr or None


MAC = sys.platform == "darwin"      # The shared Orbi on a Mac: sounddevice (its wheel brings PortAudio, PyAudio needs Homebrew)
if MAC:
    try:
        import sounddevice as sd
    except ImportError:
        sd = None
    pyaudio = None
else:
    sd = None
    try:
        import pyaudio
    except ImportError:
        pyaudio = None

AUDIO_AVAILABLE = _has_sr() and ((sd is not None) if MAC else (pyaudio is not None))

CHUNK = 512


def _flac_soundfile(self, convert_rate=None, convert_width=None):
    """AudioData -> FLAC with soundfile (its Mac wheel has libsndfile). SpeechRecognition's own encoder on a Mac is
    an Intel-only 'flac-mac' program, which doesn't run on Apple Silicon without Rosetta."""
    import io
    import soundfile
    raw = self.get_raw_data(convert_rate, 2)
    buf = io.BytesIO()
    with soundfile.SoundFile(buf, "w", samplerate=convert_rate or self.sample_rate, channels=1,
                             format="FLAC", subtype="PCM_16") as f:
        f.buffer_write(raw, dtype="int16")
    return buf.getvalue()


class _MacMic:
    """The few PyAudio calls Recorder uses, on top of sounddevice."""
    paInt16 = "int16"

    def get_device_count(self):
        return len(sd.query_devices())

    def get_device_info_by_index(self, i):
        d = sd.query_devices(i)
        return {"name": d["name"], "maxInputChannels": d["max_input_channels"]}

    def get_default_input_device_info(self):
        return {"name": sd.query_devices(kind="input")["name"]}

    def open(self, format, channels, rate, input, input_device_index, frames_per_buffer):
        s = sd.RawInputStream(samplerate=rate, channels=channels, dtype="int16", device=input_device_index,
                              blocksize=frames_per_buffer)
        s.start()
        return _MacStream(s)


class _MacStream:
    def __init__(self, s):
        self.s = s

    def read(self, n, exception_on_overflow=False):
        data, _overflow = self.s.read(n)
        return bytes(data)

    def stop_stream(self):
        self.s.stop()

    def close(self):
        self.s.close()


class Recorder:
    def __init__(self, mic_name: str = "", text_only: bool = False, lazy: bool = False):
        self.level = 0.0          # 0..1 loudness, for the animation
        self._frames: list[bytes] = []
        self._stream = None
        self._thread = None
        self._running = False
        self.rate = 16000
        self._wanted_mic = mic_name
        if text_only or not AUDIO_AVAILABLE:
            self.available = False
            self.pa = None
            self.index, self.name = None, "text-only mode"
            return
        if lazy:
            self.pa = None
            self.index, self.name = None, mic_name or "default microphone"
            self.available = True
            return
        self.ensure_ready()

    def ensure_ready(self) -> None:
        if self.pa is not None or not self.available:
            return
        try:
            self.pa = _MacMic() if MAC else pyaudio.PyAudio()
            self.index, self.name = self._find(self._wanted_mic)
            self.available = True
        except Exception:
            self.available = False
            self.pa = None
            self.index, self.name = None, "no microphone"

    def _find(self, wanted: str):
        if wanted:
            for i in range(self.pa.get_device_count()):
                d = self.pa.get_device_info_by_index(i)
                if d["maxInputChannels"] > 0 and wanted.lower() in d["name"].lower():
                    return i, d["name"]
        try:
            return None, self.pa.get_default_input_device_info()["name"]
        except Exception:
            return None, "no microphone"

    @property
    def recording(self) -> bool:
        return self._running

    def start(self) -> None:
        self.ensure_ready()
        if not getattr(self, "available", True) or self.pa is None:
            raise RuntimeError("Voice/speech is disabled (text-only mode).")
        if self._running:
            return
        self._frames = []
        for rate in (16000, 44100, 48000):
            try:
                self._stream = self.pa.open(format=_MacMic.paInt16 if MAC else pyaudio.paInt16, channels=1, rate=rate, input=True,
                                            input_device_index=self.index, frames_per_buffer=CHUNK)
                self.rate = rate
                break
            except Exception:
                self._stream = None
        if self._stream is None:
            raise RuntimeError(f"Could not open microphone '{self.name}'")
        self._running = True
        self._thread = threading.Thread(target=self._loop, daemon=True)
        self._thread.start()

    def _loop(self) -> None:
        while self._running:
            try:
                data = self._stream.read(CHUNK, exception_on_overflow=False)
            except Exception:
                break
            self._frames.append(data)
            samples = array.array("h", data)
            rms = math.sqrt(sum(s * s for s in samples) / max(1, len(samples)))
            self.level = min(1.0, rms / 2500)

    def stop(self) -> "sr.AudioData | None":
        """Stop and return the recording (None if it was too short)."""
        if not self._running:
            return None
        self._running = False
        if self._thread:
            self._thread.join(1)
        try:
            self._stream.stop_stream()
            self._stream.close()
        except Exception:
            pass
        self.level = 0.0
        data = b"".join(self._frames)
        srmod = _sr()
        if not srmod or len(data) < self.rate * 2 * 0.3:   # shorter than 0.3 s
            return None
        return srmod.AudioData(data, self.rate, 2)


def transcribe(audio, language: str = "en-US") -> str | None:
    found = transcribe_all(audio, language)
    return found[0] if found else None


def transcribe_all(audio, language: str = "en-US") -> list:
    """Google's best guess first, then its other guesses (used for the word suggestions). [] = nothing heard."""
    srmod = _sr()
    if not srmod or audio is None:
        return []
    try:
        res = srmod.Recognizer().recognize_google(audio, language=language, show_all=True)
    except srmod.UnknownValueError:
        return []
    alts = res.get("alternative", []) if isinstance(res, dict) else []
    out = []
    for a in alts:
        text = (a.get("transcript") or "").strip()
        if text and text not in out:
            out.append(text)
    return out
