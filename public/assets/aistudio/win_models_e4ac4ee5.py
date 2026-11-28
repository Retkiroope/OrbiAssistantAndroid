"""OrbiWindow part: the AI / model menu and switching AIs and models (split out of win_menus.py, 25 Nov).
"""
import threading

import chats
import core
import edition
import usage
from core import save_config
from lang import t


class ModelMenuMixin:
    """OrbiWindow part: the AI / model menu and switching AIs and models (split out of win_menus.py, 25 Nov)."""

    def _fill_mode_menu(self):
        import os
        from brain_smart import model_tooltip
        core.load_env()
        self.mode_menu.clear()
        self.mode_menu.setToolTipsVisible(True)

        def add_header(title):
            act = self.mode_menu.addAction(title)
            act.setEnabled(False)
            font = act.font()
            font.setBold(True)
            act.setFont(font)

        # 0. Orbi Tools (always available, zero AI/CLI needed)
        add_header(t("ORBI TOOLS (BUILT-IN, NO AI)", "ORBI TOOLS (SISÄÄNRAKENNETTU, EI TEKOÄLYÄ)"))
        is_local = self.assistant.mode == "local"
        act_local = self.mode_menu.addAction(("● " if is_local else "   ") + t("Orbi Tools (Local PC commands)", "Orbi Tools (Paikalliset PC-komennot)"))
        act_local.setToolTip(t("Instant local commands only: apps, volume, timers, lights, screenshots, system status. No AI or internet needed.",
                               "Vain välittömät paikalliset komennot: sovellukset, äänenvoimakkuus, ajastimet, valot, järjestelmä. Ei tekoälyä tai nettiä."))
        act_local.triggered.connect(lambda: self._choose_mode("local"))

        # 1. Antigravity Agent (PC edit & shell, Google sign-in / subscription) — shown if installed
        if core.has_key("antigravity") or self.assistant.mode == "antigravity":
            self.mode_menu.addSeparator()
            from brain_antigravity import models_for_plan, is_paid_plan, DEFAULT_MODEL
            ag_paid = is_paid_plan(self.cfg)
            add_header(t("ANTIGRAVITY (FREE, GOOGLE ACCOUNT)", "ANTIGRAVITY (ILMAINEN, GOOGLE-TILI)") if edition.SIMPLE else
                       (t("ANTIGRAVITY (SUBSCRIPTION · PC EDIT & SHELL)", "ANTIGRAVITY (TILAUS · PC-MUOKKAUS & KOMENNOT)") if ag_paid else
                        t("ANTIGRAVITY (FREE · PC EDIT & SHELL)", "ANTIGRAVITY (ILMAINEN · PC-MUOKKAUS & KOMENNOT)")))
            ag_cur = self.cfg.get("antigravity_model") or DEFAULT_MODEL
            ag_act = self.assistant.mode == "antigravity"
            for a_id, a_name, a_desc in models_for_plan(self.cfg):
                is_sel = ag_act and (a_id == ag_cur)
                act = self.mode_menu.addAction(("● " if is_sel else "   ") + a_name)
                act.setToolTip(model_tooltip("ag:" + a_id) or a_desc)
                act.triggered.connect(lambda _=False, mid=a_id: self._set_antigravity_model(mid))

        # 2. OpenCode Free Agent (PC edit & shell, completely free) — shown if installed
        if core.has_key("opencode") or self.assistant.mode == "opencode":
            self.mode_menu.addSeparator()
            add_header(t("OPENCODE (FREE)", "OPENCODE (ILMAINEN)") if edition.SIMPLE else
                       t("OPENCODE (PC EDIT & SHELL, FREE)", "OPENCODE (PC-MUOKKAUS & KOMENNOT, ILMAINEN)"))
            from brain_opencode import MODELS as OPC_MODELS, DEFAULT_MODEL as OPC_DEFAULT
            opc_cur = self.cfg.get("opencode_model") or OPC_DEFAULT
            opc_act = self.assistant.mode == "opencode"
            for o_id, o_name, o_desc in OPC_MODELS:
                is_sel = opc_act and (o_id == opc_cur)
                act = self.mode_menu.addAction(("● " if is_sel else "   ") + o_name)
                act.setToolTip(model_tooltip("opencode:" + o_id) or o_desc)
                act.triggered.connect(lambda _=False, mid=o_id: self._set_opencode_model(mid))

        # 2b. Google AI Studio (Gemini API, free key) — shown if key is configured
        if core.has_key("gemini") or self.assistant.mode == "gemini":
            self.mode_menu.addSeparator()
            add_header(t("GOOGLE AI STUDIO (FREE KEY)", "GOOGLE AI STUDIO (ILMAINEN AVAIN)"))
            from brain_gemini import MODELS as GEM_MODELS
            is_gem = self.assistant.mode == "gemini"
            gem_cur = self.assistant.current_model("gemini")
            for g_id, g_name, g_desc in GEM_MODELS:      # 28 Nov: every free-key model the phone app has
                act = self.mode_menu.addAction(("● " if is_gem and g_id == gem_cur else "   ") + g_name)
                act.setToolTip(model_tooltip(g_id) or g_desc)
                act.triggered.connect(lambda _=False, mid=g_id: self._set_gemini_model(mid))

        # 2c. OpenRouter (free auto-router, free key; user, 28 Nov). Always listed: picking it without a key opens
        # the setup steps (paste key).
        if "openrouter" in core.allowed_modes(self.cfg):
            self.mode_menu.addSeparator()
            add_header(t("OPENROUTER (FREE KEY)", "OPENROUTER (ILMAINEN AVAIN)"))
            from brain_openrouter import MODELS as OR_MODELS
            or_act = self.assistant.mode == "openrouter"
            or_cur = self.assistant.current_model("openrouter")
            for r_id, r_name, r_desc in OR_MODELS:
                is_sel = or_act and or_cur == "openrouter:" + r_id
                act = self.mode_menu.addAction(("● " if is_sel else "   ") + r_name)
                act.setToolTip(model_tooltip("openrouter:" + r_id) or r_desc)
                act.triggered.connect(lambda _=False, mid=r_id: self._set_openrouter_model(mid))

        if edition.free_only(self.cfg):    # shared Orbi, "Free models": Antigravity + OpenCode + Gemini API only
            self.mode_menu.addSeparator()
            act = self.mode_menu.addAction(t("⚙  Set up an AI (steps)...", "⚙  Ota tekoäly käyttöön (ohjeet)..."))
            act.triggered.connect(self._open_ai_setup)
            act = self.mode_menu.addAction(t("More AIs: Settings > All models", "Lisää tekoälyjä: Asetukset > Kaikki mallit"))
            act.triggered.connect(self._open_settings)
            return

        # 3. Claude Code Agent (PC edit & shell, Claude Pro subscription) — shown if installed
        if core.has_key("claude_pro") or self.assistant.mode == "claude_pro":
            self.mode_menu.addSeparator()
            add_header(t("CLAUDE PRO (SUBSCRIPTION)", "CLAUDE PRO (KUUKAUSITILAUS)") if edition.SIMPLE else
                       t("CLAUDE CODE (PC EDIT & SHELL)", "CLAUDE CODE (PC-MUOKKAUS & KOMENNOT)"))
            from brain_claude_pro import PRO_MODELS
            pro_cur = self.cfg.get("claude_pro_model", "claude-opus-5-5")
            if pro_cur == "default":
                pro_cur = "claude-opus-5-5"
            pro_act = self.assistant.mode == "claude_pro"
            for p_id, p_name in PRO_MODELS:
                is_sel = pro_act and (p_id == pro_cur)
                act = self.mode_menu.addAction(("● " if is_sel else "   ") + p_name)
                act.setToolTip(model_tooltip("pro:" + p_id))
                act.triggered.connect(lambda _=False, mid=p_id: self._set_pro_model(mid))

        # 4. API Models (Chat & PC commands, token billing) — shown only if key is configured
        has_cl_api = core.has_key("claude") or self.assistant.mode == "claude"
        if has_cl_api:
            self.mode_menu.addSeparator()
            add_header(t("API MODELS (CLAUDE PAY PER USE)", "API-MALLIT (CLAUDE KÄYTÖN MUKAAN)")
                       if edition.SIMPLE else t("API MODELS (CHAT & PC TOOLS)", "API-MALLIT (KESKUSTELU & TYÖKALUT)"))
            cur_claude_api = self.cfg.get("claude_model", "claude-haiku-5-5")
            for c_id, c_name, c_desc in usage.MODELS:
                is_c_sel = (self.assistant.mode == "claude") and (c_id == cur_claude_api)
                act = self.mode_menu.addAction(("● " if is_c_sel else "   ") + f"{c_name} (Claude API)")
                act.setToolTip(model_tooltip(c_id) or c_desc)
                act.triggered.connect(lambda _=False, mid=c_id: self._set_claude_api_model(mid))

        self.mode_menu.addSeparator()
        act = self.mode_menu.addAction(t("⚙  Set up an AI (cost, steps, keys)...",
                                         "⚙  Ota tekoäly käyttöön (hinta, ohjeet, avaimet)..."))
        act.triggered.connect(self._open_ai_setup)

    def _open_ai_setup(self):
        import ai_setup
        ai_setup.choose(self)

    def _sync_chat_to_brains(self):
        """Keep all brains in sync with the current chat transcript when models are swapped."""
        try:
            if hasattr(self, "chat") and hasattr(self.chat, "log") and getattr(self.chat.log, "msgs", None):
                mem = chats.memory(self.chat.log.msgs)
                if mem:
                    self.assistant.load_chat(mem)
        except Exception as e:
            print(f"  (sync chat to brains failed: {e})")

    def _choose_mode(self, mode):
        if self.busy:
            return
        self._sync_chat_to_brains()
        if mode != self.assistant.mode and not core.has_key(mode):
            import ai_setup                 # not set up yet: show cost + steps + install / paste key
            if not ai_setup.open_for(self, mode):
                self.chat.add("note", t(f"{core.NAMES[mode]} isn't set up yet, so Orbi keeps using "
                                        f"{core.NAMES[self.assistant.mode]}.",
                                        f"{core.NAMES[mode]} ei ole vielä käytössä, joten Orbi käyttää yhä "
                                        f"{core.NAMES[self.assistant.mode]}."))
                self._refresh_mode()
                return
        if mode != self.assistant.mode:
            self.assistant.set_mode(mode)
            self._refresh_mode()
            threading.Thread(target=self._check_keys, args=((mode,),), daemon=True).start()

    def _check_keys(self, modes):
        """Free check (Claude Code sign-in / API key; no tokens used). Runs in a worker thread."""
        try:
            for m in modes:
                ok, text = core.check_key(m, self.assistant.current_model(m))
                self.key_status[m] = (ok, text)
                self.bridge.chat.emit("note" if ok else "warn", ("✓ " if ok else "✗ ") + text)
        finally:
            from PySide6.QtCore import QTimer
            QTimer.singleShot(0, self, lambda: self._mark_startup_done("keys"))

    def _set_model(self, model_id):
        """Model for the Claude API mode (doesn't switch to the API by itself: that would cost credits)."""
        if self.cfg.get("claude_model") != model_id:
            self.cfg["claude_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("claude")
            if brain:
                brain.reset()   # new model = new conversation
        self._sync_chat_to_brains()
        self._refresh_mode()
        name = next(n for m, n, _ in usage.MODELS if m == model_id)
        self.chat.add("note", t(f"Claude API model: {name}.", f"Claude API -malli: {name}."))

    def _set_antigravity_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("antigravity_model") != model_id:
            self.cfg["antigravity_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("antigravity")
            if brain:
                brain.reset()
        self._choose_mode("antigravity")
        self._refresh_mode()
        if self.assistant.mode != "antigravity":      # not set up (helper closed): don't say "Now using"
            return
        from brain_smart import model_label
        name = model_label("ag:" + model_id)
        self.chat.add("note", t(f"Now using {name}.", f"Nyt käytössä {name}."))

    def _set_opencode_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("opencode_model") != model_id:
            self.cfg["opencode_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("opencode")
            if brain:
                brain.reset()
        self._choose_mode("opencode")
        self._refresh_mode()
        if self.assistant.mode != "opencode":      # not set up (helper closed): don't say "Now using"
            return
        from brain_smart import model_label
        name = model_label("opencode:" + model_id)
        self.chat.add("note", t(f"Now using {name}.", f"Nyt käytössä {name}."))

    def _set_gemini_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("gemini_model") != model_id:
            self.cfg["gemini_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("gemini")
            if brain:
                brain.reset()
        was = self.assistant.mode
        self._choose_mode("gemini")
        self._refresh_mode()
        if self.assistant.mode != "gemini":      # not set up (helper closed): don't say "Now using"
            return
        if was == "gemini":                       # same AI, other model: check it is there for this key
            threading.Thread(target=self._check_keys, args=(("gemini",),), daemon=True).start()
        from brain_smart import model_label
        self.chat.add("note", t(f"Now using {model_label(model_id)}.", f"Nyt käytössä {model_label(model_id)}."))

    def _set_openrouter_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("openrouter_model") != model_id:
            self.cfg["openrouter_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("openrouter")
            if brain:
                brain.reset()
        self._choose_mode("openrouter")
        self._refresh_mode()
        if self.assistant.mode != "openrouter":      # not set up (helper closed): don't say "Now using"
            return
        from brain_smart import model_label
        name = model_label("openrouter:" + model_id)
        self.chat.add("note", t(f"Now using {name}.", f"Nyt käytössä {name}."))

    def _set_claude_api_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("claude_model") != model_id:
            self.cfg["claude_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("claude")
            if brain:
                brain.reset()
        self._choose_mode("claude")
        self._refresh_mode()
        if self.assistant.mode != "claude":      # not set up (helper closed): don't say "Now using"
            return
        name = next((n for m, n, _ in usage.MODELS if m == model_id), model_id)
        self.chat.add("note", t(f"Now using {name} (Claude API).", f"Nyt käytössä {name} (Claude API)."))

    def _set_pro_model(self, model_id):
        if self.busy:                   # changing the model resets the AI: not in the middle of an answer
            self.chat.add("note", t("Wait until Orbi has answered, then change the AI.",
                                    "Odota, että Orbi on vastannut, ja vaihda sitten tekoäly."))
            return
        if self.cfg.get("claude_pro_model", "default") != model_id:
            self.cfg["claude_pro_model"] = model_id
            save_config(self.cfg)
            brain = self.assistant.brains.get("claude_pro")
            if brain:
                brain.reset()   # new model = new conversation
        self._choose_mode("claude_pro")
        self._refresh_mode()
        if self.assistant.mode != "claude_pro":      # not set up (helper closed): don't say "Now using"
            return
        from brain_smart import model_label
        name = model_label("pro:" + model_id)
        self.chat.add("note", t(f"Now using {name}.", f"Nyt käytössä {name}."))
