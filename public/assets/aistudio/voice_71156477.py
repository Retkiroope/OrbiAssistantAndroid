"""Orbi's voice (text-to-speech)."""
import io
import os
import queue
import re
import tempfile
import threading
import time

os.environ.setdefault("PYGAME_HIDE_SUPPORT_PROMPT", "1")


FIRST_CHUNK = 80     # characters: the first piece is short so speaking starts fast
CHUNK = 260


def _cut_first(piece: str) -> list:
    """A long first sentence is cut at a comma (or a space) so the first sound comes sooner."""
    if len(piece) <= FIRST_CHUNK:
        return [piece]
    head = piece[:FIRST_CHUNK]
    cut = head.rfind(", ")
    if cut < 20:
        cut = head.rfind(" ")
    if cut < 20:
        return [piece]
    return [piece[:cut + (1 if piece[cut] == "," else 0)].strip(), piece[cut + 1:].strip()]


def split_for_speech(text: str) -> list:
    """Sentences grouped into pieces: a short first piece, longer ones after it."""
    parts = [p.strip() for p in re.split(r"(?<=[.!?…:;])\s+|\n+", text.strip()) if p.strip()]
    out, cur = [], ""
    for p in parts:
        limit = CHUNK if out else FIRST_CHUNK
        if cur and len(cur) + 1 + len(p) > limit:
            out.append(cur)
            cur = p
        else:
            cur = f"{cur} {p}".strip()
    if cur:
        out.append(cur)
    if out:
        out[:1] = _cut_first(out[0])
    return out


def split_summary(reply):
    """Long answers have a line 'VOICE: <short summary>' (see brain_smart.SYSTEM): first line, or one of the last.
    Returns (reply without that line, summary or ""). Moved here from app.py so it can be tested."""
    if not isinstance(reply, str):
        return reply, ""
    lines = reply.rstrip().splitlines()
    first = next((i for i, l in enumerate(lines) if l.strip()), None)
    if first is not None:                # new place (24 Nov): first line, so it can be spoken while the rest is written
        s = lines[first].strip().strip("*_ ")
        if s.upper().startswith("VOICE:"):
            summary = s[6:].strip().strip("*_ ")
            return "\n".join(lines[:first] + lines[first + 1:]).strip(), summary
    for i in range(len(lines) - 1, max(-1, len(lines) - 4), -1):   # old place: the last few lines
        s = lines[i].strip().strip("*_ ")
        if s.upper().startswith("VOICE:"):
            summary = s[6:].strip().strip("*_ ")
            return "\n".join(lines[:i] + lines[i + 1:]).rstrip(), summary
    return reply, ""


def _short_path(m):
    """C:\\Users\\...\\orbi\\app.py -> app.py (the full path stays in the chat). 'and/or' is left alone."""
    whole = m.group(0)
    p = whole.rstrip(".,;:)")
    last = re.split(r"[\\/]", p)[-1]
    if "\\" not in p and p.count("/") < 2 and "." not in last:
        return whole
    return last + whole[len(p):]


def clean_for_speech(text: str) -> str:
    """What the voice reads: no markdown marks (** # | ` ...), no code blocks, links or long file paths
    (Orbi via Claude, 24 Nov: the user heard 'asterisk asterisk' and whole paths read aloud)."""
    s = re.sub(r"<think>.*?</think>", " ", text, flags=re.S | re.I)       # hidden reasoning blocks
    s = re.sub(r"```.*?```", " ", s, flags=re.S)                          # fenced code blocks
    s = re.sub(r"\[([^\]]+)\]\([^)\s]+\)", r"\1", s)                      # [label](url) -> label
    s = re.sub(r"https?://\S+?(?=[.,;:!?)]*(?:\s|$))", "a link", s)   # keep the sentence's own full stop
    s = re.sub(r"^\s*\|?[\s:|-]*-[\s:|-]*\|?\s*$", "", s, flags=re.M)   # table separator rows |---|---|
    s = re.sub(r"(?:[A-Za-z]:)?[\w.\-]*(?:[\\/][\w.\-]+)+", _short_path, s)
    s = re.sub(r"^\s*#+\s*", "", s, flags=re.M)                          # headings
    s = re.sub(r"^\s*(?:[-*•+]|\d+[.)])\s+", "", s, flags=re.M)         # list markers
    s = s.replace("*", "").replace("`", "").replace("~~", "")
    s = re.sub(r"(?<!\w)_+|_+(?!\w)", "", s)                             # _italic_, keep snake_case
    s = s.replace("_", " ").replace("→", " to ").replace("|", ", ")
    s = re.sub(r"[ \t]+", " ", s)
    s = re.sub(r"\s+([,.;:!?])", r"\1", s)
    s = re.sub(r",(\s*,)+", ",", s)                                     # empty table cells
    s = re.sub(r"^[\s,]+|[\s,]+$", "", s, flags=re.M)
    return s.strip()


