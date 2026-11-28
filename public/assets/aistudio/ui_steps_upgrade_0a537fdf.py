"""ui_steps_upgrade.py — Sleek Live Activity Trace cards + Saved Per-Answer Step History
for StepsPopup & ActivityDrawer. Auto-wired into ui_widgets.py.
"""
from __future__ import annotations

import hashlib
import json
import os
import re
import time
from pathlib import Path

from PySide6.QtCore import Qt, QTimer
from PySide6.QtWidgets import (
    QApplication,
    QFrame,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QSizePolicy,
    QVBoxLayout,
)

import orbi_motion as motion
import theme
from lang import t

_SIMPLE_TOOL_RE = re.compile(r"^[a-zA-Z0-9_.:-]{1,28}$")
_HISTORY_FILE = Path(__file__).parent / "step_history.json"
_HISTORY_KEEP = 25
_HISTORY_CACHE: list[dict] | None = None


def make_trace_key(chat_id: str, stamp: str, body_text: str) -> str:
    """Deterministic key tying a chat message to its saved step trace (works across reloads)."""
    norm = " ".join(str(body_text or "").split())[:180]
    digest = hashlib.sha1(norm.encode("utf-8", errors="replace")).hexdigest()[:12]
    return f"{chat_id or 'cur'}:{stamp or ''}:{digest}"


def _load_history() -> list[dict]:
    global _HISTORY_CACHE
    if _HISTORY_CACHE is not None:
        return _HISTORY_CACHE
    try:
        raw = json.loads(_HISTORY_FILE.read_text(encoding="utf-8"))
        if isinstance(raw, list):
            _HISTORY_CACHE = [x for x in raw if isinstance(x, dict) and x.get("steps")]
            return _HISTORY_CACHE
    except Exception:
        pass
    _HISTORY_CACHE = []
    return _HISTORY_CACHE


def _save_history(items: list[dict]) -> None:
    global _HISTORY_CACHE
    trimmed = items[-_HISTORY_KEEP:]
    _HISTORY_CACHE = trimmed
    tmp = str(_HISTORY_FILE) + ".tmp"
    try:
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(trimmed, f, indent=1, ensure_ascii=False)
        for i in range(4):
            try:
                os.replace(tmp, _HISTORY_FILE)
                return
            except PermissionError:
                if i == 3:
                    return
                time.sleep(0.04)
    except Exception:
        pass


def snapshot_drawer_steps(drawer) -> list[dict]:
    """Capture a clean, JSON-safe snapshot of ActivityDrawer.steps for a finished answer."""
    out: list[dict] = []
    now = time.time()
    for s in list(getattr(drawer, "steps", None) or []):
        if not isinstance(s, dict):
            continue
        status = str(s.get("status") or "done")
        dur = float(s.get("duration") or 0.0)
        if status == "running":
            status = "done"
            started = float(s.get("time") or now)
            dur = round(max(0.1, now - started), 1)
        out.append(
            {
                "desc": str(s.get("desc") or "Step"),
                "cmd": str(s.get("cmd") or ""),
                "status": status,
                "duration": round(dur, 1),
            }
        )
    return out


def save_trace(key: str, steps: list[dict], model: str = "", ts: str = "", preview: str = "") -> dict | None:
    """Save a task's step snapshot in memory + step_history.json (keeps newest 25 tasks)."""
    if not steps:
        return None
    total_dur = round(sum(float(s.get("duration") or 0.0) for s in steps), 1)
    clean_prev = " ".join(str(preview or "").split())[:90]
    rec = {
        "key": key,
        "model": str(model or ""),
        "ts": str(ts or ""),
        "preview": clean_prev,
        "total_dur": total_dur,
        "saved_at": time.time(),
        "steps": steps,
    }
    hist = [x for x in _load_history() if x.get("key") != key]
    hist.append(rec)
    _save_history(hist)
    return rec


