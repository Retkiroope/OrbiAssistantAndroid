"""Orbi: small dialogs (API key, confirm, word fixes list) and the on/off switch used by Settings.
Split out of ui_settings.py (25 Nov); ui_settings re-exports them.
"""
from PySide6.QtCore import QRectF, Qt
from PySide6.QtGui import QColor, QGuiApplication, QPainter
from PySide6.QtWidgets import (QApplication, QCheckBox, QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit,
                               QPlainTextEdit, QPushButton, QScrollArea, QVBoxLayout, QWidget)

import words
from lang import t
from theme import CARD_HI, BORDER, TEXT, MUTED, DIM, LIME, RED, BLUE, STYLE, font, dark_title_bar


class KeyDialog(QDialog):
    """Paste / replace / remove an API key (Claude API, Gemini or OpenRouter). Kept in Windows Credential Manager, not in a file."""

    def __init__(self, parent, which="claude"):
        super().__init__(parent)
        self.which = which
        self.key_name = {"gemini": "GEMINI_API_KEY", "openrouter": "OPENROUTER_API_KEY"}.get(which, "ANTHROPIC_API_KEY")
        gem = which == "gemini"
        opr = which == "openrouter"
        self.setWindowTitle(t("Orbi - Gemini API key", "Orbi - Gemini API -avain") if gem
                            else t("Orbi - OpenRouter API key", "Orbi - OpenRouter API -avain") if opr
                            else t("Orbi - Claude API key", "Orbi - Claude API -avain"))
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(440)
        self.changed = False
        v = QVBoxLayout(self)
        v.setContentsMargins(16, 12, 16, 16)
        v.setSpacing(10)
        head = QLabel(t("GEMINI API KEY", "GEMINI API -AVAIN") if gem else
                      t("OPENROUTER API KEY", "OPENROUTER API -AVAIN") if opr else t("CLAUDE API KEY", "CLAUDE API -AVAIN"))
        head.setObjectName("title")
        v.addWidget(head)
        self.status = QLabel()
        self.status.setStyleSheet("font-weight: 700;")
        v.addWidget(self.status)
        info = QLabel(t("For Gemini mode (free). Get a free key at aistudio.google.com > Get API key. The key is kept in "
                        "Windows Credential Manager, encrypted with your Windows login and not synced by OneDrive. "
                        "Free tier: Google may use your Gemini chats to improve its products.",
                        "Gemini-tilaan (ilmainen). Ilmaisen avaimen saat: aistudio.google.com > Get API key. Avain on "
                        "Windowsin Credential Managerissa, salattuna Windows-kirjautumisellasi, eikä OneDrive synkronoi sitä. "
                        "Ilmaisversio: Google voi käyttää Gemini-keskustelujasi tuotteidensa parantamiseen.") if gem else
                     t("For OpenRouter Auto Free (free models, no cost). Get a free key at openrouter.ai > Keys > "
                        "Create key. The key is kept in Windows Credential Manager, encrypted with your Windows login "
                        "and not synced by OneDrive. Free models may log your chats.",
                        "OpenRouter Auto Free -malliin (ilmaiset mallit, ei maksa). Ilmaisen avaimen saat: openrouter.ai > "
                        "Keys > Create key. Avain on Windowsin Credential Managerissa, salattuna Windows-kirjautumisellasi, "
                        "eikä OneDrive synkronoi sitä. Ilmaiset mallit voivat tallentaa keskustelusi.") if opr else
                     t("Only needed for Claude API mode (credits); Claude Pro needs no key. The key is kept in "
                        "Windows Credential Manager, encrypted with your Windows login and not synced by OneDrive. "
                        "Get a key at platform.claude.com > API keys.",
                        "Tarvitaan vain Claude API -tilassa (krediitit); Claude Pro ei tarvitse avainta. Avain on "
                        "Windowsin Credential Managerissa, salattuna Windows-kirjautumisellasi, eikä OneDrive synkronoi sitä. "
                        "Avaimen saat: platform.claude.com > API keys."))
        info.setWordWrap(True)
        info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        v.addWidget(info)
        self.field = QLineEdit()
        self.field.setEchoMode(QLineEdit.Password)
        self.field.setPlaceholderText(t("Paste a new key: AIza...", "Liitä uusi avain: AIza...") if gem
                                      else t("Paste a new key: sk-or-...", "Liitä uusi avain: sk-or-...") if opr
                                      else t("Paste a new key: sk-ant-...", "Liitä uusi avain: sk-ant-..."))
        v.addWidget(self.field)
        row = QHBoxLayout()
        self.remove_btn = QPushButton(t("Remove key", "Poista avain"))
        self.remove_btn.setObjectName("danger")
        self.remove_btn.clicked.connect(self._remove)
        close = QPushButton(t("Close", "Sulje"))
        close.clicked.connect(self.accept)
        save = QPushButton(t("Save", "Tallenna"))
        save.setObjectName("primary")
        save.clicked.connect(self._save)
        self.field.returnPressed.connect(self._save)
        row.addWidget(self.remove_btn)
        row.addStretch()
        row.addWidget(close)
        row.addWidget(save)
        v.addLayout(row)
        self._refresh()
        dark_title_bar(self)

    def _refresh(self):
        import keystore
        try:
            key = keystore.load(self.key_name)
        except Exception:
            key = ""
        if key:
            self.status.setText(t("✓ Saved in Windows Credential Manager  ·  ", "✓ Tallessa Windowsin Credential Managerissa  ·  ")
                                + keystore.masked(key))
            self.status.setStyleSheet(f"color: {LIME}; font-weight: 700;")
        else:
            self.status.setText(t("No key saved", "Avainta ei ole tallennettu"))
            self.status.setStyleSheet(f"color: {MUTED}; font-weight: 700;")
        self.remove_btn.setVisible(bool(key))

    def _save(self):
        import keystore
        value = self.field.text().strip()
        if not value:
            return
        try:
            keystore.save(self.key_name, value)
        except Exception as e:
            self.status.setText(t(f"Couldn't save: {e}", f"Tallennus ei onnistunut: {e}"))
            self.status.setStyleSheet(f"color: {RED}; font-weight: 700;")
            return
        self.field.clear()
        self.changed = True
        self._refresh()

    def _remove(self):
        import keystore
        keystore.delete(self.key_name)
        self.changed = True
        self._refresh()


