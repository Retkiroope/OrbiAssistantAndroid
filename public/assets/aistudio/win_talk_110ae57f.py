"""OrbiWindow part: state, talk key, recording, drafts, sending, answers and speech.
Split out of app.py (24 Nov) so each file stays small."""
import threading
import time
from pathlib import Path

from PySide6.QtCore import Qt
from PySide6.QtWidgets import QDialog

from lang import t
import core
from core import Assistant, save_config
from recorder import transcribe_all
import words
from theme import TEXT, MUTED, LIME, AMBER, RED, BLUE, dark_title_bar

from ui_settings import Confirm
from ui_widgets import NAMES, SKIP_CAPTURE, key_down, key_name


class TalkMixin:
    """OrbiWindow part: state, talk key, recording, drafts, sending, answers and speech."""

    def _in_background(self) -> bool:
        """True when Orbi is minimized, hidden, or behind another app/game (so the voice popup should show)."""
        return self.isMinimized() or not self.isVisible() or not self.isActiveWindow()

    def _set_state(self, state, status):
        self.state = state
        self.orb.set_state(state)
        if hasattr(self, "mini_orb"):
            self.mini_orb.set_state(state)
        if hasattr(self, "mic_btn"):
            is_listen = (state == "listening")
            if self.mic_btn.property("listening") != is_listen:
                self.mic_btn.setProperty("listening", is_listen)
                self.mic_btn.style().unpolish(self.mic_btn)
                self.mic_btn.style().polish(self.mic_btn)
        empty_hero = bool(getattr(self, "_hero_mode_centered", False))
        idle_title = t("Ready when you are.", "Valmiina auttamaan.") if empty_hero else t("Ready", "Valmis")
        title = {"idle": idle_title, "listening": t("Listening", "Kuuntelen"), "thinking": t("Thinking", "Mietin"),
                 "speaking": t("Speaking", "Puhun"), "error": "Hmm"}[state]
        color = {"idle": TEXT, "listening": LIME, "thinking": AMBER, "speaking": BLUE, "error": RED}[state]
        self.big.setText(title)
        self.big.setStyleSheet(f"color: {color};")
        if not status:
            k = key_name(self.talk_vk)
            wake_on = self.wake is not None
            text_only = self.cfg.get("text_only") or not getattr(self.recorder, "available", True)
            idle_hint = (t("Type below to chat (text-only mode)", "Kirjoita alle (vain tekstitila)") if text_only
                         else (t(f'Say "Hey Orbi" or hold {k} to talk', f'Sano "Hey Orbi" tai pidä {k} pohjassa ja puhu') if wake_on
                               else t(f"Hold {k} to talk", f"Pidä {k} pohjassa ja puhu")))
            status = {"idle": idle_hint,
                      "listening": t("Listening... say your command", "Kuuntelen... sano komentosi") if self.wake_talking
                      else t(f"Release {k} when you're done", f"Päästä {k} irti kun olet valmis"),
                      "thinking": t("Click Orb or press Esc to cancel", "Klikkaa palloa tai Esc peruaksesi"),
                      "speaking": t(f"Press {k} to interrupt", f"Paina {k} keskeyttääksesi")}.get(state, "")
        self.sub.setText(status)
        self._last_status = status
        self.sub.setToolTip(status)
        self.sub.setStyleSheet(f"color: {MUTED};")
        self._sync_busy_ui()
        from brain_smart import model_label as _model_label
        cur_model = _model_label(self.assistant.current_model()) if hasattr(self, "assistant") else ""
        if cur_model and getattr(self, "_turn_used_orbi_tools", False):
            cur_model = f"{cur_model} + OrbiTools"
        if self.popup.mode in ("thinking", "answer"):
            if state == "thinking":
                self.popup.show_status(status or title, model=cur_model)
            elif state == "listening":
                self.popup.show_status(status or title, LIME, model=cur_model)
            elif state == "error":
                self.popup.show_status(status or title, RED)
                self.popup.hide_timer.start(6000)
            elif state == "idle":
                if self.popup.mode == "thinking":
                    if self.isMinimized() or not self.isVisible():
                        self._show_popup_ready()
                    else:
                        self.popup.hide()
                else:
                    self.popup.done_speaking()
        elif state in ("listening", "thinking") and (self._in_background() or getattr(self, "_wake_cmd", False) or self.popup.mode == "ready"):
            # busy or listening while minimized / behind a game or wake command: show popup on top
            self.popup.mode = "thinking"
            self.popup.show_status(status or title, LIME if state == "listening" else AMBER, model=cur_model)

    # ------------------------------------------------------------ buttons
    def _toggle_pin(self):
        on = not bool(self.cfg.get("always_on_top", False))
        self.setWindowFlag(Qt.WindowStaysOnTopHint, on)
        self.show()
        dark_title_bar(self)
        self.cfg["always_on_top"] = on
        save_config(self.cfg)
        self._refresh_mode()

    def _toggle_mute(self):
        on = not bool(self.cfg.get("voice_muted", False))
        self.voice.muted = on
        if on and hasattr(self.voice, "stop"):
            try:
                self.voice.stop()       # cut off a reply that is already speaking
            except Exception:
                pass
        self.cfg["voice_muted"] = on
        save_config(self.cfg)
        self._refresh_mode()

    def _start_capture(self):
        self.capturing = True
        self.capture_snapshot = {vk for vk in range(1, 255) if key_down(vk)}
        self.key_btn.setText("Press a key... (Esc = cancel)")
        self.key_btn.setStyleSheet(f"color: {AMBER}; border-color: {AMBER};")

    # ------------------------------------------------------------ hold-to-talk
    def _poll_keys(self):
        if self.capturing:
            if key_down(0x1B):
                self.capturing = False
                self.key_btn.setStyleSheet("")
                self._refresh_mode()
                return
            for vk in range(1, 255):
                if vk in SKIP_CAPTURE:
                    continue
                down = key_down(vk)
                if down and vk not in self.capture_snapshot:
                    self.talk_vk = vk
                    self.cfg["talk_key"] = vk
                    save_config(self.cfg)
                    self.capturing = False
                    self.key_was_down = True   # don't start talking from the bind press
                    self.key_btn.setStyleSheet("")
                    self._refresh_mode()
                    self.chat.add("note", t(f"Talk key set to {key_name(vk)}.", f"Puhenäppäin on nyt {key_name(vk)}."))
                    if self.state == "idle":
                        self._set_state("idle", "")
                    return
                if not down:
                    self.capture_snapshot.discard(vk)
            return

        down = key_down(self.talk_vk)
        if down and self.wake_talking:          # talk key during a wake-word command: the key takes over
            self.wake_talking = None
        if self.wake_talking and not down and self.recorder.recording:
            end = self.wake_talking.update(self.recorder.level)
            if end == "done":
                self.wake_talking = None
                self._talk_stop()
            elif end == "nothing":
                self.wake_talking = None
                self._wake_cmd = False
                self.recorder.stop()
                import wake_word
                wake_word.beep("none")
                self._set_state("idle", t("Didn't hear a command", "En kuullut komentoa"))
        tick = getattr(self, "_wake_lbl_tick", 0) + 1
        self._wake_lbl_tick = tick
        if tick % 10 == 1:                      # status hint: 5 Hz is plenty (this runs every 20 ms)
            self._sync_wake_label()
        if down and not self.key_was_down:
            self._talk_start()
        elif not down and self.key_was_down:
            self._talk_stop()
        self.key_was_down = down

    def _mouse_press(self):
        if self.busy:
            self._cancel_task()
            return
        self.mouse_talking = True
        self._talk_start()

    def _sync_busy_ui(self):
        """Show the Stop button while busy and switch Send -> Queue so the user knows they can queue a follow-up."""
        busy = bool(getattr(self, "busy", False))
        if hasattr(self, "stop_btn"):
            self.stop_btn.setVisible(busy)
        if hasattr(self, "send_btn"):
            is_circle = self.send_btn.objectName() == "dockSendBtn"
            if is_circle:
                self.send_btn.setText("＋" if busy else "➤")
            else:
                self.send_btn.setText(t("Queue", "Jonoon") if busy else t("Send", "Lähetä"))
            self.send_btn.setToolTip(
                t("Add to queue — runs automatically after the current task finishes",
                  "Lisää jonoon — käynnistyy heti kun nykyinen tehtävä valmistuu") if busy else
                t("Send message (Enter)", "Lähetä viesti (Enter)")
            )
        if hasattr(self, "input"):
            self.input.setPlaceholderText(
                t("Queue next message…", "Lisää seuraava jonoon…") if busy else
                t("Message Orbi…", "Viesti Orbille…")
            )

    def _cancel_task(self):
        if self.busy:
            self._cancelled_turn = True
            dropped = len(getattr(self, "_prompt_queue", []))
            if hasattr(self, "_prompt_queue"):
                self._prompt_queue.clear()
            if hasattr(self, "_sync_queue_bar"):
                self._sync_queue_bar()
            self.assistant.stop()
            try:
                self.voice.stop()
            except Exception:
                pass
            self.busy = False
            self._set_state("idle", "")
            if hasattr(self, "activity_drawer"):
                self.activity_drawer.finish_turn()
            if dropped:
                self.chat.add("note", t(f"Stopped (cleared {dropped} queued).", f"Pysäytetty (tyhjennettiin {dropped} jonosta)."))
            else:
                self.chat.add("note", t("Stopped.", "Pysäytetty."))

    def _mouse_release(self):
        if self.mouse_talking:
            self.mouse_talking = False
            self._talk_stop()

    def _stop_draft_listen(self):
        self._draft_listening = False
        self._draft_listen_gen = getattr(self, "_draft_listen_gen", 0) + 1
        if getattr(self, "_draft_rec", False) and self.recorder.recording:
            try:
                self.recorder.stop()
            except Exception:
                pass
        self._draft_rec = False

    def _talk_start(self):
        self._stop_draft_listen()
        if self.state == "speaking":
            self.voice.stop()
        elif self.busy:
            self.sub.setText(t("Still working on the last one...", "Työstän vielä edellistä..."))
            return
        self._wake_cmd = False
        try:
            self.recorder.start()
        except Exception as e:
            self.wake_talking = None
            self._set_state("error", str(e))
            return
        self.talk_started = time.time()
        self._set_state("listening", "")

    def _talk_stop(self):
        if not self.recorder.recording:
            return
        held = time.time() - getattr(self, "talk_started", 0)
        if held < 0.4 and self.speech_draft and self.input.text().strip():
            self.recorder.stop()                     # quick tap = send the checked text
            self._set_state("idle", "")
            self._send_typed()
            return
        self.busy = True
        self.wake_talking = None
        self._set_state("thinking", t("Understanding...", "Tunnistan puhetta..."))
        wake, self._wake_cmd = self._wake_cmd, False
        threading.Thread(target=self._finish_recording, args=(wake,), daemon=True).start()

    # ------------------------------------------------------------ wake word "Hey Orbi" (wake_word.py)
    def _start_wake(self) -> bool:
        """Turn always-on listening on. False (and a chat note) if the engine is missing."""
        import wake_word
        if self.wake is not None:
            return True
        ok, why = wake_word.available()
        if not ok:
            self.chat.add("warn", t(f"Wake word: {why}", f"Herätyssana: {why}"))
            return False
        self.wake = wake_word.WakeListener(
            self.recorder.index, self.bridge.wake.emit, paused=self._wake_paused, cfg=self.cfg,
            on_error=lambda msg: self.bridge.chat.emit("warn", "⚠ " + msg))
        self.wake.start()
        if hasattr(self, "wake_lbl"):
            self._sync_wake_label()
        if self.state == "idle":
            self._set_state("idle", "")
        return True

    def _stop_wake(self):
        if getattr(self, "wake", None) is not None:
            self.wake.stop()
            self.wake = None
        if hasattr(self, "wake_lbl"):
            self._sync_wake_label()
        if getattr(self, "state", "") == "idle" and hasattr(self, "sub"):
            self._set_state("idle", "")

    def _wake_paused(self) -> bool:
        """Wake word thread asks this: mic closed while Orbi records, thinks, speaks or you pick a key."""
        return (self.state != "idle" or self.busy or self.recorder.recording or self.capturing
                or getattr(self, "_draft_listening", False)
                or getattr(self, "_wake_tuning", False)
                or getattr(self.voice, "speaking", False))

    def _on_wake(self):
        """"Hey Orbi" heard: beep, then record the command until you stop talking (like holding the talk key)."""
        import wake_word
        if self.state != "idle" or self.busy or self.recorder.recording:
            return
        wake_word.beep("wake")
        self.wake_talking = wake_word.EndOfSpeech()
        self._talk_start()
        if self.recorder.recording:
            self._wake_cmd = True
            self._set_state("listening", "")
        else:
            self.wake_talking = None
        self._sync_wake_label()         # "Heard you" shows at once, not on the next 5 Hz label tick

    def _sync_wake_label(self):
        import edition, sys
        if edition.SIMPLE or sys.platform == "darwin":
            if self.wake_lbl.isVisible():
                self.wake_lbl.setVisible(False)
            return
        w = getattr(self, "wake", None)
        if w is None:
            text, color = t('○ "Hey Orbi" off (click to enable)', '○ "Hey Orbi" pois (klikkaa päälle)'), MUTED
            tip = t('Click to enable always-on "Hey Orbi" wake word', 'Klikkaa laittaaksesi "Hey Orbi" -herätyssanan päälle')
        elif self.wake_talking:
            text, color = t("● Heard you, listening", "● Kuulin, kuuntelen"), LIME
            tip = t('Listening for your command — click to turn wake word off', 'Kuuntelen komentoa — klikkaa sammuttaaksesi herätyssanan')
        elif w.listening:
            text, color = t('◉ Waiting for "Hey Orbi"', '◉ Odotan sanaa "Hey Orbi"'), LIME
            tip = t('Always-on wake word active — click to turn off', 'Herätyssana päällä — klikkaa sammuttaaksesi')
        else:
            text, color = t("○ Wake word paused", "○ Herätyssana tauolla"), MUTED
            tip = t('Paused while busy — click to turn wake word off', 'Tauolla käytön aikana — klikkaa sammuttaaksesi')
        if self.wake_lbl.text() != text or not self.wake_lbl.isVisible():
            self.wake_lbl.setText(text)
            self.wake_lbl.setToolTip(tip)
            self.wake_lbl.setStyleSheet(
                f"QPushButton {{ color: {color}; background: transparent; border: none; padding: 2px 8px; }}"
                f"QPushButton:hover {{ color: {TEXT}; }}"
            )
            self.wake_lbl.setVisible(True)

    def _finish_recording(self, wake=False):
        time.sleep(0.05 if wake else 0.15)   # wake already waited for silence; keep a short tail for push-to-talk
        audio = self.recorder.stop()
        if audio is None:
            self.busy = False
            self.bridge.state.emit("idle", t(f"Too short - hold {key_name(self.talk_vk)} while you speak", f"Liian lyhyt - pidä {key_name(self.talk_vk)} pohjassa puhuessasi"))
            return
        try:
            heard = transcribe_all(audio, self.cfg.get("language", "en-US"))
            text = heard[0] if heard else None
        except Exception as e:
            self.busy = False
            self.bridge.state.emit("error", t(f"Speech service error: {e}", f"Puheentunnistuksen virhe: {e}"))
            return
        if not text:
            self.busy = False
            self.bridge.state.emit("idle", t("Didn't catch that - try again", "En saanut selvää - yritä uudelleen"))
            return
        if self.cfg.get("review_speech", True):
            self.busy = False
            self._heard_others = heard[1:]
            self._wake_draft = wake
            self.bridge.draft.emit(text)             # let the user check / fix it first (in popup or input)
            return
        text, _ = words.apply(text, self.cfg.get("language", "en-US"))
        self.bridge.chat.emit("user", text)
        self.bridge.state.emit("thinking", "")
        self._process(text, True)

    def _show_draft(self, text):
        """Recognised speech goes into the text box; anything already there stays and the new words are added
        after it, so you can talk one sentence at a time. Learned word fixes are made, unsure words underlined."""
        wake = getattr(self, "_wake_draft", False)
        self._wake_draft = False
        lng = self.cfg.get("language", "en-US")
        hidden = self._in_background()
        before = (self.popup.edit.text() if (hidden or wake) and self.popup.mode == "draft" else self.input.text()).strip()
        import re
        if self.speech_draft and before and re.fullmatch(r"(?:send|lähetä|laheta)", text.strip().rstrip(".!?"), re.I):
            self._send_typed()
            return
        if before and self.heard_base is not None:      # learn the fixes you made so far, then keep going
            learned = words.learn(self.heard_base, before, lng, self.heard_auto)
            if learned and hasattr(self, "_show_learned_toast"):
                self._show_learned_toast(learned)
        fixed, auto = words.apply(text, lng)
        alts = words.alternatives(text, getattr(self, "_heard_others", []))
        for heard, right in auto:                       # tap a fixed word to get the heard one back
            alts.setdefault(right.lower(), []).insert(0, heard)
        self.heard_alts.update(alts)
        self.heard_auto = auto
        self.heard_base = f"{before} {text}" if before else text
        full = f"{before} {fixed}" if before else fixed
        self._setting_draft = True
        self.input.setText(full)
        self._setting_draft = False
        self.input.unsure |= {w for w in alts if alts[w]}
        self.input.fixed |= {r.lower() for _, r in auto}
        self.input._underline()
        self.speech_draft = True
        if hidden or wake:                              # Orbi not open or wake-up command: show on top
            from brain_smart import model_label as _model_label
            self.popup.show_draft(
                full, key_name(self.talk_vk),
                unsure=self.input.unsure, fixed=self.input.fixed,
                model=_model_label(self.assistant.current_model()),
            )
        cur = self.input.textCursor()
        cur.movePosition(cur.MoveOperation.End)
        self.input.setTextCursor(cur)
        k = key_name(self.talk_vk)
        if auto:
            done = ", ".join(f"{h} → {r}" for h, r in auto)
            self._set_state("idle", t(f"Fixed: {done}. Hold {k} to add more, tap {k} or say \"Send\" to send",
                                      f"Korjattu: {done}. Pidä {k} lisätäksesi, napauta {k} tai sano \"Lähetä\" lähettääksesi"))
        else:
            self._set_state("idle", t(f"Check the text - hold {k} to add more, tap {k}, Enter, or say \"Send\"",
                                      f"Tarkista teksti - pidä {k} lisätäksesi, napauta {k}, Enter tai sano \"Lähetä\""))
        self._start_draft_listen()

    def _start_draft_listen(self):
        import os
        if os.environ.get("QT_QPA_PLATFORM") == "offscreen":
            return
        if self.cfg.get("text_only") or not getattr(self.recorder, "available", False):
            return
        if not getattr(self.voice, "muted", False):
            import wake_word
            wake_word.beep("draft")
        self._stop_draft_listen()
        gen = self._draft_listen_gen
        self._draft_listening = True
        threading.Thread(target=self._listen_draft_send, args=(gen,), daemon=True).start()

    def _listen_draft_send(self, gen: int):
        import re
        from PySide6.QtCore import QTimer
        # Give WakeListener up to 0.2s to release the mic if it was open
        time.sleep(0.22)
        if getattr(self, "_draft_listen_gen", 0) != gen or not self.speech_draft or self.busy or self.recorder.recording:
            self._draft_listening = False
            return
        try:
            self._draft_rec = True
            self.recorder.start()
        except Exception:
            self._draft_rec = False
            self._draft_listening = False
            return
        started_speech = False
        last_loud = 0.0
        deadline = time.time() + 12.0
        audio = None
        try:
            while time.time() < deadline:
                if getattr(self, "_draft_listen_gen", 0) != gen or not self.speech_draft or self.busy or not getattr(self, "_draft_listening", False):
                    return
                lvl = float(getattr(self.recorder, "level", 0.0) or 0.0)
                now = time.time()
                if lvl >= 0.045:
                    started_speech = True
                    last_loud = now
                elif started_speech and (now - last_loud) >= 0.65:
                    audio = self.recorder.stop()
                    self._draft_rec = False
                    break
                time.sleep(0.03)
        finally:
            if getattr(self, "_draft_rec", False) and self.recorder.recording:
                try:
                    self.recorder.stop()
                except Exception:
                    pass
                self._draft_rec = False
            self._draft_listening = False

        if audio is None or getattr(self, "_draft_listen_gen", 0) != gen or not self.speech_draft:
            return
        try:
            heard = transcribe_all(audio, self.cfg.get("language", "en-US")) or []
        except Exception:
            return
        if any(re.fullmatch(r"(?:send|sent|scent|cent|lähetä|laheta|lähettää)", h.strip().rstrip(".!?"), re.I) for h in heard[:5]):
            QTimer.singleShot(0, self, self._send_from_draft_voice)
        elif any(re.fullmatch(r"(?:cancel|clear|discard|peruuta|peru|tyhjennä)", h.strip().rstrip(".!?"), re.I) for h in heard[:5]):
            QTimer.singleShot(0, self, self._cancel_from_draft_voice)

    def _send_from_draft_voice(self):
        if self.speech_draft and not self.busy and (self.input.text().strip() or self.popup.mode == "draft"):
            if not getattr(self.voice, "muted", False):
                import wake_word
                wake_word.beep("sent")
            self._send_typed()

    def _cancel_from_draft_voice(self):
        if self.speech_draft and not self.busy:
            self._stop_draft_listen()
            if not getattr(self.voice, "muted", False):
                import wake_word
                wake_word.beep("cancel")
            if self.popup.mode == "draft":
                self.popup.hide()
            self.input.clear()
            self.speech_draft = False
            self._set_state("idle", t("Draft cancelled.", "Luonnos peruutettu."))

    def _suggest_word(self, word):
        return words.suggestions(word, self.cfg.get("language", "en-US"), self.heard_alts)

    def _input_changed(self):
        if self.input.text().strip() or getattr(self, "_setting_draft", False):
            return
        self.speech_draft = False                       # box emptied: the next words start a new draft
        self.heard_base, self.heard_auto, self.heard_alts = None, [], {}
        self.input.clear_marks()

    def _send_typed(self):
        self._stop_draft_listen()
        if self.popup.mode == "draft":           # sent from the popup (or a tap of the talk key while it shows)
            self.input.setText(self.popup.edit.text())
            self.speech_draft = True
        text = self.input.text().strip()
        if not text:
            return
        spoken = self.speech_draft          # came from the microphone -> short spoken answer
        self.speech_draft = False
        if self.heard_base is not None:     # remember the words you fixed
            try:
                learned = words.learn(self.heard_base, text, self.cfg.get("language", "en-US"), self.heard_auto)
                if learned and hasattr(self, "_show_learned_toast"):
                    self._show_learned_toast(learned)
            except Exception as e:
                print(f"word fixes: {e}")
        self.input.clear()
        if self.busy:
            # Queue prompt while current task is still running (runs right after it finishes)
            self._prompt_queue.append((text, spoken))
            if hasattr(self, "_sync_queue_bar"):
                self._sync_queue_bar()
            n = len(self._prompt_queue)
            preview = text if len(text) <= 80 else text[:77] + "..."
            self.chat.add("note", t(f"Queued (#{n}): {preview}", f"Jonossa (#{n}): {preview}"))
            return
        if self.popup.mode == "draft":
            self.popup.show_status(t("Thinking...", "Mietin..."))
        self._start_prompt(text, spoken)

    def _start_prompt(self, text, spoken):
        import os
        if hasattr(self, "_maybe_add_delayed_chip"):
            self._maybe_add_delayed_chip(text)
        if self.cfg.get("smart_model_suggest", True) and os.environ.get("QT_QPA_PLATFORM") != "offscreen":
            sug = core.suggest_model_switch(text, self.cfg, self.assistant.mode, self.assistant.current_model())
            if sug:
                target_mode, target_model, msg = sug
                if Confirm.ask(self, t("Switch AI model?", "Vaihdetaanko tekoälymalli?"), msg):
                    if target_mode == "antigravity" and hasattr(self, "_set_antigravity_model"):
                        self._set_antigravity_model(target_model)
                    elif target_mode == "opencode" and hasattr(self, "_set_opencode_model"):
                        self._set_opencode_model(target_model)
                    elif target_mode == "claude_pro" and hasattr(self, "_set_pro_model"):
                        self._set_pro_model(target_model)
        self._cancelled_turn = False
        if hasattr(self, "activity_drawer"):
            self.activity_drawer.clear_steps()
        self.voice.stop()
        self.chat.add("user", text)
        self.busy = True
        self._set_state("thinking", "")
        threading.Thread(target=self._process, args=(text, spoken), daemon=True).start()

    def _run_next_queued(self):
        self._sync_busy_ui()
        if hasattr(self, "_sync_queue_bar"):
            self._sync_queue_bar()
        if not self.busy and getattr(self, "_prompt_queue", None):
            next_text, next_spoken = self._prompt_queue.pop(0)
            if hasattr(self, "_sync_queue_bar"):
                self._sync_queue_bar()
            self._start_prompt(next_text, next_spoken)

    def _on_phone_prompt(self, text):
        text = (text or "").strip()
        if not text:
            return
        if self.busy:
            self._prompt_queue.append((text, False))
            if hasattr(self, "_sync_queue_bar"):
                self._sync_queue_bar()
            n = len(self._prompt_queue)
            preview = text if len(text) <= 80 else text[:77] + "..."
            self.chat.add("note", t(f"Queued from phone (#{n}): {preview}", f"Jonossa puhelimesta (#{n}): {preview}"))
            return
        self._start_prompt(text, False)

    # ------------------------------------------------------------ brain (worker thread)
    def _live_voice(self, spoken):
        """Claude Pro: speak while the answer is still being written (user's ✓, 24 Nov). None = old way."""
        import voice as voice_mod
        if self.assistant.mode not in core.LIVE_TEXT or self.voice.muted:
            return None
        lead = ""                     # answers don't say "Using <model>" any more, only the start does (user, 24 Nov)
        return voice_mod.LiveVoice(self.voice, spoken or bool(self.cfg.get("read_typed_replies", False)), lead,
                                   on_start=lambda: self.bridge.state.emit("speaking", ""))

    def _process(self, text, spoken):
        live = None
        self._turn_used_orbi_tools = False
        try:
            from brain_smart import model_label         # the real model, e.g. "GLM 5.3 (OpenCode Free)"
            self.bridge.state.emit("thinking", model_label(self.assistant.current_model()))
            live = self._live_voice(spoken)
            self.assistant.on_text = live.on_text if live else None
            try:
                reply = self.assistant.handle(text, spoken=spoken)
            finally:
                self.assistant.on_text = None
            if self._cancelled_turn:
                return
            if reply is Assistant.EXIT:
                self.bridge.chat.emit("note", t("Closing.", "Suljetaan."))
                self.bridge.quit.emit()
                return
            self.bridge.refresh.emit()   # voice commands can change mode / language
            model = self.assistant.last_answer_by or ""
            if model and model != "orbi:tools" and getattr(self, "_turn_used_orbi_tools", False):
                model = f"{model}|+orbitools"
            import thinking
            think, reply = thinking.split(reply)      # thinking: shown closed in the chat, never spoken
            raw = reply
            reply, summary = self._split_voice(reply)
            reply = thinking.join(think, reply)
            if live and live.started:     # already speaking: show it, say what is left, wait until done
                self._show(reply, model)
                live.finish(raw)
                if not self.recorder.recording:
                    self.bridge.state.emit("idle", "")
                return
            lead = ""                     # no "Using <model>" in answers; only _announce_model at start (user, 24 Nov)
            if summary:                   # long answer (typed or spoken): show it all, say only the short summary
                self._show(reply, model)
                self.bridge.state.emit("speaking", "")
                self.voice.say(f"{lead}. {summary}" if lead else summary)
                if not self.recorder.recording:
                    self.bridge.state.emit("idle", "")
            elif spoken or self.cfg.get("read_typed_replies", False):
                self._speak(reply, model, lead)
            else:                         # short typed chat: show it, don't read it aloud
                self._show(reply, model)
                if lead:
                    self.bridge.state.emit("speaking", "")
                    self.voice.say(lead)
                self.bridge.state.emit("idle", "")
        except Exception as e:
            if not self._cancelled_turn:
                self.bridge.chat.emit("warn", t(f"Error: {e}", f"Virhe: {e}"))
                self.bridge.state.emit("error", t("Something went wrong", "Jokin meni vikaan"))
            return
        finally:
            if live:
                live.close()          # error / old way: the live voice thread (if any) ends
            self.busy = False
            if hasattr(self, "activity_drawer"):
                self.activity_drawer.finish_turn()
            if not self._cancelled_turn:
                self.bridge.next_queued.emit()

    @staticmethod
    def _split_voice(reply):
        """Long typed answers end with a line 'VOICE: <short summary>' (see brain_smart.SYSTEM).
        Returns (reply without that line, summary or "")."""
        import voice
        return voice.split_summary(reply)

    def _show(self, text, model=""):
        """AI answers get a model label; the app's own messages are shown as small notes."""
        if model:
            self.bridge.answer.emit(text, model)
        else:
            self.bridge.chat.emit("note", text)
            self.bridge.popup_answer.emit(text, t("Orbi Tools", "Orbi-työkalut"))

    def _speak(self, text, model="", lead=""):
        self._show(text, model)
        self.bridge.state.emit("speaking", "")
        import thinking
        text = thinking.strip(text)                 # thinking is never read aloud
        self.voice.say(f"{lead}. {text}" if lead else text)
        if not self.recorder.recording:
            self.bridge.state.emit("idle", "")

    def _say_from_skill(self, text):   # timers etc. (background thread)
        self._speak(text)

    def _replay_message(self, text: str, btn=None):
        """Per-message 🔊 Replay button: speak (or stop speaking) any past answer on demand."""
        from PySide6.QtCore import QTimer
        import thinking

        def _reset_btn(b):
            if b is None:
                return
            try:
                b.setText("🔊")
                b.setProperty("speaking", False)
                b.style().unpolish(b)
                b.style().polish(b)
            except RuntimeError:
                pass

        prev_btn = getattr(self, "_replaying_btn", None)
        if prev_btn is not None:
            _reset_btn(prev_btn)
            self._replaying_btn = None
            self.voice.stop()
            if prev_btn is btn:
                if not self.busy and not self.recorder.recording:
                    self._set_state("idle", "")
                return

        clean = thinking.strip(str(text or "")).strip()
        if not clean:
            return
        self.voice.stop()
        gen = getattr(self, "_replay_gen", 0) + 1
        self._replay_gen = gen
        self._replaying_btn = btn
        if btn is not None:
            try:
                btn.setText("■")
                btn.setProperty("speaking", True)
                btn.style().unpolish(btn)
                btn.style().polish(btn)
            except RuntimeError:
                pass

        def _worker():
            self.bridge.state.emit("speaking", t("Replaying answer...", "Toistetaan vastausta..."))
            try:
                self.voice.say(clean, force=True)
            finally:
                def _done():
                    if getattr(self, "_replay_gen", 0) == gen:
                        _reset_btn(btn)
                        if getattr(self, "_replaying_btn", None) is btn:
                            self._replaying_btn = None
                        if not self.busy and not self.recorder.recording:
                            self._set_state("idle", "")

                QTimer.singleShot(0, self, _done)

        threading.Thread(target=_worker, daemon=True, name="orbi-replay").start()

    def _announce_model(self):
        """Spoken "Using <model>" once when Orbi starts (answers never say it)."""
        from brain_smart import model_label

        if self.assistant.mode == "claude":
            name = "Claude API"
        elif self.assistant.mode == "gemini":
            name = model_label(self.assistant.current_model())
        else:
            name = model_label(self.assistant.current_model()).replace(" · Pro", " via Claude Pro").replace(" · Antigravity", " via Antigravity")

        threading.Thread(
            target=self.voice.say,
            args=(t(f"Using {name}", f"Käytössä {name}"),),
            daemon=True,
        ).start()

    def _confirm_from_worker(self, question, folder=None, always=False):
        holder = {"event": threading.Event(), "ok": False, "folder": folder, "add_trusted": False, "always": always}
        is_cmd = "\n\nFull command:\n" in str(question)
        self.bridge.chat.emit("warn" if is_cmd else "note", question)
        spoken_q = str(question).split("\n\nFull command:\n", 1)[0]
        if ": " in spoken_q and len(spoken_q) > 120:
            spoken_q = spoken_q.split(": ", 1)[0] + "."
        threading.Thread(target=self.voice.say, args=(spoken_q,), daemon=True).start()
        self.bridge.confirm.emit(question, holder)
        holder["event"].wait(120)
        if holder.get("add_trusted") and folder and hasattr(self, "_add_trusted_folder_path"):
            self._add_trusted_folder_path(folder)
        return holder["ok"], holder.get("add_trusted", False)

    def _pick_folder_from_worker(self, title):
        """Called by Claude Pro (worker thread): folder picker on the UI thread, waits for the answer."""
        holder = {"event": threading.Event(), "path": ""}
        self.bridge.chat.emit("note", title)
        self.bridge.pick_folder.emit(title, holder)
        holder["event"].wait(300)
        if holder["path"]:
            self.bridge.chat.emit("note", t(f"Trusted folder added: {holder['path']}", f"Luotettu kansio lisätty: {holder['path']}"))
        return holder["path"]

    def _pick_folder_ui(self, title, holder):
        from PySide6.QtWidgets import QFileDialog
        if self.isMinimized():
            self.showNormal()
        holder["path"] = QFileDialog.getExistingDirectory(self, title, str(Path.home()))
        holder["event"].set()

    def _ask_confirm(self, question, holder):
        dlg = Confirm(self, question, folder=holder.get("folder"), can_always=bool(holder.get("always")))
        holder["ok"] = dlg.exec() == QDialog.Accepted
        holder["add_trusted"] = getattr(dlg, "add_trusted", False)
        holder["event"].set()