def load_trace(key: str) -> dict | None:
    """Find a saved step trace by key (also falls back to matching digest if chat_id changed)."""
    hist = _load_history()
    for item in reversed(hist):
        if item.get("key") == key:
            return item
    parts = key.split(":")
    if len(parts) == 3 and parts[2]:
        suffix = ":" + parts[2]
        for item in reversed(hist):
            if str(item.get("key") or "").endswith(suffix):
                return item
    return None


def recent_traces(limit: int = 12) -> list[dict]:
    """Return newest-first saved task traces."""
    return list(reversed(_load_history()))[:limit]


def _clean_desc_and_cmd(desc: str, cmd: str) -> tuple[str, str, bool]:
    """Strip duplicate trailing '($cmd...)' from desc when cmd carries it, and detect if cmd is a short tool tag."""
    d = str(desc or "Step").strip()
    c = str(cmd or "").strip()
    if c and " (" in d and d.endswith(")"):
        prefix = d.rsplit(" (", 1)[0].strip()
        inside = d.rsplit(" (", 1)[1][:-1].strip().rstrip("….")
        if prefix and inside and (inside in c or c.startswith(inside[:18])):
            d = prefix
    is_tool_tag = bool(c) and bool(_SIMPLE_TOOL_RE.match(c)) and ("/" not in c) and ("\\" not in c)
    return d, c, is_tool_tag


def _status_visuals(status: str) -> tuple[str, str, str]:
    if status == "running":
        return "●", "#ffb020", "rgba(255, 176, 32, 0.16)"
    if status == "error":
        return "✕", "#ef4444", "rgba(239, 68, 68, 0.16)"
    if status == "skipped":
        return "⊘", "#ffb020", "rgba(255, 176, 32, 0.14)"
    return "✓", "#b6ff00", "rgba(182, 255, 0, 0.14)"


