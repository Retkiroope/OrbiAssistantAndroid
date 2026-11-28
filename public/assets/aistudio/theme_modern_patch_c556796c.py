"""theme_modern_patch.py — Exact Android Orbi Tactile Nocturne QSS for desktop PySide6 (Windows + macOS).
Palette mirrors OrbiAssistantAndroid Color.kt & Theme.kt:
  ObsidianBg #0A0B0E · Surface #12141A · SurfaceHigh #191C24 · SurfaceHighest #222631
  Outline #2B3140 · OutlineSubtle #1E222D · ElectricLime #B8FF00 · LimeContainer #1D2808
  WarmAmber #FFB020 · LuminousCyan #38BDF8 · SoftCoral #FF5A6E
"""
import sys

UI_FONT = "'SF Pro Text', 'Helvetica Neue'" if sys.platform == "darwin" else "'Segoe UI Variable Text', 'Segoe UI'"
MONO_FONT = "'SF Mono', 'JetBrains Mono', 'Cascadia Code', Consolas"

EXTRA_STYLE = f"""
/* Orbi Tactile Nocturne — Android-Matched Obsidian + Electric Lime */
QWidget {{ font-family: {UI_FONT}; color: #F1F3F7; }}
QWidget#mainWindow, QDialog {{ background: #0A0B0E; }}
QLabel {{ background: transparent; }}

/* Sleek 6px Translucent Scrollbars */
QScrollBar:vertical {{
    background: transparent;
    width: 6px;
    margin: 4px 1px 4px 1px;
}}
QScrollBar::handle:vertical {{
    background: #2B3140;
    border-radius: 3px;
    min-height: 28px;
}}
QScrollBar::handle:vertical:hover {{
    background: #3F475C;
}}
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical,
QScrollBar::add-page:vertical, QScrollBar::sub-page:vertical {{
    background: transparent;
    height: 0px;
}}

/* Crisp Tactile Buttons & Electric Lime Primary CTA */
QPushButton {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 12px;
    padding: 6px 12px;
    font-size: 12px;
    font-weight: 600;
    color: #F1F3F7;
}}
QPushButton:hover {{
    background: #222631;
    border-color: #3A4256;
    color: #FFFFFF;
}}
QPushButton:pressed {{
    background: #141720;
}}
QPushButton:disabled {{
    background: #12141A;
    border-color: #1E222D;
    color: #646C7C;
}}
QPushButton#primary {{
    background: #B8FF00;
    color: #0A0B0E;
    border: 1px solid #B8FF00;
    border-radius: 14px;
    padding: 7px 16px;
    font-size: 12px;
    font-weight: 800;
}}
QPushButton#primary:hover {{
    background: #C8FF38;
    border-color: #C8FF38;
    color: #0A0B0E;
}}
QPushButton#primary:pressed {{
    background: #9FE000;
    border-color: #9FE000;
}}
QPushButton#danger {{
    background: #2C1218;
    color: #FF5A6E;
    border: 1px solid rgba(255, 90, 110, 0.45);
    border-radius: 12px;
    padding: 6px 14px;
    font-weight: 700;
}}
QPushButton#danger:hover {{
    background: #3D1720;
    border-color: #FF5A6E;
    color: #FFFFFF;
}}
QPushButton#delete {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    color: #969EAE;
    padding: 4px 8px;
}}
QPushButton#delete:hover {{
    background: #2C1218;
    border-color: rgba(255, 90, 110, 0.55);
    color: #FF5A6E;
}}
QMenu {{
    background: #12141A;
    border: 1px solid #2B3140;
    border-radius: 14px;
    padding: 6px;
    color: #F1F3F7;
}}
QMenu::item {{
    padding: 8px 20px 8px 22px;
    border-radius: 9px;
    font-size: 12px;
}}
QMenu::item:selected {{
    background: #1D2808;
    color: #B8FF00;
}}
QMenu::separator {{
    height: 1px;
    background: #1E222D;
    margin: 4px 8px;
}}
QToolTip {{
    background: #191C24;
    color: #F1F3F7;
    border: 1px solid #2B3140;
    border-radius: 10px;
    padding: 5px 9px;
    font-size: 11px;
}}

/* Electric Lime Sliders */
QSlider::groove:horizontal {{
    height: 6px;
    background: #191C24;
    border-radius: 3px;
}}
QSlider::sub-page:horizontal {{
    background: #B8FF00;
    border-radius: 3px;
}}
QSlider::handle:horizontal {{
    background: #F1F3F7;
    border: 2px solid #B8FF00;
    width: 14px;
    height: 14px;
    margin: -5px 0;
    border-radius: 8px;
}}
QSlider::handle:horizontal:hover {{
    background: #B8FF00;
}}

/* Inputs & ComboBoxes */
QComboBox, QLineEdit {{
    background: #12141A;
    border: 1px solid #2B3140;
    border-radius: 12px;
    padding: 7px 11px;
    color: #F1F3F7;
    font-size: 12px;
}}
QComboBox:hover, QLineEdit:focus {{
    border-color: rgba(184, 255, 0, 0.65);
}}
QComboBox::drop-down {{
    border: none;
    width: 22px;
}}
QComboBox QAbstractItemView {{
    background: #12141A;
    border: 1px solid #2B3140;
    selection-background-color: #1D2808;
    selection-color: #B8FF00;
    color: #F1F3F7;
    outline: 0;
}}

/* Android-Style Clean Two-Row Top Bar on #0A0B0E + Hairline Divider */
QFrame#studioTopBar {{
    background: #0A0B0E;
    border: none;
    border-bottom: 1px solid #1E222D;
    border-radius: 0px;
}}
QFrame#studioTopBar QLabel, QFrame#studioTopBar QLabel#title {{
    background: transparent;
    border: none;
    color: #F1F3F7;
    font-size: 15px;
    font-weight: 800;
    letter-spacing: 1.6px;
    padding: 0 2px;
}}
QLabel#clockLabel {{
    background: transparent;
    border: none;
    color: #646C7C;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 700;
    letter-spacing: 0.4px;
    padding: 0 2px;
}}
QPushButton#langPillBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    padding: 0 10px;
    min-height: 28px;
    max-height: 28px;
    font-size: 11px;
    font-weight: 800;
    color: #B8FF00;
}}
QPushButton#langPillBtn:hover {{
    background: #222631;
    border-color: rgba(184, 255, 0, 0.55);
}}
QPushButton#modelBtn {{
    background: #191C24;
    border: 1px solid rgba(184, 255, 0, 0.40);
    border-radius: 14px;
    padding: 0 13px;
    min-height: 32px;
    max-height: 32px;
    font-size: 12px;
    font-weight: 700;
    color: #F1F3F7;
}}
QPushButton#modelBtn:hover {{
    background: #222631;
    border-color: #B8FF00;
}}
QPushButton#costChip {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 14px;
    padding: 0 12px;
    min-height: 32px;
    max-height: 32px;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QPushButton#costChip:hover {{
    background: #191C24;
    border-color: #2B3140;
    color: #F1F3F7;
}}
QFrame#topBarGroup {{
    background: transparent;
    border: none;
}}
QFrame#topBarGroup QPushButton {{
    background: transparent;
    border: none;
    border-radius: 10px;
    padding: 0 7px;
    min-height: 28px;
    max-height: 28px;
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QFrame#topBarGroup QPushButton:hover {{
    background: #191C24;
    color: #F1F3F7;
}}
QFrame#topBarGroup QPushButton#talkKey {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 9px;
    padding: 0 9px;
    font-family: {MONO_FONT};
    font-size: 10px;
    font-weight: 700;
    color: #F1F3F7;
}}
QFrame#topBarGroup QPushButton#talkKey:hover {{
    border-color: rgba(184, 255, 0, 0.55);
    color: #B8FF00;
}}
QFrame#topBarGroup QPushButton#settingsAccentBtn {{
    color: #B8FF00;
    font-size: 14px;
    padding: 0 7px;
}}
QFrame#topBarGroup QPushButton#settingsAccentBtn:hover {{
    background: #1D2808;
    color: #C8FF38;
}}

/* Adaptive Android Empty-Chat Centered Hero + Slim Active Status Bar */
QFrame#heroStrip {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 18px;
}}
QFrame#heroStrip[empty="true"] {{
    background: transparent;
    border: none;
    border-radius: 0px;
}}
QLabel#heroTitle {{
    color: #F1F3F7;
    background: transparent;
}}
QLabel#heroSub {{
    color: #969EAE;
    background: transparent;
}}
QPushButton#heroWakeBtn {{
    color: #B8FF00;
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.35);
    border-radius: 10px;
    padding: 3px 11px;
    margin-top: 3px;
}}
QPushButton#heroWakeBtn:hover {{
    background: #27360B;
    border-color: #B8FF00;
}}
QPushButton#compactOrbBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    padding: 4px 10px;
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QPushButton#compactOrbBtn:hover {{
    color: #F1F3F7;
    border-color: #3E465B;
    background: #222631;
}}

/* Side Panel & Segmented Tabs */
QFrame#sidePanel {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 18px;
}}
QFrame#panelHead {{
    background: #12141A;
    border-bottom: 1px solid #1E222D;
    border-top-left-radius: 18px;
    border-top-right-radius: 18px;
}}
QPushButton#panelTabBtn {{
    background: transparent;
    border: none;
    border-radius: 9px;
    padding: 5px 10px;
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QPushButton#panelTabBtn:hover {{
    background: #191C24;
    color: #F1F3F7;
}}
QPushButton#panelTabBtn[active="true"] {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.45);
    color: #B8FF00;
}}
QFrame#settingsSegBar {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 12px;
}}
QPushButton#settingsSegBtn {{
    background: transparent;
    border: 1px solid transparent;
    border-radius: 9px;
    padding: 6px 8px;
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QPushButton#settingsSegBtn:hover {{
    background: #191C24;
    color: #F1F3F7;
}}
QPushButton#settingsSegBtn[active="true"] {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.50);
    color: #B8FF00;
}}

/* Android-Style Instant Commands Chips & Timers */
QFrame#quickBarContainer {{
    background: transparent;
    border: none;
}}
QPushButton#quickCmdBtn {{
    background: #12141A;
    border: 1px solid #2B3140;
    border-radius: 14px;
    padding: 6px 12px;
    font-size: 11px;
    font-weight: 600;
    color: #F1F3F7;
}}
QPushButton#quickCmdBtn:hover {{
    background: #191C24;
    border-color: rgba(184, 255, 0, 0.55);
    color: #B8FF00;
}}
QPushButton#quickCmdAmber {{
    background: #2B2009;
    border: 1px solid rgba(255, 176, 32, 0.48);
    border-radius: 14px;
    padding: 6px 12px;
    font-size: 11px;
    font-weight: 600;
    color: #FFB020;
}}
QPushButton#quickCmdAmber:hover {{
    background: #382A0C;
    border-color: #FFB020;
}}
QPushButton#quickCmdLime {{
    background: #12141A;
    border: 1px solid rgba(184, 255, 0, 0.50);
    border-radius: 14px;
    padding: 6px 12px;
    font-size: 11px;
    font-weight: 700;
    color: #B8FF00;
}}
QPushButton#quickCmdLime:hover {{
    background: #1D2808;
    border-color: #B8FF00;
}}
QPushButton#quickCmdCyan {{
    background: #0B2230;
    border: 1px solid rgba(56, 189, 248, 0.48);
    border-radius: 14px;
    padding: 6px 12px;
    font-size: 11px;
    font-weight: 600;
    color: #38BDF8;
}}
QPushButton#quickCmdCyan:hover {{
    background: #103044;
    border-color: #38BDF8;
}}
QPushButton#quickEditBtn {{
    background: transparent;
    border: 1px solid #2B3140;
    border-radius: 14px;
    padding: 5px 10px;
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
}}
QPushButton#quickEditBtn:hover {{
    border-color: #B8FF00;
    color: #B8FF00;
    background: #1D2808;
}}
QPushButton#comboParamChip {{
    background: #0B2230;
    border: 1px solid rgba(56, 189, 248, 0.42);
    border-radius: 10px;
    padding: 5px 9px;
    font-size: 11px;
    font-weight: 600;
    color: #38BDF8;
}}
QPushButton#comboParamChip:hover {{
    background: #103044;
    border-color: #38BDF8;
}}
QPushButton#comboInstantChip {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    padding: 5px 8px;
    font-size: 11px;
    font-weight: 600;
    color: #F1F3F7;
}}
QPushButton#comboInstantChip:hover {{
    border-color: rgba(184, 255, 0, 0.55);
    color: #B8FF00;
}}
QFrame#comboPickerBox {{
    background: #0D0F14;
    border: 1px solid rgba(56, 189, 248, 0.35);
    border-radius: 12px;
}}
QLabel#comboPreviewPill {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.42);
    border-radius: 10px;
    padding: 6px 10px;
    color: #B8FF00;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
}}
QFrame#timerChip {{
    background: #12141A;
    border: 1px solid rgba(184, 255, 0, 0.35);
    border-radius: 14px;
}}
QLabel#timerName {{
    color: #F1F3F7;
    font-size: 11px;
    font-weight: 600;
    background: transparent;
}}
QLabel#timerClock {{
    font-family: {MONO_FONT};
    font-size: 12px;
    font-weight: 700;
    color: #B8FF00;
    background: transparent;
}}
QPushButton#timerMiniBtn {{
    background: transparent;
    border: none;
    color: #969EAE;
    padding: 2px 6px;
    font-size: 11px;
}}
QPushButton#timerMiniBtn:hover {{
    color: #F1F3F7;
    background: #222631;
    border-radius: 6px;
}}

/* Android Seamless Chat Stream + Electric Lime User Bubbles + Obsidian Assistant Cards */
QFrame#card {{
    background: #0A0B0E;
    border: none;
    border-radius: 0px;
}}
QFrame#assistantCard {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 20px;
    border-bottom-left-radius: 6px;
}}
QFrame#assistantCard[hasSteps="true"]:hover {{
    border-color: rgba(184, 255, 0, 0.42);
}}
QPushButton#answerStepsChip {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.38);
    border-radius: 9px;
    padding: 2px 8px;
    font-family: {MONO_FONT};
    font-size: 10px;
    font-weight: 700;
    color: #B8FF00;
}}
QPushButton#answerStepsChip:hover {{
    background: #27360B;
    border-color: #B8FF00;
}}
QPushButton#answerSpeakBtn {{
    background: transparent;
    border: 1px solid transparent;
    border-radius: 8px;
    padding: 2px 6px;
    font-size: 12px;
    color: #969EAE;
}}
QPushButton#answerSpeakBtn:hover {{
    background: #191C24;
    border-color: #2B3140;
    color: #F1F3F7;
}}
QPushButton#answerSpeakBtn[speaking="true"] {{
    background: #0B2230;
    border: 1px solid rgba(56, 189, 248, 0.55);
    color: #38BDF8;
}}
QLabel#userBubble {{
    background: #1D2808;
    color: #F1F3F7;
    border: 1px solid rgba(184, 255, 0, 0.38);
    border-radius: 20px;
    border-bottom-right-radius: 6px;
    padding: 10px 14px;
}}
QLabel#systemNote {{
    color: #969EAE;
    background: rgba(25, 28, 36, 0.65);
    border: none;
    border-radius: 12px;
    padding: 5px 12px;
    font-style: italic;
}}

/* Android Learned Speech Fix Toast Pill */
QFrame#learnedToast {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.45);
    border-radius: 14px;
}}
QLabel#learnedToastBadge {{
    color: #B8FF00;
    font-size: 11px;
    font-weight: 800;
    background: transparent;
}}
QLabel#learnedToastText {{
    color: #F1F3F7;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
    background: transparent;
}}
QPushButton#learnedToastClose {{
    background: transparent;
    border: none;
    border-radius: 8px;
    color: #B8FF00;
    padding: 2px 6px;
    font-size: 12px;
    font-weight: 700;
}}
QPushButton#learnedToastClose:hover {{
    background: rgba(184, 255, 0, 0.16);
}}

/* Android Queued Follow-Ups Bar */
QFrame#queuedBar {{
    background: #12141A;
    border: 1px solid rgba(255, 176, 32, 0.38);
    border-radius: 14px;
}}
QLabel#queuedHeader {{
    color: #FFB020;
    font-size: 10px;
    font-weight: 800;
    letter-spacing: 0.6px;
    background: transparent;
}}
QFrame#queuedChip {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
}}
QLabel#queuedIndex {{
    color: #FFB020;
    font-family: {MONO_FONT};
    font-size: 10px;
    font-weight: 800;
    background: transparent;
}}
QLabel#queuedText {{
    color: #F1F3F7;
    font-size: 11px;
    font-weight: 500;
    background: transparent;
}}
QPushButton#queuedRemoveBtn {{
    background: transparent;
    border: none;
    border-radius: 6px;
    color: #969EAE;
    padding: 1px 6px;
    font-size: 11px;
    font-weight: 700;
}}
QPushButton#queuedRemoveBtn:hover {{
    background: #2C1218;
    color: #FF5A6E;
}}

/* Android Bottom Composer Dock (Circular Icon Buttons + 24px Pill Input) */
QFrame#composerDock {{
    background: #0A0B0E;
    border: none;
    border-top: 1px solid #1E222D;
    border-radius: 0px;
}}
QPushButton#dockCircleBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 21px;
    padding: 0px;
    font-size: 15px;
    font-weight: 700;
    color: #969EAE;
}}
QPushButton#dockCircleBtn:hover {{
    background: #222631;
    border-color: #3E465B;
    color: #F1F3F7;
}}
QPushButton#dockMicBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 21px;
    padding: 0px;
    font-size: 15px;
    font-weight: 700;
    color: #B8FF00;
}}
QPushButton#dockMicBtn:hover {{
    background: #222631;
    border-color: rgba(184, 255, 0, 0.55);
}}
QPushButton#dockMicBtn[listening="true"] {{
    background: #B8FF00;
    border: 2px solid #B8FF00;
    color: #0A0B0E;
}}
QPushButton#dockSendBtn {{
    background: #B8FF00;
    border: none;
    border-radius: 21px;
    padding: 0px;
    font-size: 15px;
    font-weight: 800;
    color: #0A0B0E;
}}
QPushButton#dockSendBtn:hover {{
    background: #C8FF38;
}}
QPushButton#dockStopBtn {{
    background: #B8FF00;
    border: none;
    border-radius: 21px;
    padding: 0px;
    font-size: 14px;
    font-weight: 800;
    color: #0A0B0E;
}}
QPushButton#dockStopBtn:hover {{
    background: #FF5A6E;
    color: #FFFFFF;
}}

/* Collapsible Thinking & Fenced Markdown CodeBlock Cards */
QFrame#thinkingCard {{
    background: transparent;
    border: none;
}}
QPushButton#thinkingToggle {{
    background: transparent;
    border: none;
    color: #969EAE;
    font-size: 11px;
    font-weight: 600;
    padding: 2px 0;
}}
QPushButton#thinkingToggle:hover {{
    color: #F1F3F7;
}}
QLabel#thinkingBody {{
    background: #0D0F14;
    color: #969EAE;
    border: 1px solid #1E222D;
    border-radius: 10px;
    padding: 8px 10px;
    font-size: 11px;
}}
QFrame#codeBlockCard {{
    background: #0D0F14;
    border: 1px solid #1E222D;
    border-radius: 12px;
    margin-top: 4px;
}}
QFrame#codeBlockHead {{
    background: #12141A;
    border-bottom: 1px solid #1E222D;
    border-top-left-radius: 12px;
    border-top-right-radius: 12px;
}}
QLabel#codeLangLabel {{
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
    color: #969EAE;
    background: transparent;
}}
QLabel#codeBlockBody {{
    font-family: {MONO_FONT};
    font-size: 12px;
    color: #F1F3F7;
    padding: 10px 12px;
    background: transparent;
}}
QPushButton#codeCopyBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 8px;
    padding: 2px 9px;
    font-size: 11px;
    font-weight: 600;
    color: #F1F3F7;
}}
QPushButton#codeCopyBtn:hover {{
    border-color: #B8FF00;
    color: #B8FF00;
}}

/* Android Pill Composer Input */
QPlainTextEdit {{
    background: #12141A;
    border: 1px solid #2B3140;
    border-radius: 21px;
    padding: 9px 14px;
    color: #F1F3F7;
}}
QPlainTextEdit:focus {{
    border-color: #B8FF00;
    background: #12141A;
}}

QProgressBar#quotaBar {{
    background: #191C24;
    border: none;
    border-radius: 4px;
}}
QProgressBar#quotaBar::chunk {{
    background: #B8FF00;
    border-radius: 4px;
}}
QProgressBar#quotaBarWarn::chunk {{
    background: #FFB020;
    border-radius: 4px;
}}

/* Live Steps Panel & Inline Activity Drawer */
QDialog#stepsWindow {{
    background: #0A0B0E;
}}
QLabel#stepsSectionTitle {{
    color: #F1F3F7;
    font-size: 12px;
    font-weight: 700;
    background: transparent;
}}
QLabel#stepsMetaCount {{
    color: #969EAE;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
    background: transparent;
}}
QLabel#stepsEmptyBox {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 12px;
    color: #969EAE;
    padding: 14px;
    font-size: 12px;
}}
QFrame#savedTraceBanner {{
    background: #0B2230;
    border: 1px solid rgba(56, 189, 248, 0.42);
    border-radius: 11px;
}}
QLabel#savedTraceMeta {{
    color: #38BDF8;
    font-size: 11px;
    font-weight: 600;
    background: transparent;
}}
QPushButton#savedNavBtn {{
    background: #12141A;
    border: 1px solid #2B3140;
    border-radius: 8px;
    padding: 2px 7px;
    font-size: 12px;
    font-weight: 700;
    color: #F1F3F7;
}}
QPushButton#savedNavBtn:hover {{
    border-color: #38BDF8;
    color: #FFFFFF;
}}
QPushButton#savedNavBtn:disabled {{
    color: #646C7C;
    border-color: #1E222D;
}}
QPushButton#backToLiveBtn {{
    background: #1D2808;
    border: 1px solid rgba(184, 255, 0, 0.45);
    border-radius: 8px;
    padding: 3px 8px;
    font-size: 10px;
    font-weight: 700;
    color: #B8FF00;
}}
QPushButton#backToLiveBtn:hover {{
    background: #27360B;
    border-color: #B8FF00;
}}
QFrame#stepTraceCard {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 12px;
}}
QFrame#stepTraceCardRunning {{
    background: #2B2009;
    border: 1px solid rgba(255, 176, 32, 0.45);
    border-radius: 12px;
}}
QLabel#stepTraceDur {{
    color: #969EAE;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 600;
    background: transparent;
}}
QLabel#stepTraceDurRunning {{
    color: #FFB020;
    font-family: {MONO_FONT};
    font-size: 11px;
    font-weight: 700;
    background: transparent;
}}
QLabel#stepTraceToolTag {{
    color: #646C7C;
    font-family: {MONO_FONT};
    font-size: 10px;
    background: transparent;
}}
QLabel#stepTraceCmd {{
    color: #F1F3F7;
    background: #0D0F14;
    border: 1px solid #1E222D;
    border-radius: 8px;
    padding: 5px 8px;
    font-family: {MONO_FONT};
    font-size: 11px;
}}
QPushButton#stepTraceCopyBtn, QPushButton#stepsCopyAllBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 9px;
    color: #F1F3F7;
    font-size: 11px;
    font-weight: 600;
    padding: 4px 10px;
}}
QPushButton#stepTraceCopyBtn:hover, QPushButton#stepsCopyAllBtn:hover {{
    border-color: rgba(184, 255, 0, 0.55);
    color: #B8FF00;
    background: #222631;
}}
QFrame#stepsPill {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 14px;
}}
QFrame#stepsPill[running="true"] {{
    background: #2B2009;
    border-color: rgba(255, 176, 32, 0.45);
}}
QFrame#activityCard {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 14px;
}}

/* Floating VoicePopup & TimerPopup (Android Overlay Aesthetic) */
QFrame#popupCard {{
    background: #0A0B0E;
    border: 1px solid #2B3140;
    border-radius: 22px;
}}
QFrame#popupCard QLabel {{
    background: transparent;
    border: none;
}}
QLabel#popupBrand {{
    color: #F1F3F7;
    font-size: 12px;
    font-weight: 800;
    letter-spacing: 1.2px;
}}
QLabel#popupModelChip {{
    color: #969EAE;
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    padding: 2px 9px;
    font-size: 11px;
    font-weight: 600;
}}
QFrame#popupDivider {{
    background: #1E222D;
    border: none;
}}
QLabel#popupAnswerBox {{
    background: #12141A;
    border: 1px solid #1E222D;
    border-radius: 16px;
    padding: 10px 12px;
}}
QPushButton#popupGhostBtn {{
    background: #191C24;
    border: 1px solid #2B3140;
    border-radius: 10px;
    color: #F1F3F7;
    font-size: 11px;
    font-weight: 600;
    padding: 4px 10px;
}}
QPushButton#popupGhostBtn:hover {{
    border-color: rgba(184, 255, 0, 0.55);
    color: #B8FF00;
    background: #222631;
}}
QPushButton#popupCloseBtn {{
    background: transparent;
    border: 1px solid transparent;
    border-radius: 10px;
    color: #969EAE;
    font-size: 12px;
    font-weight: 700;
    padding: 3px 8px;
}}
QPushButton#popupCloseBtn:hover {{
    background: #191C24;
    color: #FFFFFF;
}}
"""
