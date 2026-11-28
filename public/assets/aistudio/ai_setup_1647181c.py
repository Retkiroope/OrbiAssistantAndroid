"""Orbi: "Set up an AI" helper (24 Nov, for Jarvis Plus and new users).

When someone picks an AI that isn't set up yet (Claude Pro, Claude API, Gemini API, OpenCode), Orbi shows what it
costs, where to get it, step by step, with buttons: open the website, install it for me, paste the key, check again.
Keys go to Windows Credential Manager (KeyDialog / keystore), never into a file.
Also opened from the AI menu ("Set up an AI...") and from Settings.
"""
import subprocess
import sys
import threading

from PySide6.QtCore import QObject, Qt, QUrl, Signal
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import QDialog, QHBoxLayout, QLabel, QPushButton, QVBoxLayout

import core
import edition
from lang import t
from theme import AMBER, LIME, MUTED, RED, STYLE, TEXT, dark_title_bar

NEW_CONSOLE = 0x00000010 if sys.platform == "win32" else 0      # CREATE_NEW_CONSOLE: the user sees the install

# PowerShell commands for "Install for me". Each opens its own window so the user sees what happens.
INSTALL = {
    # Claude Code's own Windows installer (code.claude.com/docs/en/setup); then `claude` once to sign in
    "claude_pro": ("irm https://claude.ai/install.ps1 | iex; "
                   "Write-Host ''; Write-Host 'Claude Code: sign in now / kirjaudu nyt sisaan' -ForegroundColor Green; "
                   "& \"$env:USERPROFILE\\.local\\bin\\claude.exe\""),
    # OpenCode via npm (Node.js first if it's missing)
    "opencode": ("if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { "
                 "winget install -e --id OpenJS.NodeJS.LTS --scope user --accept-package-agreements "
                 "--accept-source-agreements; $env:Path += ';' + $env:ProgramFiles + '\\nodejs;' + "
                 "$env:LOCALAPPDATA + '\\Programs\\nodejs' }; "
                 "npm install -g opencode-ai; "
                 "Write-Host ''; Write-Host 'Done. Close this window and press Check again in Orbi.' "
                 "-ForegroundColor Green"),
}


