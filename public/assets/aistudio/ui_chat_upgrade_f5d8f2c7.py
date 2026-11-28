"""ui_chat_upgrade.py — Full visual chat renderer: elevated assistant cards, crisp inline code
(no hot-pink Qt defaults), fenced Markdown CodeBlock cards with Copy buttons, smooth thinking accordion,
clickable saved step traces per Orbi answer, and scroll-aware eased auto-scroll.
"""
from __future__ import annotations

import html
import re
from datetime import datetime

from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QFontMetrics
from PySide6.QtWidgets import (
    QApplication,
    QFrame,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QVBoxLayout,
    QWidget,
)

import orbi_motion as motion
import theme
import thinking
from lang import t

_FENCE_RE = re.compile(r"```([a-zA-Z0-9_+-]*)\n(.*?)```", re.DOTALL)
_LINK_RE = re.compile(r"\[([^\]]+)\]\(([^)\s]+)\)")
_WIN_DRIVE_RE = re.compile(r"^[A-Za-z]:[/\\]")
_INLINE_CODE_RE = re.compile(r"`([^`]+)`")
_BOLD_RE = re.compile(r"\*\*(.+?)\*\*")
_ITALIC_RE = re.compile(r"(?<!\*)\*([^*]+?)\*(?!\*)")
_BULLET_RE = re.compile(r"^\s*[-*•]\s+")
_NUM_LIST_RE = re.compile(r"^\s*\d+\.\s+")


def _safe_href(raw_url: str) -> str | None:
    u = raw_url.strip()
    if u.startswith(("http://", "https://", "file://")):
        return u
    if _WIN_DRIVE_RE.match(u):
        return "file:///" + u.replace("\\", "/")
    return None


def inline_md_to_html(text: str, font_size: int = 13) -> str:
    """Convert lightweight Markdown to sleek dark-theme HTML with clickable links and crisp code pills."""
    lines = text.splitlines()
    out: list[str] = []
    for raw_line in lines:
        placeholders: list[tuple[str, str]] = []

        def _stash_link(m: re.Match) -> str:
            label = html.escape(m.group(1))
            href = _safe_href(m.group(2))
            if href:
                tag = (
                    f'<a href="{html.escape(href, quote=True)}" '
                    f'style="color:#A3E635; text-decoration:underline;">{label}</a>'
                )
            else:
                tag = f'<span style="color:#A3E635;">{label}</span>'
            key = f"@@ORBILINK{len(placeholders)}@@"
            placeholders.append((key, tag))
            return key

        stashed = _LINK_RE.sub(_stash_link, raw_line) if "[" in raw_line else raw_line
        esc = html.escape(stashed)

        if "`" in esc:
            esc = _INLINE_CODE_RE.sub(
                r'<code style="background-color:#1C222D; color:#D8FF78; font-family:Consolas,monospace; '
                r'font-size:12px;">&nbsp;\1&nbsp;</code>',
                esc,
            )
        if "*" in esc:
            esc = _BOLD_RE.sub(r'<b style="color:#FFFFFF; font-weight:700;">\1</b>', esc)
            esc = _ITALIC_RE.sub(r'<i style="color:#D6DBE3;">\1</i>', esc)

        for key, tag in placeholders:
            esc = esc.replace(key, tag)

        if esc.startswith("### "):
            out.append(f'<div style="font-size:{font_size}px; font-weight:700; color:#F1F3F5; margin:8px 0 3px 0;">{esc[4:]}</div>')
        elif esc.startswith("## "):
            out.append(f'<div style="font-size:{font_size + 1}px; font-weight:700; color:#FFFFFF; margin:10px 0 4px 0;">{esc[3:]}</div>')
        elif esc.startswith("# "):
            out.append(f'<div style="font-size:{font_size + 2}px; font-weight:800; color:#FFFFFF; margin:10px 0 4px 0;">{esc[2:]}</div>')
        elif _BULLET_RE.match(esc):
            body = _BULLET_RE.sub("", esc)
            out.append(f'<div style="margin:3px 0 3px 10px;"><span style="color:#A3E635;">•</span>&nbsp;&nbsp;{body}</div>')
        elif _NUM_LIST_RE.match(esc):
            out.append(f'<div style="margin:4px 0 2px 4px;">{esc.strip()}</div>')
        elif not esc.strip():
            out.append('<div style="height:6px;"></div>')
        else:
            out.append(f'<div style="margin:2px 0;">{esc}</div>')
    return (
        f'<div style="line-height:165%; color:#E6EBF2; font-size:{font_size}px;">'
        + "".join(out)
        + "</div>"
    )


