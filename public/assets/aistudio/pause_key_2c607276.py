# pause_key.py - "Open key": one key that starts Orbi (Orbi Settings → OPEN ORBI KEY).
#
# A tiny background helper (PauseKey.pyw, no window) watches one keyboard key: cfg "open_key"
# (a Windows VK code, default 0x13 = Pause/Break, next to Scroll Lock). The user can change it in
# Settings; the helper re-reads jarvis\config.json every 2 s, so a new key works at once.
# One press = start Orbi minimized on the taskbar.
# If Orbi is already running, nothing happens (the game stays in front).
# The helper runs on its own, so it works even when Orbi is closed.
#
# On  = cfg "pause_key": true, the helper is running and has its own Startup shortcut
#       ("Orbi Pause key.lnk"), so the key also works right after a Windows login.
# Off = the helper is told to quit and the shortcut is deleted. The Pause key works normally again.
#
# This replaces Game Multitool's old PLAY/PAUSE KEY helper (media_key\MediaKey.pyw): the Razer
# Ornata V3's media key sends down+up at once, so double tap/hold never worked well there.
# When this helper starts it also stops that old helper and removes its Startup shortcut.
import os
import subprocess
import sys
import threading
import time

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "PauseKey.pyw")
ORBI_PYW = os.path.join(HERE, "Orbi.pyw")
LOG = os.path.join(HERE, "pause_key_log.txt")
import edition       # noqa: E402  the free edition has its own names (no clash when both are installed)
LINK = f"{edition.STARTUP_NAME} Pause key.lnk"

MUTEX = f"Local\\{edition.TAG}.PauseKey.Running"
QUIT_EVENT = f"Local\\{edition.TAG}.PauseKey.Quit"
ORBI_MUTEX = f"Local\\{edition.TAG}.App.Running"
VK_PAUSE = 0x13
DEFAULT_VK = VK_PAUSE
CONFIG = os.path.join(HERE, "config.json")
# keys that can't be the open key: mouse buttons, generic/left/right Shift Ctrl Alt, Esc, Win keys
BLOCKED = {0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x10, 0x11, 0x12, 0x1B, 0x5B, 0x5C,
           0xA0, 0xA1, 0xA2, 0xA3, 0xA4, 0xA5}

OLD_QUIT_EVENT = "Local\\GameMultitool.MediaKey.Quit"      # the old Play/Pause helper
OLD_LINKS = ("Game Multitool Play-Pause key.lnk", "Multitool Play-Pause key.lnk", "Jarvis Pause key.lnk")


# ------------------------------------------------------------------ pure logic (tested)
class PauseKey:
    """down() -> True once per press (key repeat while held is ignored). up() ends the press."""

    def __init__(self):
        self.lock = threading.Lock()
        self.is_down = False

    def down(self):
        with self.lock:
            if self.is_down:
                return False
            self.is_down = True
            return True

    def up(self):
        with self.lock:
            self.is_down = False


def key_ok(vk, talk_vk=None):
    """Can this key be the open key? Returns (ok, reason)."""
    try:
        vk = int(vk)
    except Exception:
        return False, "not a key"
    if not 0 < vk < 255:
        return False, "not a key"
    if vk in BLOCKED:
        return False, "modifier, mouse button or Esc"
    if talk_vk is not None and vk == talk_vk:
        return False, "that is your talk key"
    return True, ""


def open_vk(cfg):
    """The open key from a config dict (falls back to Pause)."""
    vk = cfg.get("open_key", DEFAULT_VK) if isinstance(cfg, dict) else DEFAULT_VK
    return int(vk) if key_ok(vk)[0] else DEFAULT_VK


_cfg_cache = {"mtime": None, "vk": DEFAULT_VK}


def config_vk():
    """Open key from orbi/config.json, re-read only when the file changed."""
    try:
        m = os.path.getmtime(CONFIG)
        if m != _cfg_cache["mtime"]:
            import json
            with open(CONFIG, "r", encoding="utf-8") as f:
                _cfg_cache.update(mtime=m, vk=open_vk(json.load(f)))
    except Exception:
        pass
    return _cfg_cache["vk"]