def guide(mode: str) -> dict | None:
    """What the helper shows for one AI: name, cost, steps (list), link, buttons."""
    sign_in = f"{edition.NAME} - Google sign-in"
    g = {
        "claude_pro": {
            "name": t("Claude Pro (subscription)", "Claude Pro (kuukausitilaus)"),
            "cost": t("Costs about $20 / month (about $17 / month if paid for a year). Orbi uses your subscription: "
                      "no extra cost per question. Has a usage limit that resets every 5 hours.",
                      "Maksaa noin 20 $ / kk (noin 17 $ / kk, jos maksat vuoden kerralla). Orbi käyttää tilaustasi: "
                      "ei lisämaksua kysymyksistä. Käytöllä on raja, joka nollautuu 5 tunnin välein."),
            "steps": [t("Buy Claude Pro: open claude.ai, sign in and press Upgrade.",
                        "Osta Claude Pro: avaa claude.ai, kirjaudu ja paina Upgrade."),
                      t("Press Install for me. A blue window installs Claude Code (takes 1-3 minutes).",
                        "Paina Asenna puolestani. Sininen ikkuna asentaa Claude Coden (1-3 minuuttia)."),
                      t("In that window, pick \"Claude account with subscription\" and sign in in the browser.",
                        "Valitse siinä ikkunassa \"Claude account with subscription\" ja kirjaudu selaimessa."),
                      t("Close the window and press Check again.", "Sulje ikkuna ja paina Tarkista uudelleen.")],
            "link": "https://claude.ai/upgrade", "install": True, "key": False},
        "claude": {
            "name": t("Claude API (pay per use)", "Claude API (maksu käytön mukaan)"),
            "cost": t("You buy credits first (for example $5). Each answer costs a little: a short question is far "
                      "below 1 cent, long work more. Orbi shows the cost (Pro/API button at the top).",
                      "Ostat ensin krediittejä (esim. 5 $). Jokainen vastaus maksaa vähän: lyhyt kysymys reilusti alle "
                      "1 sentin, pitkä työ enemmän. Orbi näyttää kulut (Pro/API-nappi ylhäällä)."),
            "steps": [t("Open platform.claude.com and make an account.", "Avaa platform.claude.com ja tee tili."),
                      t("Billing: add credits (a card is needed).", "Billing: lisää krediittejä (tarvitaan kortti)."),
                      t("API keys: press Create key and copy it (it starts with sk-ant-).",
                        "API keys: paina Create key ja kopioi avain (alkaa sk-ant-)."),
                      t("Press Paste key here and paste it. It is kept in Windows Credential Manager, not in a file.",
                        "Paina tässä Liitä avain ja liitä se. Se on Windowsin Credential Managerissa, ei tiedostossa.")],
            "link": "https://platform.claude.com/settings/keys", "install": False, "key": True},
        "gemini": {
            "name": t("Gemini API (Google)", "Gemini API (Google)"),
            "cost": t("Free, with a daily limit. On the free tier Google may use your chats to improve its products. "
                      "A paid tier exists, but you don't need it.",
                      "Ilmainen, päiväkohtaisella rajalla. Ilmaisversiossa Google voi käyttää keskustelujasi "
                      "tuotteidensa parantamiseen. Maksullinen versio on olemassa, mutta et tarvitse sitä."),
            "steps": [t("Open aistudio.google.com and sign in with your Google account.",
                        "Avaa aistudio.google.com ja kirjaudu Google-tililläsi."),
                      t("Press Get API key, then Create API key. Copy the key (it starts with AIza).",
                        "Paina Get API key ja sitten Create API key. Kopioi avain (alkaa AIza)."),
                      t("Press Paste key here and paste it. It is kept in Windows Credential Manager, not in a file.",
                        "Paina tässä Liitä avain ja liitä se. Se on Windowsin Credential Managerissa, ei tiedostossa.")],
            "link": "https://aistudio.google.com/apikey", "install": False, "key": True},
        "openrouter": {
            "name": t("OpenRouter Auto Free", "OpenRouter Auto Free"),
            "cost": t("Free. OpenRouter picks a free model for each answer. Free models have a daily request limit, "
                      "and some may log your chats.",
                      "Ilmainen. OpenRouter valitsee ilmaisen mallin joka vastaukseen. Ilmaisilla malleilla on "
                      "päiväkohtainen pyyntöraja, ja osa voi tallentaa keskustelusi."),
            "steps": [t("Open openrouter.ai and sign in (Google works).", "Avaa openrouter.ai ja kirjaudu (Google käy)."),
                      t("Keys: press Create key and copy it (it starts with sk-or-).",
                        "Keys: paina Create key ja kopioi avain (alkaa sk-or-)."),
                      t("Press Paste key here and paste it. It is kept in Windows Credential Manager, not in a file.",
                        "Paina tässä Liitä avain ja liitä se. Se on Windowsin Credential Managerissa, ei tiedostossa.")],
            "link": "https://openrouter.ai/settings/keys", "install": False, "key": True},
        "opencode": {
            "name": t("OpenCode (free models)", "OpenCode (ilmaiset mallit)"),
            "cost": t("Free. Uses free models (DeepSeek, GLM, MiMo). No account and no key needed.",
                      "Ilmainen. Käyttää ilmaisia malleja (DeepSeek, GLM, MiMo). Tiliä tai avainta ei tarvita."),
            "steps": [t("Press Install for me. A blue window installs it (it may install Node.js first; "
                        "if Windows asks, press Yes).",
                        "Paina Asenna puolestani. Sininen ikkuna asentaa sen (se voi asentaa ensin Node.js:n; "
                        "jos Windows kysyy, paina Kyllä)."),
                      t("When it says Done, close the window and press Check again.",
                        "Kun se sanoo Done, sulje ikkuna ja paina Tarkista uudelleen.")],
            "link": "https://opencode.ai", "install": True, "key": False},
        "antigravity": {
            "name": t("Antigravity (Google, free)", "Antigravity (Google, ilmainen)"),
            "cost": t("Free. Uses your Google account.", "Ilmainen. Käyttää Google-tiliäsi."),
            "steps": [t(f"Open \"{sign_in}\" from the Start menu and sign in with Google.",
                        f"Avaa Käynnistä-valikosta \"{sign_in}\" ja kirjaudu Google-tililläsi."),
                      t("Press Check again.", "Paina Tarkista uudelleen.")],
            "link": "https://antigravity.google", "install": False, "key": False},
    }
    return g.get(mode)


def install(mode: str) -> None:
    """Open a PowerShell window that installs the AI's program (the user sees every step)."""
    cmd = INSTALL[mode]
    subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-NoExit", "-Command", cmd],
                     creationflags=NEW_CONSOLE)


class _Bridge(QObject):
    done = Signal(bool, str)


