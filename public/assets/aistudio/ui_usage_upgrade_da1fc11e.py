"""ui_usage_upgrade.py — Animated quota meters & clean embedded layout for UsageDialog."""
from __future__ import annotations

from PySide6.QtCore import QEasingCurve, QPropertyAnimation, QRectF, Qt, QVariantAnimation
from PySide6.QtGui import QColor, QPainter
from PySide6.QtWidgets import QFrame, QHBoxLayout, QLabel, QProgressBar, QPushButton, QVBoxLayout

import orbi_motion as motion
import theme


def install_usage_visual_upgrade(usage_dialog_cls, usage_bar_cls) -> None:
    """Animate UsageBar fills with OutExpo easing and polish embedded UsageDialog inside SidePanel."""
    if getattr(usage_dialog_cls, "_orbi_v4_installed", False):
        return
    usage_dialog_cls._orbi_v4_installed = True

    orig_bar_init = usage_bar_cls.__init__

    def upgraded_bar_init(self, used: float):
        orig_bar_init(self, used)
        self._target_used = max(0.0, min(1.0, float(used)))
        self.used = 0.0 if (theme.modern() and not motion.REDUCED_MOTION) else self._target_used
        self.setFixedHeight(7)
        if theme.modern() and not motion.REDUCED_MOTION and self._target_used > 0:
            anim = QVariantAnimation(self)
            anim.setDuration(motion.duration(400))
            anim.setEasingCurve(QEasingCurve.OutExpo)
            anim.setStartValue(0.0)
            anim.setEndValue(self._target_used)
            anim.valueChanged.connect(lambda v: (setattr(self, "used", float(v)), self.update()))
            self._bar_anim = anim
            anim.start()

    def upgraded_bar_paint(self, _):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        p.setPen(Qt.NoPen)
        r = QRectF(self.rect())
        p.setBrush(QColor("#1F2430"))
        p.drawRoundedRect(r, 3.5, 3.5)
        if self.used > 0:
            color = "#EF4444" if self.used >= 0.9 else ("#F59E0B" if self.used >= 0.75 else "#A3E635")
            p.setBrush(QColor(color))
            p.drawRoundedRect(QRectF(r.x(), r.y(), max(7.0, r.width() * self.used), r.height()), 3.5, 3.5)

    usage_bar_cls.__init__ = upgraded_bar_init
    usage_bar_cls.paintEvent = upgraded_bar_paint

    orig_dlg_init = usage_dialog_cls.__init__

    def upgraded_dlg_init(self, parent, cfg, on_model, on_pro_model=None):
        orig_dlg_init(self, parent, cfg, on_model, on_pro_model=on_pro_model)
        if not theme.modern():
            return
        self.setStyleSheet(theme.STYLE + "QDialog { background: #0F1115; }")
        self.setMinimumWidth(0)
        outer = self.layout()
        if outer is not None and theme.EMBEDDING:
            # Hide duplicate top "USAGE & LIMITS" title and redundant bottom Close button
            if outer.count() > 0:
                first_w = outer.itemAt(0).widget()
                if isinstance(first_w, QLabel) and first_w.objectName() == "title":
                    first_w.hide()
            foot = outer.itemAt(outer.count() - 1)
            if foot is not None and foot.layout() is not None:
                fl = foot.layout()
                for i in range(fl.count()):
                    w = fl.itemAt(i).widget()
                    if isinstance(w, QPushButton) and w.objectName() == "primary":
                        w.hide()
                    elif isinstance(w, QPushButton):
                        w.setObjectName("stepsCopyAllBtn")

    usage_dialog_cls.__init__ = upgraded_dlg_init


class AnimatedQuotaRow(QFrame):
    """Single quota meter with tabular numeric readout and OutExpo fill animation."""

    def __init__(self, label: str, percent: int, detail: str, parent=None):
        super().__init__(parent)
        self.setObjectName("quotaRow")
        lay = QVBoxLayout(self)
        lay.setContentsMargins(0, 4, 0, 8)
        lay.setSpacing(5)

        top = QHBoxLayout()
        name = QLabel(label)
        name.setObjectName("quotaName")
        val = QLabel(f"{percent}%  ·  {detail}")
        val.setObjectName("quotaMetric")
        top.addWidget(name)
        top.addStretch()
        top.addWidget(val)
        lay.addLayout(top)

        self.bar = QProgressBar()
        self.bar.setRange(0, 100)
        self.bar.setValue(0)
        self.bar.setTextVisible(False)
        self.bar.setFixedHeight(7)
        self.bar.setObjectName("quotaBarWarn" if percent >= 80 else "quotaBar")
        lay.addWidget(self.bar)

        self._anim = QPropertyAnimation(self.bar, b"value", self)
        self._anim.setDuration(motion.duration(420))
        self._anim.setStartValue(0)
        self._anim.setEndValue(max(0, min(100, int(percent))))
        self._anim.setEasingCurve(QEasingCurve.OutExpo)
        self._anim.start()
