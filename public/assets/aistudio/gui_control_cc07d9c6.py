"""Mouse, keyboard, and window GUI control for Orbi (Windows SendInput + EnumWindows)."""
from __future__ import annotations

import ctypes
import ctypes.wintypes as wt
import sys
import time

from lang import t

MAC = sys.platform == "darwin"

# Virtual key map for common named keys and modifiers
VK_MAP: dict[str, int] = {
    "backspace": 0x08, "bs": 0x08,
    "tab": 0x09,
    "enter": 0x0D, "return": 0x0D,
    "shift": 0x10, "lshift": 0xA0, "rshift": 0xA1,
    "ctrl": 0x11, "control": 0x11, "lctrl": 0xA2, "rctrl": 0xA3,
    "alt": 0x12, "menu": 0x12, "lalt": 0xA4, "ralt": 0xA5,
    "pause": 0x13, "capslock": 0x14,
    "esc": 0x1B, "escape": 0x1B,
    "space": 0x20, "spacebar": 0x20,
    "pageup": 0x21, "pgup": 0x21,
    "pagedown": 0x22, "pgdn": 0x22,
    "end": 0x23, "home": 0x24,
    "left": 0x25, "up": 0x26, "right": 0x27, "down": 0x28,
    "printscreen": 0x2C, "prtsc": 0x2C,
    "insert": 0x2D, "ins": 0x2D,
    "delete": 0x2E, "del": 0x2E,
    "win": 0x5B, "lwin": 0x5B, "super": 0x5B, "rwin": 0x5C,
    "apps": 0x5D,
    "f1": 0x70, "f2": 0x71, "f3": 0x72, "f4": 0x73,
    "f5": 0x74, "f6": 0x75, "f7": 0x76, "f8": 0x77,
    "f9": 0x78, "f10": 0x79, "f11": 0x7A, "f12": 0x7B,
    "plus": 0xBB, "equal": 0xBB, "comma": 0xBC, "minus": 0xBD, "period": 0xBE,
}

_EXTENDED_VKS = {
    0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28,
    0x2D, 0x2E, 0x5B, 0x5C, 0x5D,
}

# SendInput structures (64-bit safe)
INPUT_MOUSE = 0
INPUT_KEYBOARD = 1

MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010
MOUSEEVENTF_MIDDLEDOWN = 0x0020
MOUSEEVENTF_MIDDLEUP = 0x0040
MOUSEEVENTF_WHEEL = 0x0800

KEYEVENTF_EXTENDEDKEY = 0x0001
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_UNICODE = 0x0004

WHEEL_DELTA = 120

SW_MAXIMIZE = 3
SW_MINIMIZE = 6
SW_RESTORE = 9


class _MOUSEINPUT(ctypes.Structure):
    _fields_ = [
        ("dx", wt.LONG),
        ("dy", wt.LONG),
        ("mouseData", wt.DWORD),
        ("dwFlags", wt.DWORD),
        ("time", wt.DWORD),
        ("dwExtraInfo", ctypes.POINTER(ctypes.c_ulong)),
    ]


class _KEYBDINPUT(ctypes.Structure):
    _fields_ = [
        ("wVk", wt.WORD),
        ("wScan", wt.WORD),
        ("dwFlags", wt.DWORD),
        ("time", wt.DWORD),
        ("dwExtraInfo", ctypes.POINTER(ctypes.c_ulong)),
    ]


class _HARDWAREINPUT(ctypes.Structure):
    _fields_ = [
        ("uMsg", wt.DWORD),
        ("wParamL", wt.WORD),
        ("wParamH", wt.WORD),
    ]


class _INPUT_UNION(ctypes.Union):
    _fields_ = [
        ("mi", _MOUSEINPUT),
        ("ki", _KEYBDINPUT),
        ("hi", _HARDWAREINPUT),
    ]


class _INPUT(ctypes.Structure):
    _fields_ = [
        ("type", wt.DWORD),
        ("union", _INPUT_UNION),
    ]


def _user32():
    return ctypes.windll.user32


