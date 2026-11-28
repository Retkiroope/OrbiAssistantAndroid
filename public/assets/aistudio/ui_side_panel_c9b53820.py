"""ui_side_panel.py — Zero-snap OutExpo sliding side panel with Studio segmented tab header."""
from __future__ import annotations

from PySide6.QtCore import QEasingCurve, QRect, Qt, QVariantAnimation
from PySide6.QtWidgets import (
    QDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLayout,
    QPushButton,
    QSizePolicy,
    QVBoxLayout,
    QWidget,
)

import orbi_motion as motion
import theme
from lang import t

PANEL_WIDTH = 520


class SidePanel(QWidget):
    """Zero-snap sliding drawer beside Orbi with Studio segmented tabs & smooth OutExpo motion."""

    def __init__(self, win, panel_width: int = PANEL_WIDTH, margins=None, side: str = "right"):
        super().__init__(win)
        self.win = win
        self.panel_width = panel_width
        self.side = side
        self._margins = margins if margins is not None else (
            (10, 10, 0, 10) if side == "left" else (0, 10, 10, 10)
        )
        self.key = None
        self.page = None
        self.on_close = None
        self._anim = None
        self._closing = False
        self._shift = 0
        self._cache: dict[str, QWidget] = {}
        self._tab_btns: dict[str, QPushButton] = {}

        self.setSizePolicy(QSizePolicy.Fixed, QSizePolicy.Expanding)
        self.setFixedWidth(panel_width)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(*self._margins)
        outer.setSizeConstraint(QLayout.SetNoConstraint)

        self.frame = QFrame()
        self.frame.setObjectName("sidePanel")
        self.frame.setFixedWidth(panel_width - self._margins[0] - self._margins[2])
        outer.addWidget(self.frame)

        v = QVBoxLayout(self.frame)
        v.setContentsMargins(1, 1, 1, 1)
        v.setSpacing(0)

        head = QFrame()
        head.setObjectName("panelHead")
        h = QHBoxLayout(head)
        h.setContentsMargins(12, 8, 8, 8)
        h.setSpacing(4)

        self.title = QLabel("")
        self.title.setObjectName("panelTitle")

        if side == "right":
            # Studio Segmented Tab Bar directly in the right Side Panel header
            self.title.hide()
            tabs = [
                ("usage", t("Models", "Mallit"), "_open_usage"),
                ("steps", t("Steps", "Vaiheet"), "_open_steps"),
                ("chats", t("Chats", "Chatit"), "_open_chats"),
                ("home", t("Home", "Koti"), "_open_home"),
                ("settings", t("Settings", "Asetukset"), "_open_settings"),
            ]
            for tab_key, label, method_name in tabs:
                btn = QPushButton(label)
                btn.setObjectName("panelTabBtn")
                btn.setProperty("active", False)
                btn.setCursor(Qt.PointingHandCursor)

                def _make_nav(m_name=method_name):
                    def _go():
                        fn = getattr(self.win, m_name, None)
                        if callable(fn):
                            fn()
                    return _go

                btn.clicked.connect(_make_nav())
                h.addWidget(btn)
                self._tab_btns[tab_key] = btn
        else:
            h.addWidget(self.title)

        h.addStretch()

        close = QPushButton("✕")
        close.setObjectName("panelClose")
        close.setCursor(Qt.PointingHandCursor)
        close.setToolTip("Close (Esc)")
        close.clicked.connect(self.close_panel)
        h.addWidget(close)
        v.addWidget(head)

        self.body = QVBoxLayout()
        self.body.setContentsMargins(0, 0, 0, 0)
        v.addLayout(self.body, 1)
        self.hide()

    def _sync_tab_highlight(self) -> None:
        for k, btn in self._tab_btns.items():
            active = k == self.key
            btn.setProperty("active", active)
            btn.style().unpolish(btn)
            btn.style().polish(btn)

    def open_page(self, key: str, make, title: str, on_close=None, cache: bool = False):
        """Open a panel page; smoothly crossfade in place or smoothly reverse if closing.
        cache=True keeps the built page alive so reopening it (e.g. Settings) is instant."""
        if self.key == key and self.page is not None and self.isVisible() and not self._closing:
            return self.page

        if self._anim is not None:
            self._anim.stop()
            self._anim = None
        was_closing = self._closing
        self._closing = False

        already_open = self.isVisible() and not was_closing and self.width() >= self.panel_width - 4
        self._drop_page()

        page = self._cache.get(key) if cache else None
        if page is not None:
            page.setParent(self.frame, Qt.Widget)
            page.setMinimumWidth(0)
            page.setMaximumWidth(16777215)
            page.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            refresh = getattr(page, "refresh", None)
            if callable(refresh):
                try:
                    refresh()
                except Exception as exc:
                    print(f"  (side panel refresh: {exc})")
        else:
            theme.EMBEDDING.append(1)
            try:
                page = make()
            finally:
                theme.EMBEDDING.pop()

            page.setParent(self.frame, Qt.Widget)
            page.setMinimumWidth(0)
            page.setMaximumWidth(16777215)
            page.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            if isinstance(page, QDialog):
                page.setSizeGripEnabled(False)
                # CRITICAL ZERO-SNAP FIX: Intercept QDialog.done() so Done / Close / Esc
                # NEVER calls QDialog.hide() on frame 0 before our close slide starts!
                def _intercept_done(_result=0, _self=self, _p=page):
                    _self._page_finished(_p)
                page.done = _intercept_done
                page.finished.connect(lambda _=0, p=page: self._page_finished(p))
            if cache:
                self._cache[key] = page
                page._orbi_cached = True

        self.body.addWidget(page, 1)
        page.show()
        self.key, self.page, self.on_close = key, page, on_close
        self.title.setText(title)
        self._sync_tab_highlight()

        if not already_open:
            self._slide(True)
        return page

    def _page_finished(self, page) -> None:
        if page is self.page:
            self.close_panel()

    def _drop_page(self) -> None:
        page, cb = self.page, self.on_close
        self.key = self.page = self.on_close = None
        self._sync_tab_highlight()
        if page is not None:
            self.body.removeWidget(page)
            page.hide()
            if getattr(page, "_orbi_cached", False):
                pass                        # keep it alive (and parented) for the next open: no rebuild
            else:
                page.deleteLater()
        if cb:
            try:
                cb()
            except Exception as exc:
                print(f"  (side panel close: {exc})")

    def close_panel(self) -> None:
        if self._closing:
            return
        if not self.isVisible() and self.page is None:
            return
        if not self.isVisible():
            self._drop_page()
            return
        # Keep page visible inside clipping frame while sliding shut -> zero blanking snap!
        self._slide(False)

    def _slide(self, opening: bool) -> None:
        win = self.win
        extra = self.panel_width
        if self._anim is not None:
            self._anim.stop()
            self._anim = None

        self._closing = not opening
        cur = self.width() if self.isVisible() else 0
        full = win.isMaximized() or win.isFullScreen() or not win.isVisible() or win.isMinimized()
        g = win.geometry()

        inner_w = self.panel_width - self._margins[0] - self._margins[2]
        self.frame.setFixedWidth(inner_w)

        if full:
            if not theme.modern() or motion.REDUCED_MOTION:
                self.setFixedWidth(self.panel_width)
                if opening:
                    self.show()
                else:
                    self.hide()
                    self._drop_page()
                if hasattr(win, "_center_column"):
                    win._center_column()
                self._closing = False
                return

            start_w = cur if self.isVisible() else 0
            end_w = self.panel_width if opening else 0
            self.setFixedWidth(start_w)
            if opening:
                self.show()

            def step_full(val) -> None:
                self.setFixedWidth(max(0, int(val)))
                if hasattr(win, "_center_column"):
                    win._center_column()

            def done_full() -> None:
                self._anim = None
                self._closing = False
                if not opening:
                    self.hide()
                    self._drop_page()
                    if hasattr(win, "_on_panel_closed"):
                        win._on_panel_closed()
                self.setFixedWidth(self.panel_width)
                if hasattr(win, "_center_column"):
                    win._center_column()

            anim = QVariantAnimation(win)
            anim.setDuration(motion.duration(motion.DRAWER_DURATION_MS))
            anim.setEasingCurve(QEasingCurve.OutExpo)
            anim.setStartValue(start_w)
            anim.setEndValue(end_w)
            anim.valueChanged.connect(step_full)
            anim.finished.connect(done_full)
            self._anim = anim
            anim.start()
            return

        if opening:
            if theme.modern() and not motion.REDUCED_MOTION:
                self.setFixedWidth(cur)
            self.show()

        other = getattr(win, "left_side" if self.side == "right" else "side", None)
        other_w = other.width() if (other is not None and other is not self and other.isVisible()) else 0
        main_w = max(360, g.width() - cur - other_w)
        scr = win.screen().availableGeometry() if win.screen() else None
        if opening:
            if self.side == "left":
                ideal_x = g.x() - (extra - cur)
                target = QRect(ideal_x, g.y(), main_w + other_w + extra, g.height())
                if scr is not None and target.left() < scr.left():
                    target.moveLeft(scr.left())
                self._shift += g.x() - target.x()
            else:
                target = QRect(g.x(), g.y(), main_w + other_w + extra, g.height())
                if scr is not None and target.right() > scr.right():
                    target.moveLeft(max(scr.left(), scr.right() - target.width()))
                self._shift += g.x() - target.x()
        else:
            target = QRect(g.x() + self._shift, g.y(), main_w + other_w, g.height())
            self._shift = 0

        if not theme.modern() or motion.REDUCED_MOTION:
            self.setFixedWidth(self.panel_width)
            if not opening:
                self.hide()
                self._drop_page()
            self._closing = False
            self._fit_window(target)
            return

        self.setFixedWidth(cur)
        if hasattr(win, "main_col"):
            win.main_col.setFixedWidth(main_w)

        def step(rect: QRect) -> None:
            w = max(0, rect.width() - main_w)
            self.setFixedWidth(w)
            win.layout().activate()  # Required on Windows so minWidth shrinks smoothly every frame
            win.setGeometry(rect)

        def done() -> None:
            self._anim = None
            self._closing = False
            if hasattr(win, "main_col"):
                win.main_col.setMinimumWidth(0)
                win.main_col.setMaximumWidth(16777215)
            if not opening:
                self.hide()
                self._drop_page()
                if hasattr(win, "_on_panel_closed"):
                    win._on_panel_closed()
            self.setFixedWidth(self.panel_width)
            self._fit_window(target)

        anim = QVariantAnimation(win)
        anim.setDuration(motion.duration(motion.DRAWER_DURATION_MS))
        anim.setEasingCurve(QEasingCurve.OutExpo)
        anim.setStartValue(g)
        anim.setEndValue(target)
        anim.valueChanged.connect(step)
        anim.finished.connect(done)
        self._anim = anim
        anim.start()

    def _fit_window(self, rect: QRect) -> None:
        self.win.layout().activate()
        self.win.setGeometry(rect)
        if hasattr(self.win, "_center_column"):
            self.win._center_column()
