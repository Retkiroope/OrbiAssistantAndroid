"""Orbi: the small voice popup shown while Orbi is minimized.
Split out of app.py (24 Nov) so each file stays small."""
from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QCursor
from PySide6.QtWidgets import QApplication, QFrame, QHBoxLayout, QLabel, QPushButton, QVBoxLayout, QWidget

from lang import t
import theme
from theme import BORDER, CARD, TEXT, MUTED, LIME, AMBER, STYLE, app_badge

from ui_widgets import ActivityDrawer, ChatInput


# ---------------------------------------------------------------- confirm dialog
class VoicePopup(QWidget):
    """Small always-on-top card for voice use while Orbi is minimized: shows what you said (editable),
    Send / Cancel, then the answer. It doesn't take focus, so a game or app you're in stays active;
    tap the talk key to send, or click the text to edit it (then Enter sends, Esc cancels)."""

    def __init__(self, on_send, on_cancel, on_open, on_timeout=None):
        # Qt.Window (not Qt.Tool): Windows can hide Qt.Tool popups when the main window is minimized or behind a game
        super().__init__(None, Qt.Window | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint)
        self.setAttribute(Qt.WA_ShowWithoutActivating)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.setStyleSheet(STYLE)
        self.on_send, self.on_cancel, self.on_timeout = on_send, on_cancel, on_timeout
        self.mode = "hidden"
        self.hide_timer = QTimer(self, singleShot=True, timeout=self._on_timeout)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        card = QFrame()
        card.setObjectName("popupCard")
        self._card = card
        radius = 18 if theme.modern() else 14
        card.setStyleSheet(f"QFrame#popupCard {{ background: {CARD}; border: 1px solid {BORDER}; border-radius: {radius}px; }}"
                           "QFrame#popupCard QLabel { background: transparent; border: none; }")
        outer.addWidget(card)
        v = QVBoxLayout(card)
        v.setContentsMargins(14, 10, 14, 12)
        v.setSpacing(8)
        head = QHBoxLayout()
        head.setSpacing(6)
        head.addWidget(app_badge("orbi", 18))
        self.title = QLabel()
        self.title.setObjectName("title")
        head.addWidget(self.title)
        head.addStretch()
        self.open_btn = QPushButton(t("Open", "Avaa"))
        self.open_btn.setObjectName("icon")
        self.open_btn.setCursor(Qt.PointingHandCursor)
        self.open_btn.clicked.connect(on_open)
        x = QPushButton("✕")
        x.setObjectName("icon")
        x.setCursor(Qt.PointingHandCursor)
        x.clicked.connect(self._cancel)
        head.addWidget(self.open_btn)
        head.addWidget(x)
        v.addLayout(head)
        self.edit = ChatInput(self._send)
        self.edit.setMinimumHeight(44)
        self.edit.max_lines = 14
        self.edit.textChanged.connect(self._regrow)
        v.addWidget(self.edit)
        self._drag = None
        self.answer = QLabel()
        self.answer.setWordWrap(True)
        self.answer.setStyleSheet(f"color: {TEXT}; font-size: 14px;")
        self.answer.setTextInteractionFlags(Qt.TextSelectableByMouse)
        v.addWidget(self.answer)
        row = QHBoxLayout()
        self.hint = QLabel()
        self.hint.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
        row.addWidget(self.hint, 1)
        self.cancel_btn = QPushButton(t("Cancel", "Peru"))
        self.cancel_btn.clicked.connect(self._cancel)
        self.send_btn = QPushButton(t("Send", "Lähetä"))
        self.send_btn.setObjectName("primary")
        self.send_btn.setCursor(Qt.PointingHandCursor)
        self.send_btn.clicked.connect(self._send)
        row.addWidget(self.cancel_btn)
        row.addWidget(self.send_btn)
        v.addLayout(row)
        # Live Steps dropdown only in the minimized popup (user can open main window for full side panel)
        self.steps = ActivityDrawer(show_pop_btn=False)
        self.steps.instant = True        # no open/close animation: the popup must fit it at once
        self.steps.toggle_btn.clicked.connect(lambda: QTimer.singleShot(0, self._regrow_any))
        self.steps.setVisible(False)
        v.addWidget(self.steps)
        self.setFixedWidth(460)

    def keyPressEvent(self, e):
        if e.key() == Qt.Key_Escape:
            self._cancel()
        else:
            super().keyPressEvent(e)

    def _regrow(self):
        """Typing / fixing text in the popup: grow upwards so the bottom edge stays put (Claude app, 24 Nov)."""
        if not self.isVisible() or self.mode != "draft":
            return
        bottom = self.geometry().bottom()
        self.edit._fit()
        self.adjustSize()
        self.move(self.x(), max(0, bottom - self.height() + 1))   # bottom() is the last pixel row

    # drag the card by any empty spot (header, hint row, borders)
    def mousePressEvent(self, e):
        if e.button() == Qt.LeftButton:
            self._drag = e.globalPosition().toPoint() - self.frameGeometry().topLeft()
        super().mousePressEvent(e)

    def mouseMoveEvent(self, e):
        if self._drag is not None and e.buttons() & Qt.LeftButton:
            self.move(e.globalPosition().toPoint() - self._drag)
            self.moved = True
        super().mouseMoveEvent(e)

    def mouseReleaseEvent(self, e):
        if self._drag is not None and getattr(self, "moved", False):
            self._bottom = self.geometry().bottom()
        self._drag = None
        super().mouseReleaseEvent(e)

    def _shrink_to_fit(self):
        for w in (self.steps, getattr(self, "_card", None), self):
            if w is not None:
                w.updateGeometry()
                if w.layout() is not None:
                    w.layout().invalidate()
                    w.layout().activate()
        self.resize(self.width(), 1)
        self.adjustSize()

    def _place(self):
        """Bottom centre of the screen the mouse is on, just above the taskbar. Once dragged, it stays
        where you put it (bottom edge fixed, it grows upwards) for the rest of the session."""
        from PySide6.QtGui import QCursor
        self._shrink_to_fit()       # lays out the text box at its real width first
        self.edit._fit()            # then counts the wrapped lines so the whole draft shows
        self._shrink_to_fit()
        if getattr(self, "moved", False) and getattr(self, "_bottom", None) is not None:
            self.move(self.x(), max(0, self._bottom - self.height() + 1))
            return
        screen = QApplication.screenAt(QCursor.pos()) or QApplication.primaryScreen()
        area = screen.availableGeometry()
        self.move(area.x() + (area.width() - self.width()) // 2, area.bottom() - self.height() - 24)

    def _bring_to_top(self):
        """Show on top of other apps/borderless games without stealing focus (Win32 HWND_TOPMOST)."""
        self.show()
        self.raise_()
        import sys
        if sys.platform == "win32":
            try:
                import ctypes
                # HWND_TOPMOST (-1), SWP_NOSIZE|SWP_NOMOVE|SWP_NOACTIVATE|SWP_SHOWWINDOW
                ctypes.windll.user32.SetWindowPos(int(self.winId()), -1, 0, 0, 0, 0, 0x0001 | 0x0002 | 0x0010 | 0x0040)
            except Exception:
                pass

    def show_ready(self, model_name: str, key: str, wake_on: bool = False):
        """Compact idle popup shown when Orbi starts minimized: displays the active model and talk key."""
        self.hide_timer.stop()
        self._model_name = model_name
        self.mode = "ready"
        self.steps.setVisible(False)
        self.title.setText(f"ORBI · {model_name}" if model_name else "ORBI")
        self.edit.hide()
        self.cancel_btn.hide()
        self.send_btn.hide()
        self.answer.hide()
        if wake_on:
            msg = t(f'Ready — hold {key} or say "Hey Orbi" to talk · Open for full chat',
                    f'Valmis — pidä {key} tai sano "Hey Orbi" puhuaksesi · Avaa koko chatti')
        else:
            msg = t(f"Ready — hold {key} to talk · Open for full chat",
                    f"Valmis — pidä {key} puhuaksesi · Avaa koko chatti")
        self.hint.setText(msg)
        self.hint.setStyleSheet(f"color: {LIME}; font-size: 12px;")
        self.hint.show()
        self._place()
        self._bring_to_top()

    def show_draft(self, text, key, unsure=None, fixed=None, model: str = ""):
        self.hide_timer.stop()
        self.mode = "draft"
        if model:
            self._model_name = model
        m = getattr(self, "_model_name", "")
        hdr = t("YOU SAID", "SANOIT")
        self.title.setText(f"{hdr} · {m}" if m else hdr)
        self.edit.setText(text)
        self.edit.unsure = set(unsure or ())
        self.edit.fixed = set(fixed or ())
        self.edit._underline()
        self.edit.show()
        self.answer.hide()
        self.steps.setVisible(False)
        self.hint.setText(t(f"Tap {key} or click Send", f"Napauta {key} tai klikkaa Lähetä"))
        self.hint.show()
        self.cancel_btn.show()
        self.send_btn.show()
        self._place()
        self._bring_to_top()

    def show_status(self, text, color=AMBER, model: str = ""):
        if self.mode == "hidden":
            return
        self.mode = "thinking"
        self.steps.setVisible(True)
        if model:
            self._model_name = model
        m = getattr(self, "_model_name", "")
        self.title.setText(f"ORBI · {m}" if m else t("ORBI", "ORBI"))
        self.edit.hide()
        self.cancel_btn.hide()
        self.send_btn.hide()
        self.answer.hide()
        # Don't repeat the model name in the status line when it's already in the header
        display_text = t("Thinking...", "Mietin...") if (m and text == m) else text
        self.hint.setText(display_text)
        self.hint.setStyleSheet(f"color: {color}; font-size: 12px;")
        self.hint.show()
        self._place()
        self._bring_to_top()

    def show_answer(self, text, model: str = "", force: bool = False):
        if self.mode == "hidden" and not force:
            return
        self.hide_timer.stop()
        self.mode = "answer"
        if model:
            self.title.setText(f"ORBI · {model}")
            if model != t("Orbi Tools", "Orbi-työkalut"):
                self._model_name = model
        self.edit.hide()
        self.cancel_btn.hide()
        self.send_btn.hide()
        self.steps.setVisible(True)
        import thinking
        text = thinking.strip(text)                 # the popup shows only the answer
        self.answer.setText(text if len(text) < 600 else text[:600] + "…")
        self.answer.show()
        self.hint.hide()
        self._place()
        self._bring_to_top()
        self.hide_timer.start(30000)        # safety: never stays forever

    def _regrow_any(self):
        """Live Steps opened / closed: resize, keeping the bottom edge where it is."""
        if not self.isVisible():
            return
        bottom = self.geometry().bottom()
        self._shrink_to_fit()
        self.move(self.x(), max(0, bottom - self.height() + 1))

    def done_speaking(self):
        if self.mode == "answer":
            self.hide_timer.start(20000)

    def _on_timeout(self):
        if self.on_timeout is not None:
            self.on_timeout()
        else:
            self.hide()

    def hideEvent(self, e):
        self.mode = "hidden"
        self.hint.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
        super().hideEvent(e)

    def _send(self):
        text = self.edit.text().strip()
        if text:
            self.on_send(text)

    def _cancel(self):
        self.hide()
        self.on_cancel()


class TimerPopup(QWidget):
    """Floating always-on-top timer countdown & completion alert (styled like VoicePopup).
    User can close the countdown anytime without cancelling the timer; when a timer finishes,
    it pops back up with a bright border and Dismiss button so it's never missed."""

    def __init__(self):
        super().__init__(None, Qt.Window | Qt.FramelessWindowHint | Qt.WindowStaysOnTopHint)
        self.setAttribute(Qt.WA_ShowWithoutActivating)
        self.setAttribute(Qt.WA_TranslucentBackground)
        self.setStyleSheet(STYLE)
        self._drag = None
        self._dismissed_running = False
        self._done_msg = ""

        outer = QVBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        self._card = QFrame()
        self._card.setObjectName("timerCard")
        outer.addWidget(self._card)

        v = QVBoxLayout(self._card)
        v.setContentsMargins(14, 10, 14, 10)
        v.setSpacing(6)

        head = QHBoxLayout()
        head.setSpacing(6)
        head.addWidget(app_badge("orbi", 16))
        self.title = QLabel(t("Timer", "Ajastin"))
        self.title.setObjectName("title")
        head.addWidget(self.title)
        head.addStretch()
        x = QPushButton("✕")
        x.setObjectName("icon")
        x.setCursor(Qt.PointingHandCursor)
        x.clicked.connect(self._close_clicked)
        head.addWidget(x)
        v.addLayout(head)

        self.body = QLabel()
        self.body.setWordWrap(True)
        self.body.setStyleSheet(f"color: {TEXT}; font-size: 16px; font-weight: 700; font-family: Consolas, 'Segoe UI', monospace;")
        v.addWidget(self.body)

        self.ok_btn = QPushButton(t("Dismiss", "Kuittaa"))
        self.ok_btn.setObjectName("primary")
        self.ok_btn.setCursor(Qt.PointingHandCursor)
        self.ok_btn.clicked.connect(self._dismiss_done)
        self.ok_btn.hide()
        v.addWidget(self.ok_btn)

        self._apply_style(alert=False)
        self._tick = QTimer(self, timeout=self._refresh)
        self._tick.setInterval(500)

    def _apply_style(self, alert: bool):
        radius = 16 if theme.modern() else 12
        border = f"2px solid {LIME}" if alert else f"1px solid {BORDER}"
        self._card.setStyleSheet(
            f"QFrame#timerCard {{ background: {CARD}; border: {border}; border-radius: {radius}px; }}"
            "QFrame#timerCard QLabel { background: transparent; border: none; }"
        )

    @staticmethod
    def _fmt(secs: int) -> str:
        m, s = divmod(max(0, int(secs)), 60)
        h, m = divmod(m, 60)
        return f"{h:d}:{m:02d}:{s:02d}" if h else f"{m:02d}:{s:02d}"

    def on_event(self, kind: str, msg: str = ""):
        if kind == "start":
            self._dismissed_running = False
            self._refresh()
        elif kind == "done":
            self._done_msg = msg or t("Timer done!", "Ajastin valmis!")
            self._play_chime()
            self._refresh()
        else:
            self._refresh()

    @staticmethod
    def _play_chime():
        import sys
        if sys.platform == "win32":
            import threading
            def _beep():
                try:
                    import winsound
                    winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)
                except Exception:
                    pass
            threading.Thread(target=_beep, daemon=True).start()

    def _refresh(self):
        import os
        import skills
        items = skills.active_timers_info()
        if self._done_msg:
            self._apply_style(alert=True)
            self.title.setText(t("Timer Done!", "Ajastin valmis!"))
            self.title.setStyleSheet(f"color: {LIME}; font-weight: 800;")
            lines = [self._done_msg]
            for it in items:
                lbl = f" {it['label']}" if it["label"] else ""
                lines.append(f"⏱ {self._fmt(it['remaining'])}{lbl}")
            self.body.setText("\n".join(lines))
            self.ok_btn.show()
            if not self._tick.isActive() and items:
                self._tick.start()
            if os.environ.get("QT_QPA_PLATFORM") != "offscreen":
                self._show_corner()
            return

        if items and not self._dismissed_running:
            self._apply_style(alert=False)
            self.title.setText(t("Active Timer", "Ajastin käynnissä") if len(items) == 1 else t("Active Timers", "Ajastimet"))
            self.title.setStyleSheet("")
            self.ok_btn.hide()
            lines = []
            for it in items:
                lbl = f"  {it['label']}" if it["label"] else ""
                lines.append(f"⏱ {self._fmt(it['remaining'])}{lbl}")
            self.body.setText("\n".join(lines))
            if not self._tick.isActive():
                self._tick.start()
            if os.environ.get("QT_QPA_PLATFORM") != "offscreen":
                self._show_corner()
        else:
            if not items:
                self._tick.stop()
            self.hide()

    def _show_corner(self):
        self.setFixedWidth(270)
        self.adjustSize()
        if not self.isVisible():
            scr = QApplication.primaryScreen().availableGeometry()
            self.move(scr.right() - self.width() - 24, scr.bottom() - self.height() - 24)
            self.show()
        self.raise_()

    def _dismiss_done(self):
        self._done_msg = ""
        self._refresh()

    def _close_clicked(self):
        if self._done_msg:
            self._done_msg = ""
        else:
            self._dismissed_running = True
        self.hide()

    def mousePressEvent(self, e):
        if e.button() == Qt.LeftButton:
            self._drag = e.globalPosition().toPoint() - self.frameGeometry().topLeft()

    def mouseMoveEvent(self, e):
        if self._drag and e.buttons() & Qt.LeftButton:
            self.move(e.globalPosition().toPoint() - self._drag)

    def mouseReleaseEvent(self, e):
        self._drag = None

# ORBI_POPUP_VISUAL_UPGRADE
try:
    import ui_popup_upgrade as _orbi_popup_u
    _orbi_popup_u.install_popup_visual_upgrade(VoicePopup, TimerPopup)
except Exception as _pe:
    print(f'  (popup visual upgrade skipped: {_pe})')
