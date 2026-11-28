"""orbi_combos.py — Sequential Window-Aware Chained Fast Commands, Win32 App-Ready Waiter & Custom Combos."""
from __future__ import annotations

import re
import sys
import threading
import time
from typing import Any, Callable

DEFAULT_QUICK_ITEMS: list[dict[str, str]] = [
    {"id": "q_vdown", "label": "−10", "cmd": "volume down", "accent": "neutral", "trigger": ""},
    {"id": "q_vup", "label": "+10", "cmd": "volume up", "accent": "neutral", "trigger": ""},
    {"id": "q_mute", "label": "Mute", "cmd": "mute", "accent": "neutral", "trigger": ""},
    {"id": "q_play", "label": "⏯ Play", "cmd": "play pause", "accent": "lime", "trigger": ""},
    {"id": "q_lights", "label": "☀ Lights", "cmd": "toggle lights", "accent": "amber", "trigger": ""},
    {"id": "q_t5", "label": "+ 5m", "cmd": "timer 5 minutes", "accent": "neutral", "trigger": ""},
    {"id": "q_t15", "label": "+ 15m", "cmd": "timer 15 minutes", "accent": "neutral", "trigger": ""},
]

_CHAIN_SPLIT_RE = re.compile(
    r"\s*(?:,\s*(?:and\s+|then\s+|ja\s+)?|;|\s+&\s+|\band\s+then\b|\bafter\s+that\b|\bja\s+sitten\b|\bsen\s+jälkeen\b|\bthen\b|\band\b|\balso\b|\bplus\b|\bsitten\b|\bsekä\b|\bmyös\b|\bja\b)\s*",
    re.IGNORECASE,
)

_POLITE_STRIP_RE = re.compile(
    r"^(?:hey\s+orbi|ok\s+orbi|orbi|hei\s+orbi|please|kiitos)[,\s]+|[,\s]+(?:please|thanks|kiitos)$",
    re.IGNORECASE,
)

_STEP_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"^(?:wait|pause\s+for|sleep|odota)\s+\d+", re.I), "Wait"),
    (re.compile(r"\b(light|lights|lamp|valo|valot|lamppu|himmennä|kirkasta)\b", re.I), "Lights"),
    (re.compile(r"\b(mute|unmute|mykistä)\b", re.I), "Mute"),
    (re.compile(r"\b(vol|volume|äänenvoimakkuus|ääni)\b", re.I), "Volume"),
    (re.compile(r"\b(play|pause|resume|next|previous|skip|stop|music|musiikki|soita|tauko)\b", re.I), "Media"),
    (re.compile(r"\b(timer|ajastin|alarm|herätys)\b", re.I), "Timer"),
    (re.compile(r"\b(youtube|yt)\b", re.I), "YouTube"),
    (re.compile(r"\b(google|search|hae|etsi)\b", re.I), "Search"),
    (re.compile(r"\b(settings|asetukset|wi-?fi|bluetooth|display|sound|battery|akku)\b", re.I), "System"),
    (re.compile(r"\b(clipboard|leikepöytä|time|kello|coin|kolikko|dice|noppa|d20|remember|muista)\b", re.I), "Utility"),
    (re.compile(r"\b(open|launch|start|avaa|käynnistä|close|sulje|sammuta)\b", re.I), "Open app"),
]

# Common app name -> Windows process name stems for reliable EnumWindows / psutil detection
_APP_PROCESS_HINTS: dict[str, tuple[str, ...]] = {
    "spotify": ("spotify",),
    "chrome": ("chrome",),
    "google chrome": ("chrome",),
    "edge": ("msedge",),
    "microsoft edge": ("msedge",),
    "firefox": ("firefox",),
    "brave": ("brave",),
    "opera": ("opera",),
    "discord": ("discord",),
    "steam": ("steam", "steamwebhelper"),
    "vlc": ("vlc",),
    "vscode": ("code",),
    "vs code": ("code",),
    "visual studio code": ("code",),
    "notepad": ("notepad",),
    "muistio": ("notepad",),
    "calculator": ("calculatorapp", "calc", "applicationframehost"),
    "calc": ("calculatorapp", "calc", "applicationframehost"),
    "laskin": ("calculatorapp", "calc", "applicationframehost"),
    "settings": ("systemsettings", "applicationframehost"),
    "asetukset": ("systemsettings", "applicationframehost"),
    "explorer": ("explorer",),
    "file explorer": ("explorer",),
    "music": ("applemusic", "music.ui", "spotify"),
    "apple music": ("applemusic", "music.ui"),
    "tidal": ("tidal",),
    "foobar": ("foobar2000",),
    "foobar2000": ("foobar2000",),
    "teams": ("ms-teams", "teams"),
    "slack": ("slack",),
    "obsidian": ("obsidian",),
    "blender": ("blender",),
    "selain": ("chrome", "msedge", "firefox", "brave", "opera"),
    "browser": ("chrome", "msedge", "firefox", "brave", "opera"),
}

