"""ui_orb.py — Android OrbiCoreCanvas-faithful reactive luminous orb for Windows & macOS (PySide6).
Drop-in compatible with Orb(level_fn, on_press, on_release) constructor, plus optional non-interactive mini mode.
"""
from __future__ import annotations

import math
import time

from PySide6.QtCore import QPointF, QRectF, Qt, QTimer
from PySide6.QtGui import QColor, QPainter, QPen, QRadialGradient
from PySide6.QtWidgets import QWidget

import orbi_motion as motion
from lang import t

ORB_SIZE = 148
ANDROID_LIME = "#B8FF00"
ANDROID_CYAN = "#38BDF8"
ANDROID_AMBER = "#FFB020"
ANDROID_CORAL = "#FF5A6E"

STATE_COLORS = {
    "idle": ANDROID_LIME,
    "listening": ANDROID_LIME,
    "thinking": ANDROID_AMBER,
    "speaking": ANDROID_CYAN,
    "error": ANDROID_CORAL,
}
# Precomputed (r, g, b) tuples to avoid allocating QColor on every tick
_STATE_RGB: dict[str, tuple[float, float, float]] = {
    k: (float(QColor(v).red()), float(QColor(v).green()), float(QColor(v).blue()))
    for k, v in STATE_COLORS.items()
}


