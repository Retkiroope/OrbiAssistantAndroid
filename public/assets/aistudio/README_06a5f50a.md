# Orbi

AI assistant for Windows, using **Claude**: your **Claude Pro** subscription through Claude Code (default, no credits),
or the **Claude API** (credits). A chat app plus a voice
assistant that controls the PC. **Type** to chat like a normal chat app, or **hold the talk key**
(default: Right Ctrl), speak and let go.

## Start
Double-click **Orbi.exe** (or `Orbi.lnk`, `Start Orbi.bat`, `Orbi.pyw` - all the same).

**Pin to taskbar:** right-click **Orbi.lnk** (or Orbi in the Start menu) > *Pin to taskbar*.
Pin that shortcut, not the running window, so Orbi groups under the pinned icon.
If you move this folder, right-click `make_shortcut.ps1` > *Run with PowerShell* to fix the shortcuts.
`Orbi.exe` only starts `Orbi.pyw`, so code changes never need a rebuild (`launcher_src\build.bat` rebuilds it).

## API key (only for Claude API mode)
Claude Pro needs no key. For Claude API: **⚙ Settings (top right) > Claude API key**, paste the key from
platform.claude.com > API keys, Save. It's kept in **Windows Credential Manager** (`Orbi/ANTHROPIC_API_KEY`),
encrypted with your Windows login, not in a file, so OneDrive never syncs it; it's also not passed on to apps Orbi opens.
An old `ANTHROPIC_API_KEY=` line in `.env` is moved there automatically on start and removed from `.env` (`keystore.py`).

## No persona
The AI answers as itself (e.g. "I'm Claude Opus 5.5") with no "Orbi" character, nicknames or filler.
Every answer shows **which model wrote it**: green label = Claude Pro, amber "· API" = Claude API (credits).
App messages (sign-in / key checks, errors) are small grey notes, not AI answers.

## Claude Pro and Claude API
- **AI ▾ button** (top): **Claude Pro** (your subscription), **Claude API** (credits), **Gemini** (free Google key) or **Antigravity** (Google sign-in, works like Claude Pro).
  Orbi opens with the AI you picked last time (Claude Pro the first time). Say "Pro mode" / "API mode" /
  "use Gemini" ("Pro-tila" / "API-tila" / "käytä Geminiä") to switch by voice.
- **Gemini** (`brain_gemini.py`, model cfg `gemini_model`: `gemini-3.8-flash` (default), and since 28 Nov also `gemini-3.6-flash`,
  `gemini-3-flash-preview`, `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`, the free-key models the phone app uses):
  free key from aistudio.google.com > Get API key, paste it in ⚙ Settings > Gemini API key (kept in Windows Credential
  Manager as `Orbi/GEMINI_API_KEY`). Has all of Orbi's PC tools (open/close apps and sites, volume, media, timers,
  screen, power, AHK scripts, notes). Project work too: file tools (`file_tools.py`: list/read/search/edit/write, project folders only,
  skips Hack/.git/backups/.env, edit only after claim_app, changes auto-logged as UNTESTED). Can't: run programs or
  tests (no shell), live web search (free tier; it opens a Google search instead). Free tier: Google may use the chats to improve its products. Never chosen by itself.
