# theme.py - Orbi's look (Android Tactile Nocturne aesthetic + 100% standalone fallback).
# Works both inside AHK/ (with shared/ui_theme.py) and standalone (e.g. downloaded zip / Orbi.exe).
import os
import sys


def _find_shared() -> bool:
    """Walk up from this file to see if AHK/shared/ui_theme.py exists nearby."""
    d = os.path.dirname(os.path.abspath(__file__))
    for _ in range(6):
        d = os.path.dirname(d)
        s = os.path.join(d, "shared")
        if os.path.exists(os.path.join(s, "ui_theme.py")) or os.path.exists(os.path.join(s, "ui_theme.pyc")):
            if s not in sys.path:
                sys.path.insert(0, s)
            return True
    return False


# ---------------------------------------------------------------- standalone defaults (Tactile Nocturne)
BG = "#0A0B0E"
CARD = "#12141A"
CARD_HI = "#191C24"
CARD_HIGHEST = "#222631"
BORDER = "#2B3140"
BORDER_SUBTLE = "#1E222D"
TEXT = "#F1F3F7"
MUTED = "#969EAE"
DIM = "#646C7C"
LIME = "#B8FF00"
LIME_DIM = "#8CC700"
LIME_CONTAINER = "#1D2808"
AMBER = "#FFB020"
AMBER_CONTAINER = "#2B2009"
BLUE = "#38BDF8"
CYAN = "#38BDF8"
CYAN_CONTAINER = "#0B2230"
RED = "#FF5A6E"
RED_CONTAINER = "#2C1218"


def font(size: int = 12, weight: int = 400):
    from PySide6.QtGui import QFont
    fam = "SF Pro Text" if sys.platform == "darwin" else "Segoe UI Variable Text"
    f = QFont(fam, int(size))
    if weight >= 800:
        f.setWeight(QFont.ExtraBold)
    elif weight >= 700:
        f.setWeight(QFont.Bold)
    elif weight >= 600:
        f.setWeight(QFont.DemiBold)
    elif weight >= 500:
        f.setWeight(QFont.Medium)
    else:
        f.setWeight(QFont.Normal)
    return f


def qc(color: str, alpha: int = 255):
    from PySide6.QtGui import QColor
    c = QColor(color)
    if alpha != 255:
        c.setAlpha(max(0, min(255, int(alpha))))
    return c


def _standalone_dark_title_bar(widget) -> None:
    """Apply native Windows 10/11 dark title bar via DWM when shared/window_tools.py is absent."""
    if sys.platform != "win32" or widget is None:
        return
    try:
        import ctypes
        hwnd = int(widget.winId())
        val = ctypes.c_int(1)
        dwmapi = ctypes.windll.dwmapi
        # DWMWA_USE_IMMERSIVE_DARK_MODE: 20 (Win11 / Win10 2004+), fallback 19 (older Win10)
        if dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(val), ctypes.sizeof(val)) != 0:
            dwmapi.DwmSetWindowAttribute(hwnd, 19, ctypes.byref(val), ctypes.sizeof(val))
    except Exception:
        pass


def _standalone_app_badge(app: str, size: int = 22):
    from PySide6.QtCore import Qt
    from PySide6.QtGui import QColor, QPainter, QPen, QPixmap, QRadialGradient
    from PySide6.QtWidgets import QLabel
    lbl = QLabel()
    lbl.setFixedSize(size, size)
    lbl.setAlignment(Qt.AlignCenter)
    lbl.setStyleSheet("background: transparent; border: none;")
    pm = QPixmap(size * 2, size * 2)
    pm.fill(Qt.transparent)
    p = QPainter(pm)
    p.setRenderHint(QPainter.Antialiasing)
    c = float(size)
    r = size * 0.72
    p.setPen(QPen(QColor(LIME), max(2.0, size * 0.14)))
    p.setBrush(Qt.NoBrush)
    p.drawEllipse(int(c - r), int(c - r), int(r * 2), int(r * 2))
    grad = QRadialGradient(c - r * 0.15, c - r * 0.15, r * 0.65)
    grad.setColorAt(0.0, QColor(255, 255, 255, 240))
    grad.setColorAt(0.55, QColor(184, 255, 0, 235))
    grad.setColorAt(1.0, QColor(184, 255, 0, 110))
    p.setPen(Qt.NoPen)
    p.setBrush(grad)
    cr = r * 0.56
    p.drawEllipse(int(c - cr), int(c - cr), int(cr * 2), int(cr * 2))
    p.end()
    lbl.setPixmap(pm.scaled(size, size, Qt.KeepAspectRatio, Qt.SmoothTransformation))
    return lbl