# Electron/CEF/UWP media players that create their outer window ~1.5-2.0s before registering GSMTC media keys
_HEAVY_MEDIA_APPS = {
    "spotify", "apple music", "applemusic", "music", "tidal", "deezer",
    "youtube music", "youtubemusic", "discord", "chrome", "msedge", "edge", "firefox", "brave",
}
_LIGHT_MEDIA_APPS = {"vlc", "foobar", "foobar2000", "winamp", "aimp", "mpv", "mpc-hc", "wmplayer"}

_OPEN_STEP_RE = re.compile(
    r"^(?:open|launch|start|avaa|käynnistä)\s+(?:my\s+|the\s+)?(.+)$",
    re.IGNORECASE,
)
_CLOSE_STEP_RE = re.compile(
    r"^(?:close|quit|exit|kill|sulje|sammuta)\s+(?:the\s+)?(.+)$",
    re.IGNORECASE,
)
_MEDIA_STEP_RE = re.compile(
    r"^(?:start\s+playing|play|resume|pause|play\s*/?\s*pause|next(?:\s+track|\s+song)?|"
    r"prev(?:ious)?(?:\s+track|\s+song)?|skip|stop(?:\s+music|\s+playing)?|"
    r"soita|jatka|tauko|seuraava|edellinen|laita\s+(?:musiikki|toisto)\s+päälle|aloita\s+toisto)"
    r"(?:\s+(?:a\s+|some\s+)?(?:random\s+)?(?:music|song|track|songs|tracks|musiikkia))?$",
    re.IGNORECASE,
)
_START_PLAY_ALIAS_RE = re.compile(
    r"^(?:start\s+playing(?:\s+(?:a\s+|some\s+)?(?:random\s+)?(?:music|song|track|songs|tracks))?|"
    r"laita\s+(?:musiikki|toisto)\s+päälle|aloita\s+toisto)$",
    re.IGNORECASE,
)
_WINDOW_STEP_RE = re.compile(
    r"^(?:minimi[sz]e|maximi[sz]e|restore|focus|activate|bring\s+up|switch\s+to|"
    r"pienennä|suurenna|palauta|siirry|vaihda)\b",
    re.IGNORECASE,
)
_WAIT_STEP_RE = re.compile(
    r"^(?:wait|pause\s+for|sleep|odota)\s+(\d+(?:[.,]\d+)?)\s*"
    r"(s|sec|secs|second|seconds|sek|sekunti|sekuntia|m|min|mins|minute|minutes|minuutti|minuuttia)?$",
    re.IGNORECASE,
)
_DOMAIN_OR_URL_RE = re.compile(r"^(?:https?://|[a-z0-9-]+\.[a-z]{2,})(?:/.*)?$", re.IGNORECASE)
_LOCAL_STEP_RE = re.compile(
    r"\b(volume|vol|mute|unmute|louder|quieter|play|pause|resume|next|skip|prev|previous|stop|wait|odota|"
    r"open|close|quit|kill|start|launch|minimi[sz]e|maximi[sz]e|restore|focus|switch\s+to|"
    r"lock|sleep|restart|reboot|shut\s*down|screenshot|timer|ajastin|light|lights|lamp|"
    r"youtube|google|search|clipboard|desktop|recycle|settings|"
    r"äänenvoimakkuus|ääni|mykistä|tauko|soita|jatka|seuraava|edellinen|avaa|sulje|sammuta|"
    r"pienennä|suurenna|palauta|siirry|lukitse|lepotila|käynnistä|kuvakaappaus|valot|valo|lamppu|asetukset)\b",
    re.IGNORECASE,
)