def screen_bounds() -> dict:
    """Return primary and virtual screen dimensions in pixels."""
    if MAC:
        return {"left": 0, "top": 0, "width": 1920, "height": 1080,
                "primary_width": 1920, "primary_height": 1080}
    u32 = _user32()
    return {
        "left": int(u32.GetSystemMetrics(76)),
        "top": int(u32.GetSystemMetrics(77)),
        "width": int(u32.GetSystemMetrics(78)) or int(u32.GetSystemMetrics(0)),
        "height": int(u32.GetSystemMetrics(79)) or int(u32.GetSystemMetrics(1)),
        "primary_width": int(u32.GetSystemMetrics(0)) or 1920,
        "primary_height": int(u32.GetSystemMetrics(1)) or 1080,
    }


def _resolve_coords(x: int | None, y: int | None, normalized: bool) -> tuple[int, int]:
    """Convert (x, y) to clamped virtual screen coordinates."""
    b = screen_bounds()
    if x is None or y is None:
        pt = wt.POINT()
        _user32().GetCursorPos(ctypes.byref(pt))
        return int(pt.x), int(pt.y)
    if normalized:
        px = int(round(b["left"] + max(0, min(1000, x)) / 1000.0 * max(1, b["width"] - 1)))
        py = int(round(b["top"] + max(0, min(1000, y)) / 1000.0 * max(1, b["height"] - 1)))
    else:
        px = int(x)
        py = int(y)
    px = max(b["left"], min(b["left"] + b["width"] - 1, px))
    py = max(b["top"], min(b["top"] + b["height"] - 1, py))
    return px, py


def _failsafe_triggered() -> bool:
    """Return True if Escape is held down (emergency abort)."""
    if MAC:
        return False
    return bool(_user32().GetAsyncKeyState(0x1B) & 0x8000)


def _send_inputs(inputs: list[_INPUT]) -> None:
    if not inputs:
        return
    arr = (_INPUT * len(inputs))(*inputs)
    _user32().SendInput(len(inputs), arr, ctypes.sizeof(_INPUT))


def _mouse_input(flags: int, data: int = 0) -> _INPUT:
    inp = _INPUT()
    inp.type = INPUT_MOUSE
    inp.union.mi = _MOUSEINPUT(0, 0, wt.DWORD(data & 0xFFFFFFFF), flags, 0, None)
    return inp


def _key_input(vk: int = 0, scan: int = 0, flags: int = 0) -> _INPUT:
    inp = _INPUT()
    inp.type = INPUT_KEYBOARD
    inp.union.ki = _KEYBDINPUT(vk, scan, flags, 0, None)
    return inp


def draw_coordinate_grid(img):
    """Return a copy of PIL Image with a subtle 0..1000 normalized coordinate grid."""
    from PIL import ImageDraw

    out = img.copy().convert("RGBA")
    overlay = out.copy()
    overlay.putalpha(0)
    draw = ImageDraw.Draw(overlay)
    w, h = out.size
    for step in range(100, 1000, 100):
        gx = int(round(step / 1000.0 * w))
        gy = int(round(step / 1000.0 * h))
        draw.line([(gx, 0), (gx, h)], fill=(182, 255, 0, 95), width=1)
        draw.line([(0, gy), (w, gy)], fill=(182, 255, 0, 95), width=1)
        draw.rectangle([gx + 2, 2, gx + 30, 16], fill=(14, 15, 18, 185))
        draw.text((gx + 4, 3), str(step), fill=(182, 255, 0, 235))
        draw.rectangle([2, gy + 2, 30, gy + 16], fill=(14, 15, 18, 185))
        draw.text((4, gy + 3), str(step), fill=(182, 255, 0, 235))
    from PIL import Image
    return Image.alpha_composite(out, overlay).convert("RGB")