def log(text):
    """Keeps the last 40 lines."""
    line = time.strftime("%H:%M:%S ") + text
    try:
        lines = []
        if os.path.exists(LOG):
            with open(LOG, "r", encoding="utf-8") as f:
                lines = f.read().splitlines()[-39:]
        lines.append(line)
        with open(LOG, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
    except Exception:
        pass


def pythonw():
    exe = sys.executable
    if exe.lower().endswith("python.exe"):
        cand = exe[:-10] + "pythonw.exe"
        if os.path.exists(cand):
            return cand
    return exe


# ------------------------------------------------------------------ small Windows helpers
def _k32():
    import ctypes
    k = ctypes.WinDLL("kernel32", use_last_error=True)
    k.OpenMutexW.restype = ctypes.c_void_p
    k.OpenEventW.restype = ctypes.c_void_p
    return k


def mutex_exists(name):
    try:
        import ctypes
        k = _k32()
        h = k.OpenMutexW(0x00100000, False, name)             # SYNCHRONIZE
        if h:
            k.CloseHandle(ctypes.c_void_p(h))
            return True
    except Exception:
        pass
    return False


def set_event(name):
    try:
        import ctypes
        k = _k32()
        h = k.OpenEventW(0x0002, False, name)                 # EVENT_MODIFY_STATE
        if h:
            k.SetEvent(ctypes.c_void_p(h))
            k.CloseHandle(ctypes.c_void_p(h))
            return True
    except Exception:
        pass
    return False


# ------------------------------------------------------------------ control (used by Orbi)
def running():
    return mutex_exists(MUTEX)


def start():
    """Start the helper if it isn't running. Safe to call any time."""
    if running() or not os.path.exists(SCRIPT):
        return False
    try:
        subprocess.Popen([pythonw(), SCRIPT], cwd=HERE,
                         creationflags=getattr(subprocess, "DETACHED_PROCESS", 0x8))
        return True
    except Exception:
        return False


def stop():
    set_event(QUIT_EVENT)


def _startup_dir():
    import startup
    d = startup.startup_dir()
    old = os.path.join(d, f"{edition.OLD_NAME} Pause key.lnk")     # older shared package: same helper, new name
    if edition.SHARED and os.path.exists(old):
        try:
            os.replace(old, os.path.join(d, LINK))
        except OSError:
            pass
    return d


def startup_on():
    try:
        return os.path.exists(os.path.join(_startup_dir(), LINK))
    except Exception:
        return False


def set_startup(on):
    """Own Startup shortcut for the helper. Returns (ok, message)."""
    import startup
    link = os.path.join(_startup_dir(), LINK)
    try:
        if not on:
            if os.path.exists(link):
                os.remove(link)
            return True, ""
        icon = os.path.join(HERE, "icon.ico")
        q = startup._q
        ps = ("$s=(New-Object -ComObject WScript.Shell).CreateShortcut(" + q(link) + ");"
              "$s.TargetPath=" + q(pythonw()) + ";"
              "$s.Arguments=" + q('"' + SCRIPT + '"') + ";"
              "$s.WorkingDirectory=" + q(HERE) + ";"
              + ("$s.IconLocation=" + q(icon) + ";" if os.path.exists(icon) else "")
              + "$s.Save()")
        r = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps],
                           capture_output=True, text=True, timeout=20,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        if r.returncode != 0 or not os.path.exists(link):
            return False, (r.stderr or "shortcut was not created").strip()[:200]
        return True, ""
    except Exception as e:
        return False, str(e)


def set_enabled(cfg, on):
    """Turn the option on/off. Saves nothing itself: the caller saves cfg. Returns (ok, message)."""
    cfg["pause_key"] = bool(on)
    if on:
        start()
        return set_startup(True)
    stop()
    return set_startup(False)


def remove_old_helper():
    """Stop Game Multitool's old Play/Pause helper and delete its Startup shortcut (one-time clean-up)."""
    done = []
    if set_event(OLD_QUIT_EVENT):
        done.append("stopped old Play/Pause helper")
    for name in OLD_LINKS:
        try:
            old = os.path.join(_startup_dir(), name)
            if os.path.exists(old):
                os.remove(old)
                done.append("removed its Startup shortcut")
        except Exception:
            pass
    return done


# ------------------------------------------------------------------ open Orbi
def open_orbi():
    """Start Orbi minimized, unless it is already running."""
    if mutex_exists(ORBI_MUTEX):
        log("key -> Orbi already running")
        return
    if not os.path.exists(ORBI_PYW):
        log(f"key -> NOT FOUND {ORBI_PYW}")
        return
    try:
        subprocess.Popen([pythonw(), ORBI_PYW, "--minimized"], cwd=HERE,
                         creationflags=getattr(subprocess, "DETACHED_PROCESS", 0x8))
        log("key -> started Orbi minimized")
    except Exception as e:
        log(f"key -> could not start Orbi ({e})")


