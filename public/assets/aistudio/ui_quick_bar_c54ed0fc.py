"""ui_quick_bar.py — Studio-styled Customizable Quick Commands Bar, Live Timers & Android Combo Builder."""
from __future__ import annotations

import uuid

from PySide6.QtCore import Qt, QTimer, Signal
from PySide6.QtWidgets import (
    QComboBox,
    QDialog,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QScrollArea,
    QSlider,
    QVBoxLayout,
    QWidget,
)

import orbi_combos as combos
import orbi_motion as motion
import theme
from lang import t


def format_mmss(seconds: int) -> str:
    m, s = divmod(max(0, int(seconds)), 60)
    h, m = divmod(m, 60)
    return f"{h}:{m:02d}:{s:02d}" if h else f"{m:02d}:{s:02d}"


class TimerChip(QFrame):
    """Live ticking tabular countdown widget with Pause / +5m / Close."""

    removed = Signal(object)

    def __init__(self, label: str, total_sec: int, parent=None):
        super().__init__(parent)
        self.setObjectName("timerChip")
        self.label_text = label
        self.remaining = max(1, int(total_sec))
        self.paused = False

        lay = QHBoxLayout(self)
        lay.setContentsMargins(10, 4, 6, 4)
        lay.setSpacing(6)

        icon = QLabel("⏱")
        icon.setStyleSheet("color: #A3E635; background: transparent; font-size: 12px;")
        self.name_lbl = QLabel(label)
        self.name_lbl.setObjectName("timerName")

        self.time_lbl = QLabel(format_mmss(self.remaining))
        self.time_lbl.setObjectName("timerClock")

        self.pause_btn = QPushButton("Pause")
        self.pause_btn.setObjectName("timerMiniBtn")
        self.pause_btn.setCursor(Qt.PointingHandCursor)
        self.pause_btn.clicked.connect(self.toggle_pause)

        self.add_btn = QPushButton("+5m")
        self.add_btn.setObjectName("timerMiniBtn")
        self.add_btn.setCursor(Qt.PointingHandCursor)
        self.add_btn.clicked.connect(lambda: self.add_seconds(300))

        close_btn = QPushButton("✕")
        close_btn.setObjectName("timerMiniBtn")
        close_btn.setCursor(Qt.PointingHandCursor)
        close_btn.clicked.connect(lambda: self.removed.emit(self))

        for w in (icon, self.name_lbl, self.time_lbl, self.pause_btn, self.add_btn, close_btn):
            lay.addWidget(w)

        self._ticker = QTimer(self, timeout=self._tick)
        self._ticker.start(1000)

    def toggle_pause(self) -> None:
        self.paused = not self.paused
        self.pause_btn.setText("Resume" if self.paused else "Pause")

    def add_seconds(self, sec: int) -> None:
        self.remaining += sec
        self.time_lbl.setText(format_mmss(self.remaining))

    def _tick(self) -> None:
        if self.paused or self.remaining <= 0:
            return
        self.remaining -= 1
        self.time_lbl.setText(format_mmss(self.remaining))


