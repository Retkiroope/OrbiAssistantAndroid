"""Orbi window: animated orb, chat log, typing box and hold-to-talk key.

Split 24 Nov so Claude reads only the part it needs:
  app.py        JarvisWindow (__init__, _build) + run()
  win_menus.py  header buttons, menus, chats, settings actions, window events
  win_talk.py   state, talk key, recording, drafts, sending, answers, speech
  ui_widgets.py keys, Orb, Chat, ChatInput     ui_popup.py  VoicePopup
  ui_settings.py Settings page, key dialog, Confirm, word fixes     ui_usage.py usage window
"""
import threading
from pathlib import Path

from PySide6.QtCore import QObject, Qt, QTimer, Signal
from PySide6.QtGui import QFontMetrics, QIcon
from PySide6.QtWidgets import QApplication, QFrame, QHBoxLayout, QLabel, QMenu, QPushButton, QVBoxLayout, QWidget

import skills
import usage
import chats
import edition
from lang import t
from core import Assistant, load_config, save_config  # noqa: F401 (tests patch app.save_config)
from recorder import Recorder
from voice import Voice
import theme
from theme import STYLE, font, app_badge, dark_title_bar

from ui_widgets import Chat, ChatInput, TOOL_STATUS, ActivityDrawer
from ui_orb import Orb  # ORBI_VISUAL_UPGRADE
from ui_popup import VoicePopup, TimerPopup
# Old names still importable from app (tests and other code use app.X):
from ui_settings import KeyDialog, SettingsDialog, Confirm, WordFixesDialog  # noqa: F401,E402
from ui_usage import UsageDialog, UsageBar, eur, tokens, reset_text  # noqa: F401,E402
from win_menus import MenusMixin  # noqa: E402
from win_talk import TalkMixin  # noqa: E402


HERE = Path(__file__).parent


# ---------------------------------------------------------------- bridge from worker threads to the UI
class Bridge(QObject):
    state = Signal(str, str)        # state, status text
    step_event = Signal(dict)       # live step event dict: {type, desc, cmd, duration, ...}
    chat = Signal(str, str)         # role, text
    answer = Signal(str, str)       # AI answer text, model id that wrote it
    popup_answer = Signal(str, str) # local/tool answer text + label for the minimized VoicePopup
    draft = Signal(str)             # recognised speech -> text box for checking before sending
    confirm = Signal(str, object)   # question, holder dict
    pick_folder = Signal(str, object)   # title, holder dict (Claude Pro asks for a project's folder)
    usage = Signal()
    refresh = Signal()              # redraw header buttons (mode / language / key)
    next_queued = Signal()          # start the next queued prompt after a turn finishes
    phone_prompt = Signal(str)      # prompt sent from the Android Phone PWA
    phone_stop = Signal()
    phone_new_chat = Signal()
    quit = Signal()
    wake = Signal()                 # wake word "Jarvis" heard (wake_word.py thread -> UI)
    ui_action = Signal(str)         # instant local UI commands ("settings", "chats", "usage", ...)
    timer_event = Signal(str, str)  # timer start / done / update (skills.py thread -> TimerPopup)