def parse_wait_seconds(part: str) -> float | None:
    """Parse an explicit combo delay like 'wait 3s' or 'odota 5 sekuntia' -> seconds (clamped 0.2..30.0)."""
    m = _WAIT_STEP_RE.fullmatch(part.strip().rstrip(".!?"))
    if not m:
        return None
    val = float(m.group(1).replace(",", "."))
    unit = (m.group(2) or "s").lower()
    secs = val * 60.0 if unit.startswith("m") else val
    return max(0.2, min(30.0, secs))


def _fmt_wait_secs(secs: float) -> str:
    return f"{int(round(secs))}s" if abs(secs - round(secs)) < 0.05 else f"{secs:.1f}s"


def load_quick_items(cfg: dict[str, Any] | None) -> list[dict[str, str]]:
    if cfg and isinstance(cfg.get("quick_bar_items"), list) and cfg["quick_bar_items"]:
        return [dict(x) for x in cfg["quick_bar_items"] if isinstance(x, dict) and x.get("cmd")]
    return [dict(x) for x in DEFAULT_QUICK_ITEMS]


def save_quick_items(cfg: dict[str, Any] | None, items: list[dict[str, str]]) -> None:
    if cfg is not None:
        cfg["quick_bar_items"] = [dict(x) for x in items]
        try:
            from core import save_config
            save_config(cfg)
        except Exception as exc:
            print(f"  (save quick_bar_items: {exc})")


def record_quick_usage(cfg: dict[str, Any] | None, cmd: str) -> None:
    """Increment usage frequency for a quick command so top shortcuts float to the front."""
    key = (cmd or "").strip().lower()
    if cfg is None or not key:
        return
    counts = cfg.get("quick_cmd_usage")
    if not isinstance(counts, dict):
        counts = {}
        cfg["quick_cmd_usage"] = counts
    counts[key] = int(counts.get(key, 0) or 0) + 1
    try:
        from core import save_config
        save_config(cfg)
    except Exception:
        pass


def quick_usage_count(cfg: dict[str, Any] | None, cmd: str) -> int:
    if not isinstance(cfg, dict):
        return 0
    counts = cfg.get("quick_cmd_usage")
    if not isinstance(counts, dict):
        return 0
    return int(counts.get((cmd or "").strip().lower(), 0) or 0)


def ranked_quick_items(cfg: dict[str, Any] | None, items: list[dict[str, str]]) -> list[dict[str, str]]:
    """Stable frequency-ranked order: most used quick commands float forward; unused keep custom order."""
    if not items or (isinstance(cfg, dict) and cfg.get("rank_quick_bar", True) is False):
        return list(items)
    counts = cfg.get("quick_cmd_usage") if isinstance(cfg, dict) else None
    if not isinstance(counts, dict) or not counts:
        return list(items)
    return sorted(items, key=lambda it: -int(counts.get((it.get("cmd") or "").strip().lower(), 0) or 0))


def split_combo(sentence: str) -> list[str]:
    parts = [p.strip(" .!?") for p in _CHAIN_SPLIT_RE.split(sentence.strip()) if p.strip(" .!?")]
    return parts[:8]


def _normalize_step(part: str) -> str:
    p = _POLITE_STRIP_RE.sub("", part.strip()).strip(" .!?")
    if _START_PLAY_ALIAS_RE.fullmatch(p):
        return "play pause"
    m_search = re.match(r"^search\s+for\s+(.+)$", p, re.IGNORECASE)
    if m_search:
        return f"google {m_search.group(1).strip()}"
    return p


def _detect_step_kind(part: str, cfg: dict[str, Any] | None = None) -> tuple[str, str]:
    low = _normalize_step(part).lower()
    wait_s = parse_wait_seconds(low)
    if wait_s is not None:
        return ("wait", str(wait_s))
    if _MEDIA_STEP_RE.fullmatch(low):
        return ("media", low)
    if _WINDOW_STEP_RE.match(low):
        return ("window", low)
    m_open = _OPEN_STEP_RE.match(low)
    if m_open:
        target = m_open.group(1).strip().rstrip(".!?")
        web_aliases = {k.lower() for k in ((cfg or {}).get("website_aliases") or {})}
        if (
            target.endswith((" folder", " directory", " dir", " kansio", " website", " site", " sivut"))
            or _DOMAIN_OR_URL_RE.fullmatch(target)
            or target in web_aliases
            or target in ("youtube", "google", "github", "gmail", "reddit")
        ):
            return ("open_web", target)
        return ("open_app", target)
    m_close = _CLOSE_STEP_RE.match(low)
    if m_close:
        return ("close_app", m_close.group(1).strip().rstrip(".!?"))
    if re.match(r"^(?:google|youtube|search|googlaa|hae|etsi)\b", low):
        return ("open_web", low)
    return ("other", low)