- **OpenRouter Auto Free** (`brain_openrouter.py`, model `openrouter/free`, cfg `openrouter_model`; user 28 Nov): OpenRouter's
  free router picks a free model for each request (only ones that support tool calling). Free key from openrouter.ai > Keys,
  paste it in ⚙ Settings > OpenRouter API key or via the AI menu (kept as `Orbi/OPENROUTER_API_KEY`). Same PC + file tools
  as Gemini (reuses GeminiBrain's file tools / claim_app / HANDOFF auto-log), no shell. In "Free models" too. Never a backup.
- **Antigravity** (`brain_antigravity.py`, model cfg `antigravity_model`): Google's Antigravity CLI (`agy`, signed in with
  your Google account, no key) used like Claude Pro. Each message runs `agy -p <msg> --output-format stream-json` in
  `antigravity\` (conversation kept with `--conversation <id>`). Orbi's instructions are written to `antigravity\AGENTS.md`
  (agy has no system-prompt flag), Orbi's PC tools come through `orbi_mcp.py` (`antigravity\.agents\mcp_config.json`),
  project folders via `--add-dir`. Its own tools are all on, shell included (user, 24 Nov: "fully open");
  every action is auto-approved (no one can answer prompts in -p mode). Models: only current strong ones (free: Gemini 4 Hydrogen = default, Gemini 3.8 Flash until 30 Nov 2026;
  paid: Gemini 4 Neon/Carbon/Argon, Claude Opus/Sonnet 5.5); no gpt-oss. If a model has no capacity (no progress for 60 s
  or a "no capacity" error) Orbi tries the next good one. Usage page: answers + tokens per model per day. Speaks while
  writing. Say "use Antigravity" to switch. Never chosen by itself.
- **Free check** only for the AI you use: at start (Claude Pro: is Claude Code signed in) and when you switch
  (Claude API: does the key work). No tokens used, nothing billed. Result shows in the chat and in the AI menu.
- **No automatic switching to credits:** if Claude Pro fails (limit reached, not signed in) Orbi says why and
  you pick Claude API yourself. If Claude API fails, Claude Pro answers instead (free).

## Claude Pro (your subscription, no credits)
Orbi answers through **Claude Code**
signed in with your claude.ai account, so it uses your Pro plan's limits instead of API credits.
- Needs Claude Code on this PC: install it (claude.com/claude-code), open a terminal, run `claude` once and log in
  with your claude.ai account. Orbi checks this for free at start (✓ signed in / ✗ reason in the AI menu).
- Orbi removes `ANTHROPIC_API_KEY` for Claude Code, so it never falls back to API billing.
- Same PC tools (they run inside Orbi through a small local tool server, `orbi_mcp.py`, 127.0.0.1 only)
  and web search (Claude Code's WebSearch). Claude Code's own file tools and shell (Bash) are on too (user, 24 Nov).
- A bit slower to start each answer than the API (Claude Code starts for every message).
- **Usage:** the chip at the top shows `Pro 37% · API €0.08` = your 5-hour Pro session used, and today's Claude API spend. The usage window shows the 5-hour and weekly
  limits with reset times (updated after each Pro answer) and the Pro model (Default / Opus / Sonnet / Haiku).
  Your claude.ai chats use the same limits.
- If Pro fails (limit reached, not signed in), Orbi says why and nothing else answers: switch to Claude API yourself in the AI menu.
- Files: `brain_claude_pro.py`, `orbi_mcp.py`, `claude_pro\` (Claude Code's working folder).
  `claude_code_path` in config.json if `claude` isn't found automatically.

## Working on your projects (Claude Pro)
No switch: just ask, e.g. "add a button to Server Wait Estimator" or "what did we last change in Toggler?".
Claude in the Claude app is the main developer; Orbi continues that work and always knows what's done:
- **HANDOFF.md first, every time:** before it reads, answers about or changes a project, Claude Pro reads that
  project's HANDOFF.md (the nearest one above the project, e.g. `AHK\HANDOFF.md` covers every app in AHK), then its docs.
- **Project folders:** ⚙ Settings > Project folders (default: the AHK folder). If Claude can't find a project there, Orbi
  opens a folder picker ("Where is X? Pick its folder"); the folder is saved and Claude continues right away.
  If you typed the path yourself, Orbi asks you to confirm instead.
- **Every change is logged in that HANDOFF.md** (newest on top, "Claude (via Orbi)"). A project without one gets a
  new HANDOFF.md. If Claude forgets, Orbi adds the entry itself ("auto log by Orbi — CHECK") with your request
  and the changed files.
- **One worker per app:** `WORKING_NOW.json` (next to the project's HANDOFF.md) lists who works on which app. If
  Claude in the Claude app is working on an app, Orbi doesn't change it and tells you who is doing what (you can
  tell it to ignore the lock). Orbi claims an app only while its answer runs (`locks.py`), and Claude app sessions
  won't start on an app Orbi is working on.
- **Shell fully on** (user, 24 Nov): file tools + Bash, no hard limits. `watch.py` warns in the chat (yellow ⚠, also
  `watch_log.txt`) when Claude Pro or Antigravity runs a risky command (deletes, registry, downloads, installs,
  shutdown, services, security, keys...) or reads/changes files outside the project folders, in Hack or key files.
  It only warns, it never blocks.
- **Live steps** (`steps.py`, user 24 Nov "show the real step"): while Claude Pro or Antigravity works, the status
  line shows what it does right now ("Reading app.py", "Running: python -m unittest", "Searching the web: ...").
  Built from events the CLIs already send, so it costs no time or tokens.
- **Max time per job** (Settings > AI work, default 30 min, cfg `max_job_minutes`): Claude Pro and Antigravity stop
  a job that takes longer. A step running over a minute shows "· still going, N min".
- **Google busy (503)**: agy retries "no capacity" quietly (only in its transcript.jsonl). Orbi reads that file,
  shows "Google's servers are busy, waiting…", and after 3 busy hits moves on to the next model (Flash -> Claude
  Sonnet 4.6), continuing the same conversation. Where the time went: `antigravity\timing_log.txt`.
  Ordinary questions don't touch files. Bigger jobs use more of your Pro limit; up to 15 min per request.
- Changes to Orbi itself apply after restarting Orbi. Claude API mode has no project access.

## Typing vs talking
- **Typed** messages get full chat-app answers (formatting, code blocks, lists) and are **not read aloud**
  (`read_typed_replies` in config.json turns reading on). Enter sends, Shift+Enter = new line.
- **Voice starts fast:** the answer is read sentence by sentence: the first short piece starts playing as soon as it
  is ready and the rest is made while it plays (`voice.py`).
- **Spoken** messages: when you let go of the talk key, the recognised text goes into the text box first, so
  you can fix it. Then press Enter / Send, or **tap** the talk key (under 0.4 s) to send. Spoken messages get short
  spoken answers. (`review_speech: false` in config.json = send immediately like before.)
- **Talk in pieces:** hold the talk key again before sending and the new words are added after what is already in
  the box (typed or spoken), so you can say one sentence at a time.
- **Tap a word for other choices** (like the iPhone keyboard): words Google wasn't sure about are blue with a wavy
  underline; tap one for Google's other guesses (and your earlier fixes), or Keep. (`words.py`, `recorder.transcribe_all`)
- **Orbi learns your word fixes:** when you change the same heard word to the same word twice (by tapping or
  typing), it fixes it by itself next time and shows it green; the status line says what it fixed. Tap the green word
  to put back what you said, and that fix is forgotten. ⚙ Settings > Word fixes lists and removes them. Saved per speech
  language in `word_fixes.json` (only on this PC). Very short / common words are never fixed automatically.
- **Voice popup while minimized:** if Orbi is minimized and you use the talk key, a small card pops up at the
  bottom of the screen with what you said. Tap the talk key (or click Send) to send, click the text to fix it,
  ✕ / Cancel to drop it, Open to bring Orbi back. It doesn't take focus from your game/app. Then it shows
  "Thinking..." and the answer, and hides itself 5 s after Orbi stops speaking. When Orbi is open, no popup.
- **New chat** button (left of the text box): new chat. Conversations otherwise continue until 2 hours of idle time.
- **Your last chat opens again** when Orbi starts (the AI remembers it); New chat starts fresh. ⚙ Settings > "Open my last
  chat on start" turns it off.
- **Chats ▾** button: reopen an old chat. Every chat is saved in `chats.json` (only on this PC, newest 50 kept); reopening shows it again and the AI remembers it, so you can just keep typing. App notes are not saved.

## Wake word "Orbi" (own Orbi only, off by default)
- Settings > VOICE > **Wake word "Orbi"**. Say "Orbi", hear the beep, say your command; it is sent when you
  stop talking (no review step). A falling beep = no command heard. Sensitivity Low / Normal / High.
- Signs: under the status line "◉ Waiting for "Orbi"" (lime) while it waits, "○ Wake word paused" while Orbi
  records / thinks / speaks (mic closed then, so it never wakes itself), the orb + popup go lime when it heard you.
- Engine: `wake_word.py`, openWakeWord "Hey Orbi" model (`hey_orbi.onnx`) (free, offline, about 4 % of one CPU core; nothing is sent
  before the wake word). `pip install openwakeword`; model files (~3 MB) are fetched once on first use.
- Not in the public Orbi (build_public.py SKIP_CODE).

## Code map (the window code is split so you read only the part you need)
- `app.py`: `OrbiWindow` start-up (`__init__`, `_build`) + `run()`.
- `win_menus.py` (`MenusMixin`): header buttons, chats, settings actions, popup + window events.
  `win_models.py` (`ModelMenuMixin`, base of MenusMixin): the AI/model menu, switching AIs and models.
- `win_talk.py` (`TalkMixin`): state, talk key, recording, speech drafts, sending, answers, speaking.
- `ui_widgets.py`: key helpers, `Orb`, `Chat` (bubbles, Copy button), `ChatInput` (tap-a-word).
- `ui_popup.py`: `VoicePopup` (while minimized). `ui_settings.py`: Settings page. `ui_dialogs.py`: API key dialog,
  Confirm, word fixes, on/off switch (still importable from ui_settings).
- Split 25 Nov to save tokens (old names still import from the old file): `core.py` -> `ai_errors.py` (error texts,
  busy check) + `home_fast.py` (instant TV/light commands); `skills.py` -> `tool_table.py` (the tool list the AIs
  see); `brain_claude_pro.py` -> `project_rules.py` (PROJECT_PROMPT, claim/ask-folder texts, HANDOFF auto log);
  `brain_antigravity.py` -> `agy_steps.py` (agy rules text, reading its steps).
- `ui_usage.py`: usage window (Claude Pro / API / Gemini / Antigravity).

## The window
- **Orb**: lime = ready/listening, amber = thinking, blue = speaking. Hold the left mouse button on it to talk.
- **FI / EN**: language for speech, voice (Harri / Ryan), replies and window texts.
- **Pro % · API € chip**: Click for the usage window: Claude Pro limits (5-hour / weekly, reset times, Pro model),
  then Claude API spend today / month / all time, the API model and its estimated price per request.
- **Talk key** button: click, then press the key or mouse side button you want to hold. Esc cancels.
- **Pin / Kiinnitä**: keep the window on top.
- Press the talk key while Orbi is speaking to cut it off.
- **⚙ Settings** (top right): one page with START (start with Windows, open last chat), OPEN ORBI KEY,
  VOICE (word fixes), CLAUDE API (key) and PROJECT FOLDERS.
- **Open Orbi key** (⚙ Settings): one key (default Pause/Break, next to Scroll Lock; click the keycap and press
  another key to change it, cfg `open_key`) starts Orbi minimized, also when Orbi is closed. A tiny helper with no
  window (`PauseKey.pyw`, logic in `pause_key.py`) watches the key and has its own Startup shortcut
  (`Orbi Pause key.lnk`). If Orbi already runs, the key does nothing. Off = the key works normally.
  Last presses: `pause_key_log.txt`. (Replaces Multitool's old Play/Pause key helper.)

## Things to say
- "Open Spotify" / "close Discord" / "open YouTube", "volume 40", "next song", "pause"
- "Set a timer for 10 minutes", "remind me in 20 minutes to check the oven"
- "System status", "what time is it", "take a screenshot", "what's on my screen?"
- "Run my toggler script", "list my scripts" (AutoHotkey folders are set in `config.json`)
- "Remember that ...", "what do you remember"
- "Lock the computer", "shut down the computer" (asks to confirm), "cancel shutdown"
- "New conversation", "goodbye" (closes Orbi) — Finnish works too ("uusi keskustelu", "näkemiin")

## Customising (`config.json`)
- `claude_pro_model`: `default` / `claude-opus-5-5` / `claude-sonnet-5-5` / `claude-haiku-5-5` (Claude Pro, also in the usage window)
- `claude_model`: `claude-opus-5-5` / `claude-sonnet-5-5` / `claude-haiku-5-5` (Claude API, also in the usage window)
- `claude_effort` (spoken, default `low`) / `claude_effort_typed` (typed, default `medium`): `low` ... `high`
- `microphone`: part of your mic's name, e.g. `HyperX` (empty = Windows default)
- `edge_voice_fi` / `edge_voice_en`, `app_aliases` / `website_aliases`, `usd_to_eur`

If Orbi crashes, the details are in `error.txt`.

## Tests
`run_tests.bat` (or `python -m unittest discover -s tests` in this folder) runs Orbi's automatic checks: word
fixes and suggestions, voice chunks and the VOICE: summary, chat history, ORBI_LOG.md, app locks, the Claude Pro
auto log and prompts, and the window itself without showing it (last chat, drafts adding up, tap-a-word, mute,
voice popup). No AI calls, no microphone, and your own chats / word fixes / config are not touched.
Anyone changing Orbi (Claude app or Orbi itself) adds a test for new logic here.

## Public Orbi (the version people get, called just "Orbi")
Same code, built by `public\build_public.py` into `public\dist\Orbi.zip` (+ `Orbi-Mac.zip`). A `PUBLIC_EDITION.txt`
file next to the code turns it on (`edition.py`, `edition.SHARED`; older SHARED/FREE/PLUS markers count too). Hidden
ids "Jarvis.Public" / fi.jarvis.public / install folder `%LOCALAPPDATA%\Jarvis` never clash with the full Jarvis (its
shortcuts become "Orbi (public)" on a PC that has the full one). ⚙ Settings > AI MODELS: **Which AIs** = Free models
(Antigravity free Gemini 4 Hydrogen + 3.8 Flash, + OpenCode) or All models (one switch, also in the full Orbi; cfg `model_set`), **Full shell
access** (cfg `shell_access`, OFF, public only). TRUSTED FOLDERS = Documents + added ones (`edition.trusted_folders`).
No TV / lights / Home / phone files (`SKIP_CODE`). No project work / HANDOFF / AHK tools, clean config, uninstallers
(`installer\uninstall.ps1`, `mac/uninstall_mac.sh`, Start menu + Settings > Apps). Tests: `tests\test_public.py`.
Installer: `Install-Orbi.bat` -> `installer\install.ps1` (Python 3.11, packages,
agy, shortcuts, Google sign-in via `installer\signin.ps1`). Guides: `OHJE.html` (FI), `GUIDE.html` (EN).
Rebuild the zips after Orbi changes (only when the user asks): `python public\build_public.py`.
**Mac:** the same build also makes `dist\Orbi-Mac.zip` (`public\mac\`: Install-Orbi.command ->
install_mac.sh: uv + Python 3.11 venv in ~/Library/Application Support/Orbi, agy in ~/.local/bin, "Orbi.app"
in ~/Applications + Desktop link, signin_mac.sh). Mac code paths: `sys.platform == "darwin"` in skills.py (open/osascript/
pmset), startup.py (LaunchAgent), recorder.py (sounddevice + soundfile FLAC), ui_widgets.py + mac_keys.py (Quartz key
state; talk key Right Option), ui_settings.py (no open-key card). Tests: `tests\test_mac.py`.
It can be installed next to the full Orbi: own folder, own mutex/taskbar ID; its shortcuts become "Orbi (shared)" there.
