"""Orbi: the Chats window (24 Nov). Replaces the old plain "Chats ▾" menu list.
Each old chat is a card: title, when, how many messages, the start of the last answer. Open it, or delete it
(the bin asks once more: "Delete?", a second click deletes). Search filters by words in the chat."""
from datetime import datetime

from PySide6.QtCore import Qt, QTimer
from PySide6.QtWidgets import (QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QPushButton, QScrollArea,
                               QSizePolicy, QVBoxLayout, QWidget)

import chats
import thinking
from lang import t
import theme
from theme import BORDER, CARD_HI, LIME, MUTED, RED, STYLE, TEXT, dark_title_bar


def when_text(iso: str) -> str:
    """'today 18:30', 'yesterday 09:12' or '21.11 14:05'."""
    try:
        d = datetime.fromisoformat(iso)
    except Exception:
        return "?"
    days = (datetime.now().date() - d.date()).days
    if days == 0:
        return t("today ", "tänään ") + d.strftime("%H:%M")
    if days == 1:
        return t("yesterday ", "eilen ") + d.strftime("%H:%M")
    return d.strftime("%d.%m %H:%M")


def preview(chat: dict) -> str:
    """One line from the last answer (without its thinking)."""
    for m in reversed(chat.get("msgs", [])):
        if m.get("role") == "jarvis":
            text = " ".join(thinking.strip(m.get("text", "")).split())
            return text[:90] + ("…" if len(text) > 90 else "")
    return ""