_inline_md_to_html = inline_md_to_html


class CodeBlockWidget(QFrame):
    """Clean dark code card with language header and working Copy -> Copied ✓ button."""

    def __init__(self, code: str, language: str = "code", parent=None):
        super().__init__(parent)
        self.setObjectName("codeBlockCard")
        self._code = code.rstrip("\n")

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)

        head = QFrame()
        head.setObjectName("codeBlockHead")
        hl = QHBoxLayout(head)
        hl.setContentsMargins(12, 6, 8, 6)

        lang_lbl = QLabel(language or "text")
        lang_lbl.setObjectName("codeLangLabel")

        self.copy_btn = QPushButton(t("Copy", "Kopioi"))
        self.copy_btn.setObjectName("codeCopyBtn")
        self.copy_btn.setCursor(Qt.PointingHandCursor)
        self.copy_btn.clicked.connect(self._copy)

        hl.addWidget(lang_lbl)
        hl.addStretch()
        hl.addWidget(self.copy_btn)
        root.addWidget(head)

        body = QLabel(self._code)
        body.setObjectName("codeBlockBody")
        body.setTextInteractionFlags(Qt.TextSelectableByMouse)
        body.setWordWrap(True)
        root.addWidget(body)

    def _copy(self) -> None:
        QApplication.clipboard().setText(self._code)
        self.copy_btn.setText(t("Copied ✓", "Kopioitu ✓"))

        def _reset() -> None:
            try:
                self.copy_btn.setText(t("Copy", "Kopioi"))
            except RuntimeError:
                pass

        QTimer.singleShot(1400, _reset)


class CollapsibleThinking(QFrame):
    """Animated accordion for AI reasoning text (collapsed by default)."""

    def __init__(self, text: str, parent=None):
        super().__init__(parent)
        self.setObjectName("thinkingCard")
        self._expanded = False
        steps = len([p for p in text.split("\n\n") if p.strip()])
        self._label_closed = f"▸  {t(f'Thinking ({steps})', f'Ajattelu ({steps})')}"
        self._label_open = f"▾  {t(f'Thinking ({steps})', f'Ajattelu ({steps})')}"

        lay = QVBoxLayout(self)
        lay.setContentsMargins(0, 0, 0, 4)
        lay.setSpacing(4)

        self.toggle_btn = QPushButton(self._label_closed)
        self.toggle_btn.setObjectName("thinkingToggle")
        self.toggle_btn.setCursor(Qt.PointingHandCursor)
        self.toggle_btn.clicked.connect(self.toggle)
        lay.addWidget(self.toggle_btn, alignment=Qt.AlignLeft)

        self.content = QLabel(text)
        self.content.setObjectName("thinkingBody")
        self.content.setWordWrap(True)
        self.content.setMaximumHeight(0)
        self.content.hide()                 # closed = really hidden (not selectable / not in Tab order)
        lay.addWidget(self.content)

    def toggle(self) -> None:
        self._expanded = not self._expanded
        self.toggle_btn.setText(self._label_open if self._expanded else self._label_closed)
        if self._expanded:
            self.content.show()
        target = self.content.sizeHint().height() + 12 if self._expanded else 0
        anim = motion.animate_height(self.content, target, ms=190)
        if not self._expanded:
            if anim is None:
                self.content.hide()
            else:
                anim.finished.connect(lambda: self._expanded or self.content.hide())


class _AssistantCard(QFrame):
    """Elevated assistant card that opens its saved step trace on clean click (never hijacking text selection or links)."""

    def __init__(self, on_open_trace=None, parent=None):
        super().__init__(parent)
        self.setObjectName("assistantCard")
        self._on_open_trace = on_open_trace
        self._press_pos = None

    def mousePressEvent(self, event):
        if event.button() == Qt.LeftButton and self._on_open_trace is not None:
            self._press_pos = event.position().toPoint()
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event):
        if (
            event.button() == Qt.LeftButton
            and self._on_open_trace is not None
            and self._press_pos is not None
        ):
            delta = event.position().toPoint() - self._press_pos
            self._press_pos = None
            if delta.manhattanLength() <= 6:
                child = self.childAt(event.position().toPoint())
                # Do not trigger when clicking interactive buttons or selecting text
                if not isinstance(child, QPushButton):
                    has_sel = any(
                        isinstance(lbl, QLabel) and lbl.hasSelectedText()
                        for lbl in self.findChildren(QLabel)
                    )
                    if not has_sel:
                        self._on_open_trace()
        super().mouseReleaseEvent(event)