class _Switch(QCheckBox):
    """Lime on/off switch (same look as Multitool's cards)."""

    def __init__(self, checked=False):
        super().__init__()
        self.setFixedSize(40, 22)
        self.setChecked(checked)
        self.setCursor(Qt.PointingHandCursor)

    def hitButton(self, pos):
        return self.rect().contains(pos)

    def paintEvent(self, e):
        p = QPainter(self)
        p.setRenderHint(QPainter.Antialiasing)
        on = self.isChecked()
        p.setPen(QColor("#A3E635" if on else "#2C3342"))
        p.setBrush(QColor("#A3E635" if on else "#1B202B"))
        p.drawRoundedRect(QRectF(0.5, 0.5, 39, 21), 10.5, 10.5)
        p.setPen(Qt.NoPen)
        p.setBrush(QColor("#0B0D10" if on else "#959BA6"))
        p.drawEllipse(QRectF(21 if on else 4, 4, 14, 14))


class Confirm(QDialog):
    def __init__(self, parent, question, folder: str | None = None, can_always: bool = False):
        super().__init__(parent)
        self.folder = folder
        self.add_trusted = False        # "Always allow": folder -> trusted folders, action -> saved (watch.py)
        self.setWindowTitle("Orbi")
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(440)
        self.setMaximumWidth(620)
        lay = QVBoxLayout(self)
        lay.setContentsMargins(20, 18, 20, 18)
        lay.setSpacing(12)

        header, _, details = str(question).partition("\n\nFull command:\n")
        if not details and len(header) > 160 and ": " in header:
            head_part, cmd_part = header.split(": ", 1)
            header, details = head_part + ":", cmd_part

        def _wrap(s: str) -> str:
            for ch in ("\\", "/", "=", ","):
                s = s.replace(ch, ch + "\u200b")
            return s

        q = QLabel(_wrap(header))
        q.setFont(font(14, 700))
        q.setWordWrap(True)
        q.setTextInteractionFlags(Qt.TextSelectableByMouse)
        lay.addWidget(q)

        if folder:
            info = QLabel(_wrap(t(f"Target folder: {folder}", f"Kohdekansio: {folder}")))
            info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
            info.setWordWrap(True)
            info.setTextInteractionFlags(Qt.TextSelectableByMouse)
            lay.addWidget(info)

        if details:
            cmd_box = QPlainTextEdit(details)
            cmd_box.setReadOnly(True)
            cmd_box.setLineWrapMode(QPlainTextEdit.WidgetWidth)
            cmd_box.setFont(font(10))
            cmd_box.setMaximumHeight(160)
            cmd_box.setStyleSheet(
                f"QPlainTextEdit {{ background: #141414; color: {TEXT}; border: 1px solid {BORDER};"
                f" border-radius: 6px; padding: 8px; font-family: Consolas, monospace; }}"
            )
            lay.addWidget(cmd_box)
            copy_row = QHBoxLayout()
            copy_btn = QPushButton(t("Copy command", "Kopioi komento"))
            copy_btn.setCursor(Qt.PointingHandCursor)
            copy_btn.clicked.connect(lambda: QApplication.clipboard().setText(details))
            copy_row.addWidget(copy_btn)
            copy_row.addStretch()
            lay.addLayout(copy_row)

        row = QHBoxLayout()
        row.setSpacing(8)
        no = QPushButton(t("Block", "Estä") if (folder or can_always) else t("No", "Ei"))
        no.clicked.connect(self.reject)
        row.addWidget(no)
        row.addStretch()

        if folder or can_always:
            add_btn = QPushButton(t("Always allow (trust folder)", "Salli aina (luota kansioon)") if folder
                                  else t("Always allow", "Salli aina"))
            add_btn.setStyleSheet(f"background: {BLUE}; color: white; font-weight: 700; padding: 6px 14px; border-radius: 6px;")
            def _on_add():
                self.add_trusted = True
                self.accept()
            add_btn.clicked.connect(_on_add)
            row.addWidget(add_btn)

        yes = QPushButton(t("Allow once", "Salli kerran") if (folder or can_always) else t("Yes, do it", "Kyllä, tee se"))
        yes.setObjectName("danger")
        yes.clicked.connect(self.accept)
        row.addWidget(yes)

        lay.addLayout(row)
        self.adjustSize()
        scr = (parent.screen() if parent is not None else None) or QGuiApplication.primaryScreen()
        if scr is not None:
            g = scr.availableGeometry()
            w = min(g.width() - 40, max(440, min(580, self.sizeHint().width())))
            h = min(g.height() - 60, self.sizeHint().height())
            self.resize(w, h)
        dark_title_bar(self)

    @classmethod
    def ask(cls, parent, title: str, question: str) -> bool:
        """Show a styled Yes/No confirmation dialog and return True if accepted."""
        dlg = cls(parent, question)
        dlg.setWindowTitle(title)
        return dlg.exec() == QDialog.Accepted