def icon_button(name: str, size: int = 24):
    from PySide6.QtCore import Qt
    from PySide6.QtWidgets import QPushButton
    glyphs = {
        "settings": "⚙",
        "chats": "↺",
        "history": "↺",
        "usage": "📊",
        "home": "☀",
        "close": "✕",
        "add": "+",
    }
    btn = QPushButton(glyphs.get(str(name).lower(), "⚙"))
    btn.setObjectName("icon")
    btn.setCursor(Qt.PointingHandCursor)
    btn.setFixedSize(max(28, size + 6), max(28, size + 6))
    return btn


BASE_STYLE = f"""
QWidget {{ background: {BG}; color: {TEXT}; font-family: 'Segoe UI Variable Text', 'Segoe UI'; font-size: 13px; }}
QDialog {{ background: {BG}; color: {TEXT}; }}
QLabel {{ background: transparent; color: {TEXT}; }}
QFrame#card {{ background: {CARD}; border: 1px solid {BORDER_SUBTLE}; border-radius: 16px; }}
QPushButton {{ background: {CARD_HI}; color: {TEXT}; border: 1px solid {BORDER}; border-radius: 10px;
               padding: 6px 12px; font-weight: 600; }}
QPushButton:hover {{ background: {CARD_HIGHEST}; border-color: #3A4256; }}
QPushButton#primary {{ background: {LIME}; color: #0A0B0E; border: none; border-radius: 12px; font-weight: 800; }}
QPushButton#primary:hover {{ background: #C8FF38; }}
QPushButton#danger {{ background: {RED_CONTAINER}; color: {RED}; border: 1px solid rgba(255, 90, 110, 0.45);
                      border-radius: 10px; font-weight: 700; }}
QPushButton#danger:hover {{ background: #3D1720; border-color: {RED}; color: #FFFFFF; }}
QLineEdit, QComboBox {{ background: {CARD}; color: {TEXT}; border: 1px solid {BORDER}; border-radius: 10px;
                        padding: 6px 10px; }}
QLineEdit:focus, QComboBox:focus {{ border-color: {LIME}; }}
QMenu {{ background: {CARD}; color: {TEXT}; border: 1px solid {BORDER}; border-radius: 12px; padding: 5px; }}
QMenu::item {{ padding: 7px 20px; border-radius: 8px; }}
QMenu::item:selected {{ background: {LIME_CONTAINER}; color: {LIME}; }}
QToolTip {{ background: {CARD_HI}; color: {TEXT}; border: 1px solid {BORDER}; border-radius: 8px; padding: 5px 8px; }}
"""
_shared_app_badge = _standalone_app_badge
_dark_title_bar = _standalone_dark_title_bar

if _find_shared():
    try:
        from ui_theme import *            # noqa: E402,F401,F403  colours, font(), qc(), STYLE ...
        from ui_theme import STYLE as BASE_STYLE, app_badge as _shared_app_badge   # noqa: E402
    except Exception:
        pass
    try:
        from window_tools import dark_title_bar as _dark_title_bar   # noqa: E402
    except Exception:
        _dark_title_bar = _standalone_dark_title_bar

EMBEDDING = []      # non-empty while ui_side_panel builds a page: no own title bar (no native window) then


def dark_title_bar(widget):
    if EMBEDDING:
        return
    _dark_title_bar(widget)


