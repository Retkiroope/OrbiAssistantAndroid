"""ui_popup_upgrade.py — Modern 2026 visual redesign for VoicePopup & TimerPopup.
Auto-wired into ui_popup.py; preserves focus-safe WA_ShowWithoutActivating & HWND_TOPMOST behavior.
"""
from __future__ import annotations

from PySide6.QtCore import Qt, QTimer
from PySide6.QtWidgets import QApplication, QFrame, QLabel, QPushButton

import orbi_motion as motion
import theme
from lang import t


def _split_brand_and_model(raw: str) -> tuple[str, str]:
    txt = str(raw or "ORBI").replace("·", "·").strip()
    if "·" in txt:
        left, right = txt.split("·", 1)
        return left.strip() or "ORBI", right.strip()
    return txt or "ORBI", ""


def install_popup_visual_upgrade(voice_popup_cls, timer_popup_cls) -> None:
    """Upgrade VoicePopup & TimerPopup in place with rich Markdown, accent bar & smooth fade-in."""
    if getattr(voice_popup_cls, "_orbi_v3_installed", False):
        return
    voice_popup_cls._orbi_v3_installed = True

    orig_init = voice_popup_cls.__init__
    orig_ready = voice_popup_cls.show_ready
    orig_draft = voice_popup_cls.show_draft
    orig_status = voice_popup_cls.show_status
    orig_answer = voice_popup_cls.show_answer

    def _set_accent(self, color: str) -> None:
        bar = getattr(self, "_accent_bar", None)
        if bar is not None:
            bar.setStyleSheet(f"background: {color}; border-radius: 2px;")

    def _sync_header(self) -> None:
        brand, model = _split_brand_and_model(self.title.text())
        self.title.setText(brand)
        chip = getattr(self, "_model_chip", None)
        if chip is not None:
            if model:
                chip.setText(model)
                chip.show()
            else:
                chip.hide()

    def upgraded_init(self, on_send, on_cancel, on_open, on_timeout=None):
        orig_init(self, on_send, on_cancel, on_open, on_timeout=on_timeout)
        if not theme.modern():
            return

        self.setFixedWidth(500)
        self.setStyleSheet(theme.STYLE)
        self._last_answer_raw = ""
        self._card.setStyleSheet("")  # Let theme_modern_patch.py QSS style #popupCard cleanly

        v = self._card.layout()
        if v is not None:
            v.setContentsMargins(16, 8, 16, 14)
            v.setSpacing(10)

            # Top 3px glowing state accent pill
            accent = QFrame()
            accent.setObjectName("popupAccentBar")
            accent.setFixedHeight(3)
            self._accent_bar = accent
            v.insertWidget(0, accent)
            v.insertSpacing(1, 2)

            # Refine header row: clean brand + model chip + Copy button + Open + UTF-8 ✕
            head_item = v.itemAt(2)
            if head_item is not None and head_item.layout() is not None:
                hl = head_item.layout()
                self.title.setObjectName("popupBrand")
                self._model_chip = QLabel("")
                self._model_chip.setObjectName("popupModelChip")
                self._model_chip.hide()
                hl.insertWidget(2, self._model_chip)

                self._copy_ans_btn = QPushButton(t("Copy", "Kopioi"))
                self._copy_ans_btn.setObjectName("popupGhostBtn")
                self._copy_ans_btn.setCursor(Qt.PointingHandCursor)
                self._copy_ans_btn.hide()

                def _copy_ans():
                    if self._last_answer_raw:
                        QApplication.clipboard().setText(self._last_answer_raw)
                        self._copy_ans_btn.setText(t("Copied ✓", "Kopioitu ✓"))
                        QTimer.singleShot(
                            1300,
                            lambda: self._copy_ans_btn.setText(t("Copy", "Kopioi")),
                        )

                self._copy_ans_btn.clicked.connect(_copy_ans)
                # Insert Copy button right before Open button
                open_idx = hl.indexOf(self.open_btn)
                if open_idx >= 0:
                    hl.insertWidget(open_idx, self._copy_ans_btn)

                self.open_btn.setObjectName("popupGhostBtn")
                # Fix close button glyph & style
                for i in range(hl.count()):
                    w = hl.itemAt(i).widget()
                    if isinstance(w, QPushButton) and w not in (self.open_btn, self._copy_ans_btn):
                        w.setText("✕")
                        w.setObjectName("popupCloseBtn")

            # Subtle hairline divider under header
            div = QFrame()
            div.setObjectName("popupDivider")
            div.setFixedHeight(1)
            v.insertWidget(3, div)

        # Upgrade answer QLabel for crisp clickable Markdown rendering
        self.answer.setObjectName("popupAnswerBox")
        self.answer.setTextFormat(Qt.RichText)
        self.answer.setTextInteractionFlags(Qt.TextBrowserInteraction)
        self.answer.setOpenExternalLinks(True)
        self.answer.setStyleSheet("")
        self.cancel_btn.setObjectName("popupGhostBtn")
        _set_accent(self, theme.LIME)

    def _reveal_smooth(self, was_visible: bool) -> None:
        if not was_visible and theme.modern():
            motion.fade_in_widget(self._card, ms=180, start=0.05)

    def upgraded_ready(self, model_name: str, key: str, wake_on: bool = False):
        was_vis = self.isVisible()
        orig_ready(self, model_name, key, wake_on=wake_on)
        if not theme.modern():
            return
        if hasattr(self, "_copy_ans_btn"):
            self._copy_ans_btn.hide()
        _sync_header(self)
        _set_accent(self, theme.LIME)
        self.hint.setStyleSheet("color: #b6ff00; font-size: 12px; font-weight: 500; background: transparent;")
        self._place()
        _reveal_smooth(self, was_vis)

    def upgraded_draft(self, text, key, unsure=None, fixed=None, model: str = ""):
        was_vis = self.isVisible()
        orig_draft(self, text, key, unsure=unsure, fixed=fixed, model=model)
        if not theme.modern():
            return
        if hasattr(self, "_copy_ans_btn"):
            self._copy_ans_btn.hide()
        _sync_header(self)
        _set_accent(self, "#60a5fa")
        self.hint.setStyleSheet("color: #959ba6; font-size: 11px; background: transparent;")
        self._place()
        _reveal_smooth(self, was_vis)

    def upgraded_status(self, text, color=theme.AMBER, model: str = ""):
        was_vis = self.isVisible()
        orig_status(self, text, color=color, model=model)
        if not theme.modern():
            return
        if hasattr(self, "_copy_ans_btn"):
            self._copy_ans_btn.hide()
        _sync_header(self)
        _set_accent(self, color or theme.AMBER)
        self.hint.setStyleSheet(f"color: {color}; font-size: 12px; font-weight: 600; background: transparent;")
        self._place()
        _reveal_smooth(self, was_vis)

    def upgraded_answer(self, text, model: str = "", force: bool = False):
        was_vis = self.isVisible()
        orig_answer(self, text, model=model, force=force)
        if not theme.modern() or self.mode != "answer":
            return
        import thinking
        clean = thinking.strip(str(text))
        self._last_answer_raw = clean
        shown = clean if len(clean) < 880 else clean[:880].rstrip() + "…"
        try:
            import ui_chat_upgrade
            self.answer.setTextFormat(Qt.RichText)
            self.answer.setText(ui_chat_upgrade.inline_md_to_html(shown, font_size=13))
        except Exception:
            self.answer.setText(shown)
        if hasattr(self, "_copy_ans_btn"):
            self._copy_ans_btn.setText(t("Copy", "Kopioi"))
            self._copy_ans_btn.show()
        _sync_header(self)
        _set_accent(self, theme.LIME)
        self._place()
        _reveal_smooth(self, was_vis)

    orig_cancel = voice_popup_cls._cancel

    def upgraded_cancel(self):
        if not self.isVisible() or not theme.modern() or motion.REDUCED_MOTION:
            return orig_cancel(self)
        from PySide6.QtCore import QEasingCurve, QPropertyAnimation
        from PySide6.QtWidgets import QGraphicsOpacityEffect
        eff = QGraphicsOpacityEffect(self._card)
        eff.setOpacity(1.0)
        self._card.setGraphicsEffect(eff)
        anim = QPropertyAnimation(eff, b"opacity", self)
        anim.setDuration(130)
        anim.setStartValue(1.0)
        anim.setEndValue(0.0)
        anim.setEasingCurve(QEasingCurve.OutCubic)

        def _done_close():
            try:
                self._card.setGraphicsEffect(None)
            except RuntimeError:
                pass
            orig_cancel(self)

        anim.finished.connect(_done_close)
        self._close_fade = anim
        anim.start()

    voice_popup_cls.__init__ = upgraded_init
    voice_popup_cls.show_ready = upgraded_ready
    voice_popup_cls.show_draft = upgraded_draft
    voice_popup_cls.show_status = upgraded_status
    voice_popup_cls.show_answer = upgraded_answer
    voice_popup_cls._cancel = upgraded_cancel

    # Upgrade TimerPopup with matching obsidian card & crisp tabular lime clock
    orig_t_init = timer_popup_cls.__init__
    orig_t_style = timer_popup_cls._apply_style

    def upgraded_timer_init(self):
        orig_t_init(self)
        if not theme.modern():
            return
        self.setFixedWidth(290)
        self.setStyleSheet(theme.STYLE)
        self.body.setStyleSheet(
            "color: #b6ff00; font-size: 18px; font-weight: 700; "
            "font-family: 'JetBrains Mono', Consolas, monospace; background: transparent;"
        )
        v = self._card.layout()
        if v is not None and v.count() > 0:
            head_item = v.itemAt(0)
            if head_item is not None and head_item.layout() is not None:
                hl = head_item.layout()
                for i in range(hl.count()):
                    w = hl.itemAt(i).widget()
                    if isinstance(w, QPushButton):
                        w.setText("✕")
                        w.setObjectName("popupCloseBtn")

    def upgraded_timer_style(self, alert: bool):
        if not theme.modern():
            return orig_t_style(self, alert)
        border = "2px solid #b6ff00" if alert else "1px solid #272d38"
        bg = "#141912" if alert else "#111318"
        self._card.setStyleSheet(
            f"QFrame#timerCard {{ background: {bg}; border: {border}; border-radius: 16px; }}"
            "QFrame#timerCard QLabel { background: transparent; border: none; }"
        )

    timer_popup_cls.__init__ = upgraded_timer_init
    timer_popup_cls._apply_style = upgraded_timer_style