def is_all_local_steps(parts: list[str], cfg: dict[str, Any] | None = None) -> bool:
    """Verify every split clause looks like an unmistakable local OrbiTools/home step before intercepting."""
    if len(parts) < 2:
        return False
    for p in parts:
        low = _normalize_step(p).lower()
        if not low or len(low.split()) > 10:
            return False
        if re.search(r"\b(because|explain|why\s+does|why\s+is|how\s+to|write\s+a|create\s+a|tell\s+me)\b", low):
            return False
        if not _LOCAL_STEP_RE.search(low):
            return False
    return True


def _candidate_stems(target: str, cfg: dict[str, Any] | None) -> list[str]:
    key = target.lower().strip()
    stems: list[str] = []
    if key in _APP_PROCESS_HINTS:
        stems.extend(_APP_PROCESS_HINTS[key])
    # Resolve custom app_aliases via skills._process_name if available
    aliases = (cfg or {}).get("app_aliases") or {}
    alias_val = aliases.get(key)
    if alias_val:
        try:
            import skills
            p_stem = skills._process_name(str(alias_val)).lower()
            if p_stem and p_stem not in stems:
                stems.append(p_stem)
        except Exception:
            pass
    # Also include sanitized raw target stem
    compact = re.sub(r"[^a-z0-9._-]+", "", key)
    if compact and compact not in stems:
        stems.append(compact)
    if key and key not in stems:
        stems.append(key)
    return [s for s in stems if len(s) >= 2]


def _find_app_windows(target: str, cfg: dict[str, Any] | None = None) -> list[tuple[int, int, str]]:
    """Return list of (hwnd, pid, title) for visible non-tiny top-level windows matching target app on Windows."""
    if sys.platform != "win32":
        return []
    stems = _candidate_stems(target, cfg)
    if not stems:
        return []
    try:
        import ctypes
        import ctypes.wintypes as wt
        import psutil

        u32 = ctypes.windll.user32
        pid_name_cache: dict[int, str] = {}

        def _proc_stem(pid: int) -> str:
            if pid not in pid_name_cache:
                try:
                    n = psutil.Process(pid).name().lower()
                    pid_name_cache[pid] = n[:-4] if n.endswith(".exe") else n
                except Exception:
                    pid_name_cache[pid] = ""
            return pid_name_cache[pid]

        found: list[tuple[int, int, str]] = []
        rect = wt.RECT()
        pid_out = wt.DWORD()

        def _cb(hwnd, _lparam):
            try:
                if not u32.IsWindowVisible(hwnd):
                    return True
                if not u32.GetWindowRect(hwnd, ctypes.byref(rect)):
                    return True
                w = rect.right - rect.left
                h = rect.bottom - rect.top
                if w < 140 or h < 90:
                    return True
                length = u32.GetWindowTextLengthW(hwnd)
                title = ""
                if length > 0:
                    buf = ctypes.create_unicode_buffer(length + 1)
                    u32.GetWindowTextW(hwnd, buf, length + 1)
                    title = buf.value.strip()
                u32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid_out))
                pid = int(pid_out.value)
                pstem = _proc_stem(pid)
                tlow = title.lower()
                # Match process exe stem OR window title (ignore Orbi's own window)
                if "orbi" in tlow and "orbi" not in stems:
                    return True
                if any(s == pstem or (len(s) >= 4 and s in pstem) or (tlow and s in tlow) for s in stems):
                    found.append((int(hwnd), pid, title))
            except Exception:
                pass
            return True

        enum_proc = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
        u32.EnumWindows(enum_proc(_cb), 0)
        return found
    except Exception:
        return []


def _is_process_running(target: str, cfg: dict[str, Any] | None = None) -> bool:
    stems = _candidate_stems(target, cfg)
    if not stems:
        return False
    try:
        import psutil
        for proc in psutil.process_iter(["name"]):
            name = (proc.info.get("name") or "").lower()
            if name.endswith(".exe"):
                name = name[:-4]
            if name and any(s == name or (len(s) >= 4 and s in name) for s in stems):
                return True
    except Exception:
        pass
    return False