def mouse_action(
    action: str,
    x: int | None = None,
    y: int | None = None,
    to_x: int | None = None,
    to_y: int | None = None,
    scroll_amount: int = 0,
    normalized: bool = False,
) -> str:
    """Control the mouse cursor, clicks, dragging, and scrolling."""
    if MAC:
        return t("Mouse GUI control is currently Windows-only.", "Hiiren GUI-ohjaus toimii toistaiseksi vain Windowsissa.")
    act = (action or "").strip().lower()
    if _failsafe_triggered():
        return t("Aborted: Escape key is held down.", "Keskeytetty: Esc-näppäin on pohjassa.")

    u32 = _user32()
    if act == "position":
        pt = wt.POINT()
        u32.GetCursorPos(ctypes.byref(pt))
        b = screen_bounds()
        return f"Cursor at ({pt.x}, {pt.y}) on {b['primary_width']}x{b['primary_height']}."

    if act in ("move", "click", "double_click", "right_click", "middle_click", "down", "up"):
        px, py = _resolve_coords(x, y, normalized)
        if x is not None and y is not None:
            u32.SetCursorPos(px, py)
            time.sleep(0.02)
        if act == "move":
            return t(f"Moved mouse to ({px}, {py}).", f"Hiiri siirretty kohtaan ({px}, {py}).")
        if act == "click":
            _send_inputs([_mouse_input(MOUSEEVENTF_LEFTDOWN), _mouse_input(MOUSEEVENTF_LEFTUP)])
            return t(f"Clicked at ({px}, {py}).", f"Klikattu kohdassa ({px}, {py}).")
        if act == "double_click":
            _send_inputs([
                _mouse_input(MOUSEEVENTF_LEFTDOWN), _mouse_input(MOUSEEVENTF_LEFTUP),
                _mouse_input(MOUSEEVENTF_LEFTDOWN), _mouse_input(MOUSEEVENTF_LEFTUP),
            ])
            return t(f"Double-clicked at ({px}, {py}).", f"Kaksoisklikattu kohdassa ({px}, {py}).")
        if act == "right_click":
            _send_inputs([_mouse_input(MOUSEEVENTF_RIGHTDOWN), _mouse_input(MOUSEEVENTF_RIGHTUP)])
            return t(f"Right-clicked at ({px}, {py}).", f"Oikeaklikattu kohdassa ({px}, {py}).")
        if act == "middle_click":
            _send_inputs([_mouse_input(MOUSEEVENTF_MIDDLEDOWN), _mouse_input(MOUSEEVENTF_MIDDLEUP)])
            return t(f"Middle-clicked at ({px}, {py}).", f"Keskiklikattu kohdassa ({px}, {py}).")
        if act == "down":
            _send_inputs([_mouse_input(MOUSEEVENTF_LEFTDOWN)])
            return t(f"Mouse button down at ({px}, {py}).", f"Hiiren painike pohjassa kohdassa ({px}, {py}).")
        _send_inputs([_mouse_input(MOUSEEVENTF_LEFTUP)])
        return t(f"Mouse button released at ({px}, {py}).", f"Hiiren painike vapautettu kohdassa ({px}, {py}).")

    if act == "drag":
        if to_x is None or to_y is None:
            return t("drag requires to_x and to_y.", "Vetäminen vaatii to_x- ja to_y-koordinaatit.")
        sx, sy = _resolve_coords(x, y, normalized)
        ex, ey = _resolve_coords(to_x, to_y, normalized)
        u32.SetCursorPos(sx, sy)
        time.sleep(0.03)
        _send_inputs([_mouse_input(MOUSEEVENTF_LEFTDOWN)])
        steps = 12
        for i in range(1, steps + 1):
            if _failsafe_triggered():
                _send_inputs([_mouse_input(MOUSEEVENTF_LEFTUP)])
                return t("Drag aborted (Escape pressed).", "Veto keskeytetty (Esc painettu).")
            ix = int(round(sx + (ex - sx) * (i / steps)))
            iy = int(round(sy + (ey - sy) * (i / steps)))
            u32.SetCursorPos(ix, iy)
            time.sleep(0.012)
        _send_inputs([_mouse_input(MOUSEEVENTF_LEFTUP)])
        return t(f"Dragged from ({sx}, {sy}) to ({ex}, {ey}).", f"Vedetty kohdasta ({sx}, {sy}) kohtaan ({ex}, {ey}).")

    if act == "scroll":
        if x is not None and y is not None:
            px, py = _resolve_coords(x, y, normalized)
            u32.SetCursorPos(px, py)
            time.sleep(0.02)
        notches = int(scroll_amount) if scroll_amount else -3
        _send_inputs([_mouse_input(MOUSEEVENTF_WHEEL, notches * WHEEL_DELTA)])
        return t(f"Scrolled {notches} notches.", f"Vieritetty {notches} askelta.")

    return t(f"Unknown mouse action: {action}", f"Tuntematon hiiritoiminto: {action}")