def app_badge(app, size=22):
    """Use Orbi's glowing icon.ico inside Orbi headers instead of the old purple letter badge."""
    if app in ("orbi", "jarvis"):
        ico = os.path.join(os.path.dirname(os.path.abspath(__file__)), "icon.ico")
        if os.path.exists(ico):
            from PySide6.QtCore import Qt
            from PySide6.QtGui import QIcon
            from PySide6.QtWidgets import QLabel
            lbl = QLabel()
            lbl.setFixedSize(size, size)
            lbl.setAlignment(Qt.AlignCenter)
            lbl.setStyleSheet("background: transparent; border: none;")
            pm = QIcon(ico).pixmap(size * 2, size * 2)
            lbl.setPixmap(pm.scaled(size, size, Qt.KeepAspectRatio, Qt.SmoothTransformation))
            return lbl
    return _shared_app_badge(app, size)


# ---------------------------------------------------------------- look: Classic / Modern
LOOKS = ("modern", "classic")


def _read_look():
    v = os.environ.get("ORBI_LOOK", "").strip().lower()
    if v in LOOKS:
        return v
    try:
        import json
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "config.json"), encoding="utf-8") as f:
            v = str(json.load(f).get("look", "modern")).lower()
    except Exception:
        v = "modern"
    return v if v in LOOKS else "modern"


LOOK = _read_look()


def modern() -> bool:
    return LOOK == "modern"


_CLASSIC = {"BG": BG, "CARD": CARD, "CARD_HI": CARD_HI, "BORDER": BORDER, "TEXT": TEXT, "MUTED": MUTED}
if modern():
    # Exact Android Orbi Tactile Nocturne Palette (Color.kt / Theme.kt)
    BG = "#0A0B0E"
    CARD = "#12141A"
    CARD_HI = "#191C24"
    CARD_HIGHEST = "#222631"
    BORDER = "#2B3140"
    BORDER_SUBTLE = "#1E222D"
    TEXT = "#F1F3F7"
    MUTED = "#969EAE"
    DIM = "#646C7C"
    LIME = "#B8FF00"
    AMBER = "#FFB020"
    BLUE = "#38BDF8"
    CYAN = "#38BDF8"
    RED = "#FF5A6E"
    for _k in ("BG", "CARD", "CARD_HI", "BORDER", "TEXT", "MUTED"):
        BASE_STYLE = BASE_STYLE.replace(_CLASSIC[_k], globals()[_k])

SURFACE = "#12141A" if modern() else "#18191d"