def _wait_window_responsive(hwnd: int, pid: int, timeout_s: float = 2.0) -> None:
    """Wait for the launched app's Windows message queue to become idle & responsive (not hung/loading)."""
    if sys.platform != "win32":
        return
    try:
        import ctypes
        import ctypes.wintypes as wt

        k32 = ctypes.windll.kernel32
        u32 = ctypes.windll.user32
        # PROCESS_QUERY_LIMITED_INFORMATION (0x1000) | SYNCHRONIZE (0x00100000)
        h_proc = k32.OpenProcess(0x00101000, False, int(pid))
        if h_proc:
            try:
                u32.WaitForInputIdle(h_proc, int(timeout_s * 1000))
            finally:
                k32.CloseHandle(h_proc)
        # SendMessageTimeoutW(hwnd, WM_NULL, 0, 0, SMTO_ABORTIFHUNG=0x0002, 1000ms)
        res = ctypes.c_size_t(0)
        u32.SendMessageTimeoutW(int(hwnd), 0x0000, 0, 0, 0x0002, 1000, ctypes.byref(res))
    except Exception:
        pass


def _get_window_title(hwnd: int) -> str:
    if sys.platform != "win32" or not hwnd:
        return ""
    try:
        import ctypes
        u32 = ctypes.windll.user32
        length = u32.GetWindowTextLengthW(int(hwnd))
        if length <= 0:
            return ""
        buf = ctypes.create_unicode_buffer(length + 1)
        u32.GetWindowTextW(int(hwnd), buf, length + 1)
        return buf.value.strip()
    except Exception:
        return ""


def _bring_window_front(hwnd: int) -> None:
    if sys.platform != "win32" or not hwnd:
        return
    try:
        import ctypes
        u32 = ctypes.windll.user32
        if u32.IsIconic(int(hwnd)):
            u32.ShowWindow(int(hwnd), 9)  # SW_RESTORE
        u32.SetForegroundWindow(int(hwnd))
    except Exception:
        pass


def _media_settle_seconds(target: str, cfg: dict[str, Any] | None = None) -> float:
    key = target.lower().strip()
    stems = set(_candidate_stems(target, cfg))
    if (key in _HEAVY_MEDIA_APPS) or bool(stems & _HEAVY_MEDIA_APPS):
        return 2.1
    if (key in _LIGHT_MEDIA_APPS) or bool(stems & _LIGHT_MEDIA_APPS):
        return 0.85
    return 1.4


def wait_until_app_ready(
    target: str,
    cfg: dict[str, Any] | None = None,
    had_window_before: bool = False,
    next_kind: str = "",
    timeout_s: float = 12.0,
    on_status: Callable[[str], None] | None = None,
) -> tuple[bool, float, int, int]:
    """Wait until a launched Windows app has a visible, responsive main window (returns ready, elapsed, hwnd, pid)."""
    t0 = time.monotonic()

    if had_window_before:
        wins = _find_app_windows(target, cfg)
        hwnd, pid = (wins[0][0], wins[0][1]) if wins else (0, 0)
        time.sleep(0.28 if next_kind in ("media", "window") else 0.12)
        return True, time.monotonic() - t0, hwnd, pid

    if sys.platform != "win32":
        time.sleep(0.3)
        return True, time.monotonic() - t0, 0, 0

    if on_status:
        on_status(f"Waiting for {target} to open...")

    deadline = t0 + max(1.0, timeout_s)
    matched: tuple[int, int, str] | None = None
    while time.monotonic() < deadline:
        wins = _find_app_windows(target, cfg)
        if wins:
            titled = [w for w in wins if w[2]]
            matched = titled[0] if titled else wins[0]
            break
        time.sleep(0.15)

    if matched is None:
        return False, time.monotonic() - t0, 0, 0

    hwnd, pid, _title = matched
    _wait_window_responsive(hwnd, pid, timeout_s=2.0)

    if next_kind in ("window", "open_web", "other"):
        time.sleep(0.35)

    return True, time.monotonic() - t0, hwnd, pid


def wait_until_app_closed(
    target: str,
    cfg: dict[str, Any] | None = None,
    timeout_s: float = 5.0,
    on_status: Callable[[str], None] | None = None,
) -> bool:
    """Wait until a closed app's processes actually exit before running the next command."""
    if sys.platform != "win32":
        time.sleep(0.25)
        return True
    if on_status:
        on_status(f"Waiting for {target} to close...")
    deadline = time.monotonic() + max(0.5, timeout_s)
    while time.monotonic() < deadline:
        if not _is_process_running(target, cfg):
            time.sleep(0.15)
            return True
        time.sleep(0.15)
    return False