SENTENCE_END = re.compile(r"[.!?…:;](?=\s)|\n")
STRUCTURE = re.compile(r"^\s*(?:#|[-*+•]\s|\d+[.)]\s|\||```|>)")


class LiveSpeech:
    """Speak while Claude is still writing (user's ✓, 24 Nov). Gets the answer's text bit by bit and hands out
    pieces that are ready to be spoken:
    - first line "VOICE: ..." (long answer): only that summary is spoken, as soon as its line is complete.
    - otherwise whole sentences are spoken as they come (only if read_all: spoken message / read typed replies),
      until the answer turns into a long or formatted one (lists, headings, code...): then it waits, and at the end
      the VOICE summary (if any) or the rest is spoken."""
    LIMIT = 320      # characters spoken live before waiting for the end (long answers should have a summary)

    def __init__(self, read_all: bool):
        self.read_all = read_all
        self.started = False     # something was handed out
        self._reset()
        self.spoken = 0
        self.summary_done = False

    def _reset(self):
        self.buf, self.pos, self.mode = "", 0, "wait"    # wait -> summary / speak / hold

    def new_message(self) -> list:
        """Claude used a tool and starts a new message: what was left of the old one is said now."""
        out = []
        if self.mode == "speak" and not self.summary_done:
            out = self._out(self.buf[self.pos:])
        if not self.summary_done:
            self._reset()
        return out

    def _out(self, text: str) -> list:
        text = text.strip()
        if not text:
            return []
        self.started = True
        self.spoken += len(text)
        return [text]

    def feed(self, delta: str) -> list:
        if self.summary_done or not delta:
            return []
        self.buf += delta
        if self.mode == "wait":
            s = self.buf.lstrip().lstrip("*_ ")
            if "VOICE:".startswith(s[:6].upper()) and len(s) < 6 and "\n" not in self.buf.lstrip():
                return []                       # can't tell yet
            if s[:6].upper() == "VOICE:":
                self.mode = "summary"
            else:
                self.mode = "speak" if self.read_all else "hold"
        if self.mode == "summary":
            line = self.buf.lstrip()
            if "\n" not in line:
                return []
            summary = line.split("\n", 1)[0].strip().strip("*_ ")[6:].strip().strip("*_ ")
            self.summary_done = True
            return self._out(summary)
        if self.mode != "speak":
            return []
        rest = self.buf[self.pos:]
        cut = 0
        for m in SENTENCE_END.finditer(rest):
            line = rest[rest.rfind("\n", 0, m.start()) + 1:]
            if STRUCTURE.match(line) or line.lstrip("*_ ").upper().startswith("VOICE"):
                self.mode = "hold"              # list / heading / code / summary line: the end decides
                break
            cut = m.end()
        self.pos += cut
        out = self._out(rest[:cut])
        if self.spoken >= self.LIMIT:
            self.mode = "hold"                  # long answer: wait for the end
        return out

    def finish(self, reply: str) -> list:
        """The answer is complete. Returns what is still to be said."""
        if self.summary_done:
            return []
        _, summary = split_summary(reply if isinstance(reply, str) else "")
        if self.mode in ("summary", "hold") and summary:
            return self._out(summary)
        if self.mode in ("speak", "hold") and self.read_all:
            return self._out(split_summary(self.buf[self.pos:])[0])
        return []


LOG = os.path.join(os.path.dirname(os.path.abspath(__file__)), "voice_log.txt")