def smart_auto_scroll(scroll_area: QScrollArea, threshold_px: int = 64) -> None:
    """Only auto-scroll smoothly when the user is already near the bottom."""
    bar = scroll_area.verticalScrollBar()
    if bar.maximum() - bar.value() <= threshold_px:
        motion.smooth_scroll_to_bottom(scroll_area)


def install_chat_visual_upgrade(chat_cls) -> None:
    """Upgrade Chat.add with elevated assistant cards, clickable saved steps, fixed inline code & fenced code Copy cards."""
    if getattr(chat_cls, "_orbi_v2_installed", False):
        return
    orig_add = chat_cls.add
    chat_cls._orig_add = orig_add
    chat_cls._orbi_v2_installed = True

    def upgraded_add(self, role: str, text: str, model: str = "", save: bool = True, ts: str | None = None):
        if role == "warn" or not theme.modern():
            return orig_add(self, role, text, model=model, save=save, ts=ts)

        stamp = (datetime.now().strftime("%H:%M") if save else "") if ts is None else ts
        if save and self.log:
            self.log.add(role, text, model, ts=stamp)

        row = QHBoxLayout()
        row.setContentsMargins(2, 2, 2, 2)

        if role == "user":
            lbl = QLabel(str(text).strip())
            lbl.setObjectName("userBubble")
            lbl.setWordWrap(True)
            lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
            lbl.setFont(theme.font(13))
            if stamp:
                lbl.setToolTip(stamp)
            fm = QFontMetrics(lbl.font())
            nat_w = max((fm.horizontalAdvance(line) for line in str(text).splitlines() or [""]), default=40)
            max_w = max(180, int(self._avail() * 0.84))
            lbl.setMaximumWidth(min(max_w, nat_w + 34))
            self.bubbles.append((lbl, None))
            row.addStretch()
            row.addWidget(lbl)
            self.lay.addLayout(row)
            win = self.window()
            if win is not None and hasattr(win, "_sync_hero_empty"):
                win._sync_hero_empty()
            if save and self.isVisible():
                motion.fade_in_widget(lbl, ms=190)
            return

        if role != "jarvis":
            lbl = QLabel(str(text))
            lbl.setObjectName("systemNote")
            lbl.setWordWrap(True)
            lbl.setAlignment(Qt.AlignCenter)
            lbl.setFont(theme.font(11))
            row.addStretch()
            row.addWidget(lbl)
            row.addStretch()
            self.lay.addLayout(row)
            return

        # Assistant elevated card with clean header, saved step trace chip, thinking accordion & fenced code blocks
        think_txt, body_text = thinking.split(str(text))
        is_tools = model == "orbi:tools"

        name_txt = ""
        tag_col = theme.AMBER
        if model:
            if is_tools:
                name_txt = t("Orbi Tools", "Orbi-työkalut")
                tag_col = "#4ADE80"
            else:
                from brain_smart import model_label
                base_model = model[:-len("|+orbitools")] if model.endswith("|+orbitools") else model
                api = not base_model.startswith(("pro:", "ag:", "opencode:"))
                name_txt = model_label(model) + (" · API" if api else "")
                tag_col = theme.LIME if base_model.startswith("pro:") else theme.AMBER

        # Capture or reload saved step trace for this answer (persisted in step_history.json)
        trace_rec = None
        try:
            import ui_steps_upgrade as _su

            chat_id = getattr(getattr(self, "log", None), "id", None) or ""
            trace_key = _su.make_trace_key(chat_id, stamp, body_text)
            win = self.window()
            drawer = getattr(win, "activity_drawer", None) if win is not None else None
            if save and drawer is not None and getattr(drawer, "steps", None):
                snap = _su.snapshot_drawer_steps(drawer)
                if snap:
                    trace_rec = _su.save_trace(
                        trace_key,
                        snap,
                        model=name_txt or model,
                        ts=stamp,
                        preview=body_text[:100],
                    )
            else:
                trace_rec = _su.load_trace(trace_key)
        except Exception:
            trace_rec = None

        def _open_saved_steps(rec=trace_rec):
            if not rec:
                return
            win = self.window()
            drawer = getattr(win, "activity_drawer", None) if win is not None else None
            if drawer is not None and hasattr(drawer, "view_saved_trace"):
                drawer.view_saved_trace(rec)

        card = _AssistantCard(on_open_trace=_open_saved_steps if trace_rec else None)
        if trace_rec:
            card.setProperty("hasSteps", True)
            card.setToolTip(
                t("Click to open saved steps for this answer", "Klikkaa avataksesi tämän vastauksen vaiheet")
            )
        card.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Preferred)
        cv = QVBoxLayout(card)
        cv.setContentsMargins(14, 10, 14, 12)
        cv.setSpacing(6)

        # Clean Studio metadata row with status dot
        head = QHBoxLayout()
        head.setSpacing(7)
        if model:
            tag = QLabel(f"●  {name_txt}")
            tag.setFont(theme.font(10, 700))
            tag.setStyleSheet(f"color: {tag_col}; background: transparent; letter-spacing: 0.2px;")
            head.addWidget(tag)
        if stamp:
            ts_lbl = QLabel(f"·  {stamp}" if model else stamp)
            ts_lbl.setFont(theme.font(9))
            ts_lbl.setStyleSheet(f"color: {theme.MUTED}; background: transparent; font-family: Consolas, monospace;")
            head.addWidget(ts_lbl)
        head.addStretch()

        if trace_rec and trace_rec.get("steps"):
            n_st = len(trace_rec["steps"])
            tot_d = float(trace_rec.get("total_dur") or 0)
            dur_s = f" · {tot_d:.1f}s" if tot_d > 0 else ""
            unit = t("step" if n_st == 1 else "steps", "vaihe" if n_st == 1 else "vaihetta")
            s_btn = QPushButton(f"✓ {n_st} {unit}{dur_s} ↗")
            s_btn.setObjectName("answerStepsChip")
            s_btn.setCursor(Qt.PointingHandCursor)
            s_btn.setToolTip(t("Open saved steps in side panel", "Avaa tallennetut vaiheet sivupaneeliin"))
            s_btn.clicked.connect(_open_saved_steps)
            head.addWidget(s_btn)

        speak_btn = QPushButton("🔊")
        speak_btn.setObjectName("answerSpeakBtn")
        speak_btn.setCursor(Qt.PointingHandCursor)
        speak_btn.setToolTip(t("Read this answer aloud (click again to stop)", "Lue tämä vastaus ääneen (klikkaa uudelleen pysäyttääksesi)"))

        def _on_speak_click(_=False, txt=body_text, b=speak_btn):
            w = self.window()
            if w is not None and hasattr(w, "_replay_message"):
                w._replay_message(txt, b)

        speak_btn.clicked.connect(_on_speak_click)
        head.addWidget(speak_btn)
        head.addWidget(self._copy_button(body_text))
        cv.addLayout(head)

        if think_txt:
            acc = CollapsibleThinking(think_txt, card)
            cv.addWidget(acc)
            self.thinking_parts = getattr(self, "thinking_parts", []) + [(acc.toggle_btn, acc.content)]

        # Split prose and fenced Markdown code blocks
        pos = 0
        for match in _FENCE_RE.finditer(body_text):
            before = body_text[pos:match.start()].strip()
            if before:
                seg = QLabel(_inline_md_to_html(before))
                seg.setTextFormat(Qt.RichText)
                seg.setWordWrap(True)
                seg.setTextInteractionFlags(Qt.TextBrowserInteraction)
                seg.setOpenExternalLinks(True)
                seg.setStyleSheet("background: transparent; border: none;")
                cv.addWidget(seg)
            cv.addWidget(CodeBlockWidget(match.group(2), match.group(1) or "code", card))
            pos = match.end()

        tail = body_text[pos:].strip()
        if tail or pos == 0:
            seg = QLabel(_inline_md_to_html(tail if tail else body_text))
            seg.setTextFormat(Qt.RichText)
            seg.setWordWrap(True)
            seg.setTextInteractionFlags(Qt.TextBrowserInteraction)
            seg.setOpenExternalLinks(True)
            seg.setStyleSheet("background: transparent; border: none;")
            cv.addWidget(seg)

        self.bubbles.append((card, None))
        row.addWidget(card, 1)
        self.lay.addLayout(row)
        win = self.window()
        if win is not None and hasattr(win, "_sync_hero_empty"):
            win._sync_hero_empty()
        if save and self.isVisible():
            motion.fade_in_widget(card, ms=220)

    chat_cls.add = upgraded_add