def preview_steps(sentence: str) -> list[str]:
    """Return human-readable offline step badges for live green Combo Builder preview."""
    steps: list[str] = []
    for part in split_combo(sentence):
        tag = None
        for pat, name in _STEP_PATTERNS:
            if pat.search(part):
                tag = name
                break
        if tag == "Wait":
            ws = parse_wait_seconds(part)
            steps.append(f"Wait {_fmt_wait_secs(ws)}" if ws is not None else "Wait")
        elif tag == "Open app":
            app = re.sub(r"^(?:open|launch|start|avaa|käynnistä|close|sulje|sammuta)\s+", "", part, flags=re.I).strip()
            verb = "Close" if re.match(r"^(?:close|sulje|sammuta)\b", part, re.I) else "Open"
            steps.append(f"{verb} {app[:18]}" if app else f"{verb} app")
        elif tag == "Volume":
            m = re.search(r"(\d{1,3})\s*%?", part)
            steps.append(f"Volume {m.group(1)}%" if m else ("Vol +" if "up" in part.lower() or "+" in part else "Vol −"))
        elif tag:
            steps.append(tag)
        else:
            steps.append(part[:20])
    return steps


def find_matching_combo(text: str, cfg: dict[str, Any] | None) -> str | None:
    norm = _POLITE_STRIP_RE.sub("", " ".join(text.strip().split())).strip(" .!?").lower()
    if not norm:
        return None
    for item in load_quick_items(cfg):
        trig = (item.get("trigger") or "").strip().lower()
        lbl = re.sub(r"^[^a-zA-Z0-9äöåÄÖÅ]+", "", (item.get("label") or "")).strip().lower()
        if trig and norm == trig:
            return item["cmd"]
        if lbl and len(lbl) >= 4 and norm == lbl and item.get("accent") in ("lime", "cyan"):
            return item["cmd"]
    return None


def _exec_single_step(step: str, cfg: dict[str, Any], orig_fc, ui_action=None) -> str | None:
    import home_fast
    norm_step = _normalize_step(step)
    res = None
    try:
        res = home_fast.fast_home_command(norm_step, cfg)
    except Exception:
        res = None
    if res is None:
        try:
            res = orig_fc(norm_step, cfg, ui_action=ui_action)
        except Exception:
            res = None
    return str(res).strip() if res is not None else None