def install_steps_visual_upgrade(steps_popup_cls, activity_drawer_cls) -> None:
    """Upgrade StepsPopup (SidePanel + standalone window) and ActivityDrawer (inline dropdown + saved history)."""
    if getattr(steps_popup_cls, "_orbi_v3_installed", False):
        return
    steps_popup_cls._orbi_v3_installed = True

    orig_popup_init = steps_popup_cls.__init__

    def _active_trace_and_steps(self) -> tuple[dict | None, list[dict]]:
        saved = getattr(self.drawer, "_saved_view", None)
        if isinstance(saved, dict) and saved.get("steps"):
            return saved, saved["steps"]
        return None, list(getattr(self.drawer, "steps", None) or [])

    def upgraded_popup_init(self, drawer, embedded: bool = False):
        orig_popup_init(self, drawer, embedded=embedded)
        if not theme.modern():
            return
        lay = self.layout()
        if lay is not None:
            lay.setContentsMargins(14, 12, 14, 12)
            lay.setSpacing(10)

        self._trace_title_lbl = None

        # Clean trace header: "Live Activity Trace" + tabular step count (removes redundant pill)
        if embedded:
            self.summary.setObjectName("stepsMetaCount")
            if lay is not None and lay.count() > 0:
                head_item = lay.itemAt(0)
                if head_item is not None and head_item.layout() is not None:
                    hl = head_item.layout()
                    trace_lbl = QLabel(t("Live Activity Trace", "Live-vaiheiden loki"))
                    trace_lbl.setObjectName("stepsSectionTitle")
                    self._trace_title_lbl = trace_lbl
                    hl.insertWidget(0, trace_lbl)
            # Remove duplicate neon Close button when embedded inside SidePanel (already has ✕ top-right)
            if lay is not None and lay.count() > 2:
                foot_item = lay.itemAt(lay.count() - 1)
                if foot_item is not None and foot_item.layout() is not None:
                    fl = foot_item.layout()
                    for i in range(fl.count() - 1, -1, -1):
                        w = fl.itemAt(i).widget()
                        if isinstance(w, QPushButton) and w is not self.copy_all_btn:
                            w.hide()
            self.copy_all_btn.setObjectName("stepsCopyAllBtn")
            self.copy_all_btn.setText(t("Copy trace", "Kopioi loki"))
        else:
            self.setObjectName("stepsWindow")
            self.setStyleSheet(theme.STYLE)
            self.summary.setObjectName("stepsMetaCount")
            self.copy_all_btn.setObjectName("stepsCopyAllBtn")
            self.setMinimumWidth(460)
            self.resize(540, 460)

        # Compact Saved Task Trace banner (visible only when viewing a past answer's steps)
        banner = QFrame(self)
        banner.setObjectName("savedTraceBanner")
        bl = QHBoxLayout(banner)
        bl.setContentsMargins(10, 6, 8, 6)
        bl.setSpacing(6)

        self._saved_meta_lbl = QLabel("")
        self._saved_meta_lbl.setObjectName("savedTraceMeta")
        self._saved_meta_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        bl.addWidget(self._saved_meta_lbl, 1)

        self._prev_trace_btn = QPushButton("‹")
        self._prev_trace_btn.setObjectName("savedNavBtn")
        self._prev_trace_btn.setCursor(Qt.PointingHandCursor)
        self._prev_trace_btn.setToolTip(t("Older saved task", "Vanhempi tallennettu tehtävä"))
        self._prev_trace_btn.clicked.connect(lambda: self._step_history_nav(1))
        bl.addWidget(self._prev_trace_btn)

        self._next_trace_btn = QPushButton("›")
        self._next_trace_btn.setObjectName("savedNavBtn")
        self._next_trace_btn.setCursor(Qt.PointingHandCursor)
        self._next_trace_btn.setToolTip(t("Newer saved task", "Uudempi tallennettu tehtävä"))
        self._next_trace_btn.clicked.connect(lambda: self._step_history_nav(-1))
        bl.addWidget(self._next_trace_btn)

        self._live_btn = QPushButton(t("← Live", "← Live"))
        self._live_btn.setObjectName("backToLiveBtn")
        self._live_btn.setCursor(Qt.PointingHandCursor)
        self._live_btn.clicked.connect(lambda: self.drawer.show_live_trace())
        bl.addWidget(self._live_btn)

        banner.hide()
        self._saved_banner = banner
        if lay is not None:
            lay.insertWidget(1, banner)

        self.sync()

    def _step_history_nav(self, delta: int) -> None:
        hist = recent_traces(20)
        if not hist:
            return
        cur = getattr(self.drawer, "_saved_view", None)
        cur_key = cur.get("key") if isinstance(cur, dict) else None
        idx = next((i for i, h in enumerate(hist) if h.get("key") == cur_key), -1)
        new_idx = max(0, min(len(hist) - 1, idx + delta))
        self.drawer._saved_view = hist[new_idx]
        self.sync()

    def upgraded_copy_all(self):
        _, steps = _active_trace_and_steps(self)
        lines = []
        for i, s in enumerate(steps, 1):
            dur = f" ({s['duration']}s)" if s.get("duration") else ""
            cmd = f"\n    {s['cmd']}" if s.get("cmd") else ""
            lines.append(f"{i}. [{s.get('status', 'done')}] {s.get('desc', 'Step')}{dur}{cmd}")
        QApplication.clipboard().setText("\n".join(lines))
        self.copy_all_btn.setText(t("Copied ✓", "Kopioitu ✓"))
        QTimer.singleShot(1400, lambda: self.copy_all_btn.setText(t("Copy trace", "Kopioi loki")))

    def upgraded_sync(self):
        if not theme.modern():
            return
        inner_w = self.scroll.widget()
        if inner_w is not None:
            inner_w.setUpdatesEnabled(False)
        try:
            _upgraded_sync_body(self)
        finally:
            if inner_w is not None:
                inner_w.setUpdatesEnabled(True)

    def _upgraded_sync_body(self):
        while self.lay.count() > 1:
            item = self.lay.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        saved_rec, steps = _active_trace_and_steps(self)
        banner = getattr(self, "_saved_banner", None)
        title_lbl = getattr(self, "_trace_title_lbl", None)

        if saved_rec is not None:
            if title_lbl is not None:
                title_lbl.setText(t("Saved Task Trace", "Tallennettu vaiheloki"))
            if banner is not None:
                parts = [p for p in (saved_rec.get("model"), saved_rec.get("ts")) if p]
                label = " · ".join(parts) if parts else t("Saved answer", "Tallennettu vastaus")
                self._saved_meta_lbl.setText(label)
                if saved_rec.get("preview"):
                    self._saved_meta_lbl.setToolTip(saved_rec["preview"])
                hist = recent_traces(20)
                idx = next((i for i, h in enumerate(hist) if h.get("key") == saved_rec.get("key")), -1)
                self._prev_trace_btn.setEnabled(idx >= 0 and idx < len(hist) - 1)
                self._next_trace_btn.setEnabled(idx > 0)
                banner.show()
            self.scroll.follow = False
        else:
            if title_lbl is not None:
                title_lbl.setText(t("Live Activity Trace", "Live-vaiheiden loki"))
            if banner is not None:
                banner.hide()

        n = len(steps)
        running = any(s.get("status") == "running" for s in steps)
        total_dur = round(sum(float(s.get("duration") or 0) for s in steps), 1)
        if n == 0:
            self.summary.setText(t("0 steps", "0 vaihetta"))
            self.summary.setStyleSheet("color: #959ba6; background: transparent;")
        elif running:
            self.summary.setText(f"●  {n} {t('steps · live', 'vaihetta · käynnissä')}")
            self.summary.setStyleSheet("color: #ffb020; background: transparent;")
        else:
            dur_part = f" · {total_dur}s" if total_dur > 0 else ""
            self.summary.setText(f"{n} {t('steps', 'vaihetta')}{dur_part}")
            self.summary.setStyleSheet("color: #959ba6; background: transparent;")

        if not steps:
            empty = QLabel(
                t(
                    "No tool steps yet. Send a command to watch live step streaming, or click any past answer with steps.",
                    "Ei vielä työkaluaskelia. Lähetä komento tai klikkaa aiempaa vastausta nähdäksesi vaiheet.",
                )
            )
            empty.setObjectName("stepsEmptyBox")
            empty.setWordWrap(True)
            empty.setAlignment(Qt.AlignLeft | Qt.AlignVCenter)
            self.lay.insertWidget(0, empty)
            return

        for idx, s in enumerate(steps, 1):
            status = s.get("status", "done")
            is_running = status == "running"
            desc, cmd, is_tool_tag = _clean_desc_and_cmd(s.get("desc", ""), s.get("cmd", ""))

            card = QFrame()
            card.setObjectName("stepTraceCardRunning" if is_running else "stepTraceCard")
            cl = QVBoxLayout(card)
            cl.setContentsMargins(11, 9, 11, 9)
            cl.setSpacing(6)

            # Row 1: status dot + numbered title + tabular duration
            top = QHBoxLayout()
            top.setSpacing(8)
            glyph, fg, bg = _status_visuals(status)
            badge = QLabel(glyph)
            badge.setFixedSize(18, 18)
            badge.setAlignment(Qt.AlignCenter)
            badge.setStyleSheet(
                f"color: {fg}; background: {bg}; border-radius: 9px; font-size: 10px; font-weight: 800;"
            )
            top.addWidget(badge, 0, Qt.AlignTop)

            title_lbl = QLabel(f"{idx}. {desc}")
            title_lbl.setWordWrap(True)
            title_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            title_lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
            title_col = "#fca5a5" if status == "error" else ("#fcd34d" if status == "skipped" else "#f1f3f5")
            title_lbl.setStyleSheet(
                f"color: {title_col}; background: transparent; font-size: 12px; font-weight: 600;"
            )
            top.addWidget(title_lbl, 1)

            dur_val = s.get("duration", 0) or 0
            dur_txt = (
                "live…"
                if is_running
                else (t("skipped", "ohitettu") if status == "skipped" else (f"{dur_val:.1f}s" if dur_val > 0 else ""))
            )
            if dur_txt:
                dur = QLabel(dur_txt)
                dur.setObjectName("stepTraceDurRunning" if is_running else "stepTraceDur")
                top.addWidget(dur, 0, Qt.AlignTop)
            cl.addLayout(top)

            # Row 2: subtle tool tag OR real command strip with Copy button
            if cmd:
                if is_tool_tag:
                    meta = QHBoxLayout()
                    meta.setContentsMargins(26, 0, 0, 0)
                    meta.addStretch()
                    tool_lbl = QLabel(cmd)
                    tool_lbl.setObjectName("stepTraceToolTag")
                    meta.addWidget(tool_lbl)
                    cl.addLayout(meta)
                else:
                    cmd_row = QHBoxLayout()
                    cmd_row.setContentsMargins(26, 0, 0, 0)
                    cmd_row.setSpacing(6)
                    cmd_lbl = QLabel(cmd)
                    cmd_lbl.setObjectName("stepTraceCmd")
                    cmd_lbl.setWordWrap(True)
                    cmd_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
                    cmd_lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
                    cmd_row.addWidget(cmd_lbl, 1)

                    cbtn = QPushButton(t("Copy", "Kopioi"))
                    cbtn.setObjectName("stepTraceCopyBtn")
                    cbtn.setCursor(Qt.PointingHandCursor)

                    def _make_copy(btn=cbtn, txt=cmd):
                        def _do():
                            QApplication.clipboard().setText(txt)
                            btn.setText("✓")
                            QTimer.singleShot(1200, lambda: btn.setText(t("Copy", "Kopioi")))
                        return _do

                    cbtn.clicked.connect(_make_copy())
                    cmd_row.addWidget(cbtn, 0, Qt.AlignTop)
                    cl.addLayout(cmd_row)

            self.lay.insertWidget(self.lay.count() - 1, card)

        if saved_rec is not None:
            QTimer.singleShot(0, lambda: self.scroll.verticalScrollBar().setValue(0))

    steps_popup_cls.__init__ = upgraded_popup_init
    steps_popup_cls._sync = upgraded_sync
    steps_popup_cls._copy_all = upgraded_copy_all
    steps_popup_cls._step_history_nav = _step_history_nav

    # Upgrade inline ActivityDrawer (used in main window AND minimized VoicePopup)
    orig_create = activity_drawer_cls._create_step_widget
    orig_apply = activity_drawer_cls._apply_step_style
    orig_refresh = activity_drawer_cls._refresh_toggle_text
    orig_toggle = activity_drawer_cls.toggle
    orig_clear = activity_drawer_cls.clear_steps
    orig_open_panel = getattr(activity_drawer_cls, "_open_panel", None)

    def view_saved_trace(self, trace: dict) -> None:
        """Display a saved past answer's steps in the SidePanel without accidentally toggling it closed."""
        self._saved_view = trace
        panel_view = getattr(self, "_panel_view", None)
        if panel_view is not None and panel_view.isVisible():
            panel_view.sync()
            return
        win = self.window()
        if self.on_open_steps is not None and win is not None and not win.isMinimized():
            self.on_open_steps()
        elif hasattr(self, "open_popup"):
            self.open_popup()
        if getattr(self, "_panel_view", None) is not None:
            self._panel_view.sync()

    def show_live_trace(self) -> None:
        """Return the Steps panel to live streaming mode."""
        self._saved_view = None
        if getattr(self, "_panel_view", None) is not None:
            self._panel_view.sync()
        if getattr(self, "_popup", None) is not None and self._popup.isVisible():
            self._popup.sync()

    def upgraded_clear_steps(self):
        self._saved_view = None
        orig_clear(self)

    def upgraded_open_panel(self):
        self._saved_view = None
        if orig_open_panel is not None:
            orig_open_panel(self)

    def upgraded_create_step(self, s: dict):
        row = orig_create(self, s)
        idx = len(self.steps) + 1
        desc, _, _ = _clean_desc_and_cmd(s.get("desc", ""), s.get("cmd", ""))
        row._text_lbl.setText(f"{idx}. {desc}")
        row._text_lbl.setFont(theme.font(11, 500))
        row._dur_lbl.setStyleSheet(
            "color: #8b919d; background: transparent; font-family: Consolas, monospace; font-size: 11px;"
        )
        if self.isVisible() and self.expanded:
            motion.fade_in_widget(row, ms=170)
        return row

    def upgraded_apply_step(self, row, s: dict):
        orig_apply(self, row, s)
        status = s.get("status", "done")
        glyph, fg, bg = _status_visuals(status)
        row._icon_lbl.setText(glyph)
        row._icon_lbl.setStyleSheet(
            f"color: {fg}; background: {bg}; border-radius: 9px; font-size: 10px; font-weight: 800;"
        )
        if status == "running":
            row._dur_lbl.setText("live…")
            row._dur_lbl.setStyleSheet(
                "color: #ffb020; background: transparent; font-family: Consolas, monospace; font-size: 11px;"
            )
        elif status == "done":
            dur = s.get("duration", 0) or 0
            row._dur_lbl.setText(f"{dur:.1f}s" if dur > 0 else "")
            row._dur_lbl.setStyleSheet(
                "color: #8b919d; background: transparent; font-family: Consolas, monospace; font-size: 11px;"
            )

    def upgraded_refresh_toggle(self, finished: bool = False):
        orig_refresh(self, finished=finished)
        n = len(self.steps)
        if n == 0:
            return
        arrow = "▲" if self.expanded else "▼"
        skipped_count = sum(1 for s in self.steps if s["status"] == "skipped")
        err_count = sum(1 for s in self.steps if s["status"] == "error")
        skip_note = f" · {skipped_count} skipped" if skipped_count else ""
        self.pop_btn.setText("↗")
        if finished:
            tot = round(time.time() - (self.start_time or time.time()), 1)
            self.toggle_btn.setText(f"✓  {n} steps · {tot}s{skip_note}  {arrow}")
        else:
            self.toggle_btn.setText(f"●  Live Steps ({n}{skip_note})  {arrow}")

    def upgraded_toggle(self):
        if not theme.modern() or motion.REDUCED_MOTION or getattr(self, "instant", False):
            return orig_toggle(self)     # instant: the voice popup resizes around the list right away
        self.expanded = not self.expanded
        self._sync_scroll_height()
        self._refresh_toggle_text()
        if not self.steps:
            self.card.setVisible(False)
            return

        existing = getattr(self.card, "_orbi_height_anim", None)
        if existing is not None:
            existing.stop()

        target_h = self._scroll.height() + 14
        if self.expanded:
            self.card.setMaximumHeight(0)
            self.card.setVisible(True)
            anim = motion.animate_height(self.card, target_h, ms=190)
            anim.finished.connect(lambda: self.card.setMaximumHeight(16777215))
            self._scroll.follow = True
            QTimer.singleShot(0, self, self._scroll_to_bottom)
        else:
            cur_h = max(1, self.card.height())
            self.card.setMaximumHeight(cur_h)
            anim = motion.animate_height(self.card, 0, ms=165)

            def _after_close():
                if not self.expanded:
                    self.card.setVisible(False)
                    self.card.setMaximumHeight(16777215)

            anim.finished.connect(_after_close)

    activity_drawer_cls.view_saved_trace = view_saved_trace
    activity_drawer_cls.show_live_trace = show_live_trace
    activity_drawer_cls.clear_steps = upgraded_clear_steps
    if orig_open_panel is not None:
        activity_drawer_cls._open_panel = upgraded_open_panel
    activity_drawer_cls._create_step_widget = upgraded_create_step
    activity_drawer_cls._apply_step_style = upgraded_apply_step
    activity_drawer_cls._refresh_toggle_text = upgraded_refresh_toggle
    activity_drawer_cls.toggle = upgraded_toggle