def _resolve_vk(token: str) -> int | None:
    tok = token.strip().lower()
    if not tok:
        return None
    if tok in VK_MAP:
        return VK_MAP[tok]
    if len(tok) == 1:
        ch = tok.upper()
        if ("A" <= ch <= "Z") or ("0" <= ch <= "9"):
            return ord(ch)
        if not MAC:
            vk = _user32().VkKeyScanW(ord(token)) & 0xFF
            if vk != 0xFF:
                return vk
    return None


def keyboard_action(action: str, text: str = "", keys: str = "") -> str:
    """Type Unicode text or press keys/hotkeys (e.g. 'ctrl+c', 'enter', 'alt+tab')."""
    if MAC:
        return t("Keyboard GUI control is currently Windows-only.", "Näppäimistön GUI-ohjaus toimii toistaiseksi vain Windowsissa.")
    if _failsafe_triggered():
        return t("Aborted: Escape key is held down.", "Keskeytetty: Esc-näppäin on pohjassa.")

    act = (action or "").strip().lower()
    if act == "type":
        if not text:
            return t("No text provided to type.", "Ei kirjoitettavaa tekstiä.")
        events: list[_INPUT] = []
        for ch in text:
            if ch == "\n":
                events.append(_key_input(vk=0x0D))
                events.append(_key_input(vk=0x0D, flags=KEYEVENTF_KEYUP))
            elif ch == "\t":
                events.append(_key_input(vk=0x09))
                events.append(_key_input(vk=0x09, flags=KEYEVENTF_KEYUP))
            else:
                code = ord(ch)
                events.append(_key_input(scan=code, flags=KEYEVENTF_UNICODE))
                events.append(_key_input(scan=code, flags=KEYEVENTF_UNICODE | KEYEVENTF_KEYUP))
        _send_inputs(events)
        return t(f"Typed {len(text)} characters.", f"Kirjoitettu {len(text)} merkkiä.")

    if act in ("press", "hotkey", "down", "up"):
        parts = [p.strip() for p in (keys or "").split("+") if p.strip()]
        if not parts:
            return t("No keys specified.", "Näppäimiä ei annettu.")
        vks: list[int] = []
        for p in parts:
            vk = _resolve_vk(p)
            if vk is None:
                return t(f"Unknown key: {p}", f"Tuntematon näppäin: {p}")
            vks.append(vk)

        if act == "down":
            _send_inputs([_key_input(vk=vk, flags=KEYEVENTF_EXTENDEDKEY if vk in _EXTENDED_VKS else 0) for vk in vks])
            return t(f"Held {keys}.", f"Näppäin pohjassa: {keys}.")
        if act == "up":
            _send_inputs([_key_input(vk=vk, flags=KEYEVENTF_KEYUP | (KEYEVENTF_EXTENDEDKEY if vk in _EXTENDED_VKS else 0)) for vk in reversed(vks)])
            return t(f"Released {keys}.", f"Näppäin vapautettu: {keys}.")

        events = []
        for vk in vks:
            ext = KEYEVENTF_EXTENDEDKEY if vk in _EXTENDED_VKS else 0
            events.append(_key_input(vk=vk, flags=ext))
        for vk in reversed(vks):
            ext = KEYEVENTF_EXTENDEDKEY if vk in _EXTENDED_VKS else 0
            events.append(_key_input(vk=vk, flags=ext | KEYEVENTF_KEYUP))
        _send_inputs(events)
        return t(f"Pressed {keys}.", f"Painettu: {keys}.")

    return t(f"Unknown keyboard action: {action}", f"Tuntematon näppäimistötoiminto: {action}")