class Orb(QWidget):
    """Android OrbiCoreCanvas reactive orb:
    - READY: calm breathing electric-lime luminous core + outer containment ring
    - LISTENING: live RMS audio-reactive ripple ring + electric-lime bloom
    - THINKING: rotating warm-amber 110° orbital arc sweep
    - SPEAKING: undulating luminous cyan voice ripple & pulsing core
    Zero background CPU when hidden/minimized.
    """

    ACTIVE_MS = 16    # 60 fps while active or settling
    IDLE_MS = 33      # 30 fps smooth idle breathing
    CALM_MS = 120     # ~8 fps in reduced-motion idle mode

    def __init__(self, level_fn=None, on_press=None, on_release=None, parent=None, interactive: bool = True):
        super().__init__(parent)
        self._interactive = bool(interactive and on_press is not None)
        self.setFixedSize(ORB_SIZE, ORB_SIZE)
        if self._interactive:
            self.setCursor(Qt.PointingHandCursor)
            self.setMouseTracking(True)
            self.setToolTip(t("Hold to talk", "Pidä pohjassa ja puhu"))
        self.setAttribute(Qt.WA_OpaquePaintEvent, False)

        self.level_fn = level_fn or (lambda: 0.0)
        self.on_press = on_press
        self.on_release = on_release

        self.state = "idle"
        self.loaded = False
        self.t = 0.0
        self.level = 0.0
        self.orbit = 0.0
        self._ready_flash = 0.0

        # Tactile hover & press spring state
        self._hovered = False
        self._pressed = False
        self._scale = 1.0
        self._scale_vel = 0.0

        # Floating-point RGB color state (smooth 260ms Android tween feel, zero per-tick allocations)
        self._rgb = list(_STATE_RGB["idle"])
        self._last_tick = time.perf_counter()

        self.timer = QTimer(self, timeout=self._tick)
        self.timer.start(self.ACTIVE_MS)

    def set_state(self, state: str) -> None:
        if state in STATE_COLORS and self.state != state:
            self.state = state
            if self.isVisible() and self.timer.interval() != self.ACTIVE_MS:
                self.timer.setInterval(self.ACTIVE_MS)

    def set_loaded(self, loaded: bool = True) -> None:
        if loaded and not self.loaded:
            self._ready_flash = 1.0
        self.loaded = loaded
        if self.isVisible():
            self.update()

    def showEvent(self, event) -> None:
        self._last_tick = time.perf_counter()
        if not self.timer.isActive():
            self.timer.start(self.ACTIVE_MS if self.state != "idle" else self.IDLE_MS)
        super().showEvent(event)

    def hideEvent(self, event) -> None:
        if self.timer.isActive():
            self.timer.stop()
        super().hideEvent(event)

    def enterEvent(self, event) -> None:
        if self._interactive:
            self._hovered = True
            if self.isVisible() and self.timer.interval() != self.ACTIVE_MS:
                self.timer.setInterval(self.ACTIVE_MS)
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._hovered = False
        super().leaveEvent(event)

    def mousePressEvent(self, event) -> None:
        if self._interactive and event.button() == Qt.LeftButton and self.on_press:
            self._pressed = True
            self.on_press()

    def mouseReleaseEvent(self, event) -> None:
        if self._interactive and event.button() == Qt.LeftButton and self.on_release:
            self._pressed = False
            self.on_release()

    def _tick(self) -> None:
        if not self.isVisible():
            self.timer.stop()
            return

        now = time.perf_counter()
        dt = min(0.05, max(0.001, now - self._last_tick))
        self._last_tick = now
        self.t += dt

        if self._ready_flash > 0.0:
            self._ready_flash = max(0.0, self._ready_flash - dt * 1.1)

        # Smooth RMS mic level (matching Android spring feel)
        target_lvl = max(0.0, min(1.0, float(self.level_fn()))) if self.state == "listening" else 0.0
        self.level += (target_lvl - self.level) * (1.0 - math.exp(-dt / 0.045))

        # Android 1400ms linear orbital sweep (~257 deg/sec)
        if not motion.REDUCED_MOTION:
            self.orbit = (self.orbit + 257.14 * dt) % 360.0

        # Critically damped spring for tactile press/hover scale
        target_scale = motion.ORB_PRESS_SCALE if self._pressed else (1.035 if self._hovered else 1.0)
        stiffness = motion.ORB_SPRING_STIFFNESS
        damping = 2.0 * math.sqrt(stiffness) * 0.82
        accel = (target_scale - self._scale) * stiffness - self._scale_vel * damping
        self._scale_vel += accel * dt
        self._scale += self._scale_vel * dt

        # Smooth RGB color tween (~260ms)
        tr, tg, tb = _STATE_RGB[self.state]
        k_col = 1.0 - math.exp(-dt / 0.11)
        self._rgb[0] += (tr - self._rgb[0]) * k_col
        self._rgb[1] += (tg - self._rgb[1]) * k_col
        self._rgb[2] += (tb - self._rgb[2]) * k_col

        self.update()
        settling = (
            abs(self._scale - target_scale) > 0.001
            or abs(self._scale_vel) > 0.01
            or abs(self._rgb[0] - tr) > 0.8
            or abs(self._rgb[1] - tg) > 0.8
            or abs(self._rgb[2] - tb) > 0.8
        )
        if self.state != "idle" or self._ready_flash > 0.0 or settling:
            want = self.ACTIVE_MS
        else:
            want = self.CALM_MS if motion.REDUCED_MOTION else self.IDLE_MS
        if self.timer.interval() != want:
            self.timer.setInterval(want)

    def paintEvent(self, _event) -> None:
        p = QPainter(self)
        p.setRenderHints(QPainter.Antialiasing | QPainter.SmoothPixmapTransform)

        w, h = float(self.width()), float(self.height())
        radius = (min(w, h) / 2.0) * self._scale
        center = QPointF(w / 2.0, h / 2.0)

        r = int(self._rgb[0])
        g = int(self._rgb[1])
        b = int(self._rgb[2])
        bright = motion.ORB_GLOW_INTENSITY * (1.0 if self.loaded or not self._interactive else 0.72)

        def col(alpha_f: float) -> QColor:
            return QColor(r, g, b, int(max(0.0, min(255.0, alpha_f * 255.0 * bright))))

        # Android breathing (1.8s) & fast pulse (0.62s)
        if motion.REDUCED_MOTION:
            breathe = 0.97
            pulse_fast = 0.94
        else:
            breathe = 0.97 + 0.07 * math.sin(self.t * (math.pi / 1.8))
            pulse_fast = 0.94 + 0.14 * math.sin(self.t * (math.pi / 0.62))

        if self.state == "idle":
            reactive_boost = breathe + self._ready_flash * 0.08
        elif self.state == "listening":
            reactive_boost = 0.92 + (self.level * 0.24) + ((pulse_fast - 0.94) * 0.25)
        elif self.state in ("thinking", "speaking"):
            reactive_boost = pulse_fast
        else:
            reactive_boost = 0.95

        # 1. Outer ambient bloom (OrbiCoreCanvas.kt)
        bloom = QRadialGradient(center, radius)
        bloom.setColorAt(0.0, col(0.22 if self.state == "idle" else 0.36))
        bloom.setColorAt(0.55, col(0.07))
        bloom.setColorAt(1.0, QColor(r, g, b, 0))
        p.setPen(Qt.NoPen)
        p.setBrush(bloom)
        p.drawEllipse(center, radius, radius)

        # 2. Audio-reactive ripple ring during LISTENING or SPEAKING (or startup ready flash)
        if self.state in ("listening", "speaking"):
            delta = (self.level * 0.22) if self.state == "listening" else ((pulse_fast - 0.80) * 0.5)
            ripple_r = min(radius * 0.96, radius * (0.72 + delta))
            p.setBrush(Qt.NoBrush)
            p.setPen(QPen(col(0.30), max(1.5, radius * 0.055)))
            p.drawEllipse(center, ripple_r, ripple_r)
        elif self._ready_flash > 0.01:
            ripple_r = min(radius * 0.96, radius * (0.72 + (1.0 - self._ready_flash) * 0.24))
            p.setBrush(Qt.NoBrush)
            p.setPen(QPen(col(0.45 * self._ready_flash), max(1.5, radius * 0.05)))
            p.drawEllipse(center, ripple_r, ripple_r)

        # 3. Precision outer containment ring (0.72 * radius)
        ring_r = radius * 0.72
        ring_stroke = max(1.6, radius * 0.075)
        p.setBrush(Qt.NoBrush)
        p.setPen(QPen(col(0.28 if self.state == "thinking" else 0.84), ring_stroke))
        p.drawEllipse(center, ring_r, ring_r)

        # 4. Rotating 110° orbital arc when THINKING
        if self.state == "thinking":
            arc_rect = QRectF(center.x() - ring_r, center.y() - ring_r, ring_r * 2.0, ring_r * 2.0)
            p.setPen(QPen(col(1.0), ring_stroke * 1.45, Qt.SolidLine, Qt.RoundCap))
            p.drawArc(arc_rect, int(-self.orbit * 16), -110 * 16)

        # 5. Luminous off-center radial-gradient inner core (White -> Primary -> Soft Primary)
        core_r = min(radius * 0.56, radius * 0.42 * reactive_boost)
        hi_pt = QPointF(center.x() - core_r * 0.18, center.y() - core_r * 0.18)
        core_grad = QRadialGradient(hi_pt, core_r * 1.15)
        core_grad.setColorAt(0.0, QColor(255, 255, 255, int(min(255, 240 * bright))))
        core_grad.setColorAt(0.48, col(0.95))
        core_grad.setColorAt(1.0, col(0.55))
        p.setPen(Qt.NoPen)
        p.setBrush(core_grad)
        p.drawEllipse(center, core_r, core_r)