# ---------------------------------------------------------------- main window
class JarvisWindow(MenusMixin, TalkMixin, QWidget):
    def __init__(self):
        super().__init__()
        self.cfg = load_config()
        self.bridge = Bridge()
        self.bridge.state.connect(self._set_state)
        self.bridge.chat.connect(lambda role, text: self.chat.add(role, text))
        self.bridge.answer.connect(lambda text, model: self.chat.add("jarvis", text, model))
        self.bridge.draft.connect(self._show_draft)
        self.speech_draft = False       # True while the text box holds recognised speech
        self.heard_base = None          # what the recognizer wrote (before your fixes), to learn your word fixes
        self.heard_auto = []            # [(heard, right)] fixes Jarvis made itself in this draft
        self.heard_alts = {}            # heard word -> Google's other guesses
        self.bridge.confirm.connect(self._ask_confirm)
        self.bridge.pick_folder.connect(self._pick_folder_ui)
        import brain_claude_pro
        brain_claude_pro.pick_folder = self._pick_folder_from_worker
        self.bridge.usage.connect(self.refresh_usage)
        self.bridge.refresh.connect(self._refresh_mode)
        self.bridge.next_queued.connect(self._run_next_queued)
        self.bridge.phone_prompt.connect(self._on_phone_prompt)
        self.bridge.phone_stop.connect(self._cancel_task)
        self.bridge.phone_new_chat.connect(self._new_chat)
        self.bridge.quit.connect(QApplication.quit)
        self.bridge.wake.connect(self._on_wake)
        self.bridge.ui_action.connect(self._handle_ui_action)

        if self.cfg.get("pause_key"):    # open key (default Pause) opens Jarvis: make sure its helper runs (user, 24 Nov)
            try:
                import pause_key
                pause_key.start()
            except Exception:
                pass

        self.popup = VoicePopup(self._popup_send, self._popup_cancel, self._popup_open, on_timeout=self._popup_timeout)
        self.timer_popup = TimerPopup()
        self.bridge.timer_event.connect(self.timer_popup.on_event)
        skills.on_timer_event = self.bridge.timer_event.emit
        self.bridge.answer.connect(self._show_popup_answer)
        self.bridge.popup_answer.connect(self._show_popup_answer)
        self.assistant = Assistant(self.cfg)
        text_only = bool(self.cfg.get("text_only", False))
        self.recorder = Recorder(self.cfg.get("microphone", ""), text_only=text_only, lazy=True)
        if text_only or not getattr(self.recorder, "available", True):
            text_only = True
        self.voice = Voice(self.cfg, muted=text_only or bool(self.cfg.get("voice_muted", False)))
        skills.say = self._say_from_skill
        # _confirm_from_worker returns (allowed, add_to_trusted): a plain yes/no must use [0] (a tuple is always
        # true, so before 25 Nov a "No" to e.g. "shut down the computer?" still went ahead)
        skills.confirm = lambda question: bool(self._confirm_from_worker(question)[0])
        import folder_access
        folder_access.ask = lambda question, folder: self._confirm_from_worker(question, folder=folder)

        self.state = "idle"
        self.busy = False
        self._prompt_queue = []         # [(text, spoken)] queued while Jarvis is busy
        self._cancelled_turn = False    # True right after Stop was pressed so worker doesn't show an error
        self.talk_vk = int(self.cfg.get("talk_key", 0xA3))
        self.key_was_down = False
        self.capturing = False
        self.capture_snapshot = set()
        self.mouse_talking = False
        self.wake = None                # wake_word.WakeListener while the wake word is on
        self.wake_talking = None        # EndOfSpeech while recording a command after "Jarvis"
        self._wake_cmd = False
        self.remote = None              # remote_server.RemoteServer (personal Beta feature)

        self.setObjectName("mainWindow")
        self.setWindowTitle("Orbi")
        icon = HERE / "icon.ico"
        if icon.exists():
            self.setWindowIcon(QIcon(str(icon)))
        try:
            import orbi_motion as _orbi_motion
            _orbi_motion.configure_from_cfg(self.cfg)
        except Exception:
            pass
        self.setStyleSheet(STYLE)
        self.setWindowFlag(Qt.WindowStaysOnTopHint, bool(self.cfg.get("always_on_top", False)))
        self._build()
        self.resize(470, 760)
        dark_title_bar(self)

        self.key_timer = QTimer(self, timeout=self._poll_keys)
        self.key_timer.start(20)
        self.clock_timer = QTimer(self, timeout=self._tick_clock)
        self.clock_timer.start(1000)
        self._tick_clock()
        self._refresh_mode()                            # also refreshes the usage chip
        self._set_state("idle", "")
        if self.cfg.get("reopen_last_chat", True):      # carry on where you left off (user's wish, 24 Nov)
            last = chats.recent(1)
            if last:
                self._open_chat(last[0]["id"], at_start=True)
        self._sync_hero_empty()
        self._startup_pending = {"keys"}
        if self.cfg.get("text_only") or not getattr(self.recorder, "available", True):
            self.chat.add("note", t("Text-only mode (voice/speech disabled).", "Vain tekstitila (puhe ja ääni pois käytöstä)."))
        else:
            self._startup_pending.add("mic")
            QTimer.singleShot(40, self._init_recorder_after_open)
        self._turn_used_orbi_tools = False
        def _on_tool(name):
            if name in skills.TOOLS:
                self._turn_used_orbi_tools = True
            self.bridge.state.emit(
                "thinking", t(*TOOL_STATUS[name]) if name in TOOL_STATUS else t("Working...", "Työskentelen..."))
        self.assistant.on_tool = _on_tool
        self.assistant.on_usage = self.bridge.usage.emit
        self.assistant.on_warn = lambda text: self.bridge.chat.emit("warn", "⚠ " + text)   # watch.py (user, 24 Nov)
        self.assistant.on_step = lambda text: self.bridge.state.emit("thinking", text)    # steps.py: the real step
        self.assistant.on_step_event = self.bridge.step_event.emit
        self.assistant.on_confirm = self._confirm_from_worker
        self.assistant.on_ui_action = self.bridge.ui_action.emit
        def _on_step_event(ev):
            self.activity_drawer.handle_event(ev)
            if self.popup.isVisible():
                QTimer.singleShot(0, self.popup._regrow_any)
        self.bridge.step_event.connect(_on_step_event)
        self.activity_drawer.mirrors.append(self.popup.steps)            # Live Steps in the minimized popup too
        self.key_status = {}            # mode -> (ok, text), from the free key check
        # free check of the AI Jarvis starts with only; another one is checked when you pick it
        threading.Thread(target=self._check_keys, args=((self.assistant.mode,),), daemon=True).start()
        import os as _os
        if self.cfg.get("wake_word") and _os.environ.get("QT_QPA_PLATFORM") != "offscreen":
            self._startup_pending.add("wake")
            QTimer.singleShot(60, self._start_wake_at_startup)    # load openwakeword/onnxruntime in WakeListener thread after show
        if not edition.SIMPLE and self.cfg.get("remote_enabled", False) and _os.environ.get("QT_QPA_PLATFORM") != "offscreen":
            QTimer.singleShot(70, self._start_remote)
        QTimer.singleShot(4000, lambda: self.orb.set_loaded(True))   # fallback: glow even if a check hangs
        # no spoken greeting: the app only says what the AI answers

    def _mark_startup_done(self, part: str):
        pending = getattr(self, "_startup_pending", None)
        if pending is not None:
            pending.discard(part)
            if not pending:
                self.orb.set_loaded(True)

    def _start_wake_at_startup(self):
        try:
            self._start_wake()
        finally:
            self._mark_startup_done("wake")

    def _init_recorder_after_open(self):
        try:
            self.recorder.ensure_ready()
            if getattr(self.recorder, "available", False):
                self.chat.add("note", t("Microphone: ", "Mikrofoni: ") + self.recorder.name)
            else:
                self.chat.add("note", t("Text-only mode (voice/speech disabled).", "Vain tekstitila (puhe ja ääni pois käytöstä)."))
        finally:
            self._mark_startup_done("mic")

    # ------------------------------------------------------------ layout
    def _build(self):
        # main column (orb, chat, input) on the left; side panel (Settings, Chats, Live Steps...) on the right
        outer = QHBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(0)
        from ui_side_panel import SidePanel
        self.left_side = SidePanel(self, side="left")
        outer.addWidget(self.left_side)
        self.main_col = QWidget()
        outer.addWidget(self.main_col, 1)
        self.side = SidePanel(self)
        outer.addWidget(self.side)
        root = QVBoxLayout(self.main_col)
        modern = theme.modern()
        root.setContentsMargins(16, 12, 16, 16) if modern else root.setContentsMargins(14, 10, 14, 14)
        root.setSpacing(10 if modern else 8)

        # Android-Matched 2-Row Top Header on #0A0B0E + Hairline Divider
        top_bar = QFrame()
        top_bar.setObjectName("studioTopBar")
        top_v = QVBoxLayout(top_bar)
        top_v.setContentsMargins(6, 4, 6, 8)
        top_v.setSpacing(6)

        # Row 1: Live Mini Orb + ORBI + stretch + FI/EN lime pill + compact controls + clock
        row1 = QHBoxLayout()
        row1.setContentsMargins(0, 0, 0, 0)
        row1.setSpacing(6)
        self.mini_orb = Orb(lambda: self.recorder.level, None, None, interactive=False)
        self.mini_orb.setFixedSize(28, 28)
        self.mini_orb.set_loaded(True)
        row1.addWidget(self.mini_orb)
        title = QLabel("ORBI")
        title.setObjectName("title")
        row1.addWidget(title)
        if not edition.SIMPLE:
            import theme as _theme
            self.dev_btn = QPushButton("DEV")
            self.dev_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            self.dev_btn.setToolTip(t("Open Dev Settings", "Avaa kehitysasetukset"))
            self.dev_btn.setStyleSheet(
                f"QPushButton {{ color: {_theme.LIME}; background: rgba(184, 255, 0, 0.12); border: 1px solid rgba(184, 255, 0, 0.35); "
                "border-radius: 7px; padding: 1px 7px; font-size: 10px; font-weight: 800; letter-spacing: 0.8px; }"
                f"QPushButton:hover {{ background: rgba(184, 255, 0, 0.24); border-color: {_theme.LIME}; }}"
            )
            self.dev_btn.clicked.connect(self._open_dev_panel)
            row1.addWidget(self.dev_btn)
        row1.addStretch()

        self.lang_btn = QPushButton()
        self.lang_btn.setObjectName("langPillBtn")
        self.lang_btn.setCursor(Qt.PointingHandCursor)
        self.lang_btn.clicked.connect(self._toggle_language)
        row1.addWidget(self.lang_btn)

        self.home_btn = QPushButton()
        self.home_btn.setCursor(Qt.PointingHandCursor)
        self.home_btn.clicked.connect(self._open_home)
        self.key_btn = QPushButton()
        self.key_btn.setObjectName("talkKey")
        self.key_btn.setCursor(Qt.PointingHandCursor)
        self.key_btn.clicked.connect(self._start_capture)
        self.pin_btn = QPushButton()
        self.pin_btn.setCursor(Qt.PointingHandCursor)
        self.pin_btn.clicked.connect(self._toggle_pin)
        self.mute_btn = QPushButton()
        self.mute_btn.setCursor(Qt.PointingHandCursor)
        self.mute_btn.clicked.connect(self._toggle_mute)
        self.more_btn = QPushButton("⚙")
        self.more_btn.setObjectName("settingsAccentBtn")
        self.more_btn.setCursor(Qt.PointingHandCursor)
        self.more_btn.clicked.connect(self._open_settings)

        toolbar = QFrame()
        toolbar.setObjectName("topBarGroup")
        tlay = QHBoxLayout(toolbar)
        tlay.setContentsMargins(0, 0, 0, 0)
        tlay.setSpacing(2)
        for w in (self.home_btn, self.key_btn, self.mute_btn, self.pin_btn, self.more_btn):
            tlay.addWidget(w)
        row1.addWidget(toolbar)

        self.clock = QLabel("--:--")
        self.clock.setObjectName("clockLabel" if modern else "title")
        row1.addWidget(self.clock)
        top_v.addLayout(row1)

        # Row 2: Uncrowded Android Model Selector Pill + Usage Pill + Active Timer Pill
        row2 = QHBoxLayout()
        row2.setContentsMargins(0, 0, 0, 0)
        row2.setSpacing(8)
        self.mode_btn = QPushButton()
        self.mode_btn.setObjectName("modelBtn")
        self.mode_btn.setCursor(Qt.PointingHandCursor)
        self.mode_menu = QMenu(self)
        self.mode_btn.setMenu(self.mode_menu)
        self.mode_menu.aboutToShow.connect(self._fill_mode_menu)
        self.usage_btn = QPushButton()
        self.usage_btn.setObjectName("costChip")
        self.usage_btn.setCursor(Qt.PointingHandCursor)
        self.usage_btn.clicked.connect(self._open_usage)
        self.timer_pill = QPushButton()
        self.timer_pill.setCursor(Qt.PointingHandCursor)
        self.timer_pill.setToolTip(t("Click to show floating timer popup", "Klikkaa näyttääksesi ajastimen"))
        self.timer_pill.setStyleSheet(
            "QPushButton { color: #B8FF00; background: #1D2808; border: 1px solid rgba(184, 255, 0, 0.40); "
            "border-radius: 14px; padding: 3px 10px; font-size: 11px; font-weight: 700; }"
            "QPushButton:hover { background: #27360B; }"
        )
        self.timer_pill.clicked.connect(lambda: self.timer_popup.on_event("start", ""))
        self.timer_pill.hide()
        row2.addWidget(self.mode_btn)
        row2.addWidget(self.usage_btn)
        row2.addWidget(self.timer_pill)
        row2.addStretch()
        top_v.addLayout(row2)
        root.addWidget(top_bar)

        # Android Adaptive Hero: Centered Empty-Chat Hero -> Slim Status Strip once conversation starts
        hero = QFrame()
        hero.setObjectName("heroStrip")
        self.hero_frame = hero
        self._hero_outer = QVBoxLayout(hero)
        self._hero_outer.setContentsMargins(14, 14, 14, 10)
        self._hero_outer.setSpacing(6)

        self._hero_row = QHBoxLayout()
        self._hero_row.setContentsMargins(0, 0, 0, 0)
        self._hero_row.setSpacing(12)

        self.orb = Orb(lambda: self.recorder.level, self._mouse_press, self._mouse_release)
        self.orb.setFixedSize(132, 132)

        self._hero_text_wrap = QWidget()
        self._hero_text_wrap.setStyleSheet("background: transparent;")
        hero_text = QVBoxLayout(self._hero_text_wrap)
        hero_text.setContentsMargins(0, 0, 0, 0)
        hero_text.setSpacing(4)
        self.big = QLabel(t("Ready when you are.", "Valmiina auttamaan."))
        self.big.setObjectName("heroTitle")
        self.big.setAlignment(Qt.AlignCenter)
        self.big.setFont(font(21, 800))
        self.sub = QLabel("")
        self.sub.setObjectName("heroSub")
        self.sub.setAlignment(Qt.AlignCenter)
        self.sub.setFont(font(11, 500))
        self.sub.setWordWrap(True)
        self.wake_lbl = QPushButton("")
        self.wake_lbl.setObjectName("heroWakeBtn")
        self.wake_lbl.setFlat(True)
        self.wake_lbl.setCursor(Qt.PointingHandCursor)
        self.wake_lbl.setFont(font(10, 700))
        self.wake_lbl.clicked.connect(lambda: self._set_wake_word(not bool(self.cfg.get("wake_word", False))))
        self.wake_lbl.setVisible(False)
        hero_text.addWidget(self.big)
        hero_text.addWidget(self.sub)
        hero_text.addWidget(self.wake_lbl, 0, Qt.AlignHCenter)

        self._compact_orb_btn = QPushButton(t("Compact", "Tiivis"))
        self._compact_orb_btn.setObjectName("compactOrbBtn")
        self._compact_orb_btn.setCursor(Qt.PointingHandCursor)
        self._orb_is_compact = False
        self._hero_is_empty = True

        def _toggle_compact_orb():
            self._orb_is_compact = not self._orb_is_compact
            self._apply_hero_size()

        self._compact_orb_btn.clicked.connect(_toggle_compact_orb)

        # Start in centered empty-hero layout
        self._hero_outer.addWidget(self.orb, 0, Qt.AlignHCenter)
        self._hero_outer.addWidget(self._hero_text_wrap)
        self._hero_outer.addLayout(self._hero_row)
        self._hero_row.addStretch()
        self._hero_row.addWidget(self._compact_orb_btn)
        self._hero_mode_centered = True
        root.addWidget(hero)

        # Live Activity Steps Drawer (collapsible real-time events)
        self.activity_drawer = ActivityDrawer()
        self.activity_drawer.on_open_steps = self._open_steps      # pop-out button: steps in the side panel
        root.addWidget(self.activity_drawer)
        try:  # Quick Instant Commands & Timers Bar
            from ui_quick_bar import QuickCommandsBar
            self.quick_bar = QuickCommandsBar(self.cfg)

            def _orbi_quick_cmd(cmd: str):
                self.quick_bar.record_use(cmd)
                if hasattr(self, '_start_prompt') and not getattr(self, 'busy', False):
                    self._start_prompt(cmd, False)

            self.quick_bar.command_triggered.connect(_orbi_quick_cmd)
            root.addWidget(self.quick_bar)
        except Exception as _qe:
            print(f'  (quick bar skipped: {_qe})')

        # Learned Word Fix Toast Banner (appears briefly when Orbi learns a new speech correction)
        self.learned_toast = QFrame()
        self.learned_toast.setObjectName("learnedToast")
        lt_lay = QHBoxLayout(self.learned_toast)
        lt_lay.setContentsMargins(11, 6, 8, 6)
        lt_lay.setSpacing(8)
        lt_badge = QLabel(t("✦ Learned fix:", "✦ Opittu korjaus:"))
        lt_badge.setObjectName("learnedToastBadge")
        self.learned_toast_lbl = QLabel("")
        self.learned_toast_lbl.setObjectName("learnedToastText")
        self.learned_toast_lbl.setWordWrap(True)
        lt_close = QPushButton("✕")
        lt_close.setObjectName("learnedToastClose")
        lt_close.setCursor(Qt.PointingHandCursor)
        lt_close.clicked.connect(self.learned_toast.hide)
        lt_lay.addWidget(lt_badge)
        lt_lay.addWidget(self.learned_toast_lbl, 1)
        lt_lay.addWidget(lt_close)
        self.learned_toast.hide()
        self._learned_toast_timer = QTimer(self, singleShot=True, timeout=self.learned_toast.hide)
        root.addWidget(self.learned_toast)

        card = QFrame()
        card.setObjectName("card")
        cl = QVBoxLayout(card)
        cl.setContentsMargins(4, 4, 4, 4)
        self.chat = Chat()
        self.chat.log = chats.ChatLog()
        cl.addWidget(self.chat)
        root.addWidget(card, 1)

        # Visible Queued Prompts Bar (shows follow-up prompts waiting while Orbi is busy)
        self.queue_bar = QFrame()
        self.queue_bar.setObjectName("queuedBar")
        qb_lay = QVBoxLayout(self.queue_bar)
        qb_lay.setContentsMargins(10, 6, 10, 6)
        qb_lay.setSpacing(4)
        self._queue_hdr = QLabel("")
        self._queue_hdr.setObjectName("queuedHeader")
        qb_lay.addWidget(self._queue_hdr)
        self._queue_chips_lay = QVBoxLayout()
        self._queue_chips_lay.setContentsMargins(0, 0, 0, 0)
        self._queue_chips_lay.setSpacing(4)
        qb_lay.addLayout(self._queue_chips_lay)
        self.queue_bar.hide()
        root.addWidget(self.queue_bar)

        # Android Composer Dock: circular + / ↺ / 22px pill input / circular Mic / circular Electric Lime Send/Stop
        row = QHBoxLayout()
        self.new_btn = QPushButton("+")
        self.new_btn.setObjectName("dockCircleBtn")
        self.new_btn.setFixedSize(42, 42)
        self.new_btn.setCursor(Qt.PointingHandCursor)
        self.new_btn.clicked.connect(self._new_chat)

        self.chats_btn = QPushButton("↺")
        self.chats_btn.setObjectName("dockCircleBtn")
        self.chats_btn.setFixedSize(42, 42)
        self.chats_btn.setCursor(Qt.PointingHandCursor)
        self.chats_btn.clicked.connect(self._open_chats)

        self.input = ChatInput(self._send_typed)
        self.input.textChanged.connect(self._input_changed)
        self.input.suggest = self._suggest_word
        self.popup.edit.suggest = self._suggest_word

        self.mic_btn = QPushButton("🎙")
        self.mic_btn.setObjectName("dockMicBtn")
        self.mic_btn.setFixedSize(42, 42)
        self.mic_btn.setCursor(Qt.PointingHandCursor)
        self.mic_btn.setToolTip(t("Hold to talk", "Pidä pohjassa ja puhu"))
        self.mic_btn.pressed.connect(self._mouse_press)
        self.mic_btn.released.connect(self._mouse_release)

        self.send_btn = send = QPushButton("➤")
        send.setObjectName("dockSendBtn")
        send.setFixedSize(42, 42)
        send.setCursor(Qt.PointingHandCursor)
        send.clicked.connect(self._send_typed)

        self.stop_btn = stop = QPushButton("■")
        stop.setObjectName("dockStopBtn")
        stop.setFixedSize(42, 42)
        stop.setCursor(Qt.PointingHandCursor)
        stop.clicked.connect(self._cancel_task)
        stop.setVisible(False)

        row.addWidget(self.new_btn, 0, Qt.AlignBottom)
        row.addWidget(self.chats_btn, 0, Qt.AlignBottom)
        row.addWidget(self.input, 1)
        row.addWidget(self.mic_btn, 0, Qt.AlignBottom)
        row.addWidget(send, 0, Qt.AlignBottom)
        row.addWidget(stop, 0, Qt.AlignBottom)
        row.setContentsMargins(4, 10, 4, 2)
        row.setSpacing(7)
        _dock = QFrame()
        _dock.setObjectName("composerDock")
        _dock.setLayout(row)
        root.addWidget(_dock)

    def _apply_hero_size(self) -> None:
        if not hasattr(self, "hero_frame") or not hasattr(self, "orb"):
            return
        compact = bool(getattr(self, "_orb_is_compact", False))
        empty = bool(getattr(self, "_hero_is_empty", False))
        want_centered = empty and not compact

        # Switch between centered Android EmptyChatHero and slim horizontal status strip
        if getattr(self, "_hero_mode_centered", None) != want_centered:
            self._hero_mode_centered = want_centered
            self._hero_outer.removeWidget(self.orb)
            self._hero_outer.removeWidget(self._hero_text_wrap)
            while self._hero_row.count():
                self._hero_row.takeAt(0)
            if want_centered:
                self._hero_outer.insertWidget(0, self.orb, 0, Qt.AlignHCenter)
                self._hero_outer.insertWidget(1, self._hero_text_wrap)
                self._hero_row.addStretch()
                self._hero_row.addWidget(self._compact_orb_btn)
                self.big.setAlignment(Qt.AlignCenter)
                self.sub.setAlignment(Qt.AlignCenter)
                self._hero_text_wrap.layout().setAlignment(self.wake_lbl, Qt.AlignHCenter)
            else:
                self._hero_row.addWidget(self.orb, 0, Qt.AlignVCenter)
                self._hero_row.addWidget(self._hero_text_wrap, 1)
                self._hero_row.addWidget(self._compact_orb_btn, 0, Qt.AlignVCenter)
                self.big.setAlignment(Qt.AlignLeft | Qt.AlignVCenter)
                self.sub.setAlignment(Qt.AlignLeft | Qt.AlignVCenter)
                self._hero_text_wrap.layout().setAlignment(self.wake_lbl, Qt.AlignLeft)

        if compact:
            sz, title_pt, pad = 42, 14, (12, 6, 12, 6)
        elif want_centered:
            sz, title_pt, pad = 132, 22, (16, 18, 16, 8)
        else:
            sz, title_pt, pad = 54, 15, (12, 8, 12, 8)
        if self.orb.width() != sz:
            self.orb.setFixedSize(sz, sz)
        self.big.setFont(font(title_pt, 800))
        self._hero_outer.setContentsMargins(*pad)
        self.sub.setVisible(not compact)
        if hasattr(self, "_compact_orb_btn"):
            self._compact_orb_btn.setVisible(not want_centered)
            self._compact_orb_btn.setText(t("Expand", "Laajenna") if compact else t("Compact", "Tiivis"))
        if self.hero_frame.property("empty") != want_centered:
            self.hero_frame.setProperty("empty", want_centered)
            self.hero_frame.style().unpolish(self.hero_frame)
            self.hero_frame.style().polish(self.hero_frame)
        if getattr(self, "state", "idle") == "idle":
            self.big.setText(
                t("Ready when you are.", "Valmiina auttamaan.") if want_centered else t("Ready", "Valmis")
            )

    def _sync_hero_empty(self) -> None:
        """Spacious welcoming Hero when chat has no conversation yet; compact cockpit strip once talking."""
        if not hasattr(self, "chat"):
            return
        has_msgs = bool(getattr(self.chat, "bubbles", None))
        self._hero_is_empty = not has_msgs
        self._apply_hero_size()

    def _show_learned_toast(self, pairs: list[tuple[str, str]]) -> None:
        """Show a sleek dismissible toast pill when Orbi learns a new speech-to-text word fix."""
        if not pairs or not hasattr(self, "learned_toast"):
            return
        shown = ", ".join(f"{h} → {r}" for h, r in pairs[:3])
        if len(pairs) > 3:
            shown += f" (+{len(pairs) - 3})"
        self.learned_toast_lbl.setText(shown)
        self.learned_toast.show()
        self._learned_toast_timer.start(6500)

    def _sync_queue_bar(self) -> None:
        """Render the visible queued prompts bar above the composer dock with per-item ✕ cancel buttons."""
        if not hasattr(self, "queue_bar"):
            return
        q = getattr(self, "_prompt_queue", []) or []
        if not q:
            self.queue_bar.hide()
            return
        self.queue_bar.setUpdatesEnabled(False)
        try:
            while self._queue_chips_lay.count():
                it = self._queue_chips_lay.takeAt(0)
                if it.widget():
                    it.widget().deleteLater()
            n = len(q)
            self._queue_hdr.setText(
                t(f"QUEUED FOLLOW-UPS ({n})", f"JONOSSA ({n})")
            )
            for idx, (ptxt, _spoken) in enumerate(q):
                chip = QFrame()
                chip.setObjectName("queuedChip")
                cl = QHBoxLayout(chip)
                cl.setContentsMargins(8, 4, 5, 4)
                cl.setSpacing(7)
                num_lbl = QLabel(f"#{idx + 1}")
                num_lbl.setObjectName("queuedIndex")
                preview = ptxt if len(ptxt) <= 72 else ptxt[:69] + "…"
                txt_lbl = QLabel(preview)
                txt_lbl.setObjectName("queuedText")
                rm_btn = QPushButton("✕")
                rm_btn.setObjectName("queuedRemoveBtn")
                rm_btn.setCursor(Qt.PointingHandCursor)
                rm_btn.setToolTip(t("Remove from queue", "Poista jonosta"))
                rm_btn.clicked.connect(lambda _=False, i=idx: self._remove_queued_prompt(i))
                cl.addWidget(num_lbl)
                cl.addWidget(txt_lbl, 1)
                cl.addWidget(rm_btn)
                self._queue_chips_lay.addWidget(chip)
            self.queue_bar.show()
        finally:
            self.queue_bar.setUpdatesEnabled(True)

    def _remove_queued_prompt(self, idx: int) -> None:
        q = getattr(self, "_prompt_queue", None)
        if q and 0 <= idx < len(q):
            q.pop(idx)
            self._sync_queue_bar()
            self._sync_busy_ui()

    def _maybe_add_delayed_chip(self, cmd: str) -> None:
        """Spawn a live ticking countdown chip in Quick Bar for timers or delayed local actions."""
        if not cmd or not hasattr(self, "quick_bar"):
            return
        import re as _re
        low = cmd.strip().lower()
        m_t = _re.search(r"\b(?:timer|ajastin)\s+(\d+)\s*(s|sec|secs|second|seconds|sek|sekuntia|m|min|mins|minute|minutes|minuuttia|h|hr|hour|hours|tuntia)?\b", low)
        if m_t:
            val = int(m_t.group(1))
            unit = (m_t.group(2) or "m").lower()
            secs = val * 3600 if unit.startswith(("h", "t")) else (val if unit.startswith("s") else val * 60)
            lbl = f"{val}{'h' if unit.startswith(('h', 't')) else ('s' if unit.startswith('s') else 'm')} timer"
            self.quick_bar.add_timer(lbl, secs)
            return
        # Delayed action chip: "<action> in <N><unit>" (e.g. "mute in 5 minutes", "lights off in 30s")
        m_d = _re.fullmatch(
            r"(.+?)\s+(?:in\s+(\d+)\s*(s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hour|hours)|"
            r"(\d+)\s*(sekuntia|minuuttia|tuntia)\s+päästä)",
            low,
        )
        if m_d:
            action = m_d.group(1).strip()
            val = int(m_d.group(2) or m_d.group(4))
            unit = (m_d.group(3) or m_d.group(5) or "m").lower()
            secs = val * 3600 if unit.startswith(("h", "t")) else (val if unit.startswith("s") else val * 60)
            if secs > 0 and len(action) <= 28:
                self.quick_bar.add_timer(action.capitalize(), secs)

    def keyPressEvent(self, event):
        if event.key() == Qt.Key_Escape and self.busy:
            self._cancel_task()
            event.accept()
            return
        if event.key() == Qt.Key_Escape and (self.side.isVisible() or getattr(self, "left_side", None) and self.left_side.isVisible()):
            if self.side.isVisible():
                self.side.close_panel()
            if getattr(self, "left_side", None) and self.left_side.isVisible():
                self.left_side.close_panel()
            event.accept()
            return
        super().keyPressEvent(event)

    def _handle_ui_action(self, action: str):
        """Instant local UI shortcuts triggered from fast_commands.py."""
        if action == "settings":
            self._open_settings()
        elif action == "chats":
            self._open_chats()
        elif action == "usage":
            self._open_usage()
        elif action == "home":
            self._open_home()
        elif action == "mute_voice" and not bool(self.cfg.get("voice_muted", False)):
            self._toggle_mute()
        elif action == "unmute_voice" and bool(self.cfg.get("voice_muted", False)):
            self._toggle_mute()
        elif action == "pin" and not bool(self.cfg.get("always_on_top", False)):
            self._toggle_pin()
        elif action == "unpin" and bool(self.cfg.get("always_on_top", False)):
            self._toggle_pin()

    def _remote_state(self) -> dict:
        from brain_smart import model_label
        cid = getattr(getattr(self.chat, "log", None), "id", None)
        cur = chats.get(cid) if cid else None
        raw_msgs = (cur or {}).get("msgs", [])[-40:]
        msgs = [{"role": m.get("role", "note"), "text": m.get("text", ""),
                 "model": model_label(m["model"]) if m.get("model") else ""}
                for m in raw_msgs]
        steps = [{"desc": s.get("desc", ""), "status": s.get("status", "running")}
                 for s in (self.activity_drawer.steps if hasattr(self, "activity_drawer") else [])]
        return {"busy": bool(self.busy), "model_label": model_label(self.assistant.current_model()),
                "messages": msgs, "steps": steps}

    def _start_remote(self) -> str:
        if edition.SIMPLE:
            return ""
        import remote_server
        remote_server.ensure_pin(self.cfg)
        save_config(self.cfg)
        if self.remote is None:
            self.remote = remote_server.RemoteServer(
                get_state=self._remote_state,
                on_send=lambda txt: self.bridge.phone_prompt.emit(txt),
                on_stop=lambda: self.bridge.phone_stop.emit(),
                on_new_chat=lambda: self.bridge.phone_new_chat.emit(),
                pin_fn=lambda: str(self.cfg.get("remote_pin") or ""),
                port=int(self.cfg.get("remote_port", remote_server.DEFAULT_PORT)),
            )
        return self.remote.start()

    def _stop_remote(self):
        if self.remote is not None:
            self.remote.stop()
            self.remote = None

    def _set_remote(self, on: bool) -> str:
        if edition.SIMPLE:
            return ""
        self.cfg["remote_enabled"] = bool(on)
        url = ""
        if on:
            url = self._start_remote()
        else:
            self._stop_remote()
        save_config(self.cfg)
        return url

    def closeEvent(self, event):
        self._stop_wake()
        self._stop_remote()
        if hasattr(self, "assistant"):
            self.assistant.shutdown()
        super().closeEvent(event)



