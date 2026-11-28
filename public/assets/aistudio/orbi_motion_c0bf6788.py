"""orbi_motion.py — Unified PySide6 motion constants and performance-safe animation helpers.
Synced with Orbi Studio Dark Cockpit tuning and config.json preferences.
"""
from __future__ import annotations

from PySide6.QtCore import QEasingCurve, QPropertyAnimation
from PySide6.QtWidgets import QGraphicsOpacityEffect, QScrollArea, QWidget

# Tuned Motion Constants (synced from Orbi Studio)
ORB_INERTIA_SEC = 0.14
ORB_SPRING_STIFFNESS = 240.0
ORB_PRESS_SCALE = 0.93
ORB_GLOW_INTENSITY = 1.00
DRAWER_DURATION_MS = 220
SMOOTH_SCROLL_MS = 180
REDUCED_MOTION = False

# Thresholds above which QGraphicsOpacityEffect forces costly CPU offscreen pixmap copies in Qt
_MAX_FADE_HEIGHT = 280
_MAX_FADE_CHILDREN = 18


def configure_from_cfg(cfg: dict | None) -> None:
    """Apply motion preferences from config.json immediately at startup or when changed in Settings."""
    global REDUCED_MOTION, DRAWER_DURATION_MS
    if not isinstance(cfg, dict):
        return
    REDUCED_MOTION = bool(cfg.get("reduced_motion", False))
    try:
        ms = int(cfg.get("drawer_duration_ms", 220))
        DRAWER_DURATION_MS = max(120, min(360, ms))
    except (TypeError, ValueError):
        DRAWER_DURATION_MS = 220


def duration(ms: int) -> int:
    """Return 1ms when reduced motion is enabled so state updates stay instant."""
    return 1 if REDUCED_MOTION else max(1, int(ms))


def fade_in_widget(widget: QWidget, ms: int = 180, start: float = 0.0) -> QPropertyAnimation | None:
    """Smooth OutExpo opacity reveal for lightweight widgets; automatically bypasses
    QGraphicsOpacityEffect on large/complex containers so Qt stays 100% hardware-crisp
    with zero offscreen software rasterization spikes."""
    if widget is None:
        return None

    existing = getattr(widget, "_orbi_fade_anim", None)
    if existing is not None:
        try:
            existing.stop()
        except RuntimeError:
            pass
        widget._orbi_fade_anim = None

    if REDUCED_MOTION:
        if widget.graphicsEffect() is not None:
            widget.setGraphicsEffect(None)
        return None

    # Guard against software offscreen rasterization on heavy subtrees (panels, long cards, settings)
    try:
        if widget.height() > _MAX_FADE_HEIGHT or len(widget.findChildren(QWidget)) > _MAX_FADE_CHILDREN:
            if widget.graphicsEffect() is not None:
                widget.setGraphicsEffect(None)
            return None
    except RuntimeError:
        return None

    eff = QGraphicsOpacityEffect(widget)
    eff.setOpacity(start)
    widget.setGraphicsEffect(eff)

    anim = QPropertyAnimation(eff, b"opacity", widget)
    anim.setDuration(duration(ms))
    anim.setStartValue(start)
    anim.setEndValue(1.0)
    anim.setEasingCurve(QEasingCurve.OutExpo)

    def _cleanup() -> None:
        try:
            if getattr(widget, "_orbi_fade_anim", None) is anim:
                widget._orbi_fade_anim = None
            widget.setGraphicsEffect(None)
        except RuntimeError:
            pass

    anim.finished.connect(_cleanup)
    widget._orbi_fade_anim = anim
    anim.start()
    return anim


def animate_height(widget: QWidget, target_height: int, ms: int = 180) -> QPropertyAnimation | None:
    """Smooth accordion expand/collapse for Thinking blocks and Live Activity Steps."""
    if widget is None:
        return None
    existing = getattr(widget, "_orbi_height_anim", None)
    if existing is not None:
        try:
            existing.stop()
        except RuntimeError:
            pass
        widget._orbi_height_anim = None

    target = max(0, int(target_height))
    if REDUCED_MOTION:
        widget.setMaximumHeight(target)
        return None

    anim = QPropertyAnimation(widget, b"maximumHeight", widget)
    anim.setDuration(duration(ms))
    anim.setStartValue(widget.height())
    anim.setEndValue(target)
    anim.setEasingCurve(QEasingCurve.OutExpo)
    widget._orbi_height_anim = anim
    anim.start()
    return anim


def smooth_scroll_to_bottom(scroll_area: QScrollArea, ms: int = SMOOTH_SCROLL_MS) -> None:
    """Ease scroll bar smoothly to the bottom instead of snapping abruptly."""
    bar = scroll_area.verticalScrollBar()
    end_val = bar.maximum()
    if REDUCED_MOTION or abs(end_val - bar.value()) < 4:
        bar.setValue(end_val)
        return

    existing = getattr(scroll_area, "_orbi_scroll_anim", None)
    if existing is not None:
        try:
            existing.stop()
        except RuntimeError:
            pass

    anim = QPropertyAnimation(bar, b"value", scroll_area)
    anim.setDuration(duration(ms))
    anim.setStartValue(bar.value())
    anim.setEndValue(end_val)
    anim.setEasingCurve(QEasingCurve.OutCubic)
    scroll_area._orbi_scroll_anim = anim
    anim.start()