class ChatsDialog(QDialog):
    def __init__(self, win):
        super().__init__(win)
        self.win = win
        self.setWindowTitle(t("Orbi - Chats", "Orbi - Keskustelut"))
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(520)
        self.resize(580, 620)
        v = QVBoxLayout(self)
        v.setContentsMargins(12, 10, 12, 12)
        v.setSpacing(8)
        head = QLabel(t("CHATS", "KESKUSTELUT"))
        head.setObjectName("title")
        head.setVisible(not theme.EMBEDDING)        # in the side panel its header already says "Chats"
        v.addWidget(head)
        self.search = QLineEdit()
        self.search.setPlaceholderText(t("Search chats...", "Hae keskusteluista..."))
        self.search.textChanged.connect(self._fill)
        v.addWidget(self.search)
        self.count = QLabel()
        self.count.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
        v.addWidget(self.count)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        scroll.setStyleSheet("QScrollArea { border: none; background: transparent; }")
        inner = QWidget()
        inner.setStyleSheet("background: transparent;")
        self._inner = inner
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(0, 0, 6, 0)
        self.lay.setSpacing(6)
        scroll.setWidget(inner)
        v.addWidget(scroll, 1)

        row = QHBoxLayout()
        new = QPushButton(t("+ New chat", "+ Uusi keskustelu"))
        new.setObjectName("primary" if theme.EMBEDDING else "")
        new.setCursor(Qt.PointingHandCursor)
        new.clicked.connect(lambda: (self.win._new_chat() if hasattr(self.win, "_new_chat") else None, self.accept()))
        close = QPushButton(t("Close", "Sulje"))
        close.setObjectName("primary")
        close.setCursor(Qt.PointingHandCursor)
        close.clicked.connect(self.accept)
        close.setVisible(not theme.EMBEDDING)
        row.addWidget(new)
        row.addStretch()
        row.addWidget(close)
        v.addLayout(row)
        self._fill()
        dark_title_bar(self)

    def _clear(self):
        while self.lay.count():
            item = self.lay.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

    def _fill(self, *_):
        inner = getattr(self, "_inner", None)
        if inner is not None:
            inner.setUpdatesEnabled(False)
        try:
            self._clear()
            words = self.search.text().lower().split()
            items = chats.recent(chats.KEEP)
            if words:
                items = [c for c in items if all(w in (c.get("title", "") + " " + " ".join(
                    m.get("text", "") for m in c.get("msgs", []))).lower() for w in words)]
            self.count.setText(t(f"{len(items)} chats · saved only on this PC · newest {chats.KEEP} kept",
                                 f"{len(items)} keskustelua · vain tällä koneella · uusimmat {chats.KEEP} säilyy"))
            if not items:
                empty = QLabel(t("No chats found.", "Keskusteluja ei löytynyt.") if words else
                               t("No old chats yet.", "Ei vanhoja keskusteluja vielä."))
                empty.setStyleSheet(f"color: {MUTED}; padding: 20px;")
                empty.setAlignment(Qt.AlignCenter)
                self.lay.addWidget(empty)
            for c in items:
                self.lay.addWidget(self._card(c))
            self.lay.addStretch()
        finally:
            if inner is not None:
                inner.setUpdatesEnabled(True)

    def _card(self, c: dict) -> QFrame:
        current = c.get("id") == getattr(getattr(getattr(self.win, "chat", None), "log", None), "id", None)
        f = QFrame()
        f.setObjectName("chatCard")
        f.setCursor(Qt.PointingHandCursor)
        bg = "#172013" if (current and theme.modern()) else ("#161A22" if theme.modern() else CARD_HI)
        bdr = "#A3E635" if (current and theme.modern()) else (LIME if current else ("#242A37" if theme.modern() else BORDER))
        f.setStyleSheet(f"QFrame#chatCard {{ background: {bg}; border: 1px solid {bdr}; "
                        f"border-radius: {12 if theme.modern() else 10}px; }} "
                        f"QFrame#chatCard:hover {{ border-color: #A3E635; background: {'#1B2616' if current else '#1B202B'}; }} "
                        f"QFrame#chatCard QLabel {{ background: transparent; }}")
        h = QHBoxLayout(f)
        h.setContentsMargins(12, 9, 10, 9)
        h.setSpacing(8)
        text = QVBoxLayout()
        text.setSpacing(2)
        title = QLabel(c.get("title") or "…")
        title.setStyleSheet(f"color: {LIME if current else TEXT}; font-weight: 700; font-size: 13px;")
        n = len(c.get("msgs", []))
        sub = QLabel(when_text(c.get("started", "")) + "  ·  " + t(f"{n} messages", f"{n} viestiä")
                     + (t("  ·  open now", "  ·  auki nyt") if current else ""))
        sub.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
        title.setWordWrap(True)
        title.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        text.addWidget(title)
        text.addWidget(sub)
        p = preview(c)
        if p:
            pl = QLabel(p)
            pl.setWordWrap(True)
            pl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            pl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
            text.addWidget(pl)
        h.addLayout(text, 1)
        bin_btn = QPushButton("🗑")
        bin_btn.setObjectName("delete")
        bin_btn.setFixedWidth(64)
        bin_btn.setToolTip(t("Delete this chat", "Poista tämä keskustelu"))
        bin_btn.clicked.connect(lambda _=False, b=bin_btn, cid=c["id"]: self._delete(b, cid))
        h.addWidget(bin_btn, 0, Qt.AlignVCenter)
        f.mousePressEvent = lambda e, cid=c["id"]: self._open(cid) if e.button() == Qt.LeftButton else None
        return f

    def _open(self, chat_id):
        if getattr(self.win, "busy", False):
            return
        if chat_id != getattr(getattr(getattr(self.win, "chat", None), "log", None), "id", None):
            self.win._open_chat(chat_id)
        self.accept()

    def _delete(self, btn, chat_id):
        if btn.property("armed"):           # second click: really delete
            chats.delete(chat_id)
            log = getattr(getattr(self.win, "chat", None), "log", None)
            if log is not None and log.id == chat_id:
                log.start()                 # the open chat keeps showing; new messages make a new record
            self._fill()
            return
        btn.setProperty("armed", True)
        btn.setText(t("Delete?", "Poista?"))
        btn.setStyleSheet(f"color: {RED}; border-color: {RED};")

        def disarm():
            try:
                btn.setProperty("armed", False)
                btn.setText("🗑")
                btn.setStyleSheet("")
            except RuntimeError:            # the card was already removed
                pass
        QTimer.singleShot(3000, disarm)