class SetupDialog(QDialog):
    """Step-by-step setup for one AI. self.ready = True when the last check passed."""

    def __init__(self, parent, mode: str):
        super().__init__(parent)
        self.mode, self.win, self.ready = mode, parent, False
        g = guide(mode)
        self.setWindowTitle(t("Orbi - set up ", "Orbi - ota käyttöön ") + g["name"])
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(500)
        v = QVBoxLayout(self)
        v.setContentsMargins(18, 14, 18, 18)
        v.setSpacing(10)
        head = QLabel(g["name"].upper())
        head.setObjectName("title")
        v.addWidget(head)
        not_yet = QLabel(t("This AI isn't set up on this PC yet. It takes a few minutes:",
                           "Tätä tekoälyä ei ole vielä otettu käyttöön tällä koneella. Se vie muutaman minuutin:"))
        not_yet.setWordWrap(True)
        v.addWidget(not_yet)
        cost = QLabel("💶  " + g["cost"])
        cost.setWordWrap(True)
        cost.setStyleSheet(f"color: {AMBER}; font-size: 13px;")
        v.addWidget(cost)
        steps = QLabel("".join(f"<p style='margin:6px 0'><b style='color:{LIME}'>{i}.</b>&nbsp; {s}</p>"
                               for i, s in enumerate(g["steps"], 1)))
        steps.setWordWrap(True)
        steps.setTextFormat(Qt.RichText)
        steps.setStyleSheet(f"color: {TEXT}; font-size: 13px;")
        v.addWidget(steps)
        self.status = QLabel("")
        self.status.setWordWrap(True)
        v.addWidget(self.status)

        row = QHBoxLayout()
        web = QPushButton(t("Open website", "Avaa sivu"))
        web.clicked.connect(lambda: QDesktopServices.openUrl(QUrl(g["link"])))
        row.addWidget(web)
        if g["install"] and mode in INSTALL and sys.platform == "win32":
            b = QPushButton(t("Install for me", "Asenna puolestani"))
            b.clicked.connect(lambda: (install(mode), self._say(
                t("The install window is open. Follow it, then press Check again.",
                  "Asennusikkuna on auki. Seuraa sitä ja paina sitten Tarkista uudelleen."), MUTED)))
            row.addWidget(b)
        if g["key"]:
            b = QPushButton(t("Paste key", "Liitä avain"))
            b.clicked.connect(self._paste_key)
            row.addWidget(b)
        row.addStretch()
        v.addLayout(row)

        row2 = QHBoxLayout()
        row2.addStretch()
        close = QPushButton(t("Close", "Sulje"))
        close.clicked.connect(self.reject)
        self.check_btn = QPushButton(t("Check again", "Tarkista uudelleen"))
        self.check_btn.setObjectName("primary")
        self.check_btn.clicked.connect(self._check)
        row2.addWidget(close)
        row2.addWidget(self.check_btn)
        v.addLayout(row2)
        self.bridge = _Bridge()
        self.bridge.done.connect(self._checked)
        dark_title_bar(self)

    def _say(self, text, color):
        self.status.setText(text)
        self.status.setStyleSheet(f"color: {color}; font-weight: 700;")

    def _paste_key(self):
        from ui_settings import KeyDialog
        KeyDialog(self, self.mode).exec()
        self._check()

    def _check(self):
        self.check_btn.setEnabled(False)
        self._say(t("Checking...", "Tarkistetaan..."), MUTED)
        model = ""
        try:
            model = self.win.assistant.current_model(self.mode)
        except Exception:
            pass

        def work():
            try:
                ok, text = core.check_key(self.mode, model) if core.has_key(self.mode) else (False, "")
            except Exception as e:
                ok, text = False, str(e)
            self.bridge.done.emit(ok, text)
        threading.Thread(target=work, daemon=True).start()

    def _checked(self, ok, text):
        self.check_btn.setEnabled(True)
        self.ready = ok
        if ok:
            self._say("✓ " + t("Ready! Orbi now uses it.", "Valmis! Orbi käyttää sitä nyt.")
                      + (f"  ({text})" if text else ""), LIME)
            self.check_btn.setText(t("Done", "Valmis"))
            self.check_btn.clicked.disconnect()
            self.check_btn.clicked.connect(self.accept)
        else:
            self._say("✗ " + (text or t("Not set up yet. Do the steps above.", "Ei vielä käytössä. Tee yllä olevat vaiheet.")),
                      RED)


class ChooseDialog(QDialog):
    """Pick which AI to set up (AI menu > "Set up an AI...", Settings)."""

    def __init__(self, parent):
        super().__init__(parent)
        self.choice = None
        self.setWindowTitle(t("Orbi - set up an AI", "Orbi - ota tekoäly käyttöön"))
        self.setStyleSheet(STYLE)
        self.setMinimumWidth(420)
        v = QVBoxLayout(self)
        v.setContentsMargins(18, 14, 18, 18)
        v.setSpacing(8)
        head = QLabel(t("SET UP AN AI", "OTA TEKOÄLY KÄYTTÖÖN"))
        head.setObjectName("title")
        v.addWidget(head)
        for mode in ("antigravity", "opencode", "gemini", "openrouter", "claude_pro", "claude"):
            if mode not in core.allowed_modes(getattr(parent, "cfg", None)):
                continue                # shared Orbi on "Free models": only the free AIs
            g = guide(mode)
            ok = core.has_key(mode)
            b = QPushButton(("✓  " if ok else "○  ") + g["name"])
            b.setStyleSheet("text-align: left; padding: 8px 12px;")
            b.clicked.connect(lambda _=False, m=mode: self._pick(m))
            v.addWidget(b)
        note = QLabel(t("✓ = installed / key saved on this PC.", "✓ = asennettu / avain tallessa tällä koneella."))
        note.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        v.addWidget(note)
        dark_title_bar(self)

    def _pick(self, mode):
        self.choice = mode
        self.accept()


def open_for(win, mode: str) -> bool:
    """Show the helper for one AI. True when it is set up after the dialog."""
    if guide(mode) is None:
        return core.has_key(mode)
    dlg = SetupDialog(win, mode)
    dlg.exec()
    return dlg.ready or core.has_key(mode)


def choose(win) -> None:
    dlg = ChooseDialog(win)
    if dlg.exec() and dlg.choice:
        if open_for(win, dlg.choice):
            win._choose_mode(dlg.choice)