STYLE = BASE_STYLE + f"""
QWidget {{ font-family: 'Segoe UI Variable Text', 'Segoe UI'; }}
QFrame#card QWidget#chatInner, QFrame#card QWidget#qt_scrollarea_vcontainer {{ background: transparent; }}
QPushButton {{ padding: 5px 10px; font-size: 12px; }}
QPushButton#primary {{ font-size: 13px; padding: 8px 16px; }}
QPushButton#danger {{ padding: 8px 16px; }}
QPushButton#icon {{ padding: 5px 9px; }}
QLineEdit {{ padding: 7px 10px; font-size: 14px; font-weight: 400; }}
QPlainTextEdit {{ background: {CARD}; color: {TEXT}; border: 1px solid {BORDER}; border-radius: 20px;
                  padding: 8px 14px; font-size: 14px; selection-background-color: {LIME}; selection-color: #0A0B0E; }}
QPlainTextEdit:focus {{ border-color: {LIME}; }}
QScrollArea {{ background: transparent; border: none; }}
QScrollBar:vertical {{ background: transparent; width: 6px; margin: 6px 1px 6px 0; border: none; }}
QScrollBar::handle:vertical {{ background: #2B3140; border-radius: 3px; min-height: 28px; }}
QScrollBar::handle:vertical:hover {{ background: #3E465B; }}
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0px; border: none; }}
QScrollBar::add-page:vertical, QScrollBar::sub-page:vertical {{ background: transparent; }}
QMenu::item {{ padding: 7px 22px 7px 26px; }}
QPushButton#modelBtn {{ background: {CARD_HI}; border: 1px solid rgba(184, 255, 0, 0.35); border-radius: 14px;
                        padding: 0 12px; min-height: 30px; max-height: 30px; font-size: 12px; font-weight: 700; }}
QPushButton#modelBtn:hover {{ background: #222631; border-color: {LIME}; }}
QPushButton#costChip {{ background: {CARD}; border: 1px solid {BORDER_SUBTLE}; border-radius: 14px;
                        padding: 0 11px; min-height: 30px; max-height: 30px; font-size: 11px; font-weight: 600; color: {MUTED}; }}
QPushButton#costChip:hover {{ border-color: {BORDER}; color: {TEXT}; background: {CARD_HI}; }}
QFrame#topBarGroup {{ background: transparent; border: none; }}
QFrame#topBarGroup QPushButton {{ background: transparent; border: none; border-radius: 10px;
                                  padding: 0 8px; min-height: 28px; max-height: 28px;
                                  font-size: 11px; font-weight: 600; color: {MUTED}; }}
QFrame#topBarGroup QPushButton:hover {{ background: {CARD_HI}; color: {TEXT}; }}
QFrame#topBarGroup QPushButton#talkKey {{ background: {CARD_HI}; border: 1px solid {BORDER};
                                          border-radius: 8px; padding: 0 8px; font-size: 10px;
                                          font-weight: 700; color: {TEXT}; }}
QFrame#topBarGroup QPushButton#talkKey:hover {{ border-color: {LIME}; color: {LIME}; }}
QFrame#stepsPill {{ background: {CARD}; border: 1px solid {BORDER_SUBTLE}; border-radius: 14px; }}
QFrame#stepsPill[running="true"] {{ border-color: rgba(255, 176, 32, 0.45); background: {AMBER_CONTAINER}; }}
QFrame#stepsPill QPushButton {{ background: transparent; border: none; padding: 3px 10px;
                                font-size: 11px; font-weight: 700; color: {MUTED}; min-height: 20px; }}
QFrame#stepsPill QPushButton:hover {{ color: {TEXT}; }}
QFrame#stepsPill QPushButton#stepsPopBtn {{ padding: 3px 8px; border-left: 1px solid {BORDER_SUBTLE};
                                            border-top-left-radius: 0; border-bottom-left-radius: 0;
                                            border-top-right-radius: 13px; border-bottom-right-radius: 13px; }}
QFrame#stepsPill QPushButton#stepsPopBtn:hover {{ background: {CARD_HI}; color: {LIME}; }}
QFrame#activityCard {{ background: {CARD}; border: 1px solid {BORDER_SUBTLE}; border-radius: 14px; }}
QFrame#stepRow {{ background: transparent; border-radius: 8px; }}
QFrame#stepRow:hover {{ background: {CARD_HI}; }}
QFrame#stepPopupCard {{ background: {CARD}; border: 1px solid {BORDER_SUBTLE}; border-radius: 12px; }}
QFrame#stepPopupCard:hover {{ border-color: {BORDER}; }}
QFrame#sidePanel {{ background: {SURFACE}; border: 1px solid {BORDER_SUBTLE}; border-radius: 18px; }}
QFrame#sidePanel QLabel#panelTitle {{ background: transparent; color: {TEXT}; font-size: 13px; font-weight: 700; }}
QFrame#sidePanel QPushButton#panelClose {{ background: transparent; border: none; color: {MUTED};
                                           font-size: 15px; padding: 0; min-width: 28px; max-width: 28px;
                                           min-height: 28px; max-height: 28px; border-radius: 10px; }}
QFrame#sidePanel QPushButton#panelClose:hover {{ background: {CARD_HI}; color: {TEXT}; }}
QFrame#panelHead {{ background: transparent; border: none; border-bottom: 1px solid {BORDER_SUBTLE};
                    border-top-left-radius: 18px; border-top-right-radius: 18px; }}
"""

# ORBI_VISUAL_UPGRADE_THEME
try:
    import theme_modern_patch as _orbi_tmp
    STYLE = STYLE + _orbi_tmp.EXTRA_STYLE
except Exception:
    pass
