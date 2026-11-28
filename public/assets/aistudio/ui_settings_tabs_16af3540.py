"""ui_settings_tabs.py — Categorized tabbed Settings panel including the IDEAS.md
'Use learned Hey Orbi voice profile' toggle.
"""
from __future__ import annotations

from PySide6.QtCore import Qt, Signal
from PySide6.QtWidgets import (
    QCheckBox,
    QComboBox,
    QFrame,
    QHBoxLayout,
    QLabel,
    QSlider,
    QTabWidget,
    QVBoxLayout,
    QWidget,
)


class SettingsTabs(QWidget):
    """Drop-in categorized settings container for SidePanel."""

    config_changed = Signal(dict)

    def __init__(self, cfg: dict, parent=None):
        super().__init__(parent)
        self.cfg = cfg

        root = QVBoxLayout(self)
        root.setContentsMargins(14, 12, 14, 12)
        root.setSpacing(10)

        self.tabs = QTabWidget()
        self.tabs.setObjectName("settingsTabs")
        self.tabs.addTab(self._build_voice_tab(), "Voice & Wake")
        self.tabs.addTab(self._build_motion_tab(), "Motion & Look")
        self.tabs.addTab(self._build_remote_tab(), "Remote SSE")
        root.addWidget(self.tabs)

    def _build_voice_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setSpacing(12)

        self.wake_cb = QCheckBox('Listen for "Hey Orbi" wake word')
        self.wake_cb.setChecked(bool(self.cfg.get("wake_word_enabled", True)))
        self.wake_cb.toggled.connect(lambda v: self._set("wake_word_enabled", v))
        lay.addWidget(self.wake_cb)

        # IDEAS.md feature: toggle learned voice profile on/off without deleting it
        self.profile_cb = QCheckBox('Use learned "Hey Orbi" voice profile')
        self.profile_cb.setChecked(bool(self.cfg.get("wake_use_voice_profile", True)))
        self.profile_cb.setToolTip(
            "Turn off if the learned profile starts missing your voice or blocking other people."
        )
        self.profile_cb.toggled.connect(lambda v: self._set("wake_use_voice_profile", v))
        lay.addWidget(self.profile_cb)

        hint = QLabel(
            "When disabled, Orbi uses the base hey_orbi.onnx detector without strict speaker matching. "
            "Your saved voice profile stays intact so you can re-enable it anytime."
        )
        hint.setWordWrap(True)
        hint.setObjectName("mutedHint")
        lay.addWidget(hint)

        lay.addStretch()
        return w

    def _build_motion_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setSpacing(12)

        row = QHBoxLayout()
        row.addWidget(QLabel("Look theme"))
        look_box = QComboBox()
        look_box.addItems(["modern", "classic"])
        look_box.setCurrentText(str(self.cfg.get("look", "modern")))
        look_box.currentTextChanged.connect(lambda v: self._set("look", v))
        row.addWidget(look_box)
        lay.addLayout(row)

        reduced_cb = QCheckBox("Reduced motion (instant panels & calm orb)")
        reduced_cb.setChecked(bool(self.cfg.get("reduced_motion", False)))
        reduced_cb.toggled.connect(lambda v: self._set("reduced_motion", v))
        lay.addWidget(reduced_cb)

        sens_row = QHBoxLayout()
        sens_row.addWidget(QLabel("Drawer speed (ms)"))
        slider = QSlider(Qt.Horizontal)
        slider.setRange(140, 360)
        slider.setValue(int(self.cfg.get("drawer_duration_ms", 240)))
        slider.valueChanged.connect(lambda v: self._set("drawer_duration_ms", v))
        sens_row.addWidget(slider)
        lay.addLayout(sens_row)

        lay.addStretch()
        return w

    def _build_remote_tab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setSpacing(12)

        sse_cb = QCheckBox("Enable real-time SSE stream for Android Remote")
        sse_cb.setChecked(bool(self.cfg.get("remote_sse_enabled", True)))
        sse_cb.toggled.connect(lambda v: self._set("remote_sse_enabled", v))
        lay.addWidget(sse_cb)

        pin = str(self.cfg.get("remote_pin", "482916"))
        pin_lbl = QLabel(f"Pairing PIN:  {pin}")
        pin_lbl.setObjectName("monoValue")
        lay.addWidget(pin_lbl)

        lay.addStretch()
        return w

    def _set(self, key: str, value) -> None:
        self.cfg[key] = value
        self.config_changed.emit(self.cfg)
