"""JarvisWindow part: header buttons, mode/model menus, chats, settings actions, popup + window events.
Split out of app.py (24 Nov) so each file stays small."""
import threading
from datetime import datetime
from pathlib import Path

import lang
import usage
import chats
from lang import t
import core
import edition
from core import save_config
from theme import TEXT, LIME, AMBER, RED, BLUE, font

from ui_settings import KeyDialog, SettingsDialog
from ui_widgets import NAMES, ORB_SIZE, fit_to_window, key_name
from ui_usage import UsageDialog, eur, tokens

from win_models import ModelMenuMixin  # noqa: E402 (split 25 Nov)


class MenusMixin(ModelMenuMixin):
    """JarvisWindow part: header buttons, mode/model menus, chats, settings actions, popup + window events."""

    def _tick_clock(self):
        self.clock.setText(datetime.now().strftime("%H:%M"))
        if hasattr(self, "timer_pill"):
            import skills
            items = skills.active_timers_info()
            if items:
                soonest = min(items, key=lambda x: x["remaining"])
                m, s = divmod(soonest["remaining"], 60)
                h, m = divmod(m, 60)
                txt = f"{h:d}:{m:02d}:{s:02d}" if h else f"{m:02d}:{s:02d}"
                self.timer_pill.setText(f"⏱ {txt}")
                if not self.timer_pill.isVisible():
                    self.timer_pill.show()
            elif self.timer_pill.isVisible():
                self.timer_pill.hide()

    def _refresh_mode(self):
        """Redraw header buttons and all texts that depend on mode / language."""
        mode = self.assistant.mode
        self.lang_btn.setText("FI" if lang.is_fi(self.cfg) else "EN")
        self.lang_btn.setToolTip(t("Language: English. Click for Finnish.", "Kieli: suomi. Klikkaa vaihtaaksesi englantiin."))
        self.more_btn.setToolTip(t("Settings: start with Windows, open Orbi key, word fixes, Claude API key, trusted folders",
                                   "Asetukset: käynnistys, Orbin avausnäppäin, sanakorjaukset, Claude API -avain, luotetut kansiot"))
        from brain_smart import model_label
        if mode == "claude":
            cur_c = self.cfg.get("claude_model", "claude-haiku-5-5")
            c_name = next((n for m, n, _ in usage.MODELS if m == cur_c), "Claude API")
            label = f"{c_name} (API)"
        elif mode == "gemini":
            label = t("Gemini API", "Gemini API")
        elif mode == "local":
            label = "Orbi Tools"
        else:
            label = model_label(self.assistant.current_model())
        self.mode_btn.setText(f"●  {label}  ▾")
        self.mode_btn.setToolTip(t("Claude Pro = your subscription; it can also work on your projects when you ask.\n"
                                   "OpenCode = free models (DeepSeek, GLM, Mimo) with PC tools & shell (zero cost).\n"
                                   "Claude API = credits (chat and PC commands only).\n"
                                   "Gemini API = Google AI Studio API key (free tier / per-token pricing).\n"
                                   "Antigravity = Google's agent with your Google sign-in (free, works like Claude Pro).",
                                   "Claude Pro = tilauksesi; se voi myös työstää projektejasi pyynnöstä.\n"
                                   "OpenCode = ilmaiset mallit (DeepSeek, GLM, Mimo) PC-työkaluilla ja komentotulkilla (ilmainen).\n"
                                   "Claude API = krediitit (vain keskustelu ja PC-komennot).\n"
                                   "Gemini API = Google AI Studio API -avain (ilmainen kiintiö / token-hinta).\n"
                                   "Antigravity = Googlen agentti Google-kirjautumisella (ilmainen, toimii kuin Claude Pro)."))
        if edition.SHARED:          # shared Jarvis, "All models": every AI, files only in Documents
            self.mode_btn.setToolTip(t("Antigravity = Google's AI with your Google account. Free.\n"
                                       "OpenCode = free models (DeepSeek, GLM, MiMo).\n"
                                       "Gemini API = free key from Google.\n"
                                       "Claude Pro = monthly subscription. Claude API = pay per use.\n"
                                       "Not set up yet? Pick it and Orbi shows the steps.",
                                       "Antigravity = Googlen tekoäly Google-tililläsi. Ilmainen.\n"
                                       "OpenCode = ilmaiset mallit (DeepSeek, GLM, MiMo).\n"
                                       "Gemini API = ilmainen avain Googlelta.\n"
                                       "Claude Pro = kuukausitilaus. Claude API = maksu käytön mukaan.\n"
                                       "Ei vielä käytössä? Valitse se, niin Orbi näyttää ohjeet."))
        if edition.SHARED:
            self.more_btn.setToolTip(t("Settings: free or all models, start with Windows, open Orbi key, voice",
                                       "Asetukset: ilmaiset tai kaikki mallit, käynnistys, Orbin avausnäppäin, ääni"))
        if edition.free_only(self.cfg):     # shared Jarvis, "Free models": no costs
            self.mode_btn.setToolTip(t("Antigravity = Google's AI with your Google account. Free.\n"
                                       "OpenCode = free models (DeepSeek, GLM, MiMo). Free.\n"
                                       "More AIs: ⚙ Settings > AI models > All models.",
                                       "Antigravity = Googlen tekoäly Google-tililläsi. Ilmainen.\n"
                                       "OpenCode = ilmaiset mallit (DeepSeek, GLM, MiMo). Ilmainen.\n"
                                       "Lisää tekoälyjä: ⚙ Asetukset > Tekoälymallit > Kaikki mallit."))
        self.usage_btn.setVisible(True)
        if self.new_btn.objectName() != "dockCircleBtn":
            self.new_btn.setText(t("New chat", "Uusi"))
        if self.chats_btn.objectName() != "dockCircleBtn":
            self.chats_btn.setText(t("Chats", "Vanhat"))
        self.chats_btn.setToolTip(t("Reopen an old chat (saved on this PC, newest 50 kept)",
                                    "Avaa vanha keskustelu (tallessa tällä koneella, uusimmat 50)"))
        self.new_btn.setToolTip(t("New chat (forget this conversation)", "Uusi keskustelu (unohda tämä keskustelu)"))
        self.usage_btn.setToolTip(t("Pro = your Claude Pro 5-hour session used. API = Claude API spent today (credits).\n"
                                    "Click for your Pro limits, API costs and model choice.",
                                    "Pro = Claude Pro -tilauksen 5 tunnin jaksosta käytetty. API = Claude API:n kulut tänään (krediitit).\n"
                                    "Klikkaa: Pro-rajat, API-kulut ja mallin valinta."))
        self.key_btn.setToolTip(t("Talk key: hold it to talk.\nClick, then press a new key (keyboard or mouse side button).",
                                  "Puhenäppäin: pidä pohjassa ja puhu.\nKlikkaa ja paina uutta näppäintä (näppäimistö tai hiiren sivunappi)."))
        self.pin_btn.setText(t("Pin", "Kiinnitä"))
        self.pin_btn.setToolTip(t("Keep Orbi on top of other windows", "Pidä Orbi muiden ikkunoiden päällä"))
        if hasattr(self, "home_btn"):
            self.home_btn.setText(t("Home", "Koti"))
            self.home_btn.setToolTip(t("Control IKEA lights", "Ohjaa IKEA-valoja"))
            self.home_btn.setVisible(not edition.SIMPLE)
        self.input.setPlaceholderText(
            t("Queue next message…", "Lisää seuraava jonoon…") if self.busy else
            t("Message Orbi…", "Viesti Orbille…")
        )
        if self.send_btn.objectName() == "dockSendBtn":
            self.send_btn.setText("＋" if self.busy else "➤")
        else:
            self.send_btn.setText(t("Queue", "Jonoon") if self.busy else t("Send", "Lähetä"))
        if hasattr(self, "stop_btn"):
            if self.stop_btn.objectName() != "dockStopBtn":
                self.stop_btn.setText(t("■ Stop", "■ Pysäytä"))
            self.stop_btn.setToolTip(t("Stop the current task (Esc)", "Pysäytä nykyinen tehtävä (Esc)"))
            self.stop_btn.setVisible(bool(self.busy))
        self.orb.setToolTip(t("Hold to talk", "Pidä pohjassa ja puhu"))
        mode_col = dict(claude=AMBER, claude_pro=LIME, gemini=BLUE, antigravity=BLUE, opencode=LIME).get(mode, TEXT)
        self.mode_btn.setStyleSheet(f"color: {mode_col}; border-color: {mode_col};")
        self.key_btn.setText(key_name(self.talk_vk))
        self.refresh_usage()
        on_top = bool(self.cfg.get("always_on_top", False))
        self.pin_btn.setStyleSheet(f"color: {LIME}; background: rgba(184, 255, 0, 0.12);" if on_top else "")
        muted = bool(self.cfg.get("voice_muted", False))
        self.mute_btn.setText("🔇" if muted else "🔊")
        self.mute_btn.setToolTip(t("Voice muted — click to turn Orbi's spoken replies on", "Ääni pois — klikkaa laittaaksesi äänen päälle") if muted
                                 else t("Voice on — click to mute Orbi's spoken replies", "Ääni päällä — klikkaa mykistääksesi"))
        self.mute_btn.setStyleSheet(f"color: {RED}; background: rgba(255, 90, 110, 0.12);" if muted else f"color: {LIME};")

    def _new_chat(self):
        if self.busy:
            return
        self.assistant.new_chat()
        self.chat.log.start()
        self.chat.clear()
        self.chat.add("note", t("New chat started.", "Uusi keskustelu aloitettu."))
        if hasattr(self, "_sync_hero_empty"):
            self._sync_hero_empty()

    # ------------------------------------------------------------ side panel pages (26 Nov: were own windows)
    def _side_page(self, key, make, title, on_close=None, panel=None):
        """Open a page in the side panel; a minimized Orbi is opened first (e.g. "open settings" by voice)."""
        if self.isMinimized() or not self.isVisible():
            self.showNormal()
            self.raise_()
            self.activateWindow()
        return (panel or self.side).open_page(key, make, title, on_close)

    def _open_dev_panel(self):
        from ui_settings import DevSettingsDialog
        return self._side_page("dev", lambda: DevSettingsDialog(self), t("Dev Settings", "Kehitysasetukset"),
                               panel=self.left_side)

    def _open_chats(self):
        from ui_chats import ChatsDialog
        return self._side_page("chats", lambda: ChatsDialog(self), t("Chats", "Keskustelut"))

    def _open_steps(self):
        """Live Steps in the side panel. (Only while Orbi is minimized they open as a small popup window.)"""
        from ui_widgets import StepsPopup
        d = self.activity_drawer

        def make():
            d._panel_view = StepsPopup(d, embedded=True)
            return d._panel_view

        def closed():
            d._panel_view = None
        return self._side_page("steps", make, t("Live Steps", "Vaiheet"), closed)

    def _fill_chats_menu(self):
        self.chats_menu.clear()
        items = [c for c in chats.recent(20) if c.get("id") != self.chat.log.id]
        if not items:
            a = self.chats_menu.addAction(t("No old chats yet", "Ei vanhoja keskusteluja vielä"))
            a.setEnabled(False)
            return
        for c in items:
            a = self.chats_menu.addAction(chats.label(c))
            a.triggered.connect(lambda _=False, cid=c["id"]: self._open_chat(cid))

    def _open_chat(self, chat_id, at_start=False):
        if self.busy:
            return
        chat = chats.get(chat_id)
        if not chat:
            return
        self.chat.clear()
        for m in chat.get("msgs", []):
            self.chat.add(m["role"], m["text"], m.get("model", ""), save=False, ts=m.get("ts", ""))
        self.chat.log.resume(chat_id)
        self.assistant.load_chat(chats.memory(chat.get("msgs", [])))
        if at_start:
            self.chat.add("note", t("Your last chat is open again - just keep going, or press New chat.",
                                    "Edellinen keskustelu on taas auki - jatka vain, tai paina Uusi."))
        else:
            self.chat.add("note", t("Old chat reopened - the AI remembers it, just keep typing.",
                                    "Vanha keskustelu avattu - tekoäly muistaa sen, jatka vain kirjoittamista."))
        if hasattr(self, "_sync_hero_empty"):
            self._sync_hero_empty()

    def _toggle_language(self):
        if self.busy:
            return
        reply = self.assistant.set_language("en" if lang.is_fi(self.cfg) else "fi")
        self._refresh_mode()
        self._set_state("idle", "")
        threading.Thread(target=self._speak, args=(reply,), daemon=True).start()

    def refresh_usage(self):
        lim = usage.pro_limits()
        five = (lim or {}).get("windows", {}).get("five_hour")
        pro = f"Pro {round(five['used'] * 100)}%" if five is not None else "Pro –"   # 0 % after a reset (updates on the next Pro answer)
        api = usage.summary("claude")["today"]["usd"]
        ag_today = usage.antigravity_today()
        ag_tok = sum(d.get("input", 0) + d.get("output", 0) for d in ag_today.values())
        free = edition.free_only(self.cfg)
        m = self.assistant.mode
        if m == "antigravity":
            self.usage_btn.setText(f"AG {tokens(ag_tok)}" + (" · Free" if free else (f" · API {eur(self.cfg, api)}" if api > 0 else "")))
        elif m == "opencode":
            self.usage_btn.setText("OpenCode Free" if (free or api <= 0) else f"OpenCode Free · API {eur(self.cfg, api)}")
        elif m == "local":
            self.usage_btn.setText(t("Orbi Tools · Local", "Orbi Tools · Paikallinen"))
        elif m == "gemini":
            self.usage_btn.setText("Gemini API" if api <= 0 else f"Gemini API · {eur(self.cfg, api)}")
        else:
            self.usage_btn.setText(f"{pro} · API {eur(self.cfg, api)}")

    def _open_usage(self):
        return self._side_page("usage", lambda: UsageDialog(self, self.cfg, self._set_model, self._set_pro_model),
                               t("Usage", "Käyttö"), self.refresh_usage)

    def _open_home(self):
        if edition.SIMPLE:
            return None
        from ui_home import HomeDialog
        return self._side_page("home", lambda: HomeDialog(self, self.cfg, on_open_settings=self._open_settings),
                               t("Home", "Koti"))

    def _open_settings(self):
        return self._side_page("settings", lambda: SettingsDialog(self), t("Settings", "Asetukset"))

    def _set_pause_key(self, on):
        """Open key: a small helper (PauseKey.pyw) watches cfg open_key (default Pause), also when Orbi is closed."""
        import pause_key
        ok, msg = pause_key.set_enabled(self.cfg, on)
        save_config(self.cfg)
        if not ok:
            self.chat.add("warn", t(f"Open key: couldn't change the Windows start shortcut: {msg}",
                                    f"Avausnäppäin: Windows-pikakuvaketta ei saatu muutettua: {msg}"))
        elif on:
            name = key_name(pause_key.open_vk(self.cfg))
            self.chat.add("note", t(f"{name} now starts Orbi minimized, also after a restart.",
                                    f"{name} käynnistää nyt Orbin pienennettynä."))
        else:
            self.chat.add("note", t("The open key works normally again.", "Avausnäppäin toimii taas normaalisti."))

    def _set_wake_word(self, on):
        """Toggle always-on "Hey Orbi" wake-word listening (wake_word.py)."""
        if edition.SIMPLE:
            return
        if on:
            ok = self._start_wake()
            self.cfg["wake_word"] = ok
            if ok:
                self.chat.add("note", t('Wake word on: say "Hey Orbi", wait for the beep, then your command.',
                                        'Herätyssana päällä: sano "Hey Orbi", odota piippausta ja sano komentosi.'))
        else:
            self._stop_wake()
            self.cfg["wake_word"] = False
            self.chat.add("note", t("Wake word off.", "Herätyssana pois."))
        save_config(self.cfg)
        if hasattr(self, "wake_lbl"):
            self._sync_wake_label()

    def _set_reopen_last(self, on):
        self.cfg["reopen_last_chat"] = bool(on)
        save_config(self.cfg)

    def _add_project_folder(self):
        from PySide6.QtWidgets import QFileDialog
        from brain_claude_pro import add_project_folder
        path = QFileDialog.getExistingDirectory(self, t("Pick a trusted folder", "Valitse luotettu kansio"), str(Path.home()))
        if path and add_project_folder(self.cfg, path):
            if hasattr(self, "assistant") and self.assistant and hasattr(self.assistant, "cfg"):
                self.assistant.cfg["project_folders"] = self.cfg.get("project_folders", [])
            self.chat.add("note", t(f"Trusted folder added: {path}", f"Luotettu kansio lisätty: {path}"))

    def _add_trusted_folder_path(self, path: str):
        from brain_claude_pro import add_project_folder
        if path and add_project_folder(self.cfg, path):
            if hasattr(self, "assistant") and self.assistant and hasattr(self.assistant, "cfg"):
                self.assistant.cfg["project_folders"] = self.cfg.get("project_folders", [])
            self.chat.add("note", t(f"Trusted folder added: {path}", f"Luotettu kansio lisätty: {path}"))

    def _remove_project_folder(self, folder):
        folders = [f for f in self.cfg.get("project_folders", []) if str(Path(f)) != folder and f != folder]
        self.cfg["project_folders"] = folders
        save_config(self.cfg)
        if hasattr(self, "assistant") and self.assistant and hasattr(self.assistant, "cfg"):
            self.assistant.cfg["project_folders"] = self.cfg.get("project_folders", [])
        self.chat.add("note", t(f"Trusted folder removed: {folder}", f"Luotettu kansio poistettu: {folder}"))

    def _open_key_dialog(self, which="claude"):
        dlg = KeyDialog(self, which)
        dlg.exec()
        if dlg.changed:
            self.assistant.brains.pop(which, None)     # next answer uses the new key
            self.key_status.pop(which, None)
            if core.has_key(which):
                threading.Thread(target=self._check_keys, args=((which,),), daemon=True).start()
            else:
                self.chat.add("note", t(f"{core.NAMES[which]} key removed.", f"{core.NAMES[which]}-avain poistettu."))

    def _set_startup(self, on):
        import startup
        ok, msg = startup.set_enabled(on)
        if not ok:
            self.chat.add("warn", t(f"Couldn't change start with Windows: {msg}", f"Windows-käynnistystä ei saatu muutettua: {msg}"))
        elif on:
            self.chat.add("note", t("Orbi will start minimized when you log in to Windows.",
                                    "Orbi käynnistyy pienennettynä, kun kirjaudut Windowsiin."))
        else:
            self.chat.add("note", t("Orbi won't start with Windows anymore.", "Orbi ei enää käynnisty Windowsin mukana."))

    # ------------------------------------------------------------ voice popup (Jarvis minimized)
    def _popup_send(self, text):
        self.input.setText(text)
        self.speech_draft = True            # came from the microphone -> short spoken answer
        self._send_typed()

    def _popup_cancel(self):
        if self.speech_draft:
            self.input.clear()
            self.speech_draft = False
            self._set_state("idle", "")

    def _popup_open(self):
        self.popup.hide()
        self.showNormal()
        self.raise_()
        self.activateWindow()

    def _show_popup_ready(self):
        from brain_smart import model_label
        from ui_widgets import key_name
        import edition
        wake_on = (self.wake is not None) or bool(self.cfg.get("wake_word"))
        self.popup.show_ready(model_label(self.assistant.current_model()), key_name(self.talk_vk), wake_on=wake_on)

    def _popup_timeout(self):
        if self.isMinimized() or not self.isVisible():
            self._show_popup_ready()
        else:
            self.popup.hide()

    def _show_popup_answer(self, text, model):
        from brain_smart import model_label
        tools_lbl = t("Orbi Tools", "Orbi-työkalut")
        if model in ("orbi:tools", tools_lbl):
            lbl = tools_lbl
        else:
            lbl = model_label(model) if model else ""
        self.popup.show_answer(text, lbl, force=(self.isMinimized() or not self.isVisible()))

    def resizeEvent(self, e):
        """Short window: smaller orb and title, so the chat keeps most of the height (user, 24 Nov)."""
        super().resizeEvent(e)
        self._center_column()
        if not hasattr(self, '_orb_is_compact'):  # ORBI_VISUAL_UPGRADE_V4: keep Hero Orb size stable
            h = self.height()
            size = max(72, min(ORB_SIZE, int(h * 0.16)))
            if self.orb.width() != size:
                self.orb.setFixedSize(size, size)
                self.big.setFont(font(26 if h >= 900 else 20, 800))

    CONTENT_MAX = 980       # Modern: widest the chat column gets; a bigger window centres it (user, 26 Nov)

    def _center_column(self):
        """Modern look, big or full-screen window: keep the content in a centred column (like ChatGPT / the
        Claude app) instead of stretching it edge to edge. Classic keeps the old full-width layout."""
        import theme
        root = self.main_col.layout() if hasattr(self, "main_col") else None
        if root is None or not theme.modern():
            return
        side = (self.side.width() if self.side.isVisible() else 0) + (
            self.left_side.width() if getattr(self, "left_side", None) and self.left_side.isVisible() else 0
        )
        pad = max(16, (self.width() - side - self.CONTENT_MAX) // 2)
        if root.contentsMargins().left() != pad:
            root.setContentsMargins(pad, 12, pad, 16)

    def changeEvent(self, e):
        super().changeEvent(e)
        if e.type() == e.Type.WindowStateChange and not self.isMinimized() and hasattr(self, "activity_drawer"):
            # Live Steps window is only for a minimized Orbi (user, 26 Nov): Orbi opened again -> side panel
            pops = [self.activity_drawer._popup, getattr(getattr(self.popup, "steps", None), "_popup", None)]
            if any(p is not None and p.isVisible() for p in pops):
                for p in pops:
                    if p is not None:
                        p.close()
                self._open_steps()
        if e.type() == e.Type.WindowStateChange and not self.isMinimized() and self.popup.mode in ("draft", "ready"):
            self.popup.hide()               # Jarvis opened: the normal text box / window is visible
        elif (e.type() == e.Type.WindowStateChange and self.isMinimized() and self.busy
              and self.popup.mode in ("hidden", "ready")):
            # minimized while Jarvis is working: the popup shows what it's doing right away (user, 24 Nov)
            self.popup.mode = "thinking"
            self.popup.show_status(self.sub.text() or self.big.text())
        elif (e.type() == e.Type.WindowStateChange and self.isMinimized() and not self.busy
              and self.popup.mode == "hidden"):
            import os
            if os.environ.get("QT_QPA_PLATFORM") != "offscreen":
                self._show_popup_ready()
            self.popup.show()


