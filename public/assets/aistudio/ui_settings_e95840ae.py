"""Orbi: Settings page, API key dialog, confirm dialog and word fixes list.
Split out of app.py (24 Nov) so each file stays small."""
import sys
import threading

from PySide6.QtCore import QRectF, Qt
from PySide6.QtGui import QColor, QPainter
from PySide6.QtWidgets import (QCheckBox, QComboBox, QDialog, QFrame, QHBoxLayout, QLabel, QLineEdit, QPushButton,
                               QScrollArea, QSizePolicy, QSlider, QVBoxLayout, QWidget)

import lang
from lang import t
from core import save_config
import words
import edition
from theme import BG, CARD_HI, BORDER, TEXT, MUTED, DIM, LIME, AMBER, RED, BLUE, STYLE, font, dark_title_bar

from ui_widgets import key_name


from ui_dialogs import (KeyDialog, _Switch, Confirm, WordFixesDialog)  # noqa: F401,E402 (moved 25 Nov, still importable here)


class SettingsDialog(QDialog):
    """Orbi settings in one page (the ⚙ button). Replaces the old ⋮ menu (user, 24 Nov)."""

    def __init__(self, win):
        super().__init__(win)
        self.win = win
        self.cfg = win.cfg
        self.capturing = False
        self.setWindowTitle(t("Orbi - Settings", "Orbi - Asetukset"))
        self.setStyleSheet(STYLE + f"QDialog {{ background: {BG}; }}")
        self.setMinimumWidth(600)
        outer = QVBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        inner = QWidget()
        self._inner = inner
        inner.setObjectName("settingsInner")
        inner.setStyleSheet(f"QWidget#settingsInner {{ background: {BG}; }}")
        self.lay = QVBoxLayout(inner)
        self.lay.setContentsMargins(18, 16, 18, 12)
        self.lay.setSpacing(12)
        scroll.setWidget(inner)
        outer.addWidget(scroll, 1)
        self._build()
        self._clamp_combos()
        foot = QHBoxLayout()
        foot.setContentsMargins(18, 8, 18, 16)
        ver = QLabel(f"Orbi v{getattr(edition, 'VERSION', '1.1.0')}")
        ver.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
        foot.addWidget(ver)
        foot.addStretch()
        close = QPushButton(t("Done", "Valmis"))
        close.setObjectName("primary")
        close.setCursor(Qt.PointingHandCursor)
        close.clicked.connect(self.accept)
        foot.addWidget(close)
        outer.addLayout(foot)
        self.resize(max(640, min(780, inner.sizeHint().width() + 56)), 680)
        dark_title_bar(self)
        self._last_acct_refresh = 0.0
        from PySide6.QtWidgets import QApplication
        app = QApplication.instance()
        if app is not None:
            app.installEventFilter(self)

    def eventFilter(self, obj, ev):
        import time
        from PySide6.QtCore import QEvent
        if ev.type() == QEvent.ApplicationActivate and self.isVisible():
            now = time.monotonic()
            if now - getattr(self, "_last_acct_refresh", 0.0) >= 3.0:
                self._refresh_all_accounts(silent=True)
        return super().eventFilter(obj, ev)

    def refresh(self):
        """Reopened from the side panel cache: update anything that may have changed meanwhile."""
        if hasattr(self, "folders_box"):
            try:
                self._fill_folders()
            except Exception:
                pass
        if hasattr(self, "apps_box"):
            try:
                self._fill_apps()
            except Exception:
                pass
        if hasattr(self, "_ag_acct_lbl") or hasattr(self, "_claude_acct_lbl"):
            self._refresh_all_accounts(silent=True)

    # ---------------------------------------------------------------- building blocks
    def _card(self, title):
        head = QLabel(title)
        head.setObjectName("title")
        self.lay.addWidget(head)
        f = QFrame()
        f.setObjectName("card")
        v = QVBoxLayout(f)
        v.setContentsMargins(16, 12, 16, 12)
        v.setSpacing(10)
        self.lay.addWidget(f)
        return v

    def _text(self, title, info=""):
        box = QVBoxLayout()
        box.setSpacing(2)
        a = QLabel(title)
        a.setWordWrap(True)
        a.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        a.setStyleSheet(f"color: {TEXT}; font-size: 13px; font-weight: 700;")
        box.addWidget(a)
        if info:
            b = QLabel(info)
            b.setWordWrap(True)
            b.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            b.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
            box.addWidget(b)
        return box

    def _switch_row(self, v, title, info, checked, on_change):
        row = QHBoxLayout()
        row.setSpacing(12)
        row.addLayout(self._text(title, info), 1)
        sw = _Switch(checked)
        sw.toggled.connect(on_change)
        row.addWidget(sw, 0, Qt.AlignTop)
        v.addLayout(row)
        return sw

    def _button_row(self, v, title, info, text, on_click, name=None):
        row = QHBoxLayout()
        row.setSpacing(12)
        row.addLayout(self._text(title, info), 1)
        b = QPushButton(text)
        if name:
            b.setObjectName(name)
        b.setCursor(Qt.PointingHandCursor)
        b.clicked.connect(on_click)
        row.addWidget(b, 0, Qt.AlignTop)
        v.addLayout(row)
        return b

    # ---------------------------------------------------------------- the page
    def _build(self):
        import startup
        import pause_key

        v = self._card(t("START", "KÄYNNISTYS"))
        self.startup_sw = self._switch_row(
            v, t("Start with Windows", "Käynnisty Windowsin mukana"),
            t("Orbi opens minimized on the taskbar when you log in.", "Orbi aukeaa pienennettynä, kun kirjaudut."),
            startup.enabled(), self.win._set_startup)
        self.last_sw = self._switch_row(
            v, t("Open my last chat on start", "Avaa edellinen keskustelu käynnistyessä"), "",
            bool(self.cfg.get("reopen_last_chat", True)), self.win._set_reopen_last)
        self.min_sw = self._switch_row(
            v, t("Open Orbi minimized", "Avaa Orbi pienennettynä"),
            t("Show the compact mini popup with your active model instead of the full window.",
              "Näyttää pienen pikaikkunan ja aktiivisen mallin koko ikkunan sijaan."),
            bool(self.cfg.get("start_minimized", False)), self._set_start_minimized)

        self.capturing = False
        if sys.platform == "darwin":        # the open-key helper is Windows only (the shared Orbi on a Mac)
            self._after_open_key()
            return
        v = self._card(t("OPEN ORBI KEY", "ORBIN AVAUSNÄPPÄIN"))
        self.open_sw = self._switch_row(
            v, t("One key opens Orbi", "Yksi näppäin avaa Orbin"),
            t("Press it anywhere, even in a game or when Orbi is closed: Orbi starts minimized. "
              "If Orbi already runs, nothing happens. While this is on, the key does only this.",
              "Paina sitä missä vain, myös pelissä tai kun Orbi on kiinni: Orbi käynnistyy pienennettynä. "
              "Jos Orbi on jo auki, mitään ei tapahdu. Kun tämä on päällä, näppäin tekee vain tämän."),
            bool(self.cfg.get("pause_key", False)), self.win._set_pause_key)
        row = QHBoxLayout()
        row.setSpacing(10)
        lab = QLabel(t("Key", "Näppäin"))
        lab.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        row.addWidget(lab)
        self.open_key_btn = QPushButton()
        self.open_key_btn.setObjectName("talkKey")
        self.open_key_btn.setCursor(Qt.PointingHandCursor)
        self.open_key_btn.clicked.connect(self._start_capture)
        row.addWidget(self.open_key_btn)
        self.key_note = QLabel()
        self.key_note.setWordWrap(True)
        self.key_note.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        row.addWidget(self.key_note, 1)
        v.addLayout(row)
        self._show_open_key()
        self._after_open_key()

    def _after_open_key(self):
        v = self._card(t("VOICE", "ÄÄNI"))
        self._voice_controls(v)
        self.handsfree_sw = self._switch_row(
            v, t("Hands-free voice (send immediately)", "Hands-free-puhe (lähetä heti)"),
            t("On: spoken commands are sent automatically right after you stop talking (fastest). "
              "Off: shows the text first so you can review or fix words before sending.",
              "Päällä: puhutut komennot lähetetään heti, kun lopetat puhumisen (nopein). "
              "Pois: näyttää tekstin ensin, jotta voit tarkistaa tai korjata sanoja ennen lähetystä."),
            not bool(self.cfg.get("review_speech", True)), self._set_handsfree)
        self._button_row(v, t("Word fixes", "Sanakorjaukset"),
                         t("Words Orbi has learned to fix in your speech.", "Sanat, jotka Orbi on oppinut korjaamaan puheestasi."),
                         t("Open", "Avaa"),
                         lambda: WordFixesDialog(self, self.cfg.get("language", "en-US")).exec())
        if sys.platform != "darwin":
            self._wake_rows(v)

        v = self._card(t("AI MODELS", "TEKOÄLYMALLIT"))     # Free / All models (both Orbi editions, user 25 Nov)
        self._model_set_row(v)
        self.suggest_sw = self._switch_row(
            v, t("Suggest better model for task", "Ehdota parempaa mallia tehtävään"),
            t("Ask before running if a prompt looks too simple for a heavy model or too complex for a lightweight/local one.",
              "Kysy ennen ajoa, jos pyyntö on liian helppo raskaalle mallille tai liian vaativa kevyelle mallille."),
            bool(self.cfg.get("smart_model_suggest", True)),
            lambda on: (self.cfg.__setitem__("smart_model_suggest", bool(on)), save_config(self.cfg)),
        )
        if edition.SHARED:          # shell switch: only the shared Orbi (the own one always has full shell)
            self._shell_row(v)

        v = self._card(t("AI WORK", "TEKOÄLYN TYÖ"))
        self._job_time_row(v)
        self._busy_wait_row(v)
        self._fallback_row(v)

        self._accounts_card()

        free = edition.free_only(self.cfg)      # shared Orbi on "Free models": startup model only, no keys / folders
        # Startup AI Model & API Keys
        v = self._card(t("STARTUP AI MODEL", "KÄYNNISTYSMALLI") if free else
                       t("STARTUP AI MODEL & API KEYS", "KÄYNNISTYSMALLI & API-AVAIMET"))

        # Startup Model dropdown
        row_s = QHBoxLayout()
        row_s.setSpacing(12)
        row_s.addLayout(self._text(t("Startup AI Model", "Oletusmalli käynnistyksessä"),
                                   t("The AI model Orbi automatically selects when it starts.",
                                     "Tekoälymalli, jonka Orbi valitsee automaattisesti käynnistyessään.")), 1)
        self.combo_startup = QComboBox()
        self._fill_startup_combo()
        self.combo_startup.currentIndexChanged.connect(self._on_startup_model_changed)
        row_s.addWidget(self.combo_startup, 0, Qt.AlignTop)
        v.addLayout(row_s)
        if free:
            self.folders_box = self._card(t("TRUSTED FOLDERS", "LUOTETUT KANSIOT"))
            self._fill_folders()
            self.apps_box = self._card(t("CUSTOM APPS", "OMAT OHJELMAT"))
            self._fill_apps()
            self.lay.addStretch()
            return

        self._button_row(v, t("Claude API key", "Claude API -avain"),
                         t("Only for Claude API mode (credits). Claude Pro needs no key.",
                           "Vain Claude API -tilaan (krediitit). Claude Pro ei tarvitse avainta."),
                         t("Change", "Vaihda"), lambda: self.win._open_key_dialog("claude"))
        self._button_row(v, t("Gemini API key (free)", "Gemini API -avain (ilmainen)"),
                         t("For Gemini API mode. Free key from aistudio.google.com.",
                           "Gemini API -tilaan. Ilmainen avain: aistudio.google.com."),
                         t("Change", "Vaihda"), lambda: self.win._open_key_dialog("gemini"))
        self._button_row(v, t("OpenRouter API key (free)", "OpenRouter API -avain (ilmainen)"),
                         t("For OpenRouter Auto Free. Free key from openrouter.ai > Keys.",
                           "OpenRouter Auto Free -malliin. Ilmainen avain: openrouter.ai > Keys."),
                         t("Change", "Vaihda"), lambda: self.win._open_key_dialog("openrouter"))

        self._button_row(v, t("Set up an AI", "Ota tekoäly käyttöön"),
                         t("Cost, steps and keys for Claude Pro, Claude API, Gemini, OpenRouter and OpenCode.",
                           "Hinta, ohjeet ja avaimet: Claude Pro, Claude API, Gemini, OpenRouter ja OpenCode."),
                         t("Open", "Avaa"), lambda: __import__("ai_setup").choose(self.win))

        self.folders_box = self._card(t("TRUSTED FOLDERS", "LUOTETUT KANSIOT"))
        self._fill_folders()
        self.apps_box = self._card(t("CUSTOM APPS", "OMAT OHJELMAT"))
        self._fill_apps()
        self.lay.addStretch()

    def _fill_startup_combo(self):
        """Populate Startup AI Model dynamically from the current Antigravity, OpenCode, Claude Code & API lists."""
        from brain_antigravity import models_for_plan as ag_models
        from brain_opencode import MODELS as opc_models
        from brain_claude_pro import PRO_MODELS as pro_models
        from brain_smart import model_label, model_tooltip

        self.combo_startup.blockSignals(True)
        self.combo_startup.clear()
        options = []
        for m_id, m_name, _ in ag_models(self.cfg):
            options.append((f"antigravity:{m_id}", m_name))
        for m_id, m_name, _ in opc_models:
            options.append((f"opencode:{m_id}", m_name))
        options.append(("gemini", "Gemini API"))                # free key: in "Free models" too
        options.append(("openrouter", "OpenRouter Auto Free"))  # free key (28 Nov)
        if not edition.free_only(self.cfg):     # "Free models": no Claude
            for m_id, m_name in pro_models:
                options.append((f"claude_pro:{m_id}", m_name))
            options.append(("claude", "Claude API"))

        import re
        for val, label_text in options:
            self.combo_startup.addItem(re.sub(r"\s*\([^)]*\)$", "", label_text), val)
            tip = model_tooltip(val)
            if tip:
                self.combo_startup.setItemData(self.combo_startup.count() - 1, tip, Qt.ToolTipRole)

        cur_start = self.cfg.get("startup_brain") or self.cfg.get("brain", "antigravity")
        if cur_start in ("antigravity", "claude_pro", "opencode"):
            sub = self.cfg.get(f"{cur_start}_model")
            if sub:
                cur_start = f"{cur_start}:{sub}"
        s_idx = self.combo_startup.findData(cur_start)
        if s_idx >= 0:
            self.combo_startup.setCurrentIndex(s_idx)
        self.combo_startup.blockSignals(False)

    def _on_startup_model_changed(self, idx):
        val = self.combo_startup.itemData(idx)
        if not val:
            return
        if ":" in val:
            mode, model = val.split(":", 1)
            self.cfg["startup_brain"] = mode
            self.cfg[f"{mode}_model"] = model
        else:
            self.cfg["startup_brain"] = val
        save_config(self.cfg)

    # ---------------------------------------------------------------- voice speed + voices (user's ✓, 24 Nov)
    VOICES = {"en": [("en-GB-RyanNeural", "Ryan (British man)"), ("en-GB-SoniaNeural", "Sonia (British woman)"),
                     ("en-US-GuyNeural", "Guy (US man)"), ("en-US-ChristopherNeural", "Christopher (US man)"),
                     ("en-US-JennyNeural", "Jenny (US woman)"), ("en-US-AriaNeural", "Aria (US woman)")],
              "fi": [("fi-FI-HarriNeural", "Harri (mies)"), ("fi-FI-NooraNeural", "Noora (nainen)"),
                     ("fi-FI-SelmaNeural", "Selma (nainen)")]}
    SAMPLES = {"en": "Hello, ready when you are.",
               "fi": "Hei, olen valmiina."}

    @staticmethod
    def rate_value(rate) -> int:
        """'+5%' -> 5 (bad text -> 5)."""
        try:
            return int(str(rate).strip().rstrip("%"))
        except ValueError:
            return 5

    def _voice_controls(self, v):
        import lang as lang_mod
        row = QHBoxLayout()
        row.setSpacing(12)
        row.addLayout(self._text(t("Speed", "Nopeus"), t("How fast Orbi talks.", "Kuinka nopeasti Orbi puhuu.")), 1)
        self.speed = QSlider(Qt.Horizontal)
        self.speed.setRange(-50, 50)
        self.speed.setSingleStep(5)
        self.speed.setPageStep(10)
        self.speed.setFixedWidth(150)
        self.speed.setValue(self.rate_value(self.cfg.get("edge_rate", "+5%")))
        self.speed_lbl = QLabel()
        self.speed_lbl.setFixedWidth(44)
        self.speed_lbl.setStyleSheet(f"color: {TEXT}; font-size: 12px; font-weight: 700;")
        self.speed.valueChanged.connect(self._set_speed)
        self.speed.sliderReleased.connect(lambda: save_config(self.cfg))
        row.addWidget(self.speed, 0, Qt.AlignVCenter)
        row.addWidget(self.speed_lbl, 0, Qt.AlignVCenter)
        v.addLayout(row)
        self._set_speed(self.speed.value(), save=False)
        self.voice_boxes = {}
        for code, title in (("en", t("English voice", "Englanninkielinen ääni")),
                            ("fi", t("Finnish voice", "Suomenkielinen ääni"))):
            row = QHBoxLayout()
            row.setSpacing(8)
            row.addLayout(self._text(title), 1)
            box = QComboBox()
            current = self.cfg.get(f"edge_voice_{code}", lang_mod.LANGS[code]["voice"])
            choices = list(self.VOICES[code])
            if current not in [c for c, _ in choices]:
                choices.append((current, current))
            for vid, name in choices:
                box.addItem(name, vid)
            box.setCurrentIndex([c for c, _ in choices].index(current))
            box.currentIndexChanged.connect(lambda _i, c=code, b=box: self._set_voice(c, b.currentData()))
            row.addWidget(box)
            test = QPushButton(t("Test", "Kokeile"))
            test.setCursor(Qt.PointingHandCursor)
            test.clicked.connect(lambda _=False, c=code, b=box: self._test_voice(c, b.currentData()))
            row.addWidget(test)
            v.addLayout(row)
            self.voice_boxes[code] = box

    def _wake_rows(self, v):
        """Wake word "Hey Orbi": always-on, offline listening (wake_word.py). Off by default."""
        self.wake_sw = self._switch_row(
            v, t('Wake word "Hey Orbi"', 'Herätyssana "Hey Orbi"'),
            t('Say "Hey Orbi", wait for the beep, then say your command. Orbi sends it when you stop talking. '
              "Free and offline: nothing leaves the PC until after the wake word. Uses very little CPU.",
              'Sano "Hey Orbi", odota piippausta ja sano komentosi. Orbi lähettää sen kun lopetat puhumisen. '
              "Ilmainen ja toimii ilman nettiä: mitään ei lähetetä ennen herätyssanaa. Vie hyvin vähän prosessoria."),
            bool(self.cfg.get("wake_word", False)), self.win._set_wake_word)
        row = QHBoxLayout()
        row.setSpacing(12)
        row.addLayout(self._text(t("Wake word sensitivity", "Herätyssanan herkkyys"),
                                 t("Higher wakes easier but may wake by mistake.",
                                   "Korkeampi herää helpommin, mutta voi herätä vahingossa.")), 1)
        box = QComboBox()
        for key, name in (("low", t("Low", "Matala")), ("normal", t("Normal", "Normaali")), ("high", t("High", "Korkea"))):
            box.addItem(name, key)
        box.setCurrentIndex(max(0, box.findData(self.cfg.get("wake_sensitivity", "normal"))))
        box.currentIndexChanged.connect(lambda _i, b=box: self._set_wake_sensitivity(b.currentData()))
        row.addWidget(box, 0, Qt.AlignTop)
        v.addLayout(row)

        self.wake_learn_sw = self._switch_row(
            v, t('Learn from "Hey Orbi" wakes', 'Opi "Hey Orbi" -herätyksistä'),
            t('Automatically save your voice sample each time "Hey Orbi" wakes Orbi.',
              'Tallentaa ääninäytteen automaattisesti joka kerta, kun "Hey Orbi" herättää Orbin.'),
            bool(self.cfg.get("wake_auto_learn", False)), self._set_wake_auto_learn)

        self.wake_profile_sw = self._switch_row(  # ORBI_VISUAL_UPGRADE (IDEAS.md)
            v, t('Use learned "Hey Orbi" voice profile', 'Käytä opittua "Hey Orbi" -ääniprofiilia'),
            t('Turn off if the learned profile starts missing your voice or blocking other people.',
              'Sammuta jos opittu profiili alkaa ohittaa äänesi tai muita puhujia.'),
            bool(self.cfg.get("wake_use_voice_profile", True)),
            lambda on: (self.cfg.__setitem__("wake_use_voice_profile", bool(on)), save_config(self.cfg)))

        import wake_word
        tune_row = QHBoxLayout()
        tune_row.setSpacing(8)
        self._wake_tune_lbl = QLabel(t(
            f"Saved samples: {wake_word.profile_count()}",
            f"Tallennettuja näytteitä: {wake_word.profile_count()}",
        ))
        self._wake_tune_lbl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        box_t = QVBoxLayout()
        box_t.setSpacing(2)
        t_head = QLabel(t('Tune "Hey Orbi" to your voice', 'Viritä "Hey Orbi" äänellesi'))
        t_head.setStyleSheet(f"color: {TEXT}; font-size: 13px; font-weight: 700;")
        box_t.addWidget(t_head)
        box_t.addWidget(self._wake_tune_lbl)
        tune_row.addLayout(box_t, 1)

        tune_btn = QPushButton(t("Tune…", "Viritä…"))
        tune_btn.setCursor(Qt.PointingHandCursor)
        tune_btn.clicked.connect(self._open_wake_tuner)
        tune_row.addWidget(tune_btn)

        rst_btn = QPushButton(t("Reset", "Nollaa"))
        rst_btn.setCursor(Qt.PointingHandCursor)
        rst_btn.clicked.connect(self._reset_wake_profile)
        tune_row.addWidget(rst_btn)
        v.addLayout(tune_row)

    def _set_wake_auto_learn(self, on):
        self.cfg["wake_auto_learn"] = bool(on)
        save_config(self.cfg)

    def _reset_wake_profile(self):
        import wake_word
        wake_word.clear_profile()
        if hasattr(self, "_wake_tune_lbl"):
            self._wake_tune_lbl.setText(t("Saved samples: 0", "Tallennettuja näytteitä: 0"))

    def _open_wake_tuner(self):
        import wake_word
        from PySide6.QtCore import QTimer
        from PySide6.QtWidgets import QDialog
        ok, why = wake_word.available()
        if not ok:
            self.win.chat.add("warn", t(f"Wake word: {why}", f"Herätyssana: {why}"))
            return
        dlg = QDialog(self)
        dlg.setWindowTitle(t('Tune "Hey Orbi"', 'Viritä "Hey Orbi"'))
        dlg.setStyleSheet(STYLE)
        dlg.setMinimumWidth(380)
        lay = QVBoxLayout(dlg)
        lay.setContentsMargins(18, 16, 18, 16)
        lay.setSpacing(10)
        info = QLabel(t(
            'Press Start, then say "Hey Orbi" as many times as you want.\n'
            'Wait for the chime after each one (it means it saved and is ready for the next).',
            'Paina Aloita ja sano "Hey Orbi" niin monta kertaa kuin haluat.\n'
            'Odota äänimerkkiä jokaisen jälkeen (se tarkoittaa, että näyte tallennettiin).',
        ))
        info.setWordWrap(True)
        info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        lay.addWidget(info)

        cnt_lbl = QLabel(t(f"Saved samples: {wake_word.profile_count()}",
                           f"Tallennettuja näytteitä: {wake_word.profile_count()}"))
        cnt_lbl.setStyleSheet(f"color: {LIME}; font-size: 15px; font-weight: 700;")
        lay.addWidget(cnt_lbl)

        btn_row = QHBoxLayout()
        start_btn = QPushButton(t("Start", "Aloita"))
        start_btn.setObjectName("primary")
        start_btn.setCursor(Qt.PointingHandCursor)
        stop_btn = QPushButton(t("Stop", "Lopeta"))
        stop_btn.setCursor(Qt.PointingHandCursor)
        stop_btn.setEnabled(False)
        btn_row.addWidget(start_btn)
        btn_row.addWidget(stop_btn)
        btn_row.addStretch()
        lay.addLayout(btn_row)

        tuner_holder = {"tuner": None}

        def on_saved(n):
            def _u():
                cnt_lbl.setText(t(f"Saved samples: {n}", f"Tallennettuja näytteitä: {n}"))
                if hasattr(self, "_wake_tune_lbl"):
                    self._wake_tune_lbl.setText(t(f"Saved samples: {n}", f"Tallennettuja näytteitä: {n}"))
            QTimer.singleShot(0, dlg, _u)

        def on_err(msg):
            QTimer.singleShot(0, dlg, lambda: cnt_lbl.setText(f"Error: {msg}"))

        def do_start():
            self.win._wake_tuning = True
            self.win.recorder.ensure_ready()
            tuner = wake_word.WakeTuner(self.win.recorder.index, on_saved=on_saved, on_error=on_err)
            tuner_holder["tuner"] = tuner
            tuner.start()
            start_btn.setEnabled(False)
            stop_btn.setEnabled(True)

        def do_stop():
            tuner = tuner_holder.get("tuner")
            if tuner:
                tuner.stop()
                tuner_holder["tuner"] = None
            self.win._wake_tuning = False
            start_btn.setEnabled(True)
            stop_btn.setEnabled(False)

        start_btn.clicked.connect(do_start)
        stop_btn.clicked.connect(do_stop)
        dlg.finished.connect(lambda _r: do_stop())
        dark_title_bar(dlg)
        dlg.exec()

    def _set_wake_sensitivity(self, value):
        self.cfg["wake_sensitivity"] = value
        save_config(self.cfg)

    def _set_handsfree(self, on):
        self.cfg["review_speech"] = not bool(on)
        save_config(self.cfg)

    def _set_speed(self, value, save=True):
        value = int(round(value / 5) * 5)
        self.cfg["edge_rate"] = f"{value:+d}%"
        self.speed_lbl.setText(self.cfg["edge_rate"])
        if save and not self.speed.isSliderDown():
            save_config(self.cfg)

    def _job_time_row(self, v):
        """Max time per Claude Pro / Antigravity job (user, 24 Nov: "add maximum time to settings, 30 min")."""
        from brain_claude_pro import MAX_MINUTES, MINUTE_CHOICES, job_seconds
        row = QHBoxLayout()
        row.setSpacing(8)
        row.addLayout(self._text(t("Max time per job", "Työn enimmäisaika"),
                                 t("Antigravity stops a job that takes longer than this." if edition.free_only(self.cfg) else
                                   "Claude Pro and Antigravity stop a job that takes longer than this.",
                                   "Antigravity lopettaa työn, joka kestää tätä kauemmin." if edition.free_only(self.cfg) else
                                   "Claude Pro ja Antigravity lopettavat työn, joka kestää tätä kauemmin.")), 1)
        box = QComboBox()
        now = job_seconds(self.cfg) // 60
        choices = sorted(set(MINUTE_CHOICES) | {now})
        for m in choices:
            box.addItem(f"{m} min", m)
        box.setCurrentIndex(choices.index(now))
        box.currentIndexChanged.connect(lambda _i, b=box: self._set_job_time(b.currentData()))
        row.addWidget(box)
        v.addLayout(row)
        self.job_time_box = box

    def _fallback_row(self, v):
        """If the chosen model doesn't work, use this one (user, 24 Nov). Free / subscription models only."""
        import core as core_mod
        row = QHBoxLayout()
        row.setSpacing(8)
        row.addLayout(self._text(t("Fallback model", "Varamalli"),
                                 t("Used when the chosen model isn't working. Never a paid API.",
                                   "Käytetään, kun valittu malli ei toimi. Ei koskaan maksullista API:a.")), 1)
        box = QComboBox()
        choices = [("", t("Off (automatic)", "Pois (automaattinen)"))] + core_mod.fallback_choices()
        cur = self.cfg.get("fallback_model") or ""
        if cur not in [c for c, _ in choices]:
            cur = ""
        import re
        from brain_smart import model_tooltip
        for mid, name in choices:
            short = re.sub(r"\s*\([^)]*\)$", "", name) if mid else name
            box.addItem(short, mid)
            tip = model_tooltip(mid)
            if tip:
                box.setItemData(box.count() - 1, tip, Qt.ToolTipRole)
        box.setCurrentIndex([c for c, _ in choices].index(cur))
        box.currentIndexChanged.connect(lambda _i, b=box: self._set_fallback(b.currentData()))
        row.addWidget(box)
        v.addLayout(row)
        self.fallback_box = box

    def _set_fallback(self, model_id):
        if model_id:
            self.cfg["fallback_model"] = model_id
        else:
            self.cfg.pop("fallback_model", None)
        save_config(self.cfg)

    def _model_set_row(self, v):
        """Shared Orbi: "Free models" (Antigravity + OpenCode, no cost) or "All models" (paid ones too)."""
        row = QHBoxLayout()
        row.setSpacing(8)
        row.addLayout(self._text(
            t("Which AIs", "Mitkä tekoälyt"),
            t("Free models: Antigravity, OpenCode, Gemini API and OpenRouter, no cost. All models: also Claude Pro and Claude API "
              "(some cost money; Orbi shows the steps when you pick one). Orbi never switches to a paid AI by itself.",
              "Ilmaiset mallit: Antigravity, OpenCode, Gemini API ja OpenRouter, ei maksa. Kaikki mallit: myös Claude Pro ja Claude API "
              "(osa maksaa; Orbi näyttää ohjeet, kun valitset sellaisen). Orbi ei koskaan vaihda maksulliseen itse.")), 1)
        box = QComboBox()
        box.addItem(t("Free models", "Ilmaiset mallit"), "free")
        box.addItem(t("All models", "Kaikki mallit"), "all")
        box.setCurrentIndex(0 if edition.free_only(self.cfg) else 1)
        box.currentIndexChanged.connect(lambda _i, b=box: self._set_model_set(b.currentData()))
        row.addWidget(box, 0, Qt.AlignTop)
        v.addLayout(row)
        self.model_set_box = box

    def _set_model_set(self, value):
        if ("free" if edition.free_only(self.cfg) else "all") == value:
            return
        old_set = "free" if edition.free_only(self.cfg) else "all"
        import core as core_mod
        import brain_antigravity as ba
        a = getattr(self.win, "assistant", None)

        # Save current profile for the mode we are leaving
        profiles = self.cfg.setdefault("model_profiles", {})
        profiles[old_set] = {
            "brain": a.mode if a is not None else self.cfg.get("brain", "antigravity"),
            "antigravity_model": self.cfg.get("antigravity_model", ba.DEFAULT_MODEL),
            "opencode_model": self.cfg.get("opencode_model", ""),
            "claude_pro_model": self.cfg.get("claude_pro_model", ""),
            "claude_model": self.cfg.get("claude_model", ""),
            "startup_brain": self.cfg.get("startup_brain", ""),
            "fallback_model": self.cfg.get("fallback_model", ""),
        }

        self.cfg["model_set"] = value
        saved = dict(profiles.get(value) or {})
        if saved:
            for k, v in saved.items():
                if v:
                    self.cfg[k] = v
                else:
                    self.cfg.pop(k, None)
        else:
            # Never configured yet -> best model accessible to both Free & All
            if edition.SHARED and value == "free":
                self.cfg["brain"] = "opencode"
                self.cfg["opencode_model"] = self.cfg.get("opencode_model") or "opencode/deepseek-v4.1-flash-free"
                self.cfg["startup_brain"] = f"opencode:{self.cfg['opencode_model']}"
            else:
                self.cfg["brain"] = "antigravity"
                self.cfg["antigravity_model"] = ba.DEFAULT_MODEL
                self.cfg["startup_brain"] = f"antigravity:{ba.DEFAULT_MODEL}"

        if value == "free":
            if self.cfg.get("antigravity_model") not in ba.FREE_MODEL_IDS:
                self.cfg["antigravity_model"] = ba.DEFAULT_MODEL
            fb = self.cfg.get("fallback_model", "")
            if fb.startswith("ag:") and fb[3:] not in ba.FREE_MODEL_IDS:
                self.cfg.pop("fallback_model", None)
            elif fb.split(":")[0] not in ("", "ag", "opencode"):
                self.cfg.pop("fallback_model", None)
            sb = self.cfg.get("startup_brain", "")
            if sb.startswith("antigravity:") and sb.split(":", 1)[1] not in ba.FREE_MODEL_IDS:
                self.cfg["startup_brain"] = f"antigravity:{ba.DEFAULT_MODEL}"
            elif sb and not sb.startswith(("antigravity", "opencode")):
                self.cfg["startup_brain"] = f"antigravity:{ba.DEFAULT_MODEL}"
            if self.cfg.get("brain") not in core_mod.allowed_modes(self.cfg):
                self.cfg["brain"] = "antigravity"

        if a is not None:
            target_mode = self.cfg.get("brain", "antigravity")
            if target_mode not in core_mod.allowed_modes(self.cfg):
                target_mode = "antigravity"
            a.set_mode(target_mode)
        save_config(self.cfg)
        if hasattr(self.win, "_refresh_mode"):
            self.win._refresh_mode()
        self._rebuild()
        if not edition.SIMPLE:
            self._prompt_account_switch(value)

    def _prompt_account_switch(self, value: str):
        import os
        from PySide6.QtWidgets import QMessageBox
        msg = (
            t("Switched to Free models.\n\nRemember to switch Antigravity IDE to your free Google account "
              "if you want to save your main subscription quota (or use OpenCode Free).",
              "Vaihdettu Ilmaisiin malleihin.\n\nMuista vaihtaa Antigravity IDE ilmaiseen Google-tiliisi, "
              "jos haluat säästää päätilauksen kiintiötä (tai käytä OpenCode Free -malleja).")
            if value == "free" else
            t("Switched to All models.\n\nRemember to switch Antigravity IDE back to your main Google "
              "subscription account if needed.",
              "Vaihdettu Kaikkiin malleihin.\n\nMuista vaihtaa Antigravity IDE takaisin päätilillesi tarvittaessa.")
        )
        if getattr(self.win, "chat", None) is not None:
            self.win.chat.add("note", msg.replace("\n\n", " "))
        if os.environ.get("QT_QPA_PLATFORM") != "offscreen":
            box = QMessageBox(self)
            box.setIcon(QMessageBox.Information)
            box.setWindowTitle(t("Switch Google Account", "Vaihda Google-tili"))
            box.setText(msg)
            swap_btn = box.addButton(t("Open agy CLI…", "Avaa agy-komentorivi…"), QMessageBox.ActionRole)
            box.addButton(QMessageBox.Ok)
            box.exec()
            if box.clickedButton() is swap_btn:
                self._launch_agy_auth("open")

    def _shell_row(self, v):
        """Shared Orbi: full shell (command line) access for the AIs. Off by default (user, 25 Nov)."""
        self.shell_sw = self._switch_row(
            v, t("Full shell access", "Täysi komentorivin käyttö"),
            t("Off (safer): the AI can only use Orbi's own tools and files in Documents. "
              "On: the AI may also run commands on this computer. Turn on only if you know what that means.",
              "Pois (turvallisempi): tekoäly käyttää vain Orbin omia työkaluja ja Dokumentit-kansion tiedostoja. "
              "Päällä: tekoäly saa myös ajaa komentoja tällä koneella. Laita päälle vain, jos tiedät mitä se tarkoittaa."),
            edition.shell_on(self.cfg), self._set_shell)

    def _set_shell(self, on):
        self.cfg["shell_access"] = bool(on)
        save_config(self.cfg)

    def _clamp_combos(self):
        for box in self._inner.findChildren(QComboBox):
            box.setSizeAdjustPolicy(QComboBox.AdjustToMinimumContentsLengthWithIcon)
            box.setMinimumContentsLength(12)
            box.setMaximumWidth(230)
            view = box.view()
            if view is not None:
                view.setTextElideMode(Qt.ElideNone)
                view.setMinimumWidth(max(240, box.sizeHint().width() + 28))

    def _rebuild(self):
        """Build the page again (after the Free / All models switch shows or hides parts)."""
        while self.lay.count():
            item = self.lay.takeAt(0)
            if item.widget() is not None:
                item.widget().hide()            # gone at once (deleteLater waits for the event loop)
                item.widget().deleteLater()
        self._build()
        self._clamp_combos()

    def _tradfri_card(self):
        """Pair and test the IKEA TRÅDFRI gateway locally over Wi-Fi."""
        import tradfri_lights
        v = self._card(t("IKEA TRÅDFRI LIGHTS", "IKEA TRÅDFRI -VALOT"))
        paired = tradfri_lights.is_paired(self.cfg)
        self.tradfri_status = QLabel(
            t(f"Connected ({self.cfg.get('tradfri_ip')})", f"Yhdistetty ({self.cfg.get('tradfri_ip')})") if paired
            else t("Not paired yet — enter gateway IP + security code from the bottom of the hub.",
                   "Ei vielä yhdistetty — syötä keskuksen IP + pohjassa oleva turvakoodi.")
        )
        self.tradfri_status.setStyleSheet(f"color: {LIME if paired else MUTED}; font-size: 11px;")
        self.tradfri_status.setWordWrap(True)
        v.addWidget(self.tradfri_status)

        r1 = QHBoxLayout()
        r1.setSpacing(6)
        self.tradfri_ip = QLineEdit(self.cfg.get("tradfri_ip", ""))
        self.tradfri_ip.setMinimumWidth(0)
        self.tradfri_ip.setPlaceholderText(t("Gateway IP (e.g. 192.168.1.50)", "Keskuksen IP (esim. 192.168.1.50)"))
        self.tradfri_code = QLineEdit()
        self.tradfri_code.setMinimumWidth(0)
        self.tradfri_code.setPlaceholderText(t("Security code (bottom of hub)", "Turvakoodi (keskuksen pohjassa)"))
        self.tradfri_code.setEchoMode(QLineEdit.Password)
        r1.addWidget(self.tradfri_ip, 1)
        r1.addWidget(self.tradfri_code, 1)
        v.addLayout(r1)

        r2 = QHBoxLayout()
        r2.setSpacing(6)
        find_btn = QPushButton(t("Find gateway", "Etsi keskus"))
        pair_btn = QPushButton(t("Connect", "Yhdistä"))
        pair_btn.setObjectName("primary")
        test_btn = QPushButton(t("List lights", "Listaa valot"))
        find_btn.clicked.connect(self._tradfri_find)
        pair_btn.clicked.connect(self._tradfri_pair)
        test_btn.clicked.connect(self._tradfri_test)
        for b in (find_btn, pair_btn, test_btn):
            b.setCursor(Qt.PointingHandCursor)
            r2.addWidget(b)
        r2.addStretch()
        v.addLayout(r2)

    def _tradfri_find(self):
        import tradfri_lights
        self.tradfri_status.setText(t("Searching Wi-Fi for IKEA TRÅDFRI gateway…", "Etsitään IKEA TRÅDFRI -keskusta verkosta…"))
        self.tradfri_status.setStyleSheet(f"color: {AMBER}; font-size: 11px;")
        from PySide6.QtWidgets import QApplication
        QApplication.processEvents()
        ok, res = tradfri_lights.discover()
        if ok:
            self.tradfri_ip.setText(res)
            self.tradfri_status.setText(t(f"Found gateway at {res}. Enter the security code and click Connect.",
                                          f"Keskus löytyi osoitteesta {res}. Syötä turvakoodi ja klikkaa Yhdistä."))
            self.tradfri_status.setStyleSheet(f"color: {LIME}; font-size: 11px;")
        else:
            self.tradfri_status.setText(res)
            self.tradfri_status.setStyleSheet(f"color: {RED}; font-size: 11px;")

    def _tradfri_pair(self):
        import tradfri_lights
        ok, msg = tradfri_lights.pair(self.tradfri_ip.text(), self.tradfri_code.text(), self.cfg)
        if ok:
            save_config(self.cfg)
            self.tradfri_code.clear()
        self.tradfri_status.setText(msg)
        self.tradfri_status.setStyleSheet(f"color: {LIME if ok else RED}; font-size: 11px;")

    def _tradfri_test(self):
        import tradfri_lights
        res = tradfri_lights.control(self.cfg, action="list")
        self.tradfri_status.setText(res)
        ok = not res.startswith("IKEA TRÅDFRI error:") and "not paired" not in res.lower()
        self.tradfri_status.setStyleSheet(f"color: {LIME if ok else RED}; font-size: 11px;")

    def _remote_card(self):
        """Personal dev only (Beta): LAN HTTP remote for controlling Orbi from a phone browser."""
        import remote_server
        from PySide6.QtWidgets import QApplication
        v = self._card(t("REMOTE (BETA)", "ETÄKÄYTTÖ (BETA)"))
        pin = remote_server.ensure_pin(self.cfg)
        port = int(self.cfg.get("remote_port", remote_server.DEFAULT_PORT))
        url = f"http://{remote_server.local_ip()}:{port}"

        self.remote_sw = self._switch_row(
            v, t("Enable phone remote (Beta)", "Ota puhelimen etäkäyttö käyttöön (Beta)"),
            t("Controls your PC's Orbi from your phone's browser on the same Wi-Fi (or Tailscale). "
              "Note: a browser remote cannot control the Android phone itself (that needs Wireless ADB or a native app).",
              "Ohjaa tietokoneen Orbia puhelimen selaimesta samassa Wi-Fi-verkossa (tai Tailscalella). "
              "Huom: selainetäkäyttö ei voi ohjata itse Android-puhelinta (siihen tarvitaan langaton ADB tai oma sovellus)."),
            bool(self.cfg.get("remote_enabled", False)),
            self._toggle_remote,
        )

        row_u = QHBoxLayout()
        row_u.setSpacing(8)
        self.remote_url_lbl = QLabel(url)
        self.remote_url_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        self.remote_url_lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.remote_url_lbl.setStyleSheet(f"color: {LIME}; font-family: Consolas, monospace; font-size: 12px; font-weight: 700;")
        row_u.addWidget(QLabel(t("Phone URL:", "Puhelinosoite:")))
        row_u.addWidget(self.remote_url_lbl, 1)
        copy_u = QPushButton(t("Copy URL", "Kopioi osoite"))
        copy_u.setCursor(Qt.PointingHandCursor)
        copy_u.clicked.connect(lambda: QApplication.clipboard().setText(self.remote_url_lbl.text()))
        row_u.addWidget(copy_u)
        v.addLayout(row_u)

        row_p = QHBoxLayout()
        row_p.setSpacing(8)
        self.remote_pin_lbl = QLabel(pin)
        self.remote_pin_lbl.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.remote_pin_lbl.setStyleSheet(f"color: {TEXT}; font-family: Consolas, monospace; font-size: 13px; font-weight: 800;")
        row_p.addWidget(QLabel(t("Pairing PIN:", "PIN-koodi:")))
        row_p.addWidget(self.remote_pin_lbl, 1)
        new_p = QPushButton(t("New PIN", "Uusi PIN"))
        new_p.setCursor(Qt.PointingHandCursor)
        new_p.clicked.connect(self._regen_remote_pin)
        row_p.addWidget(new_p)
        v.addLayout(row_p)

    def _toggle_remote(self, on):
        url = self.win._set_remote(bool(on))
        if url and hasattr(self, "remote_url_lbl"):
            self.remote_url_lbl.setText(url)

    def _regen_remote_pin(self):
        import remote_server
        self.remote_pin_lbl.setText(remote_server.new_pin(self.cfg))
        save_config(self.cfg)

    def _accounts_card(self):
        """Show signed-in AI accounts & simple Sign in / Sign out buttons (both public & dev)."""
        import ai_setup
        import brain_antigravity as ba
        import brain_opencode as bo
        v = self._card(t("AI ACCOUNTS", "TEKOÄLYTILIT"))

        # 1. Antigravity (Google) — shown in both Free & All models
        ag_ok, ag_status = ba.auth_status(self.cfg)
        r_ag = QHBoxLayout()
        r_ag.setSpacing(8)
        self._ag_acct_lbl = QLabel(
            t("Checking sign-in…", "Tarkistetaan kirjautumista…") if ag_ok else ag_status
        )
        self._ag_acct_lbl.setWordWrap(True)
        self._ag_acct_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        self._ag_acct_lbl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        box_ag = QVBoxLayout()
        box_ag.setSpacing(2)
        ag_title = QLabel(t("Antigravity (Google)", "Antigravity (Google)"))
        ag_title.setStyleSheet(f"color: {TEXT}; font-size: 13px; font-weight: 700;")
        box_ag.addWidget(ag_title)
        box_ag.addWidget(self._ag_acct_lbl)
        r_ag.addLayout(box_ag, 1)

        ag_btn = QPushButton(t("Sign in / Manage…", "Kirjaudu / Hallitse…"))
        ag_btn.setCursor(Qt.PointingHandCursor)
        ag_btn.clicked.connect(self._open_antigravity_signin)
        r_ag.addWidget(ag_btn)
        if not edition.SIMPLE:
            cli_btn = QPushButton(t("Open agy CLI…", "Avaa agy-komentorivi…"))
            cli_btn.setCursor(Qt.PointingHandCursor)
            cli_btn.clicked.connect(lambda: self._launch_agy_auth("open"))
            r_ag.addWidget(cli_btn)
        v.addLayout(r_ag)
        if ag_ok:
            self._refresh_antigravity_account()

        # 2. Claude Code (Anthropic) — shown when All models / Pro is enabled
        if not edition.free_only(self.cfg):
            r_cl = QHBoxLayout()
            r_cl.setSpacing(8)
            self._claude_acct_lbl = QLabel(t("Checking…", "Tarkistetaan…"))
            self._claude_acct_lbl.setWordWrap(True)
            self._claude_acct_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            self._claude_acct_lbl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
            box_cl = QVBoxLayout()
            box_cl.setSpacing(2)
            cl_title = QLabel(t("Claude Code (Claude Pro)", "Claude Code (Claude Pro)"))
            cl_title.setStyleSheet(f"color: {TEXT}; font-size: 13px; font-weight: 700;")
            box_cl.addWidget(cl_title)
            box_cl.addWidget(self._claude_acct_lbl)
            r_cl.addLayout(box_cl, 1)

            cl_in = QPushButton(t("Sign in…", "Kirjaudu…"))
            cl_in.setCursor(Qt.PointingHandCursor)
            cl_in.clicked.connect(self._claude_login)
            r_cl.addWidget(cl_in)

            cl_out = QPushButton(t("Sign out", "Kirjaudu ulos"))
            cl_out.setCursor(Qt.PointingHandCursor)
            cl_out.clicked.connect(self._claude_logout)
            r_cl.addWidget(cl_out)
            v.addLayout(r_cl)
            self._refresh_claude_account()

        # 3. OpenCode (Free, no account)
        oc_ok, oc_status = bo.auth_status(self.cfg)
        r_oc = QHBoxLayout()
        r_oc.setSpacing(8)
        r_oc.addLayout(self._text(
            t("OpenCode (Free)", "OpenCode (Ilmainen)"),
            t("Installed · no account needed.", "Asennettu · tiliä ei tarvita.") if oc_ok else oc_status,
        ), 1)
        if not oc_ok:
            oc_btn = QPushButton(t("Set up…", "Asenna…"))
            oc_btn.setCursor(Qt.PointingHandCursor)
            oc_btn.clicked.connect(lambda: ai_setup.open_for(self, "opencode"))
            r_oc.addWidget(oc_btn)
        v.addLayout(r_oc)

        # Refresh row
        r_ref = QHBoxLayout()
        r_ref.addStretch()
        ref_btn = QPushButton(t("Refresh status", "Päivitä tila"))
        ref_btn.setCursor(Qt.PointingHandCursor)
        ref_btn.clicked.connect(self._refresh_all_accounts)
        r_ref.addWidget(ref_btn)
        v.addLayout(r_ref)

    def _refresh_all_accounts(self, silent: bool = False):
        import time
        import brain_antigravity as ba
        self._last_acct_refresh = time.monotonic()
        if not silent:
            if hasattr(self, "_ag_acct_lbl"):
                self._ag_acct_lbl.setText(t("Checking sign-in…", "Tarkistetaan kirjautumista…"))
                self._ag_acct_lbl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
            if hasattr(self, "_claude_acct_lbl"):
                self._claude_acct_lbl.setText(t("Checking…", "Tarkistetaan…"))
                self._claude_acct_lbl.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        if ba.auth_status(self.cfg)[0]:
            self._refresh_antigravity_account()
        if hasattr(self, "_claude_acct_lbl"):
            self._refresh_claude_account()

    def _refresh_antigravity_account(self):
        import json
        import os
        import subprocess
        from pathlib import Path
        from PySide6.QtCore import QTimer
        import brain_antigravity as ba
        if os.environ.get("QT_QPA_PLATFORM") == "offscreen":
            return
        agy = ba.find_agy(self.cfg)
        if not agy:
            return

        def worker():
            import re
            txt, col = t("Not signed in (open Antigravity to sign in)", "Ei kirjautunut (avaa Antigravity kirjautuaksesi)"), AMBER
            try:
                r = subprocess.run(
                    [agy, "models"],
                    capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=8,
                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
                )
                if r.returncode == 0 and "gemini" in (r.stdout or "").lower():
                    acct_name = ""
                    # 1. Read the active email that agy itself just logged to cli.log
                    p_log = Path.home() / ".gemini" / "antigravity-cli" / "cli.log"
                    if p_log.exists():
                        try:
                            tail = p_log.read_text(encoding="utf-8", errors="ignore")[-32768:]
                            matches = re.findall(r"(?:applyAuthResult:\s*email=|authenticated successfully as\s+)([^\s,]+)", tail)
                            if matches:
                                acct_name = matches[-1].strip()
                        except Exception:
                            pass
                    # 2. Fallback to ~/.gemini/google_accounts.json if cli.log had no match
                    if not acct_name:
                        p_accts = Path.home() / ".gemini" / "google_accounts.json"
                        if p_accts.exists():
                            try:
                                data = json.loads(p_accts.read_text(encoding="utf-8"))
                                acct_name = data.get("active") or ""
                            except Exception:
                                pass
                    if acct_name:
                        txt = f"{acct_name} · " + t("ready", "valmis")
                    else:
                        txt = t("Signed in · ready", "Kirjautunut · valmis")
                    col = LIME
            except Exception:
                pass

            def apply():
                try:
                    if hasattr(self, "_ag_acct_lbl"):
                        self._ag_acct_lbl.setText(txt)
                        self._ag_acct_lbl.setStyleSheet(f"color: {col}; font-size: 12px; font-weight: 600;")
                except RuntimeError:
                    pass
            QTimer.singleShot(0, self, apply)

        threading.Thread(target=worker, daemon=True).start()

    def _open_antigravity_signin(self):
        import os
        import subprocess
        import ai_setup
        if sys.platform == "win32":
            for cand in (
                os.path.expandvars(r"%LOCALAPPDATA%\Programs\antigravity\Antigravity.exe"),
                os.path.expandvars(r"%ProgramFiles%\Antigravity\Antigravity.exe"),
            ):
                if os.path.exists(cand):
                    os.startfile(cand)
                    return
        ai_setup.open_for(self, "antigravity")

    def _refresh_claude_account(self):
        import json
        import os
        import subprocess
        from PySide6.QtCore import QTimer
        if os.environ.get("QT_QPA_PLATFORM") == "offscreen":
            return

        def worker():
            txt, col = t("Not signed in", "Ei kirjautuneena"), AMBER
            try:
                r = subprocess.run(
                    ["claude", "auth", "status"],
                    capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=4,
                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
                )
                data = json.loads(r.stdout or "{}")
                if data.get("loggedIn"):
                    email = data.get("email") or data.get("orgName") or t("Signed in", "Kirjautunut")
                    plan = data.get("planTier") or data.get("subscriptionType") or ""
                    txt = f"{email} ({plan})" if plan else email
                    col = LIME
            except FileNotFoundError:
                txt, col = t("Claude Code not installed", "Claude Code ei ole asennettu"), MUTED
            except Exception:
                pass

            def apply():
                try:
                    if hasattr(self, "_claude_acct_lbl"):
                        self._claude_acct_lbl.setText(txt)
                        self._claude_acct_lbl.setStyleSheet(f"color: {col}; font-size: 12px; font-weight: 600;")
                except RuntimeError:
                    pass
            QTimer.singleShot(0, self, apply)

        threading.Thread(target=worker, daemon=True).start()

    def _claude_login(self):
        import subprocess
        from PySide6.QtCore import QTimer
        if hasattr(self, "_claude_acct_lbl"):
            self._claude_acct_lbl.setText(t("Opening browser to sign in…", "Avataan selain kirjautumista varten…"))
            self._claude_acct_lbl.setStyleSheet(f"color: {AMBER}; font-size: 12px;")

        def worker():
            try:
                subprocess.run(
                    ["claude", "auth", "login"],
                    capture_output=True, timeout=180,
                    creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
                )
            except Exception:
                pass
            QTimer.singleShot(0, self, self._refresh_claude_account)

        threading.Thread(target=worker, daemon=True).start()

    def _claude_logout(self):
        import subprocess
        try:
            subprocess.run(["claude", "auth", "logout"], capture_output=True, timeout=6,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        except Exception:
            pass
        self._refresh_claude_account()

    def _launch_agy_auth(self, action: str = "open"):
        import subprocess
        import brain_antigravity as ba
        agy = ba.find_agy(self.cfg) or "agy"
        hint = t("In agy, type / or /help to see available commands (account sign-in is managed in Antigravity).",
                 "Kirjoita agy-ikkunassa / tai /help nähdäksesi komennot (tilikirjautuminen hallitaan Antigravityssa).")
        if sys.platform == "win32":
            cmd = f'Write-Host "{hint}" -ForegroundColor Green; & "{agy}"'
            subprocess.Popen(["powershell", "-NoExit", "-Command", cmd])
        else:
            subprocess.Popen([agy])

    def _set_job_time(self, minutes):
        self.cfg["max_job_minutes"] = int(minutes)
        save_config(self.cfg)

    def _busy_wait_row(self, v):
        """How long Orbi waits and retries your chosen model when the server is busy during high demand."""
        import core as core_mod
        row = QHBoxLayout()
        row.setSpacing(8)
        row.addLayout(self._text(
            t("Max wait when server is busy", "Enimmäisodotusaika ruuhkassa"),
            t("Waits and retries your chosen model during high demand before falling back or giving up.",
              "Odottaa ja yrittää valittua mallia uudelleen ruuhka-aikana ennen varamallia tai luovuttamista."),
        ), 1)
        box = QComboBox()
        now = int(self.cfg.get("busy_wait_seconds", core_mod.DEFAULT_BUSY_WAIT))
        choices = sorted(set(core_mod.BUSY_WAIT_CHOICES) | {now})
        for secs in choices:
            lbl = t("Off (don't wait)", "Pois (älä odota)") if secs == 0 else (
                f"{secs // 60} min" if secs >= 60 and secs % 60 == 0 else f"{secs} s"
            )
            box.addItem(lbl, secs)
        box.setCurrentIndex(choices.index(now))
        box.currentIndexChanged.connect(lambda _i, b=box: self._set_busy_wait(b.currentData()))
        row.addWidget(box)
        v.addLayout(row)
        self.busy_wait_box = box

    def _set_busy_wait(self, seconds):
        self.cfg["busy_wait_seconds"] = int(seconds)
        save_config(self.cfg)

    def _set_voice(self, code, voice_id):
        self.cfg[f"edge_voice_{code}"] = voice_id
        save_config(self.cfg)

    def _test_voice(self, code, voice_id):
        """Say a sample with that voice and speed (even when Voice is off); drops previous queued clicks."""
        seq = getattr(self, "_test_seq", 0) + 1
        self._test_seq = seq
        self.win.voice.stop()
        threading.Thread(
            target=self.win.voice.play_sample,
            args=(self.SAMPLES[code], voice_id),
            kwargs={"is_latest": lambda s=seq: getattr(self, "_test_seq", 0) == s},
            daemon=True,
        ).start()

    def _fill_folders(self):
        from brain_claude_pro import project_folders
        v = self.folders_box
        while v.count():
            item = v.takeAt(0)
            w = item.widget()
            if w:
                w.deleteLater()
            elif item.layout():
                lay = item.layout()
                while lay.count():
                    sub = lay.takeAt(0)
                    if sub.widget():
                        sub.widget().deleteLater()
        info = QLabel(t("Orbi and AI models can freely read and work in these folders. Crucial actions or changes outside these folders follow your permission setting below.",
                        "Orbi ja tekoälymallit voivat lukea ja muokata näissä kansioissa vapaasti. Kriittiset toimet ja muutokset näiden kansioiden ulkopuolella noudattavat alla olevaa lupa-asetusta."))
        info.setWordWrap(True)
        info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        v.addWidget(info)
        docs = str(edition.documents()).lower() if edition.SIMPLE else None
        for folder in project_folders(self.cfg):
            row = QHBoxLayout()
            name = QLabel(str(folder))
            name.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            name.setStyleSheet(f"color: {TEXT}; font-size: 12px;")
            name.setToolTip(str(folder))
            row.addWidget(name, 1)
            if str(folder).lower() == docs:     # shared Orbi: Documents is always trusted
                fixed = QLabel(t("always", "aina"))
                fixed.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
                row.addWidget(fixed)
            else:
                rm = QPushButton(t("Remove", "Poista"))
                rm.setCursor(Qt.PointingHandCursor)
                rm.clicked.connect(lambda _=False, f=str(folder): (self.win._remove_project_folder(f), self._fill_folders()))
                row.addWidget(rm)
            v.addLayout(row)
        add = QPushButton(t("Add a folder…", "Lisää kansio…"))
        add.setCursor(Qt.PointingHandCursor)
        add.clicked.connect(lambda: (self.win._add_project_folder(), self._fill_folders()))
        v.addWidget(add, 0, Qt.AlignLeft)
        v.addSpacing(10)

        # Permission mode setting
        perm_lay = QHBoxLayout()
        perm_lay.setSpacing(10)
        perm_lbl = QLabel(t("Permission for outside folders & crucial actions:",
                            "Käyttöoikeus ulkopuolisiin kansioihin & kriittisiin toimiin:"))
        perm_lbl.setWordWrap(True)
        perm_lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        perm_lbl.setStyleSheet(f"color: {TEXT}; font-size: 12px; font-weight: 600;")
        perm_lay.addWidget(perm_lbl, 1)

        self.perm_combo = QComboBox()
        self.perm_combo.setMinimumWidth(180)
        self.perm_combo.addItem(t("Ask once per folder", "Kysy kerran per kansio"), "ask_once")
        self.perm_combo.addItem(t("Always ask", "Kysy aina"), "always_ask")
        self.perm_combo.addItem(t("Always allow (don't ask)", "Salli aina (älä kysy)"), "dont_ask")
        self.perm_combo.addItem(t("Never allow (block)", "Älä koskaan salli (estä)"), "never")

        self.perm_combo.setToolTip(t(
            "Always allow: Antigravity and OpenCode use their own shell (fastest, no questions).\n"
            "The other choices: they run commands through Orbi, which asks you first when needed.",
            "Salli aina: Antigravity ja OpenCode käyttävät omaa komentoriviään (nopein, ei kysymyksiä).\n"
            "Muut valinnat: komennot kulkevat Orbin kautta, ja Orbi kysyy ensin tarvittaessa."))
        cur_perm = self.cfg.get("permission_mode", "ask_once")
        idx = max(0, self.perm_combo.findData(cur_perm))
        self.perm_combo.setCurrentIndex(idx)
        self.perm_combo.currentIndexChanged.connect(self._on_perm_changed)
        perm_lay.addWidget(self.perm_combo)
        v.addLayout(perm_lay)
        # "Always allow" picked in the permission popup (crucial action kinds; folders are in the list above)
        saved = list(self.cfg.get("always_allow") or [])
        if saved:
            row = QHBoxLayout()
            lbl = QLabel(t("Always allowed: ", "Aina sallittu: ") + ", ".join(saved))
            lbl.setWordWrap(True)
            lbl.setStyleSheet(f"color: {MUTED}; font-size: 11px;")
            row.addWidget(lbl, 1)
            forget = QPushButton(t("Forget", "Unohda"))

            def _forget():
                self.cfg.pop("always_allow", None)
                save_config(self.cfg)
                lbl.setText(t("Always allowed: (none)", "Aina sallittu: (ei mitään)"))
                forget.setEnabled(False)
            forget.clicked.connect(_forget)
            row.addWidget(forget)
            v.addLayout(row)

    def _set_start_minimized(self, on):
        self.cfg["start_minimized"] = bool(on)
        save_config(self.cfg)

    def _on_perm_changed(self, idx):
        val = self.perm_combo.itemData(idx)
        if val:
            self.cfg["permission_mode"] = val
            save_config(self.cfg)

    def _fill_apps(self):
        v = self.apps_box
        while v.count():
            item = v.takeAt(0)
            w = item.widget()
            if w:
                w.deleteLater()
            elif item.layout():
                lay = item.layout()
                while lay.count():
                    sub = lay.takeAt(0)
                    if sub.widget():
                        sub.widget().deleteLater()
        info = QLabel(t(
            "Add your own apps or scripts so \"open <name>\" launches them immediately (even if they aren't in the Microsoft Store).",
            "Lisää omia ohjelmia tai skriptejä, jotta \"avaa <nimi>\" käynnistää ne heti.",
        ))
        info.setWordWrap(True)
        info.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        v.addWidget(info)
        aliases = self.cfg.get("app_aliases") or {}
        for name, target in sorted(aliases.items()):
            row = QHBoxLayout()
            lbl = QLabel(f"<b>{name}</b>  <span style='color:{MUTED};'>{target}</span>")
            lbl.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
            lbl.setStyleSheet(f"color: {TEXT}; font-size: 12px;")
            lbl.setToolTip(f"{name} -> {target}")
            row.addWidget(lbl, 1)
            rm = QPushButton(t("Remove", "Poista"))
            rm.setCursor(Qt.PointingHandCursor)
            rm.clicked.connect(lambda _=False, n=name: self._remove_custom_app(n))
            row.addWidget(rm)
            v.addLayout(row)
        add = QPushButton(t("Add an app…", "Lisää ohjelma…"))
        add.setCursor(Qt.PointingHandCursor)
        add.clicked.connect(self._add_custom_app)
        v.addWidget(add, 0, Qt.AlignLeft)

    def _add_custom_app(self):
        from pathlib import Path
        from PySide6.QtWidgets import QFileDialog, QInputDialog
        path, _ = QFileDialog.getOpenFileName(
            self,
            t("Pick an app or script", "Valitse ohjelma tai skripti"),
            str(Path.home() / "Desktop"),
            t("Apps & Scripts (*.exe *.lnk *.bat *.cmd *.pyw *.ahk);;All Files (*)",
              "Ohjelmat & skriptit (*.exe *.lnk *.bat *.cmd *.pyw *.ahk);;Kaikki tiedostot (*)"),
        )
        if not path:
            return
        stem = Path(path).stem.lower()
        name, ok = QInputDialog.getText(
            self,
            t("App name", "Ohjelman nimi"),
            t("Say \"open <name>\" using:", "Nimi komennolle \"avaa <nimi>\" :"),
            text=stem,
        )
        if not ok or not name.strip():
            return
        import skills
        skills.add_app_alias(name.strip(), path)
        self._fill_apps()

    def _remove_custom_app(self, name: str):
        import skills
        skills.remove_app_alias(name)
        self._fill_apps()

    def _open_ideas_dialog(self):
        from pathlib import Path
        from PySide6.QtWidgets import QDialog, QPlainTextEdit
        ideas_file = Path(__file__).parent / "IDEAS.md"
        dlg = QDialog(self)
        dlg.setWindowTitle(t("Dev Ideas (IDEAS.md)", "Kehitysideat (IDEAS.md)"))
        dlg.setStyleSheet(STYLE)
        dlg.setMinimumSize(460, 340)
        lay = QVBoxLayout(dlg)
        lay.setContentsMargins(16, 14, 16, 14)
        lay.setSpacing(10)

        edit = QPlainTextEdit()
        edit.setStyleSheet(
            f"QPlainTextEdit {{ background: #14161a; color: {TEXT}; border: 1px solid {BORDER};"
            " border-radius: 8px; padding: 10px; font-size: 13px; }}"
        )
        if ideas_file.exists():
            edit.setPlainText(ideas_file.read_text(encoding="utf-8"))
        else:
            edit.setPlainText("# Orbi Dev Ideas\n\n- [ ] ")
        lay.addWidget(edit, 1)

        row = QHBoxLayout()
        row.addStretch()
        cancel = QPushButton(t("Cancel", "Peruuta"))
        cancel.clicked.connect(dlg.reject)
        save = QPushButton(t("Save", "Tallenna"))
        save.setObjectName("primary")
        save.setCursor(Qt.PointingHandCursor)
        def _save():
            ideas_file.write_text(edit.toPlainText().rstrip() + "\n", encoding="utf-8")
            dlg.accept()
        save.clicked.connect(_save)
        row.addWidget(cancel)
        row.addWidget(save)
        lay.addLayout(row)
        dark_title_bar(dlg)
        dlg.exec()

    # ---------------------------------------------------------------- open key capture
    def _show_open_key(self, note=""):
        import pause_key
        self.capturing = False
        self.open_key_btn.setStyleSheet("")
        self.open_key_btn.setText(key_name(pause_key.open_vk(self.cfg)))
        self.open_key_btn.setToolTip(t("Click, then press the new key", "Klikkaa ja paina uutta näppäintä"))
        self.key_note.setText(note or t("Click the key to change it. Default: Pause (next to Scroll Lock)",
                                        "Klikkaa näppäintä vaihtaaksesi. Oletus: Pause (Scroll Lockin vieressä)"))
        self.key_note.setStyleSheet(f"color: {AMBER if note else MUTED}; font-size: 12px;")

    def _start_capture(self):
        self.capturing = True
        self.open_key_btn.setText(t("Press a key…", "Paina näppäintä…"))
        self.open_key_btn.setStyleSheet(f"color: {AMBER}; border-color: {AMBER};")
        self.key_note.setText(t("Esc = cancel", "Esc = peru"))
        self.key_note.setStyleSheet(f"color: {MUTED}; font-size: 12px;")
        self.setFocus()

    def set_open_key(self, vk):
        """Returns True when the key was saved."""
        import pause_key
        ok, why = pause_key.key_ok(vk, self.cfg.get("talk_key"))
        if not ok:
            self._show_open_key(t(f"{key_name(vk)} can't be used: {why}.", f"{key_name(vk)} ei käy: {why}."))
            return False
        self.cfg["open_key"] = int(vk)
        save_config(self.cfg)
        self._show_open_key()
        self.win.chat.add("note", t(f"Open Orbi key: {key_name(vk)}.", f"Orbin avausnäppäin: {key_name(vk)}."))
        return True

    def keyPressEvent(self, e):
        if not self.capturing:
            if e.key() == Qt.Key_Escape:
                self.accept()
            return
        if e.key() == Qt.Key_Escape:
            self._show_open_key()
            return
        vk = e.nativeVirtualKey()
        if vk:
            self.set_open_key(vk)


class DevSettingsDialog(SettingsDialog):
    """Developer-only settings opened from the DEV badge (same right side panel as Settings)."""

    def _build(self):
        self._tradfri_card()
        self._remote_card()

        v_ideas = self._card(t("DEV IDEAS", "KEHITYSIDEAT"))
        self._button_row(
            v_ideas,
            t("Ideas backlog", "Ideat ja muistiinpanot"),
            t("Save feature ideas to IDEAS.md while testing your dev Orbi.",
              "Tallenna kehitysideoita IDEAS.md-tiedostoon dev-Orbia testatessasi."),
            t("Ideas…", "Ideat…"),
            self._open_ideas_dialog,
        )
        self.lay.addStretch()

    def keyPressEvent(self, e):
        if e.key() == Qt.Key_Escape:
            self.accept()
            return
        QDialog.keyPressEvent(self, e)

# ORBI_SETTINGS_VISUAL_UPGRADE
try:
    import ui_settings_upgrade as _orbi_set_u
    _orbi_set_u.install_settings_visual_upgrade(SettingsDialog)
except Exception as _ste:
    print(f'  (settings visual upgrade skipped: {_ste})')
