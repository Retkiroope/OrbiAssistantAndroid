"""Orbi window parts: key helpers, the orb, the chat log and the typing box.
Split out of app.py (24 Nov) so each file stays small."""
import ctypes
import math
import sys
import time

from PySide6.QtCore import QPointF, QRectF, Qt, QTimer
from PySide6.QtGui import (QColor, QConicalGradient, QCursor, QFontMetrics, QPainter, QPen, QRadialGradient,
                           QTextCharFormat, QTextCursor)
from PySide6.QtWidgets import (QApplication, QDialog, QFrame, QHBoxLayout, QLabel, QMenu, QPlainTextEdit,
                               QPushButton, QScrollArea, QSizePolicy, QTextEdit, QVBoxLayout, QWidget)

from lang import t
import core
import thinking
import words
from theme import BG, CARD, CARD_HI, BORDER, MUTED, TEXT, LIME, AMBER, RED, BLUE, STYLE, app_badge, dark_title_bar, font, qc
import theme


def fit_to_window(dlg, win) -> None:
    """Popups (Settings, Usage, Chats) open at the same height and top as the Orbi window, centred over it
    (user, 24 Nov). Does nothing if Orbi is hidden / minimized."""
    try:
        if win is None or not win.isVisible() or win.isMinimized():
            return
        frame, inner = win.frameGeometry(), win.geometry()
        scr = win.screen().availableGeometry()
        w = min(scr.width() - 32, max(dlg.minimumWidth(), dlg.width()))
        h = min(scr.height() - 32, inner.height())
        dlg.resize(w, h)
        x = max(scr.left(), min(frame.center().x() - w // 2, scr.right() - w))
        y = max(scr.top(), min(frame.top(), scr.bottom() - h))
        dlg.move(x, y)
    except Exception as e:
        print(f"  (couldn't size the popup: {e})")


# ---------------------------------------------------------------- keys
MAC = sys.platform == "darwin"          # The shared Orbi on a Mac: keys read with Quartz (mac_keys.py)
user32 = None if MAC else ctypes.windll.user32
SKIP_CAPTURE = {0x01, 0x02, 0x10, 0x11, 0x12, 0x1B}   # left/right click, generic shift/ctrl/alt, Esc
NAMES = {0x04: "Middle Click", 0x05: "Mouse 4", 0x06: "Mouse 5", 0x08: "Backspace", 0x09: "Tab",
         0x0D: "Enter", 0x13: "Pause", 0x14: "Caps Lock", 0x20: "Space", 0x21: "Page Up", 0x22: "Page Down",
         0x23: "End", 0x24: "Home", 0x2D: "Insert", 0x2E: "Delete", 0x91: "Scroll Lock",
         0xA0: "Left Shift", 0xA1: "Right Shift", 0xA2: "Left Ctrl", 0xA3: "Right Ctrl",
         0xA4: "Left Alt", 0xA5: "Right Alt", 0xC0: "§ key", 0xDC: "\\ key", 0xDE: "' key"}


if MAC:
    import mac_keys
    NAMES.update(mac_keys.NAMES)


def key_name(vk: int) -> str:
    if vk in NAMES:
        return NAMES[vk]
    if 0x70 <= vk <= 0x87:
        return f"F{vk - 0x6F}"
    if 0x30 <= vk <= 0x5A:
        return chr(vk)
    if 0x60 <= vk <= 0x69:
        return f"Numpad {vk - 0x60}"
    return f"Key {vk}"


def key_down(vk: int) -> bool:
    if MAC:
        return mac_keys.down(vk)
    return bool(user32.GetAsyncKeyState(vk) & 0x8000)


TOOL_STATUS = {"look_at_screen": ("Looking at your screen...", "Katson näyttöäsi..."), "open_app": ("Opening...", "Avaan..."),
               "system_status": ("Checking your PC...", "Tarkistan konetta..."), "run_ahk_script": ("Running script...", "Ajan skriptiä..."),
               "web_search": ("Searching the web...", "Haen netistä..."),
               "read_file": ("Reading your files...", "Luen tiedostoja..."), "edit_file": ("Editing your app...", "Muokkaan sovellusta...")}


# ---------------------------------------------------------------- orb
ORB_SIZE = 180          # drawn for 230 px and scaled down, so the chat gets more room
STATE_COLORS = {"idle": LIME, "listening": LIME, "thinking": AMBER, "speaking": BLUE, "error": RED}


class Orb(QWidget):
    """Spinning Orbi ring icon. Hold the mouse on it to talk; glows bright once background startup finishes."""

    ACTIVE_MS = 16      # 60 fps: listening, thinking, speaking and the ready flash
    IDLE_MS = 33        # 30 fps while idle: the slow ambient spin looks the same for half the CPU

    def __init__(self, level_fn, on_press, on_release):
        super().__init__()
        self.setFixedSize(ORB_SIZE, ORB_SIZE)
        self.setCursor(Qt.PointingHandCursor)
        self.setToolTip(t("Hold to talk", "Pidä pohjassa ja puhu"))
        self.level_fn, self.on_press, self.on_release = level_fn, on_press, on_release
        self.state = "idle"
        self.t = 0.0
        self.level = 0.0
        self.spin = 0.0
        self.loaded = False
        self._ready_flash = 0.0
        self._last_tick = time.perf_counter()
        self.color = QColor(LIME)
        self.timer = QTimer(self, timeout=self._tick)
        self.timer.start(self.ACTIVE_MS)

    def set_state(self, state):
        self.state = state

    def set_loaded(self, loaded: bool = True):
        if loaded and not self.loaded:
            self._ready_flash = 1.0
        self.loaded = loaded
        self.update()

    def _tick(self):
        now = time.perf_counter()
        dt = min(0.1, now - self._last_tick)      # real frame time (the idle timer runs at 30 fps)
        self._last_tick = now
        self.t += dt
        if self._ready_flash > 0.0:
            self._ready_flash = max(0.0, self._ready_flash - dt * 0.85)
        target = self.level_fn() if self.state == "listening" else 0.0
        self.level += (target - self.level) * (1.0 - math.exp(-dt / 0.038))   # same smoothing at 30 and 60 fps
        speed = {"idle": 38 if self.loaded else 18, "listening": 110, "thinking": 280, "speaking": 145, "error": 12}[self.state]
        self.spin = (self.spin + speed * dt) % 360
        # smooth colour change
        tgt = QColor(STATE_COLORS[self.state])
        c = self.color
        k = 1.0 - math.exp(-dt / 0.125)
        self.color = QColor(int(c.red() + (tgt.red() - c.red()) * k), int(c.green() + (tgt.green() - c.green()) * k),
                            int(c.blue() + (tgt.blue() - c.blue()) * k))
        self.update()
        want = self.ACTIVE_MS if self.state != "idle" or self._ready_flash > 0.0 else self.IDLE_MS
        if self.timer.interval() != want:
            self.timer.setInterval(want)

    def mousePressEvent(self, e):
        if e.button() == Qt.LeftButton:
            self.on_press()

    def mouseReleaseEvent(self, e):
        if e.button() == Qt.LeftButton:
            self.on_release()

    def paintEvent(self, _):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        p.scale(self.width() / 230, self.height() / 230)
        cx, cy = 115.0, 115.0
        col = self.color
        r = 62.0
        flash = self._ready_flash
        if self.state == "idle":
            pulse = 0.03 * math.sin(self.t * 1.8) + flash * 0.08
            bright = (0.85 if self.loaded else 0.38) + flash * 0.35
        elif self.state == "listening":
            pulse = 0.04 + self.level * 0.22
            bright = 1.05
        elif self.state == "thinking":
            pulse = 0.03 * math.sin(self.t * 6.0)
            bright = 0.98
        elif self.state == "speaking":
            pulse = 0.05 + 0.09 * abs(math.sin(self.t * 7.5)) * abs(math.sin(self.t * 2.3 + 1))
            bright = 1.05
        else:
            pulse, bright = 0.0, 0.85

        def c(alpha, boost=0):
            return QColor(
                min(255, col.red() + boost),
                min(255, col.green() + boost),
                min(255, col.blue() + boost),
                int(max(0, min(255, alpha * bright))),
            )

        rr_main = r * (1.0 + pulse)

        # Ambient outer glow (brightens noticeably once all startup tasks are loaded)
        halo_r = rr_main * (1.78 + flash * 0.25)
        g = QRadialGradient(QPointF(cx, cy), halo_r)
        g.setColorAt(0.0, c(18))
        g.setColorAt(0.45, c(75 if self.loaded else 35))
        g.setColorAt(0.72, c(45 if self.loaded else 18))
        g.setColorAt(1.0, c(0))
        p.setPen(Qt.NoPen)
        p.setBrush(g)
        p.drawEllipse(QPointF(cx, cy), halo_r, halo_r)

        # Listening ripple / ready flash wave
        if self.state == "listening":
            rip = rr_main + 18 + self.level * 24
            p.setBrush(Qt.NoBrush)
            p.setPen(QPen(c(70 + self.level * 150), 2.5))
            p.drawEllipse(QPointF(cx, cy), rip, rip)
        elif flash > 0.01:
            rip = rr_main + 10 + (1.0 - flash) * 34
            p.setBrush(Qt.NoBrush)
            p.setPen(QPen(c(190 * flash, boost=60), 3.0))
            p.drawEllipse(QPointF(cx, cy), rip, rip)

        # Dark interior disc (matches the Orbi desktop ring icon look)
        p.setPen(Qt.NoPen)
        p.setBrush(QColor(13, 15, 19, 210))
        p.drawEllipse(QPointF(cx, cy), rr_main - 9, rr_main - 9)

        # Main Orbi ring with smooth spinning conical highlight sweep
        ring_w = 17.5
        cg = QConicalGradient(QPointF(cx, cy), -self.spin)
        cg.setColorAt(0.00, c(255, boost=85))
        cg.setColorAt(0.14, c(245, boost=25))
        cg.setColorAt(0.45, c(165))
        cg.setColorAt(0.75, c(120))
        cg.setColorAt(0.92, c(215, boost=20))
        cg.setColorAt(1.00, c(255, boost=85))
        p.setBrush(Qt.NoBrush)
        p.setPen(QPen(cg, ring_w, Qt.SolidLine, Qt.RoundCap))
        p.drawEllipse(QPointF(cx, cy), rr_main, rr_main)

        # Subtle crisp inner rim & orbiting outer accent arc
        p.setPen(QPen(c(110, boost=40), 1.5))
        p.drawEllipse(QPointF(cx, cy), rr_main - ring_w * 0.5, rr_main - ring_w * 0.5)
        orbit_r = rr_main + 17
        orect = QRectF(cx - orbit_r, cy - orbit_r, orbit_r * 2, orbit_r * 2)
        p.setPen(QPen(c(150, boost=40), 2.5, Qt.SolidLine, Qt.RoundCap))
        p.drawArc(orect, int(self.spin * 16), int(65 * 16))
        p.setPen(QPen(c(80), 1.8, Qt.SolidLine, Qt.RoundCap))
        p.drawArc(orect, int((self.spin + 180) * 16), int(45 * 16))


# ---------------------------------------------------------------- chat
def _soft_wrap(text: str) -> str:
    """Allow Qt word-wrap to break inside long paths / flags so labels never clip off-screen."""
    for ch in ("\\", "/", "=", ","):
        text = text.replace(ch, ch + "\u200b")
    return text


def fade_in(widget, ms=260):
    """Modern look: a new chat bubble fades in. The effect is removed at the end so the text stays sharp."""
    try:
        from PySide6.QtCore import QPropertyAnimation, QEasingCurve
        from PySide6.QtWidgets import QGraphicsOpacityEffect
        eff = QGraphicsOpacityEffect(widget)
        eff.setOpacity(0.0)
        widget.setGraphicsEffect(eff)
        anim = QPropertyAnimation(eff, b"opacity", widget)
        anim.setDuration(ms)
        anim.setStartValue(0.0)
        anim.setEndValue(1.0)
        anim.setEasingCurve(QEasingCurve.OutCubic)

        def done():
            try:
                widget.setGraphicsEffect(None)
            except RuntimeError:
                pass
        anim.finished.connect(done)
        anim.start()
        widget._fade = anim
    except Exception:
        pass


class Chat(QScrollArea):
    def __init__(self):
        super().__init__()
        self.setWidgetResizable(True)
        self.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        inner = QWidget()
        inner.setObjectName("chatInner")
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(10, 10, 10, 10)
        self.lay.setSpacing(8)
        self.lay.addStretch()
        self.setWidget(inner)
        self.viewport().setStyleSheet("background: transparent;")
        if self.verticalScrollBar().parentWidget() is not None:
            self.verticalScrollBar().parentWidget().setStyleSheet("background: transparent;")
        def _orbi_smooth_range(_a, _b):  # ORBI_VISUAL_UPGRADE
            try:
                import ui_chat_upgrade
                ui_chat_upgrade.smart_auto_scroll(self)
            except Exception:
                self.verticalScrollBar().setValue(_b)
        self.verticalScrollBar().rangeChanged.connect(_orbi_smooth_range)
        self.log = None     # chats.ChatLog: user messages and AI answers are saved there
        self.bubbles = []   # (label, natural text width or None): re-fitted when the window changes size
        self._last_avail = None
        self._refit_timer = QTimer(self)
        self._refit_timer.setSingleShot(True)
        self._refit_timer.setInterval(45)
        self._refit_timer.timeout.connect(self._refit_bubbles)

    def _avail(self):
        return max(160, self.viewport().width() - 60)

    def _fit(self, lbl, longest, avail=None):
        if avail is None:
            avail = self._avail()
        if lbl.maximumWidth() != avail:
            lbl.setMaximumWidth(avail)
        if longest is not None:     # + room for the bubble's padding (Modern bubbles have more)
            target_min = min(avail, longest + (46 if theme.modern() else 30))
            if lbl.minimumWidth() != target_min:
                lbl.setMinimumWidth(target_min)

    def _refit_bubbles(self):
        if not self.widgetResizable():
            self.setWidgetResizable(True)
        avail = self._avail()
        if avail == self._last_avail:
            return
        self._last_avail = avail
        inner = self.widget()
        if inner is not None:
            inner.setUpdatesEnabled(False)
        try:
            for lbl, longest in self.bubbles:
                self._fit(lbl, longest, avail)
        finally:
            if inner is not None:
                inner.setUpdatesEnabled(True)

    def resizeEvent(self, e):
        """Narrower window: bubbles get narrower too, so no text is cut off at the right edge (user, 24 Nov).
        When the chat has many bubbles, defer re-wrapping until dragging/sliding pauses so resizing stays smooth."""
        super().resizeEvent(e)
        avail = self._avail()
        if avail == self._last_avail and self.widgetResizable():
            return
        if len(self.bubbles) > 1:
            if self.widgetResizable():
                self.setWidgetResizable(False)
            self._refit_timer.start()
        else:
            self._refit_bubbles()

    def clear(self):
        self._refit_timer.stop()
        self._last_avail = None
        if not self.widgetResizable():
            self.setWidgetResizable(True)
        self.bubbles = []
        while self.lay.count() > 1:          # keep the top stretch
            item = self.lay.takeAt(1)
            w = item.widget()
            if w:
                w.hide(); w.deleteLater()
            lay = item.layout()
            if lay:
                while lay.count():
                    w = lay.takeAt(0).widget()
                    if w:
                        w.hide(); w.deleteLater()

    def _copy_button(self, text):
        """Copy the whole answer (user's ✓, 24 Nov)."""
        b = QPushButton(t("Copy", "Kopioi"))
        b.setObjectName("copyAnswer")
        b.setCursor(Qt.PointingHandCursor)
        b.setFont(font(10, 700))
        b.setToolTip(t("Copy this answer", "Kopioi tämä vastaus"))
        b.setStyleSheet(f"QPushButton#copyAnswer {{ color: {MUTED}; background: transparent; border: none;"
                        f" padding: 0 2px; min-height: 0; }} QPushButton#copyAnswer:hover {{ color: {LIME}; }}")

        def copy():
            QApplication.clipboard().setText(text)
            b.setText(t("Copied ✓", "Kopioitu ✓"))

            def back():
                try:
                    b.setText(t("Copy", "Kopioi"))
                except RuntimeError:     # chat was cleared meanwhile
                    pass
            QTimer.singleShot(1500, back)
        b.clicked.connect(copy)
        return b

    def _thinking_section(self, think: str):
        """The AI's thinking, closed by default like in the Claude app; click to open (user, 24 Nov)."""
        steps = len([p for p in think.split("\n\n") if p.strip()])
        btn = QPushButton()
        btn.setObjectName("thinkToggle")
        btn.setCursor(Qt.PointingHandCursor)
        btn.setFont(font(10, 700))
        btn.setStyleSheet(f"QPushButton#thinkToggle {{ color: {MUTED}; background: transparent; border: none;"
                          f" padding: 0 4px; min-height: 0; text-align: left; }}"
                          f" QPushButton#thinkToggle:hover {{ color: {TEXT}; }}")
        body = QLabel(think)
        body.setWordWrap(True)
        body.setTextFormat(Qt.MarkdownText)
        body.setTextInteractionFlags(Qt.TextBrowserInteraction)
        body.setFont(font(11))
        body.setStyleSheet(f"color: {MUTED}; background: transparent; border-left: 2px solid {BORDER};"
                           " padding: 2px 10px; margin-left: 4px;")
        body.hide()
        self.bubbles.append((body, None))
        self._fit(body, None)

        def show(opened):
            body.setVisible(opened)
            arrow = "▾" if opened else "▸"
            btn.setText(f"{arrow} " + t(f"Thinking ({steps})", f"Ajattelu ({steps})"))
        btn.setCheckable(True)
        btn.toggled.connect(show)
        show(False)
        row = QHBoxLayout()
        row.addWidget(btn)
        row.addStretch()
        self.lay.addLayout(row)
        self.lay.addWidget(body)
        self.thinking_parts = getattr(self, "thinking_parts", []) + [(btn, body)]

    def add(self, role: str, text: str, model: str = "", save: bool = True, ts: str | None = None):
        from datetime import datetime
        stamp = (datetime.now().strftime("%H:%M") if save else "") if ts is None else ts
        if save and self.log:
            self.log.add(role, text, model, ts=stamp)
        think = ""
        if role == "jarvis":
            think, text = thinking.split(text)      # in-between texts go to a closed "Thinking" section
        modern = theme.modern()
        is_tools = model == "orbi:tools"
        if model or role == "jarvis":   # small "who answered" label + timestamp + Copy button above an AI/tool answer
            head = QHBoxLayout()
            head.setSpacing(8)
            if model:
                if is_tools:
                    name_txt = t("Orbi Tools", "Orbi-työkalut")
                    tag_col = "#4ADE80"
                else:
                    from brain_smart import model_label
                    base_model = model[:-len("|+orbitools")] if model.endswith("|+orbitools") else model
                    api = not base_model.startswith(("pro:", "ag:", "opencode:"))     # CLI tools are not API (no credits)
                    name_txt = model_label(model) + (" · API" if api else "")
                    tag_col = LIME if base_model.startswith("pro:") else AMBER
                tag = QLabel(("●  " if modern else "") + name_txt)
                tag.setFont(font(10, 700))
                tag.setStyleSheet(f"color: {tag_col}; background: transparent;"
                                  " padding-left: 4px; letter-spacing: 0.5px;")
                head.addWidget(tag)
            if stamp:
                ts_lbl = QLabel(stamp)
                ts_lbl.setFont(font(9))
                ts_lbl.setStyleSheet(f"color: {MUTED}; background: transparent;")
                head.addWidget(ts_lbl)
            if role == "jarvis":
                head.addWidget(self._copy_button(text))
            head.addStretch()
            self.lay.addLayout(head)
        if think:
            self._thinking_section(think)
        row = QHBoxLayout()
        if role == "warn":
            summary, _, details = str(text).partition("\n\nFull command:\n")
            card = QFrame()
            card.setObjectName("warnCard")
            card.setStyleSheet(
                "QFrame#warnCard { background: #241c0d; border: 1px solid #5c4518; border-radius: 8px; }"
                "QFrame#warnCard QLabel { background: transparent; }"
            )
            cv = QVBoxLayout(card)
            cv.setContentsMargins(10, 7, 10, 7)
            cv.setSpacing(6)
            lbl = QLabel(_soft_wrap(summary))
            lbl.setWordWrap(True)
            lbl.setFont(font(11))
            lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
            lbl.setStyleSheet(f"color: {AMBER}; background: transparent;")
            cv.addWidget(lbl)
            if details:
                brow = QHBoxLayout()
                brow.setSpacing(10)
                tbtn = QPushButton()
                tbtn.setObjectName("warnToggle")
                tbtn.setCursor(Qt.PointingHandCursor)
                tbtn.setFont(font(10, 700))
                tbtn.setStyleSheet(
                    f"QPushButton#warnToggle {{ color: {AMBER}; background: transparent; border: none;"
                    f" padding: 0; min-height: 0; }} QPushButton#warnToggle:hover {{ color: {TEXT}; }}"
                )
                box = QPlainTextEdit(details)
                box.setReadOnly(True)
                box.setLineWrapMode(QPlainTextEdit.WidgetWidth)
                box.setFont(font(10))
                box.setMaximumHeight(180)
                box.setStyleSheet(
                    f"QPlainTextEdit {{ background: #14110b; color: {TEXT}; border: 1px solid #3f3114;"
                    f" border-radius: 6px; padding: 6px; font-family: Consolas, monospace; }}"
                )
                box.hide()

                def _toggle(opened, b=tbtn, d=box):
                    d.setVisible(opened)
                    b.setText(("▾ " + t("Hide full command", "Piilota koko komento")) if opened
                              else ("▸ " + t("Show full command", "Näytä koko komento")))
                tbtn.setCheckable(True)
                tbtn.toggled.connect(_toggle)
                _toggle(False)
                brow.addWidget(tbtn)
                brow.addWidget(self._copy_button(details))
                brow.addStretch()
                cv.addLayout(brow)
                cv.addWidget(box)
            self.bubbles.append((card, None))
            self._fit(card, None)
            row.addWidget(card, 1)
            self.lay.addLayout(row)
            return
        lbl = QLabel(text)
        lbl.setWordWrap(True)
        lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
        if stamp:
            lbl.setToolTip(stamp)
        longest = None
        if role == "jarvis":
            lbl.setTextFormat(Qt.MarkdownText)                 # headings, lists, code, tables
            lbl.setTextInteractionFlags(Qt.TextBrowserInteraction)
            lbl.setOpenExternalLinks(True)
        if role in ("user", "jarvis") or (modern and role not in ("warn",)):
            # word-wrapped labels collapse in Qt layouts: give them their natural width
            lbl.setFont(font(13 if role in ("user", "jarvis") else 11))
            longest = max((QFontMetrics(lbl.font()).horizontalAdvance(line) for line in text.splitlines() or [""]), default=0)
        self.bubbles.append((lbl, longest))
        self._fit(lbl, longest)
        if role == "user":
            if modern:      # soft bubble, the corner next to the edge less round (like 2026 chat apps)
                lbl.setStyleSheet(f"background: #22262d; color: {TEXT}; border: 1px solid #2c313a; border-radius: 16px;"
                                  " border-bottom-right-radius: 6px; padding: 9px 14px;")
            else:
                lbl.setStyleSheet(f"background: {CARD_HI}; border: 1px solid {BORDER}; border-radius: 10px; padding: 7px 10px;")
            row.addStretch()
            row.addWidget(lbl)
        elif role == "jarvis":
            lbl.setFont(font(13))
            edge = "#4ADE80" if is_tools else (LIME if model.startswith("pro:") else AMBER)
            if modern:      # the answer is plain text on the page (the dot above shows who answered)
                lbl.setStyleSheet(f"background: transparent; color: {TEXT}; padding: 2px 6px;")
            else:
                lbl.setStyleSheet(f"background: transparent; border-left: 3px solid {edge}; padding: 4px 10px;")
            row.addWidget(lbl)
            row.addStretch()
        else:  # system note
            lbl.setFont(font(11))
            lbl.setAlignment(Qt.AlignCenter)
            if modern:      # small centred pill
                lbl.setStyleSheet(f"color: {MUTED}; background: rgba(255, 255, 255, 0.035); border-radius: 11px;"
                                  " padding: 4px 12px;")
                row.addStretch()
                row.addWidget(lbl)
                row.addStretch()
            else:
                lbl.setStyleSheet(f"color: {MUTED}; background: transparent;")
                row.addWidget(lbl)
        self.lay.addLayout(row)
        if modern and save and self.isVisible():
            fade_in(lbl)


# ---------------------------------------------------------------- input box
class ChatInput(QPlainTextEdit):
    """Multi-line input: Enter sends, Shift+Enter makes a new line. Grows up to 6 lines."""

    def __init__(self, on_send):
        super().__init__()
        self.on_send = on_send
        self.setFont(font(14))
        self.setVerticalScrollBarPolicy(Qt.ScrollBarAsNeeded)
        self.textChanged.connect(self._fit)
        self.textChanged.connect(self._underline)
        self.suggest = None         # word -> [other words]; set by the window (speech drafts only)
        self.unsure = set()         # heard words with other guesses: dotted blue underline, tap for choices
        self.fixed = set()          # words Orbi fixed by itself (learned): green underline, tap to undo
        self._fit()

    def clear_marks(self):
        self.unsure, self.fixed = set(), set()
        self._underline()

    def _word_spans(self):
        text = self.toPlainText()
        for m in words.WORD.finditer(text):
            yield m.start(), m.end(), m.group(0)

    def _underline(self):
        """Mark the words you can tap (like the iPhone keyboard)."""
        marks = []
        if self.unsure or self.fixed:
            for start, end, w in self._word_spans():
                low = w.lower()
                if low not in self.fixed and low not in self.unsure:
                    continue
                sel = QTextEdit.ExtraSelection()
                fmt = QTextCharFormat()
                fmt.setUnderlineStyle(QTextCharFormat.SpellCheckUnderline if low in self.unsure and low not in self.fixed
                                      else QTextCharFormat.SingleUnderline)
                fmt.setUnderlineColor(qc(LIME if low in self.fixed else BLUE))
                fmt.setForeground(qc(LIME if low in self.fixed else BLUE))
                sel.format = fmt
                cur = QTextCursor(self.document())
                cur.setPosition(start)
                cur.setPosition(end, QTextCursor.KeepAnchor)
                sel.cursor = cur
                marks.append(sel)
        self.setExtraSelections(marks)

    def mouseReleaseEvent(self, e):
        super().mouseReleaseEvent(e)
        if e.button() != Qt.LeftButton or self.textCursor().hasSelection() or not self.suggest:
            return
        pos = self.cursorForPosition(e.position().toPoint()).position()
        for start, end, w in self._word_spans():
            if start < pos < end and (w.lower() in self.unsure or w.lower() in self.fixed):
                self._offer(start, end, w)
                return

    def _offer(self, start, end, word):
        choices = self.suggest(word)
        if not choices:
            return
        menu = QMenu(self)
        for c in choices:
            new, phrase = words.split_choice(c)
            a = menu.addAction(new if not phrase else f"{new}   ({phrase})")
            a.triggered.connect(lambda _=False, new=new, phrase=phrase: self._replace(*self._span(start, end, phrase), new))
        menu.addSeparator()
        keep = menu.addAction(t(f"Keep \"{word}\"", f"Pidä \"{word}\""))
        keep.triggered.connect(lambda: self._keep(word))
        menu.exec(QCursor.pos())

    def _span(self, start, end, phrase):
        """The heard phrase around the tapped word (for a choice that replaces several words)."""
        if not phrase:
            return start, end
        text = self.toPlainText()
        n = len(phrase)
        for s in range(max(0, start - n), start + 1):
            if text[s:s + n].lower() == phrase.lower() and s <= start and s + n >= end:
                return s, s + n
        return start, end

    def _replace(self, start, end, new):
        cur = QTextCursor(self.document())
        cur.setPosition(start)
        cur.setPosition(end, QTextCursor.KeepAnchor)
        cur.insertText(new)
        self.unsure.discard(new.lower())
        self._underline()

    def _keep(self, word):
        self.unsure.discard(word.lower())
        self._underline()

    def keyPressEvent(self, e):
        if e.key() in (Qt.Key_Return, Qt.Key_Enter) and not (e.modifiers() & Qt.ShiftModifier):
            self.on_send()
            return
        super().keyPressEvent(e)

    max_lines = 6                   # the voice popup sets more so the whole draft shows

    def _fit(self):
        lines = max(1, min(self.max_lines, self.document().size().height()))
        # border + padding come from the look's stylesheet (Modern has more): measure them, + text margins + 2 px slack
        m = self.contentsMargins()
        chrome = max(26, m.top() + m.bottom() + int(2 * self.document().documentMargin()) + 2)
        self.setFixedHeight(int(lines * QFontMetrics(self.font()).lineSpacing() + chrome))

    def resizeEvent(self, e):       # wrapping changes with the width: re-count the lines
        super().resizeEvent(e)
        self._fit()

    def text(self):
        return self.toPlainText()

    def setText(self, value):
        self.setPlainText(value)


# ---------------------------------------------------------------- live activity steps drawer
def _step_badge_style(status: str) -> tuple[str, str, str]:
    """(glyph, fg_color, bg_rgba) for a step status badge."""
    if status == "running":
        return "●", AMBER, "rgba(255, 176, 32, 0.15)"
    if status == "done":
        return "✓", LIME, "rgba(182, 255, 0, 0.12)"
    if status == "skipped":
        return "!", AMBER, "rgba(255, 176, 32, 0.15)"
    return "✕", RED, "rgba(255, 82, 82, 0.15)"


def stick_to_bottom(area):
    """Live Steps lists (user, 26 Nov): oldest step at the top, newest at the bottom, and the list follows the
    newest step like a chat / terminal. If you scroll up to read, it stops following; scroll back to the
    bottom and it follows again. area.hold = True while the list is rebuilt (keeps the follow choice)."""
    sb = area.verticalScrollBar()
    area.follow, area.hold = True, False

    def moved(value):
        if not area.hold:
            area.follow = value >= sb.maximum() - 4

    def grew(_lo, hi):
        if area.follow:
            sb.setValue(hi)
    sb.valueChanged.connect(moved)
    sb.rangeChanged.connect(grew)


class StepsPopup(QDialog):
    """All Live Steps as a card list that updates live. Two places (user, 26 Nov):
    embedded=True: the page in Orbi's side panel (the normal way);
    embedded=False: a small always-on-top window, only while Orbi is minimized (it has no owner window,
    because Windows hides owned windows together with a minimized owner)."""

    def __init__(self, drawer: "ActivityDrawer", embedded: bool = False):
        super().__init__(None)
        self.drawer = drawer
        self.embedded = embedded
        self.setWindowTitle(t("Orbi - Live Steps", "Orbi - Vaiheet"))
        if embedded:
            self.setObjectName("stepsPage")
            self.setStyleSheet("QDialog#stepsPage { background: transparent; }")
        else:
            self.setStyleSheet(STYLE)
            self.setWindowFlag(Qt.WindowStaysOnTopHint, True)
            self.setMinimumWidth(480)
            self.resize(620, 480)
        v = QVBoxLayout(self)
        v.setContentsMargins(16, 14, 16, 14)
        v.setSpacing(10)

        head = QHBoxLayout()
        head.setSpacing(8)
        if not embedded:                    # in the side panel its header already says "Live Steps"
            head.addWidget(app_badge("orbi", 18))
            title = QLabel(t("LIVE STEPS", "VAIHEET"))
            title.setObjectName("title")
            head.addWidget(title)
        head.addStretch()
        self.summary = QLabel(t("0 steps", "0 vaihetta"))
        self.summary.setObjectName("chip")
        head.addWidget(self.summary)
        v.addLayout(head)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        scroll.setStyleSheet(f"QScrollArea {{ border: none; background: transparent; }}")
        inner = QWidget()
        inner.setStyleSheet("background: transparent;")
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(0, 0, 4, 0)
        self.lay.setSpacing(8)
        self.lay.addStretch()
        scroll.setWidget(inner)
        stick_to_bottom(scroll)
        self.scroll = scroll
        v.addWidget(scroll, 1)

        foot = QHBoxLayout()
        foot.setSpacing(8)
        self.copy_all_btn = QPushButton(t("Copy all", "Kopioi kaikki"))
        self.copy_all_btn.setCursor(Qt.PointingHandCursor)
        self.copy_all_btn.clicked.connect(self._copy_all)
        foot.addWidget(self.copy_all_btn)
        foot.addStretch()
        close = QPushButton(t("Close", "Sulje"))
        close.setObjectName("primary")
        close.setCursor(Qt.PointingHandCursor)
        close.clicked.connect(self.reject)
        foot.addWidget(close)
        v.addLayout(foot)
        if not embedded:
            dark_title_bar(self)
        self.sync()

    def _copy_all(self):
        lines = []
        for i, s in enumerate(self.drawer.steps, 1):
            dur = f" ({s['duration']}s)" if s.get("duration") else ""
            cmd = f"\n    {s['cmd']}" if s.get("cmd") else ""
            lines.append(f"{i}. [{s['status']}] {s['desc']}{dur}{cmd}")
        QApplication.clipboard().setText("\n".join(lines))
        self.copy_all_btn.setText(t("Copied ✓", "Kopioitu ✓"))
        QTimer.singleShot(1400, lambda: self.copy_all_btn.setText(t("Copy all", "Kopioi kaikki")))

    def sync(self):
        self.scroll.hold = True                 # rebuilding: keep "follow the newest step" as it was
        try:
            self._sync()
        finally:
            QTimer.singleShot(0, self, self._after_sync)

    def _after_sync(self):
        self.scroll.hold = False
        if self.scroll.follow:
            sb = self.scroll.verticalScrollBar()
            sb.setValue(sb.maximum())

    def _sync(self):
        while self.lay.count() > 1:
            item = self.lay.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
        steps = self.drawer.steps
        self.summary.setText(self.drawer.toggle_btn.text().rstrip("▴▾ ").strip() or t("0 steps", "0 vaihetta"))
        if not steps:
            empty = QLabel(t("No steps recorded yet.", "Ei vielä vaiheita."))
            empty.setAlignment(Qt.AlignCenter)
            empty.setStyleSheet(f"color: {MUTED}; padding: 28px; font-size: 12px;")
            self.lay.insertWidget(0, empty)
            return
        for idx, s in enumerate(steps, 1):
            card = QFrame()
            card.setObjectName("stepPopupCard")
            cl = QVBoxLayout(card)
            cl.setContentsMargins(12, 9, 12, 9)
            cl.setSpacing(6)

            top = QHBoxLayout()
            top.setSpacing(8)
            glyph, fg, bg = _step_badge_style(s["status"])
            badge = QLabel(glyph)
            badge.setFixedSize(20, 20)
            badge.setAlignment(Qt.AlignCenter)
            badge.setStyleSheet(f"color: {fg}; background: {bg}; border-radius: 10px; font-size: 11px; font-weight: 800;")
            top.addWidget(badge, 0, Qt.AlignTop)

            desc = QLabel(_soft_wrap(s["desc"]))
            desc.setWordWrap(True)
            desc.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            desc.setTextInteractionFlags(Qt.TextSelectableByMouse)
            desc.setStyleSheet(f"color: {RED if s['status'] == 'error' else (AMBER if s['status'] == 'skipped' else TEXT)};"
                               f" background: transparent; font-size: 12px; font-weight: 600;")
            top.addWidget(desc, 1)

            dur_txt = ("running…" if s["status"] == "running" else
                       t("skipped", "ohitettu") if s["status"] == "skipped" else
                       (f"{s['duration']}s" if s.get("duration", 0) > 0 else ""))
            if dur_txt:
                dur = QLabel(dur_txt)
                dur.setStyleSheet(f"color: {MUTED}; background: #15161a; border: 1px solid {BORDER};"
                                  f" border-radius: 6px; padding: 1px 6px; font-size: 10px; font-weight: 600;")
                top.addWidget(dur, 0, Qt.AlignTop)
            cl.addLayout(top)

            if s.get("cmd"):
                cmd_row = QHBoxLayout()
                cmd_row.setSpacing(6)
                cmd_lbl = QLabel(_soft_wrap(s["cmd"]))
                cmd_lbl.setWordWrap(True)
                cmd_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
                cmd_lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
                cmd_lbl.setStyleSheet(f"color: {MUTED}; background: #131418; border: 1px solid #24262c;"
                                      f" border-radius: 6px; padding: 5px 8px; font-family: Consolas, monospace; font-size: 11px;")
                cmd_row.addWidget(cmd_lbl, 1)
                cbtn = QPushButton(t("Copy", "Kopioi"))
                cbtn.setCursor(Qt.PointingHandCursor)
                cbtn.setStyleSheet(f"background: transparent; border: 1px solid {BORDER}; border-radius: 6px;"
                                   f" color: {MUTED}; font-size: 10px; padding: 3px 7px;")
                cbtn.clicked.connect(lambda _=False, txt=s["cmd"]: QApplication.clipboard().setText(txt))
                cmd_row.addWidget(cbtn, 0, Qt.AlignTop)
                cl.addLayout(cmd_row)

            self.lay.insertWidget(self.lay.count() - 1, card)

    def closeEvent(self, e):
        if self.drawer._popup is self:
            self.drawer._popup = None
        super().closeEvent(e)

    def reject(self):
        if self.drawer._popup is self:
            self.drawer._popup = None
        super().reject()


class ActivityDrawer(QWidget):
    """Collapsible real-time events drawer: shows each tool step (running, done, skipped, error).
    Unified dark charcoal pill by default; expands to a sleek scrollable card or pops out to StepsPopup.
    """
    def __init__(self, parent=None, show_pop_btn: bool = True):
        super().__init__(parent)
        self.expanded = False
        self.steps = []
        self.start_time = None
        self._show_pop_btn = show_pop_btn
        self._popup: StepsPopup | None = None      # small window, only while Orbi is minimized
        self._panel_view: StepsPopup | None = None # the steps page in the side panel
        self.on_open_steps = None                  # set by the window: open the side panel page
        self.mirrors = []                          # other drawers that show the same steps (minimized popup)

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 2, 0, 4)
        root.setSpacing(6)

        # Header toggle pill (toggle + pop-out fused in one cohesive dark pill)
        hrow = QHBoxLayout()
        hrow.setContentsMargins(0, 0, 0, 0)
        hrow.addStretch()

        self.pill = QFrame()
        self.pill.setObjectName("stepsPill")
        self.pill.setSizePolicy(QSizePolicy.Preferred, QSizePolicy.Fixed)
        self.pill.setVisible(False)
        play = QHBoxLayout(self.pill)
        play.setContentsMargins(0, 0, 0, 0)
        play.setSpacing(0)

        self.toggle_btn = QPushButton("")
        self.toggle_btn.setCursor(Qt.PointingHandCursor)
        self.toggle_btn.clicked.connect(self.toggle)
        self.toggle_btn.setVisible(False)
        play.addWidget(self.toggle_btn)

        self.pop_btn = QPushButton("↗")
        self.pop_btn.setObjectName("stepsPopBtn")
        self.pop_btn.setCursor(Qt.PointingHandCursor)
        self.pop_btn.setToolTip(t("Open steps in the side panel", "Avaa vaiheet sivupaneeliin"))
        self.pop_btn.clicked.connect(self._pop_clicked)
        self.pop_btn.setVisible(False)
        play.addWidget(self.pop_btn)

        hrow.addWidget(self.pill)
        hrow.addStretch()
        root.addLayout(hrow)

        # Expandable content card (matches Orbi's charcoal theme, scrollable so long runs never crush chat)
        self.card = QFrame()
        self.card.setObjectName("activityCard")
        outer_card = QVBoxLayout(self.card)
        outer_card.setContentsMargins(6, 6, 6, 6)
        outer_card.setSpacing(0)

        self._scroll = QScrollArea()
        self._scroll.setWidgetResizable(True)
        self._scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        self._scroll.setMaximumHeight(175)
        self._scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        inner = QWidget()
        inner.setStyleSheet("background: transparent;")
        self.card_lay = QVBoxLayout(inner)
        self.card_lay.setContentsMargins(2, 0, 2, 0)
        self.card_lay.setSpacing(3)
        self._scroll.setWidget(inner)
        stick_to_bottom(self._scroll)
        outer_card.addWidget(self._scroll)

        self.card.setVisible(False)
        root.addWidget(self.card)

    def _scroll_to_bottom(self):
        if not getattr(self._scroll, "follow", True):     # you scrolled up to read: don't jump
            return
        sb = self._scroll.verticalScrollBar()
        sb.setValue(sb.maximum())

    def _sync_scroll_height(self):
        h = min(180, max(34, len(self.steps) * 32 + 4))
        self._scroll.setFixedHeight(h)

    def _set_controls_visible(self, visible: bool):
        self.pill.setVisible(visible)
        self.toggle_btn.setVisible(visible)
        self.pop_btn.setVisible(visible and self._show_pop_btn)

    def _pop_clicked(self):
        win = self.window()
        if self.on_open_steps is not None and win is not None and not win.isMinimized():
            self.on_open_steps()                   # normal: the side panel
        else:
            self.open_popup()

    def open_popup(self):
        """The small Live Steps window (for a minimized Orbi)."""
        if self._popup is None:
            self._popup = StepsPopup(self)
        else:
            self._popup.sync()
        self._popup.show()
        self._popup.raise_()
        self._popup.activateWindow()

    def _sync_popup(self):
        for view in (self._popup, self._panel_view):
            try:
                if view is not None and view.isVisible():
                    view.sync()
            except RuntimeError:                   # its panel page was already deleted
                pass

    def toggle(self):
        self.expanded = not self.expanded
        self._sync_scroll_height()
        self.card.setVisible(self.expanded and bool(self.steps))
        self._refresh_toggle_text()
        if self.expanded:                       # opening the list shows the newest step
            self._scroll.follow = True
            QTimer.singleShot(0, self, self._scroll_to_bottom)

    def clear_steps(self):
        for m in self.mirrors:
            m.clear_steps()
        self.steps = []
        self.start_time = None
        while self.card_lay.count():
            item = self.card_lay.takeAt(0)
            w = item.widget()
            if w:
                w.deleteLater()
        self.card.setVisible(False)
        self._set_controls_visible(False)
        self._sync_popup()

    def handle_event(self, ev: dict):
        for m in self.mirrors:
            m.handle_event(ev)
        if not isinstance(ev, dict):
            return
        etype = ev.get("type")
        desc = ev.get("desc") or ev.get("name") or "Task"
        cmd = ev.get("cmd") or ""

        if etype == "start":
            if self.start_time is None:
                self.start_time = time.time()
            for s in self.steps:
                if s["status"] == "running":
                    s["status"] = "done"
                    s["duration"] = round(max(0.1, time.time() - s.get("time", time.time())), 1)
                    self._update_step_widget(s)

            step_data = {"desc": desc, "cmd": cmd, "status": "running", "duration": 0.0, "time": time.time()}
            w = self._create_step_widget(step_data)
            step_data["widget"] = w
            self.steps.append(step_data)
            self.card_lay.addWidget(w)
            self._sync_scroll_height()
            self._set_controls_visible(True)
            self._refresh_toggle_text()
            if self.expanded:
                self.card.setVisible(True)
                QTimer.singleShot(0, self, self._scroll_to_bottom)

        elif etype == "done":
            for s in reversed(self.steps):
                if s["status"] == "running":
                    s["status"] = "done"
                    s["duration"] = ev.get("duration") or round(time.time() - s.get("time", time.time()), 1)
                    self._update_step_widget(s)
                    break
            self._refresh_toggle_text()

        elif etype == "error":
            for s in reversed(self.steps):
                if s["status"] == "running":
                    s["status"] = "error"
                    s["duration"] = ev.get("duration") or round(time.time() - s.get("time", time.time()), 1)
                    self._update_step_widget(s)
                    break
            self._refresh_toggle_text()

        elif etype == "skipped":
            for s in reversed(self.steps):
                if s["status"] == "running":
                    s["status"] = "skipped"
                    s["desc"] = desc
                    self._update_step_widget(s)
                    break
            else:
                step_data = {"desc": desc, "cmd": cmd, "status": "skipped", "duration": 0.0, "time": time.time()}
                w = self._create_step_widget(step_data)
                step_data["widget"] = w
                self.steps.append(step_data)
                self.card_lay.addWidget(w)
            self._sync_scroll_height()
            self._set_controls_visible(True)
            self._refresh_toggle_text()

    def finish_turn(self):
        for m in self.mirrors:
            m.finish_turn()
        for s in self.steps:
            if s["status"] == "running":
                s["status"] = "done"
                s["duration"] = round(time.time() - s.get("time", time.time()), 1)
                self._update_step_widget(s)
        self._refresh_toggle_text(finished=True)

    def _create_step_widget(self, s: dict) -> QWidget:
        row = QFrame()
        row.setObjectName("stepRow")
        rl = QHBoxLayout(row)
        rl.setContentsMargins(6, 4, 6, 4)
        rl.setSpacing(8)

        icon_lbl = QLabel()
        icon_lbl.setFixedSize(18, 18)
        icon_lbl.setAlignment(Qt.AlignCenter)
        icon_lbl.setFont(font(10, 800))

        text_lbl = QLabel(s["desc"])
        text_lbl.setFont(font(12, 500))
        text_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        if s.get("cmd"):
            text_lbl.setToolTip(s["cmd"])

        dur_lbl = QLabel("")
        dur_lbl.setFont(font(10, 600))
        dur_lbl.setStyleSheet(f"color: {MUTED}; background: transparent; font-family: Consolas, monospace;")

        rl.addWidget(icon_lbl, 0, Qt.AlignVCenter)
        rl.addWidget(text_lbl, 1, Qt.AlignVCenter)
        rl.addWidget(dur_lbl, 0, Qt.AlignVCenter)

        row._icon_lbl = icon_lbl
        row._text_lbl = text_lbl
        row._dur_lbl = dur_lbl

        self._apply_step_style(row, s)
        return row

    def _update_step_widget(self, s: dict):
        w = s.get("widget")
        if w:
            self._apply_step_style(w, s)

    def _apply_step_style(self, row: QWidget, s: dict):
        status = s["status"]
        glyph, fg, bg = _step_badge_style(status)
        row._icon_lbl.setText(glyph)
        row._icon_lbl.setStyleSheet(f"color: {fg}; background: {bg}; border-radius: 9px;")
        if status == "running":
            row._text_lbl.setStyleSheet(f"color: {TEXT}; background: transparent;")
            row._dur_lbl.setText("running…")
        elif status == "done":
            row._text_lbl.setStyleSheet(f"color: {TEXT}; background: transparent;")
            dur = s.get("duration", 0)
            row._dur_lbl.setText(f"{dur}s" if dur > 0 else "")
        elif status == "skipped":
            row._text_lbl.setStyleSheet(f"color: {AMBER}; background: transparent;")
            row._dur_lbl.setText(t("skipped", "ohitettu"))
        elif status == "error":
            row._text_lbl.setStyleSheet(f"color: {RED}; background: transparent;")
            dur = s.get("duration", 0)
            row._dur_lbl.setText(t(f"failed ({dur}s)", f"epäonnistui ({dur}s)") if dur > 0 else t("failed", "epäonnistui"))

    def _refresh_toggle_text(self, finished: bool = False):
        n = len(self.steps)
        if n == 0:
            self._set_controls_visible(False)
            self._sync_popup()
            return
        arrow = "▴" if self.expanded else "▾"
        skipped_count = sum(1 for s in self.steps if s["status"] == "skipped")
        err_count = sum(1 for s in self.steps if s["status"] == "error")
        skip_note = f" · {skipped_count} skipped" if skipped_count else ""
        if finished:
            tot = round(time.time() - (self.start_time or time.time()), 1)
            self.pill.setProperty("running", False)
            self.toggle_btn.setText(f"✓ {n} steps · {tot}s{skip_note}  {arrow}")
            col = RED if err_count else (AMBER if skipped_count else LIME)
            self.toggle_btn.setStyleSheet(f"color: {col};")
        else:
            self.pill.setProperty("running", True)
            self.toggle_btn.setText(f"● Live Steps ({n}{skip_note})  {arrow}")
            self.toggle_btn.setStyleSheet(f"color: {AMBER};")
        self.pill.style().unpolish(self.pill)
        self.pill.style().polish(self.pill)
        self._sync_popup()

# ORBI_CHAT_VISUAL_UPGRADE
try:
    import ui_chat_upgrade as _orbi_chat_u
    _orbi_chat_u.install_chat_visual_upgrade(Chat)
except Exception as _ce:
    print(f'  (chat visual upgrade skipped: {_ce})')

# ORBI_STEPS_VISUAL_UPGRADE
try:
    import ui_steps_upgrade as _orbi_steps_u
    _orbi_steps_u.install_steps_visual_upgrade(StepsPopup, ActivityDrawer)
except Exception as _se:
    print(f'  (steps visual upgrade skipped: {_se})')