# ------------------------------------------------------------------ the helper (PauseKey.pyw)
def main():
    import ctypes
    import queue
    from ctypes import wintypes

    user32 = ctypes.WinDLL("user32", use_last_error=True)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel32.CreateMutexW.restype = ctypes.c_void_p
    kernel32.CreateEventW.restype = ctypes.c_void_p
    kernel32.GetModuleHandleW.restype = wintypes.HMODULE
    kernel32.WaitForSingleObject.argtypes = [ctypes.c_void_p, wintypes.DWORD]
    LRESULT = ctypes.c_ssize_t

    class KBDLLHOOKSTRUCT(ctypes.Structure):
        _fields_ = [("vkCode", wintypes.DWORD), ("scanCode", wintypes.DWORD), ("flags", wintypes.DWORD),
                    ("time", wintypes.DWORD), ("dwExtraInfo", ctypes.c_size_t)]

    HOOKPROC = ctypes.WINFUNCTYPE(LRESULT, ctypes.c_int, wintypes.WPARAM, wintypes.LPARAM)
    user32.SetWindowsHookExW.argtypes = [ctypes.c_int, HOOKPROC, wintypes.HINSTANCE, wintypes.DWORD]
    user32.SetWindowsHookExW.restype = ctypes.c_void_p
    user32.CallNextHookEx.argtypes = [ctypes.c_void_p, ctypes.c_int, wintypes.WPARAM, wintypes.LPARAM]
    user32.CallNextHookEx.restype = LRESULT
    user32.UnhookWindowsHookEx.argtypes = [ctypes.c_void_p]
    WH_KEYBOARD_LL, WM_KEYDOWN, WM_KEYUP, WM_SYSKEYDOWN, WM_SYSKEYUP, WM_QUIT = 13, 0x100, 0x101, 0x104, 0x105, 0x12

    mutex = kernel32.CreateMutexW(None, False, MUTEX)
    if ctypes.get_last_error() == 183:                       # ERROR_ALREADY_EXISTS: one helper is enough
        return
    for what in remove_old_helper():
        log(what)

    key = PauseKey()
    jobs = queue.Queue()
    watched = {"vk": config_vk()}

    def refresh():                                           # new key from Settings works within 2 s
        while True:
            time.sleep(2)
            vk = config_vk()
            if vk != watched["vk"]:
                watched["vk"] = vk
                key.up()
                log(f"open key changed to VK {vk}")
    threading.Thread(target=refresh, daemon=True).start()

    def worker():
        while jobs.get() is not None:
            open_orbi()
    threading.Thread(target=worker, daemon=True).start()

    def hook(code, wparam, lparam):
        try:
            if code == 0:
                k = ctypes.cast(lparam, ctypes.POINTER(KBDLLHOOKSTRUCT)).contents
                if k.vkCode == watched["vk"]:
                    if wparam in (WM_KEYDOWN, WM_SYSKEYDOWN):
                        if key.down():
                            jobs.put(1)
                        return 1                             # swallow: the key only opens Orbi
                    if wparam in (WM_KEYUP, WM_SYSKEYUP):
                        key.up()
                        return 1
        except Exception:
            pass
        return user32.CallNextHookEx(None, code, wparam, lparam)

    tid = kernel32.GetCurrentThreadId()
    quit_ev = kernel32.CreateEventW(None, True, False, QUIT_EVENT)

    def watch_quit():
        kernel32.WaitForSingleObject(ctypes.c_void_p(quit_ev), 0xFFFFFFFF)
        user32.PostThreadMessageW(tid, WM_QUIT, 0, 0)
    threading.Thread(target=watch_quit, daemon=True).start()

    proc = HOOKPROC(hook)                                    # keep a reference
    h = user32.SetWindowsHookExW(WH_KEYBOARD_LL, proc, kernel32.GetModuleHandleW(None), 0)
    if not h:
        log(f"could not install the keyboard hook (error {ctypes.get_last_error()})")
        return
    log(f"started (VK {watched['vk']} -> Orbi minimized)")
    msg = wintypes.MSG()
    while user32.GetMessageW(ctypes.byref(msg), None, 0, 0) > 0:
        user32.TranslateMessage(ctypes.byref(msg))
        user32.DispatchMessageW(ctypes.byref(msg))
    user32.UnhookWindowsHookEx(h)
    jobs.put(None)
    log("stopped")
    if mutex:
        kernel32.CloseHandle(ctypes.c_void_p(mutex))


# old names (before the 28 Nov rename), kept one release for other code
open_jarvis = open_orbi
JARVIS_MUTEX = ORBI_MUTEX