class QuickBarBuilderDialog(QDialog):
    """Android-inspired Custom Instant Commands & Quick Bar Builder."""

    def __init__(self, items: list[dict[str, str]], on_save, on_test, parent=None):
        super().__init__(parent)
        self.items = [dict(x) for x in items]
        self.on_save = on_save
        self.on_test = on_test
        self._editing_id: str | None = None

        self.setWindowTitle(t("Customize Quick Bar & Combos", "Muokkaa pikapalkkia & komboja"))
        self.setStyleSheet(theme.STYLE)
        self.setMinimumSize(580, 600)
        self.resize(620, 660)
        theme.dark_title_bar(self)

        root = QVBoxLayout(self)
        root.setContentsMargins(16, 14, 16, 14)
        root.setSpacing(12)

        # Header
        hdr = QHBoxLayout()
        title = QLabel(t("Customize Quick Bar & Instant Combos", "Muokkaa pikapalkkia & pikakomboja"))
        title.setStyleSheet("color: #f1f3f5; font-size: 15px; font-weight: 800; background: transparent;")
        hdr.addWidget(title)
        hdr.addStretch()
        reset_btn = QPushButton(t("Reset defaults", "Palauta oletukset"))
        reset_btn.setObjectName("stepsCopyAllBtn")
        reset_btn.setCursor(Qt.PointingHandCursor)
        reset_btn.clicked.connect(self._reset_defaults)
        hdr.addWidget(reset_btn)
        root.addLayout(hdr)

        # Active Quick Bar list (reorder / edit / remove)
        active_lbl = QLabel(t("ACTIVE BAR SHORTCUTS (click ◀ ▶ to reorder)", "AKTIIVISET PIKAPAINIKKEET (järjestä ◀ ▶)"))
        active_lbl.setStyleSheet("color: #8b919d; font-size: 10px; font-weight: 700; letter-spacing: 0.6px; background: transparent;")
        root.addWidget(active_lbl)

        list_scroll = QScrollArea()
        list_scroll.setWidgetResizable(True)
        list_scroll.setFixedHeight(165)
        list_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        list_scroll.setStyleSheet("QScrollArea { background: #12151C; border: 1px solid #242936; border-radius: 10px; }")
        self._list_inner = QWidget()
        self._list_inner.setObjectName("comboListInner")
        self._list_inner.setStyleSheet("QWidget#comboListInner { background: transparent; }")
        self._list_lay = QVBoxLayout(self._list_inner)
        self._list_lay.setContentsMargins(8, 8, 8, 8)
        self._list_lay.setSpacing(5)
        self._list_lay.addStretch()
        list_scroll.setWidget(self._list_inner)
        root.addWidget(list_scroll)

        # Combo Builder Card (Android-style parameterized + instant chips + live green step preview)
        builder = QFrame()
        builder.setObjectName("assistantCard")
        bv = QVBoxLayout(builder)
        bv.setContentsMargins(14, 12, 14, 12)
        bv.setSpacing(10)

        btitle = QLabel(t("Create / Edit Chained Command Combo", "Luo tai muokkaa ketjutettu pikakombo"))
        btitle.setStyleSheet("color: #A3E635; font-size: 12px; font-weight: 700; background: transparent;")
        bv.addWidget(btitle)

        # Row: Button label + Voice trigger + Accent
        meta_row = QHBoxLayout()
        meta_row.setSpacing(8)
        self.label_in = QLineEdit()
        self.label_in.setPlaceholderText(t("Button label (e.g. 🎮 Gaming)", "Painikkeen nimi (esim. 🎮 Pelitila)"))
        self.trigger_in = QLineEdit()
        self.trigger_in.setPlaceholderText(t("Voice trigger (e.g. gaming mode)", "Äänikomento (esim. pelitila)"))
        self.accent_box = QComboBox()
        self.accent_box.addItems(["lime", "cyan", "amber", "neutral"])
        self.accent_box.setFixedWidth(92)
        meta_row.addWidget(self.label_in, 1)
        meta_row.addWidget(self.trigger_in, 1)
        meta_row.addWidget(self.accent_box)
        bv.addLayout(meta_row)

        # Parameterized Chips
        p_lbl = QLabel(t("PARAMETERIZED BLOCKS (click to pick value & append)", "MUOKATTAVAT PALIKAT (klikkaa ja lisää)"))
        p_lbl.setStyleSheet("color: #8b919d; font-size: 10px; font-weight: 700; background: transparent;")
        bv.addWidget(p_lbl)

        p_row = QHBoxLayout()
        p_row.setSpacing(6)
        for p_label, p_kind in [
            ("+ Open <app>", "open"),
            ("+ Volume <%>", "volume"),
            ("+ Lights", "lights"),
            ("+ Wait <sec>", "wait"),
            ("+ Timer", "timer"),
            ("+ YouTube", "youtube"),
            ("+ Settings", "settings"),
        ]:
            btn = QPushButton(p_label)
            btn.setObjectName("comboParamChip")
            btn.setCursor(Qt.PointingHandCursor)
            btn.clicked.connect(lambda _=False, k=p_kind: self._open_param_picker(k))
            p_row.addWidget(btn)
        bv.addLayout(p_row)

        # Compact inline Parameter Picker host (shown only when a parameterized chip is clicked)
        self.picker_frame = QFrame()
        self.picker_frame.setObjectName("comboPickerBox")
        self.picker_lay = QHBoxLayout(self.picker_frame)
        self.picker_lay.setContentsMargins(10, 7, 10, 7)
        self.picker_lay.setSpacing(6)
        self.picker_frame.hide()
        bv.addWidget(self.picker_frame)

        # One-Tap Instant Chips
        i_lbl = QLabel(t("ONE-TAP INSTANT BLOCKS", "YHDEN KLIKKAUKSEN PIKAPALIKAT"))
        i_lbl.setStyleSheet("color: #8b919d; font-size: 10px; font-weight: 700; background: transparent;")
        bv.addWidget(i_lbl)

        grid = QGridLayout()
        grid.setSpacing(5)
        instant_blocks = [
            ("+ Mute", "mute"),
            ("+ Vol +", "volume up"),
            ("+ Vol −", "volume down"),
            ("+ Play/Pause", "play pause"),
            ("+ Next song", "next track"),
            ("+ Time", "what time is it"),
            ("+ Battery", "battery status"),
            ("+ Clipboard", "read clipboard"),
            ("+ Flip coin", "flip a coin"),
            ("+ Roll d20", "roll d20"),
        ]
        for idx, (lbl, phrase) in enumerate(instant_blocks):
            b = QPushButton(lbl)
            b.setObjectName("comboInstantChip")
            b.setCursor(Qt.PointingHandCursor)
            b.clicked.connect(lambda _=False, ph=phrase: self._append_phrase(ph))
            grid.addWidget(b, idx // 5, idx % 5)
        bv.addLayout(grid)

        # Combined Sentence Input
        self.cmd_in = QLineEdit()
        self.cmd_in.setPlaceholderText(
            t("Combined sentence: e.g. set volume to 35, dim lights and open spotify",
              "Yhdistetty komento: esim. set volume to 35, dim lights and open spotify")
        )
        self.cmd_in.textChanged.connect(self._update_preview)
        bv.addWidget(self.cmd_in)

        # Live Green Step Preview (Android signature!)
        self.preview_lbl = QLabel("")
        self.preview_lbl.setObjectName("comboPreviewPill")
        self.preview_lbl.setWordWrap(True)
        self.preview_lbl.hide()
        bv.addWidget(self.preview_lbl)

        # Builder action buttons
        act = QHBoxLayout()
        test_btn = QPushButton(t("▶ Test now", "▶ Testaa nyt"))
        test_btn.setObjectName("stepsCopyAllBtn")
        test_btn.setCursor(Qt.PointingHandCursor)
        test_btn.clicked.connect(lambda: self.on_test(self.cmd_in.text().strip()) if self.cmd_in.text().strip() else None)
        clear_btn = QPushButton(t("Clear", "Tyhjennä"))
        clear_btn.setObjectName("stepsCopyAllBtn")
        clear_btn.setCursor(Qt.PointingHandCursor)
        clear_btn.clicked.connect(self._clear_form)
        self.add_btn = QPushButton(t("+ Add to Quick Bar", "+ Lisää pikapalkkiin"))
        self.add_btn.setObjectName("primary")
        self.add_btn.setCursor(Qt.PointingHandCursor)
        self.add_btn.clicked.connect(self._save_item)
        act.addWidget(test_btn)
        act.addWidget(clear_btn)
        act.addStretch()
        act.addWidget(self.add_btn)
        bv.addLayout(act)

        root.addWidget(builder)

        # Bottom Save & Close
        foot = QHBoxLayout()
        foot.addStretch()
        done_btn = QPushButton(t("Done", "Valmis"))
        done_btn.setObjectName("primary")
        done_btn.setCursor(Qt.PointingHandCursor)
        done_btn.clicked.connect(self.accept)
        foot.addWidget(done_btn)
        root.addLayout(foot)

        self._render_list()

    def _append_phrase(self, phrase: str) -> None:
        cur = self.cmd_in.text().strip()
        if not cur:
            self.cmd_in.setText(phrase)
        else:
            sep = ", " if "," in cur or " and " not in cur else " and "
            self.cmd_in.setText(f"{cur.rstrip(', ')}{sep}{phrase}")
        self.picker_frame.hide()

    def _clear_picker(self) -> None:
        while self.picker_lay.count():
            it = self.picker_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

    def _open_param_picker(self, kind: str) -> None:
        self._clear_picker()
        if kind == "open":
            for app_name in ("Spotify", "Chrome", "Discord", "Steam", "VS Code", "Notepad"):
                b = QPushButton(app_name)
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, a=app_name: self._append_phrase(f"open {a}"))
                self.picker_lay.addWidget(b)
            custom = QLineEdit()
            custom.setPlaceholderText("Custom app…")
            custom.returnPressed.connect(lambda: self._append_phrase(f"open {custom.text().strip()}") if custom.text().strip() else None)
            self.picker_lay.addWidget(custom, 1)
        elif kind == "volume":
            for pct in (0, 25, 50, 75, 100):
                b = QPushButton(f"{pct}%")
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, p=pct: self._append_phrase(f"set volume to {p}"))
                self.picker_lay.addWidget(b)
            sl = QSlider(Qt.Horizontal)
            sl.setRange(0, 100)
            sl.setValue(40)
            lbl = QLabel("40%")
            lbl.setStyleSheet("color: #A3E635; font-family: Consolas, monospace; font-weight: 700; min-width: 34px; background: transparent; border: none;")
            sl.valueChanged.connect(lambda v: lbl.setText(f"{v}%"))
            add_v = QPushButton("Add")
            add_v.setObjectName("stepsCopyAllBtn")
            add_v.setCursor(Qt.PointingHandCursor)
            add_v.clicked.connect(lambda: self._append_phrase(f"set volume to {sl.value()}"))
            self.picker_lay.addWidget(sl, 1)
            self.picker_lay.addWidget(lbl)
            self.picker_lay.addWidget(add_v)
        elif kind == "lights":
            for txt, cmd in [("Toggle", "toggle lights"), ("On", "lights on"), ("Off", "lights off"), ("Dim 30%", "lights 30%"), ("100%", "lights 100%")]:
                b = QPushButton(txt)
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, c=cmd: self._append_phrase(c))
                self.picker_lay.addWidget(b)
        elif kind == "wait":
            for txt, cmd in [("1s", "wait 1s"), ("2s", "wait 2s"), ("3s", "wait 3s"), ("5s", "wait 5s"), ("10s", "wait 10s")]:
                b = QPushButton(txt)
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, c=cmd: self._append_phrase(c))
                self.picker_lay.addWidget(b)
            sec_in = QLineEdit()
            sec_in.setPlaceholderText("sec…")
            sec_in.setFixedWidth(64)
            sec_in.returnPressed.connect(lambda: self._append_phrase(f"wait {sec_in.text().strip()}s") if sec_in.text().strip() else None)
            self.picker_lay.addWidget(sec_in)
        elif kind == "timer":
            for txt, cmd in [("1m", "timer 1 minute"), ("5m", "timer 5 minutes"), ("10m", "timer 10 minutes"), ("15m", "timer 15 minutes"), ("30m", "timer 30 minutes")]:
                b = QPushButton(txt)
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, c=cmd: self._append_phrase(c))
                self.picker_lay.addWidget(b)
            num = QLineEdit()
            num.setPlaceholderText("min…")
            num.setFixedWidth(64)
            num.returnPressed.connect(lambda: self._append_phrase(f"timer {num.text().strip()} minutes") if num.text().strip() else None)
            self.picker_lay.addWidget(num)
        elif kind == "youtube":
            q = QLineEdit()
            q.setPlaceholderText("YouTube search query…")
            go = QPushButton("Add")
            go.setObjectName("stepsCopyAllBtn")
            go.setCursor(Qt.PointingHandCursor)
            go.clicked.connect(lambda: self._append_phrase(f"youtube {q.text().strip()}") if q.text().strip() else None)
            q.returnPressed.connect(go.click)
            self.picker_lay.addWidget(q, 1)
            self.picker_lay.addWidget(go)
        elif kind == "settings":
            for pg in ("Wi-Fi", "Bluetooth", "Display", "Sound", "Apps"):
                b = QPushButton(pg)
                b.setObjectName("stepsCopyAllBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(lambda _=False, p=pg: self._append_phrase(f"open {p.lower()} settings"))
                self.picker_lay.addWidget(b)

        self.picker_frame.show()
        motion.fade_in_widget(self.picker_frame, ms=140, start=0.2)

    def _update_preview(self) -> None:
        txt = self.cmd_in.text().strip()
        if not txt:
            self.preview_lbl.hide()
            return
        steps = combos.preview_steps(txt)
        chain = "  →  ".join(steps)
        self.preview_lbl.setText(f"✓  Instant offline ({len(steps)} step{'s' if len(steps) != 1 else ''}):  {chain}")
        self.preview_lbl.show()

    def _clear_form(self) -> None:
        self._editing_id = None
        self.label_in.clear()
        self.trigger_in.clear()
        self.cmd_in.clear()
        self.accent_box.setCurrentText("lime")
        self.add_btn.setText(t("+ Add to Quick Bar", "+ Lisää pikapalkkiin"))

    def _save_item(self) -> None:
        cmd = self.cmd_in.text().strip()
        if not cmd:
            return
        lbl = self.label_in.text().strip() or cmd[:16]
        trig = self.trigger_in.text().strip()
        acc = self.accent_box.currentText()
        if self._editing_id:
            for it in self.items:
                if it.get("id") == self._editing_id:
                    it.update({"label": lbl, "cmd": cmd, "trigger": trig, "accent": acc})
                    break
        else:
            self.items.append({"id": f"c_{uuid.uuid4().hex[:6]}", "label": lbl, "cmd": cmd, "trigger": trig, "accent": acc})
        self._clear_form()
        self.on_save(self.items)
        self._render_list()

    def _reset_defaults(self) -> None:
        self.items = [dict(x) for x in combos.DEFAULT_QUICK_ITEMS]
        self.on_save(self.items)
        self._render_list()

    def _move(self, idx: int, delta: int) -> None:
        nxt = idx + delta
        if 0 <= nxt < len(self.items):
            self.items[idx], self.items[nxt] = self.items[nxt], self.items[idx]
            self.on_save(self.items)
            self._render_list()

    def _edit(self, item: dict[str, str]) -> None:
        self._editing_id = item.get("id")
        self.label_in.setText(item.get("label", ""))
        self.trigger_in.setText(item.get("trigger", ""))
        self.cmd_in.setText(item.get("cmd", ""))
        self.accent_box.setCurrentText(item.get("accent", "neutral"))
        self.add_btn.setText(t("Save changes", "Tallenna muutokset"))

    def _delete(self, idx: int) -> None:
        if 0 <= idx < len(self.items):
            self.items.pop(idx)
            self.on_save(self.items)
            self._render_list()

    def _render_list(self) -> None:
        while self._list_lay.count() > 1:
            it = self._list_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        for i, item in enumerate(self.items):
            row_f = QFrame()
            row_f.setObjectName("comboRowCard")
            row_f.setStyleSheet("QFrame#comboRowCard { background: #161A22; border: 1px solid #242936; border-radius: 8px; }")
            rl = QHBoxLayout(row_f)
            rl.setContentsMargins(10, 5, 8, 5)
            rl.setSpacing(6)

            lbl = QLabel(item.get("label", ""))
            lbl.setStyleSheet("color: #f1f3f5; font-weight: 700; font-size: 12px; background: transparent; border: none;")
            cmd_lbl = QLabel(item.get("cmd", ""))
            cmd_lbl.setStyleSheet("color: #8b919d; font-family: Consolas, monospace; font-size: 11px; background: transparent; border: none;")

            rl.addWidget(lbl)
            rl.addWidget(cmd_lbl, 1)

            for glyph, cb in [
                ("◀", lambda _=False, ix=i: self._move(ix, -1)),
                ("▶", lambda _=False, ix=i: self._move(ix, 1)),
                ("✎", lambda _=False, itm=item: self._edit(itm)),
                ("✕", lambda _=False, ix=i: self._delete(ix)),
            ]:
                b = QPushButton(glyph)
                b.setObjectName("timerMiniBtn")
                b.setCursor(Qt.PointingHandCursor)
                b.clicked.connect(cb)
                rl.addWidget(b)

            self._list_lay.insertWidget(self._list_lay.count() - 1, row_f)


class QuickCommandsBar(QFrame):
    """Studio-styled customizable Quick Bar (Volume, Media, Lights, Timers & custom Android-style Combos)."""

    command_triggered = Signal(str)

    def __init__(self, cfg: dict | None = None, parent=None):
        super().__init__(parent)
        self.cfg = cfg
        self.items = combos.load_quick_items(cfg)
        self.setObjectName("quickBarContainer")

        outer = QVBoxLayout(self)
        outer.setContentsMargins(8, 7, 8, 7)
        outer.setSpacing(6)

        self.btn_row = QHBoxLayout()
        self.btn_row.setContentsMargins(0, 0, 0, 0)
        self.btn_row.setSpacing(6)
        outer.addLayout(self.btn_row)

        self.timers_wrap = QWidget()
        self.timers_box = QHBoxLayout(self.timers_wrap)
        self.timers_box.setContentsMargins(0, 0, 0, 0)
        self.timers_box.setSpacing(6)
        self.timers_box.addStretch()
        self.timers_wrap.hide()
        outer.addWidget(self.timers_wrap)

        self._rebuild_buttons()

    def _rebuild_buttons(self) -> None:
        self.setUpdatesEnabled(False)
        try:
            while self.btn_row.count():
                it = self.btn_row.takeAt(0)
                if it.widget():
                    it.widget().deleteLater()

            ordered = combos.ranked_quick_items(self.cfg, self.items)
            for item in ordered:
                btn = QPushButton(item.get("label", ""))
                acc = item.get("accent", "neutral")
                btn.setObjectName(
                    "quickCmdAmber" if acc == "amber"
                    else "quickCmdLime" if acc == "lime"
                    else "quickCmdCyan" if acc == "cyan"
                    else "quickCmdBtn"
                )
                btn.setCursor(Qt.PointingHandCursor)
                tip = item.get("cmd", "")
                if item.get("trigger"):
                    tip += f"  (voice: \"{item['trigger']}\")"
                uses = combos.quick_usage_count(self.cfg, item.get("cmd", ""))
                if uses > 0:
                    tip += f"  ·  {uses}×"
                btn.setToolTip(tip)
                btn.clicked.connect(lambda _=False, c=item["cmd"]: self.command_triggered.emit(c))
                self.btn_row.addWidget(btn)

            self.btn_row.addStretch()

            edit_btn = QPushButton(t("✎ Edit", "✎ Muokkaa"))
            edit_btn.setObjectName("quickEditBtn")
            edit_btn.setCursor(Qt.PointingHandCursor)
            edit_btn.setToolTip(t("Customize Quick Bar & add command combos", "Muokkaa pikapalkkia & lisää komboja"))
            edit_btn.clicked.connect(self._open_builder)
            self.btn_row.addWidget(edit_btn)
        finally:
            self.setUpdatesEnabled(True)

    def record_use(self, cmd: str) -> None:
        """Track command frequency so frequently used shortcuts automatically float forward."""
        prev = [it.get("id") for it in combos.ranked_quick_items(self.cfg, self.items)]
        combos.record_quick_usage(self.cfg, cmd)
        nxt = [it.get("id") for it in combos.ranked_quick_items(self.cfg, self.items)]
        if nxt != prev:
            self._rebuild_buttons()

    def _open_builder(self) -> None:
        def _save(new_items):
            self.items = [dict(x) for x in new_items]
            combos.save_quick_items(self.cfg, self.items)
            self._rebuild_buttons()

        dlg = QuickBarBuilderDialog(
            self.items,
            on_save=_save,
            on_test=lambda c: self.command_triggered.emit(c),
            parent=self.window(),
        )
        dlg.exec()

    def add_timer(self, label: str, seconds: int) -> TimerChip:
        chip = TimerChip(label, seconds, self)
        chip.removed.connect(self._remove_chip)
        self.timers_box.insertWidget(max(0, self.timers_box.count() - 1), chip)
        self.timers_wrap.show()
        motion.fade_in_widget(chip, ms=180)
        return chip

    def _remove_chip(self, chip: QWidget) -> None:
        self.timers_box.removeWidget(chip)
        chip.deleteLater()
        if self.timers_box.count() <= 1:
            self.timers_wrap.hide()