def run():
    import sys
    from PySide6.QtGui import QColor, QFont, QPainter, QPixmap
    from PySide6.QtWidgets import QSplashScreen

    app = QApplication(sys.argv)
    minimized = "--minimized" in sys.argv or bool(load_config().get("start_minimized", False))

    splash = None
    if not minimized:
        from PySide6.QtCore import QPointF, QRectF
        from PySide6.QtGui import QPen, QRadialGradient
        pm = QPixmap(316, 184)
        pm.fill(Qt.transparent)
        p = QPainter(pm)
        p.setRenderHint(QPainter.Antialiasing)
        # True rounded Tactile Nocturne splash card
        card_rect = QRectF(4.0, 4.0, 308.0, 176.0)
        p.setPen(QPen(QColor("#1E222D"), 1.2))
        p.setBrush(QColor("#12141A"))
        p.drawRoundedRect(card_rect, 22.0, 22.0)
        # Android OrbiCoreCanvas luminous emblem
        c_pt = QPointF(158.0, 62.0)
        bloom = QRadialGradient(c_pt, 34.0)
        bloom.setColorAt(0.0, QColor(184, 255, 0, 82))
        bloom.setColorAt(1.0, QColor(184, 255, 0, 0))
        p.setPen(Qt.NoPen)
        p.setBrush(bloom)
        p.drawEllipse(c_pt, 34.0, 34.0)
        p.setBrush(Qt.NoBrush)
        p.setPen(QPen(QColor(184, 255, 0, 220), 2.5))
        p.drawEllipse(c_pt, 23.0, 23.0)
        core = QRadialGradient(QPointF(154.0, 58.0), 16.0)
        core.setColorAt(0.0, QColor(255, 255, 255, 242))
        core.setColorAt(0.55, QColor(184, 255, 0, 235))
        core.setColorAt(1.0, QColor(184, 255, 0, 125))
        p.setPen(Qt.NoPen)
        p.setBrush(core)
        p.drawEllipse(c_pt, 13.5, 13.5)
        p.setPen(QColor("#F1F3F7"))
        f = p.font()
        f.setPointSize(14)
        f.setBold(True)
        f.setLetterSpacing(QFont.AbsoluteSpacing, 2.4)
        p.setFont(f)
        p.drawText(0, 100, 316, 26, Qt.AlignCenter, "ORBI")
        p.setPen(QColor("#969EAE"))
        f.setPointSize(9)
        f.setBold(False)
        f.setLetterSpacing(QFont.AbsoluteSpacing, 0.0)
        p.setFont(f)
        p.drawText(0, 128, 316, 20, Qt.AlignCenter, t("Starting…", "Käynnistetään…"))
        # Subtle electric-lime progress bar track + fill
        p.setPen(Qt.NoPen)
        p.setBrush(QColor("#191C24"))
        p.drawRoundedRect(QRectF(56.0, 156.0, 204.0, 3.5), 2.0, 2.0)
        p.setBrush(QColor("#B8FF00"))
        p.drawRoundedRect(QRectF(56.0, 156.0, 132.0, 3.5), 2.0, 2.0)
        p.end()
        splash = QSplashScreen(pm, Qt.WindowStaysOnTopHint | Qt.FramelessWindowHint)
        splash.setAttribute(Qt.WA_TranslucentBackground, True)
        splash.show()
        app.processEvents()

    w = JarvisWindow()
    if splash:
        splash.finish(w)

    if minimized:      # started minimized: wait on taskbar and open the compact popup showing the active model
        w.showMinimized()
        w._show_popup_ready()
    else:
        w.show()
    sys.exit(app.exec())