def log_timing(text: str) -> None:
    """voice_log.txt: how long each answer waited before Orbi started speaking (last 40 lines)."""
    try:
        lines = []
        if os.path.exists(LOG):
            with open(LOG, "r", encoding="utf-8") as f:
                lines = f.read().splitlines()[-39:]
        lines.append(time.strftime("%H:%M:%S ") + text)
        with open(LOG, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    except Exception:
        pass


def _remove(path: str) -> None:
    try:
        os.remove(path)
    except OSError:
        pass


class Voice:
    def __init__(self, cfg: dict, muted: bool = False):
        self.cfg = cfg
        self.muted = muted
        self._lock = threading.Lock()
        self._stop = False
        self._gen = 0
        self._sample_cache: dict[tuple[str, str, str], bytes] = {}
        self._pyttsx = None
        threading.Thread(target=self.warm_up, daemon=True, name="tts-warmup").start()

    def warm_up(self) -> None:
        """Load the sound player and the voice package at start, not on the first answer (saves ~1 s)."""
        try:
            import pygame
            if not pygame.mixer.get_init():
                pygame.mixer.init()
            import edge_tts  # noqa: F401
        except Exception:
            pass

    def stop(self) -> None:
        """Cut Orbi off mid-sentence and drop any queued speech."""
        self._gen += 1
        self._stop = True
        try:
            import pygame
            if pygame.mixer.get_init():
                pygame.mixer.music.stop()
        except Exception:
            pass

    def say(self, text: str, voice_name: str | None = None, force: bool = False) -> None:
        """voice_name: another voice just for this (Settings > Test). force: speak even when muted."""
        if not text or (self.muted and not force):
            return
        text = clean_for_speech(text)
        if not text:
            return
        gen = self._gen
        self._t0 = time.monotonic()
        with self._lock:
            if self._gen != gen:
                return
            self._stop = False
            if self.cfg.get("tts_engine", "edge") == "edge":
                try:
                    self._say_edge(iter(split_for_speech(text)), voice_name)
                    return
                except Exception as e:  # no internet, etc.
                    print(f"(natural voice unavailable: {e}; using Windows voice)")
            if not self._stop and self._gen == gen:
                self._say_offline(text)

    def play_sample(self, text: str, voice_name: str, is_latest=None) -> None:
        """Fast cached sample playback for Settings > Test: drops stale clicks instead of queuing."""
        gen = self._gen
        rate = self.cfg.get("edge_rate", "+5%")
        key = (voice_name, rate, text)
        audio = self._sample_cache.get(key)
        if audio is None and self.cfg.get("tts_engine", "edge") == "edge":
            try:
                import asyncio
                import edge_tts

                async def _fetch():
                    buf = bytearray()
                    async for chunk in edge_tts.Communicate(text, voice_name, rate=rate).stream():
                        if chunk.get("type") == "audio":
                            buf.extend(chunk["data"])
                    return bytes(buf)

                audio = asyncio.run(_fetch())
                if audio:
                    self._sample_cache[key] = audio
            except Exception as e:
                print(f"(sample voice unavailable: {e})")
                audio = None
        if self._gen != gen or (is_latest and not is_latest()):
            return
        if not audio:
            self.say(text, voice_name=voice_name, force=True)
            return
        with self._lock:
            if self._gen != gen or (is_latest and not is_latest()):
                return
            self._stop = False
            try:
                import pygame
                if not pygame.mixer.get_init():
                    pygame.mixer.init()
                pygame.mixer.music.load(io.BytesIO(audio))
                pygame.mixer.music.play()
                while pygame.mixer.music.get_busy() and not self._stop and self._gen == gen:
                    time.sleep(0.03)
            except Exception:
                if not self._stop and self._gen == gen:
                    self._say_offline(text)

    def say_stream(self, pieces) -> None:
        """Speak pieces of text as they arrive (pieces: an iterator that blocks until the next piece is ready).
        Used while Claude Pro is still writing the answer (LiveVoice)."""
        gen = self._gen
        self._t0 = time.monotonic()
        with self._lock:
            if self._gen != gen:
                return
            self._stop = False

            def chunks():
                for piece in pieces:
                    if self._stop:
                        return
                    yield from split_for_speech(clean_for_speech(piece))

            it = chunks()
            if self.cfg.get("tts_engine", "edge") == "edge":
                try:
                    self._say_edge(it)
                    return
                except Exception as e:
                    print(f"(natural voice unavailable: {e}; using Windows voice)")
                    rest = [getattr(self, "_failed_chunk", "")] + list(it)
                    if not self._stop:
                        self._say_offline(" ".join(r for r in rest if r))
                    return
            for chunk in it:
                if self._stop:
                    break
                self._say_offline(chunk)

    def _say_edge(self, chunks, voice_name: str | None = None) -> None:
        """Natural voice with no long wait: the first (short) piece is turned into audio and played right away,
        and the next ones are made in the background meanwhile. chunks: an iterator of text pieces."""
        import asyncio
        import edge_tts
        import pygame

        import lang
        files: queue.Queue = queue.Queue()
        voice_id = voice_name or lang.voice(self.cfg)
        rate = self.cfg.get("edge_rate", "+5%")
        first_len = []

        def produce():
            for chunk in chunks:
                if self._stop:
                    break
                if not first_len:
                    first_len.append(len(chunk))
                fd, path = tempfile.mkstemp(suffix=".mp3")
                os.close(fd)
                try:
                    comm = edge_tts.Communicate(chunk, voice_id, rate=rate)
                    asyncio.run(comm.save(path))
                except Exception as e:
                    _remove(path)
                    self._failed_chunk = chunk
                    files.put(e)
                    return
                files.put(path)
            files.put(None)

        threading.Thread(target=produce, daemon=True, name="tts").start()
        played = False
        while True:   # on a stop this keeps emptying the queue, so every temp file is removed
            item = files.get()
            if item is None:
                break
            if isinstance(item, Exception):
                if not played:
                    raise item      # nothing said yet: fall back to the Windows voice
                print(f"(natural voice stopped: {item})")
                break
            try:
                if self._stop:
                    continue        # still empty the queue so every temp file is removed
                if not pygame.mixer.get_init():
                    pygame.mixer.init()
                pygame.mixer.music.load(item)
                pygame.mixer.music.play()
                if not played:
                    log_timing(f"first sound after {time.monotonic() - getattr(self, '_t0', time.monotonic()):.2f} s "
                               f"({first_len[0] if first_len else 0} chars first piece)")
                played = True
                while pygame.mixer.music.get_busy() and not self._stop:
                    time.sleep(0.02)
                pygame.mixer.music.stop()
                pygame.mixer.music.unload()
            finally:
                _remove(item)

    def _say_offline(self, text: str) -> None:
        import pyttsx3

        if self._pyttsx is None:
            self._pyttsx = pyttsx3.init()
            self._pyttsx.setProperty("rate", 185)
        self._pyttsx.say(text)
        self._pyttsx.runAndWait()


class LiveVoice:
    """Joins LiveSpeech (what to say) and Voice.say_stream (saying it) for one answer.
    on_text(kind, text) is given to the Claude Pro brain: kind "delta" = new text, "message" = a new message starts.
    Nothing is spoken until the first piece is ready; lead ("Using Claude Pro") goes first."""

    def __init__(self, voice: "Voice", read_all: bool, lead: str = "", on_start=None):
        self.voice = voice
        self.speech = LiveSpeech(read_all)
        self.lead = lead
        self.on_start = on_start
        self.q: queue.Queue = queue.Queue()
        self.thread = None
        self.closed = False

    @property
    def started(self) -> bool:
        return self.thread is not None

    def on_text(self, kind: str, text: str = "") -> None:
        if self.closed:
            return
        pieces = self.speech.new_message() if kind == "message" else self.speech.feed(text)
        for p in pieces:
            self._put(p)

    def _put(self, piece: str) -> None:
        if self.thread is None:
            if self.lead:
                self.q.put(self.lead + ".")
            self.thread = threading.Thread(target=self.voice.say_stream, args=(self._pieces(),), daemon=True,
                                           name="live-voice")
            self.thread.start()
            if self.on_start:
                try:
                    self.on_start()
                except Exception:
                    pass
        self.q.put(piece)

    def _pieces(self):
        while True:
            try:
                p = self.q.get(timeout=0.2)
            except queue.Empty:
                if self.voice._stop and self.closed:
                    return
                continue
            if p is None:
                return
            yield p

    def finish(self, reply: str, wait: bool = True) -> None:
        """The whole answer is here: say the rest, then (wait=True) wait until speaking is done."""
        if self.started and not self.closed:
            for p in self.speech.finish(reply):
                self.q.put(p)
        self.close()
        if wait and self.thread is not None:
            self.thread.join()

    def close(self) -> None:
        if not self.closed:
            self.closed = True
            self.q.put(None)