# ---------------------------------------------------------------- learned word fixes
class WordFixesDialog(QDialog):
    """The word fixes Orbi has learned from your speech drafts; remove the wrong ones."""

    def __init__(self, parent, lng):
        super().__init__(parent)
        self.lng = lng
        self.setWindowTitle(t("Word fixes", "Sanakorjaukset"))
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(440)
        scr = (parent.screen() if parent is not None else None) or QGuiApplication.primaryScreen()
        max_h = scr.availableGeometry().height() - 40 if scr is not None else 760
        target_h = parent.height() if parent is not None else 700
        self.resize(480, max(420, min(max_h, target_h)))
        dark_title_bar(self)

        outer = QVBoxLayout(self)
        outer.setContentsMargins(18, 16, 18, 16)
        outer.setSpacing(10)

        head = QLabel(t("WORD FIXES", "SANAKORJAUKSET"))
        head.setObjectName("title")
        outer.addWidget(head)

        info = QLabel(t(f"When you change the same heard word to the same word {words.AUTO_AFTER} times, Orbi fixes "
                        "it by itself (green underline). Tap a green word to put back what you said: then that fix is "
                        "forgotten.",
                        f"Kun korjaat saman kuullun sanan samaksi sanaksi {words.AUTO_AFTER} kertaa, Orbi korjaa sen "
                        "itse (vihreä alleviivaus). Napauta vihreää sanaa palauttaaksesi sanomasi: silloin korjaus "
                        "unohtuu."))
        info.setWordWrap(True)
        info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        outer.addWidget(info)

        self.search = QLineEdit()
        self.search.setPlaceholderText(t("Search words…", "Etsi sanoja…"))
        self.search.setClearButtonEnabled(True)
        self.search.textChanged.connect(self._fill)
        outer.addWidget(self.search)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        inner = QWidget()
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(2, 2, 6, 2)
        self.lay.setSpacing(6)
        scroll.setWidget(inner)
        outer.addWidget(scroll, 1)

        close = QPushButton(t("Close", "Sulje"))
        close.setObjectName("primary")
        close.setCursor(Qt.PointingHandCursor)
        close.clicked.connect(self.accept)
        outer.addWidget(close)
        self._fill()

    def _fill(self):
        while self.lay.count():
            item = self.lay.takeAt(0)
            w = item.widget()
            if w:
                w.deleteLater()
        q = (self.search.text() if hasattr(self, "search") else "").strip().lower()
        items = words.all_fixes(self.lng)
        if q:
            items = [(h, r, n) for h, r, n in items if q in h.lower() or q in r.lower()]
        if not items:
            none = QLabel(t("No matching words.", "Ei vastaavia sanoja.") if q else
                          t("Nothing learned yet.", "Ei vielä opittuja korjauksia."))
            none.setStyleSheet(f"color: {DIM}; font-size: 12px;")
            self.lay.addWidget(none)
        for heard, right, n in items:
            row = QFrame()
            row.setObjectName("card")
            rl = QHBoxLayout(row)
            rl.setContentsMargins(12, 8, 10, 8)
            auto = n >= words.AUTO_AFTER
            lab = QLabel(f"{heard}  →  {right}   ·  {n}×" + (t("  · automatic", "  · automaattinen") if auto else ""))
            lab.setWordWrap(True)
            lab.setStyleSheet(f"color: {LIME if auto else TEXT}; font-size: 13px; background: transparent;")
            rl.addWidget(lab, 1)
            rm = QPushButton(t("Remove", "Poista"))
            rm.setCursor(Qt.PointingHandCursor)
            rm.clicked.connect(lambda _=False, h=heard, r=right: (words.remove(self.lng, h, r), self._fill()))
            rl.addWidget(rm)
            self.lay.addWidget(row)
        self.lay.addStretch()
