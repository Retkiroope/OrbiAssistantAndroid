"""ui_settings_upgrade.py — Categorizes SettingsDialog into 4 sleek Studio segmented tabs
with instant zero-lag switching and integrated Motion & Performance controls.
"""
from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtWidgets import QFrame, QHBoxLayout, QLabel, QPushButton, QScrollArea, QSlider

import orbi_motion as motion
import theme
from core import save_config
from lang import t


def _classify_section(title: str) -> str:
    up = title.upper()
    if any(k in up for k in ("VOICE", "ÄÄNI", "AANI", "WAKE", "WORD", "SANA")):
        return "voice"
    if any(k in up for k in ("AI ", "MODEL", "MALLI", "ACCOUNT", "TILI", "FOLDER", "KANSIO", "APP", "OHJELMA", "API", "WORK", "TYÖ")):
        return "ai"
    if any(k in up for k in ("IKEA", "TRÅDFRI", "TRADFRI", "LIGHT", "VALO", "REMOTE", "ETÄ", "HOME", "KOTI")):
        return "remote"
    return "general"


def install_settings_visual_upgrade(settings_cls) -> None:
    if getattr(settings_cls, "_orbi_v4_installed", False):
        return
    settings_cls._orbi_v4_installed = True
    orig_init = settings_cls.__init__

    def upgraded_init(self, win):
        orig_init(self, win)
        if not theme.modern():
            return

        self.setStyleSheet(theme.STYLE + "QDialog { background: #0F1115; }")
        if hasattr(self, "_inner"):
            self._inner.setStyleSheet("QWidget#settingsInner { background: transparent; }")
        self.setMinimumWidth(0)

        # Add compact Motion & Performance card inside the General section
        if hasattr(self, "_card") and hasattr(self, "_switch_row"):
            mv = self._card(t("MOTION & PERFORMANCE", "LIIKE & SUORITUSKYKY"))
            def _toggle_reduced(on: bool) -> None:
                self.cfg["reduced_motion"] = bool(on)
                motion.configure_from_cfg(self.cfg)
                save_config(self.cfg)

            self._switch_row(
                mv,
                t("Reduced motion", "Vähennetty liike"),
                t("Instant panels and low-CPU calm orb animation.", "Välittömät paneelit ja kevyt rauhallinen pallo."),
                bool(self.cfg.get("reduced_motion", False)),
                _toggle_reduced,
            )

            spd_row = QHBoxLayout()
            spd_row.setSpacing(10)
            spd_row.addLayout(
                self._text(
                    t("Side panel slide speed", "Sivupaneelin nopeus"),
                    t("Lower is snappier (120–360 ms).", "Pienempi on napakampi (120–360 ms)."),
                ),
                1,
            )
            ms_slider = QSlider(Qt.Horizontal)
            ms_slider.setRange(120, 360)
            ms_slider.setSingleStep(20)
            ms_slider.setFixedWidth(130)
            cur_ms = int(self.cfg.get("drawer_duration_ms", motion.DRAWER_DURATION_MS))
            ms_slider.setValue(max(120, min(360, cur_ms)))
            ms_lbl = QLabel(f"{ms_slider.value()} ms")
            ms_lbl.setFixedWidth(50)
            ms_lbl.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
            ms_lbl.setStyleSheet("color: #A3E635; font-family: Consolas, monospace; font-size: 11px; font-weight: 700;")

            def _on_ms(val: int) -> None:
                ms_lbl.setText(f"{val} ms")
                self.cfg["drawer_duration_ms"] = int(val)
                motion.configure_from_cfg(self.cfg)

            ms_slider.valueChanged.connect(_on_ms)
            ms_slider.sliderReleased.connect(lambda: save_config(self.cfg))
            spd_row.addWidget(ms_slider, 0, Qt.AlignVCenter)
            spd_row.addWidget(ms_lbl, 0, Qt.AlignVCenter)
            mv.addLayout(spd_row)

        # Pair up each (QLabel header, QFrame card) created in self.lay
        sections: list[tuple[str, list]] = []
        current_cat = "general"
        for i in range(self.lay.count()):
            w = self.lay.itemAt(i).widget()
            if w is None:
                continue
            if isinstance(w, QLabel) and w.objectName() == "title":
                current_cat = _classify_section(w.text())
                sections.append((current_cat, [w]))
            elif sections:
                sections[-1][1].append(w)
            else:
                sections.append(("general", [w]))

        outer = self.layout()
        if outer is None or not sections:
            return

        # Build 4-button Studio segmented bar right above the scroll area
        tab_bar = QFrame()
        tab_bar.setObjectName("settingsSegBar")
        th = QHBoxLayout(tab_bar)
        th.setContentsMargins(4, 4, 4, 4)
        th.setSpacing(4)

        cats = [
            ("general", t("General", "Yleiset")),
            ("voice", t("Voice", "Ääni")),
            ("ai", t("AI && PC", "AI && PC")),
            ("remote", t("Home && Remote", "Koti && Etä")),
        ]
        tab_btns: dict[str, QPushButton] = {}
        scroll_widget = None
        for i in range(outer.count()):
            w = outer.itemAt(i).widget()
            if isinstance(w, QScrollArea):
                scroll_widget = w
                break

        def _select_cat(cat_id: str) -> None:
            for k, b in tab_btns.items():
                b.setProperty("active", k == cat_id)
                b.style().unpolish(b)
                b.style().polish(b)
            inner = getattr(self, "_inner", None)
            if inner is not None:
                inner.setUpdatesEnabled(False)
            try:
                for sec_cat, widgets in sections:
                    vis = sec_cat == cat_id
                    for w in widgets:
                        w.setVisible(vis)
                if scroll_widget is not None:
                    scroll_widget.verticalScrollBar().setValue(0)
            finally:
                if inner is not None:
                    inner.setUpdatesEnabled(True)

        for cid, clabel in cats:
            btn = QPushButton(clabel)
            btn.setObjectName("settingsSegBtn")
            btn.setProperty("active", False)
            btn.setCursor(Qt.PointingHandCursor)
            btn.clicked.connect(lambda _=False, c=cid: _select_cat(c))
            th.addWidget(btn, 1)
            tab_btns[cid] = btn

        wl = QHBoxLayout()
        wl.setContentsMargins(14, 10, 14, 4)
        wl.addWidget(tab_bar)
        outer.insertLayout(0, wl)

        # Hide redundant giant neon "Done" button when embedded inside SidePanel
        if theme.EMBEDDING and outer.count() >= 2:
            foot_item = outer.itemAt(outer.count() - 1)
            if foot_item is not None and foot_item.layout() is not None:
                fl = foot_item.layout()
                fl.setContentsMargins(16, 6, 16, 10)
                for i in range(fl.count()):
                    w = fl.itemAt(i).widget()
                    if isinstance(w, QPushButton) and w.objectName() == "primary":
                        w.hide()

        _select_cat("general")

    settings_cls.__init__ = upgraded_init