def _list_windows() -> list[tuple[int, str]]:
    """Return [(hwnd, title), ...] for visible top-level windows with non-empty titles."""
    u32 = _user32()
    results: list[tuple[int, str]] = []
    enum_proc = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)

    def _cb(hwnd, _lparam):
        if not u32.IsWindowVisible(hwnd):
            return True
        length = u32.GetWindowTextLengthW(hwnd)
        if length <= 0:
            return True
        buf = ctypes.create_unicode_buffer(length + 1)
        u32.GetWindowTextW(hwnd, buf, length + 1)
        title = buf.value.strip()
        if title:
            results.append((int(hwnd), title))
        return True

    u32.EnumWindows(enum_proc(_cb), 0)
    return results


def _find_window(title_query: str) -> tuple[int, str] | None:
    q = (title_query or "").strip().lower()
    if not q:
        return None
    windows = _list_windows()
    for hwnd, name in windows:
        if name.lower() == q:
            return hwnd, name
    for hwnd, name in windows:
        if q in name.lower():
            return hwnd, name
    return None


def _focus_hwnd(hwnd: int) -> None:
    u32 = _user32()
    k32 = ctypes.windll.kernel32
    if u32.IsIconic(hwnd):
        u32.ShowWindow(hwnd, SW_RESTORE)
    fg = u32.GetForegroundWindow()
    if fg and fg != hwnd:
        fg_tid = u32.GetWindowThreadProcessId(fg, None)
        cur_tid = k32.GetCurrentThreadId()
        attached = False
        if fg_tid and fg_tid != cur_tid:
            attached = bool(u32.AttachThreadInput(cur_tid, fg_tid, True))
        u32.BringWindowToTop(hwnd)
        u32.SetForegroundWindow(hwnd)
        if attached:
            u32.AttachThreadInput(cur_tid, fg_tid, False)
    else:
        u32.SetForegroundWindow(hwnd)


def window_action(action: str, title: str = "") -> str:
    """List, inspect, focus, minimize, maximize, or restore desktop windows."""
    if MAC:
        return t("Window control is currently Windows-only.", "Ikkunanhallinta toimii toistaiseksi vain Windowsissa.")
    u32 = _user32()
    act = (action or "").strip().lower()

    if act == "active":
        fg = u32.GetForegroundWindow()
        length = u32.GetWindowTextLengthW(fg) if fg else 0
        fg_title = ""
        if length > 0:
            buf = ctypes.create_unicode_buffer(length + 1)
            u32.GetWindowTextW(fg, buf, length + 1)
            fg_title = buf.value.strip()
        b = screen_bounds()
        return f"Active window: '{fg_title or '(none)'}' | Primary screen: {b['primary_width']}x{b['primary_height']}."

    if act == "list":
        fg = u32.GetForegroundWindow()
        wins = _list_windows()[:30]
        if not wins:
            return t("No visible windows found.", "Näkyviä ikkunoita ei löytynyt.")
        lines = [f"{'* ' if h == fg else '  '}{name}" for h, name in wins]
        return "\n".join(lines)

    if act in ("focus", "minimize", "maximize", "restore"):
        if title:
            match = _find_window(title)
            if not match:
                return t(f"No window matching '{title}' found.", f"Ikkunaa '{title}' ei löytynyt.")
            hwnd, matched_title = match
        else:
            hwnd = u32.GetForegroundWindow()
            matched_title = "active window"
            if not hwnd:
                return t("No active window.", "Ei aktiivista ikkunaa.")

        if act == "focus":
            _focus_hwnd(hwnd)
            return t(f"Focused '{matched_title}'.", f"Aktivoitu '{matched_title}'.")
        sw = {"minimize": SW_MINIMIZE, "maximize": SW_MAXIMIZE, "restore": SW_RESTORE}[act]
        u32.ShowWindow(hwnd, sw)
        return t(f"{act.capitalize()}d '{matched_title}'.", f"Ikkuna '{matched_title}' käsitelty ({act}).")

    return t(f"Unknown window action: {action}", f"Tuntematon ikkunatoiminto: {action}")