def run_combo_fast(
    sentence: str,
    cfg: dict[str, Any],
    ui_action=None,
    on_status: Callable[[str], None] | None = None,
) -> str | None:
    """Execute 1..8 chained local commands strictly sequentially, waiting for each app/step to finish."""
    parts = split_combo(sentence)
    if not parts:
        return None
    import fast_commands

    orig_fc = getattr(fast_commands, "_orbi_orig_fast_command", fast_commands.fast_command)
    outputs: list[str] = []
    total = len(parts)
    # Track a freshly cold-started app across intermediate steps (e.g. open Spotify -> volume 50 -> play)
    cold_app: tuple[str, int, int, float] | None = None

    for idx, part in enumerate(parts):
        has_next = idx + 1 < total
        kind, target = _detect_step_kind(part, cfg)
        next_kind = _detect_step_kind(parts[idx + 1], cfg)[0] if has_next else ""

        # If this step is a media command after a cold-started app, make sure its media controls finished booting
        if kind == "media" and cold_app is not None and sys.platform == "win32":
            c_target, c_hwnd, c_pid, c_ready_ts = cold_app
            needed = _media_settle_seconds(c_target, cfg)
            remain = needed - (time.monotonic() - c_ready_ts)
            if remain > 0:
                if on_status:
                    on_status(f"Waiting for {c_target} media controls...")
                time.sleep(remain * 0.5)
                _wait_window_responsive(c_hwnd, c_pid, timeout_s=1.0)
                time.sleep(remain * 0.5)
            _bring_window_front(c_hwnd)
            time.sleep(0.15)

        had_win_before = False
        if kind == "open_app" and has_next:
            had_win_before = bool(_find_app_windows(target, cfg))

        if kind == "wait":
            secs = float(target)
            lbl = _fmt_wait_secs(secs)
            if on_status:
                on_status(f"Waiting {lbl}...")
            time.sleep(secs)
            outputs.append(f"Waited {lbl}")
            continue

        if on_status and total > 1:
            on_status(f"Step {idx + 1}/{total}: {part}...")

        res = _exec_single_step(part, cfg, orig_fc, ui_action=ui_action)
        if res is None:
            return None
        outputs.append(res)

        # Cold-start Spotify verification: if playback didn't change the idle window title yet, retry Play once
        if (
            kind == "media"
            and cold_app is not None
            and sys.platform == "win32"
            and "spotify" in cold_app[0].lower()
            and re.search(r"\b(play|resume|soita|jatka)\b", target)
        ):
            _, c_hwnd, c_pid, _ = cold_app
            time.sleep(0.7)
            title_now = _get_window_title(c_hwnd).lower()
            if title_now in ("", "spotify", "spotify free", "spotify premium"):
                if on_status:
                    on_status("Waiting for Spotify player...")
                time.sleep(1.0)
                _wait_window_responsive(c_hwnd, c_pid, timeout_s=1.0)
                _bring_window_front(c_hwnd)
                time.sleep(0.15)
                _exec_single_step(part, cfg, orig_fc, ui_action=ui_action)
            cold_app = None

        if has_next:
            if kind == "open_app":
                ready, elapsed, hwnd, pid = wait_until_app_ready(
                    target,
                    cfg=cfg,
                    had_window_before=had_win_before,
                    next_kind=next_kind,
                    timeout_s=12.0,
                    on_status=on_status,
                )
                if ready and not had_win_before:
                    cold_app = (target, hwnd, pid, time.monotonic())
                    if elapsed >= 0.45:
                        outputs[-1] = f"{outputs[-1]} ({elapsed:.1f}s)"
            elif kind == "close_app":
                wait_until_app_closed(target, cfg=cfg, timeout_s=5.0, on_status=on_status)
                cold_app = None
            elif kind == "open_web":
                time.sleep(1.2 if next_kind in ("media", "window") else 0.35)
            else:
                time.sleep(0.15)

    return " · ".join(o for o in outputs if o)


def run_combo_async(
    sentence: str,
    cfg: dict[str, Any],
    ui_action=None,
    on_status: Callable[[str], None] | None = None,
    on_done: Callable[[str | None], None] | None = None,
) -> None:
    """Run a combo on a background thread so waiting for apps to open never freezes the Qt UI."""
    def _worker():
        res = None
        try:
            res = run_combo_fast(sentence, cfg, ui_action=ui_action, on_status=on_status)
        except Exception as exc:
            print(f"  (combo worker error: {exc})")
        if on_done is not None:
            on_done(res)

    threading.Thread(target=_worker, daemon=True, name="orbi-combo").start()


def install_combo_hook(fc_mod) -> None:
    """Wrap fast_commands.fast_command so saved triggers & multi-step OrbiTools chains wait for each step."""
    if getattr(fc_mod, "_orbi_combos_installed", False):
        return
    orig_fc = fc_mod.fast_command
    fc_mod._orbi_orig_fast_command = orig_fc
    fc_mod._orbi_combos_installed = True

    def upgraded_fast_command(text: str, cfg: dict, ui_action=None) -> str | None:
        if not text or not isinstance(text, str):
            return None
        # 0. Repair common EN/FI phonetic STT mishearings before combo/fast matching
        repaired = fc_mod.repair_phonetics(text) if hasattr(fc_mod, "repair_phonetics") else text
        # 1. Saved custom combo trigger / Quick Bar button voice name
        matched_cmd = find_matching_combo(repaired, cfg)
        if matched_cmd:
            res = run_combo_fast(matched_cmd, cfg, ui_action=ui_action)
            if res is not None:
                return res
        # 2. Multi-step OrbiTools chain (e.g. "open Spotify and play", "open Spotify, wait 2s and play")
        parts = split_combo(repaired)
        if len(parts) >= 2 and is_all_local_steps(parts, cfg):
            res = run_combo_fast(repaired, cfg, ui_action=ui_action)
            if res is not None:
                return res
        # 3. Single fast command (or non-local query fallthrough)
        return orig_fc(repaired, cfg, ui_action=ui_action)

    fc_mod.fast_command = upgraded_fast_command
