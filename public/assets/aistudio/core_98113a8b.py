"""The assistant itself: picks the AI (Claude Pro via Claude Code, or the Claude API), switches language, and falls back to the
other AI automatically when the chosen one fails (limit reached, out of credit, outage...)."""
import json
import os
import re
import shutil
import sys
import time
from pathlib import Path

import keystore
import lang
import skills
from lang import t

HERE = Path(__file__).parent
CONFIG = HERE / "config.json"

MODES = ("claude_pro", "claude", "gemini", "openrouter", "antigravity", "opencode")
DEFAULT_MODE = "claude_pro"     # used when no AI was picked yet (your subscription, no credits)
KEY_NAMES = {"claude": "ANTHROPIC_API_KEY", "gemini": "GEMINI_API_KEY",
             "openrouter": "OPENROUTER_API_KEY"}   # claude_pro needs no key
NAMES = {"claude": "Claude API", "claude_pro": "Claude Pro", "gemini": "Gemini API", "openrouter": "OpenRouter", "antigravity": "Antigravity", "opencode": "OpenCode", "local": "Orbi Tools"}
# who answers when the chosen AI fails: free / cheap ones first
# Claude Pro has no automatic backup: if it fails you switch the AI yourself (no surprise credit use).
BACKUPS = {"claude": ("claude_pro",), "claude_pro": (), "gemini": (), "openrouter": (), "antigravity": (), "opencode": (), "local": ()}   # never switches to a paid API by itself
import edition                  # noqa: E402
if edition.SHARED:              # shared Orbi: starts on Antigravity's free models (edition.py)
    DEFAULT_MODE = "antigravity"


def allowed_modes(cfg: dict | None = None) -> tuple:
    """The AIs you can pick now: in the shared Orbi with "Free models" only the free ones (edition.free_only)."""
    return edition.FREE_MODES if edition.free_only(cfg) else MODES

CLAUDE_WORDS = r"\bapi[ -]?(mode|tila|tilaan)\b|\b(claude|klood|kloodi)[ -]?(mode|tila|tilaan)\b|\b(use|käytä) clauded?a?\b"
ANTIGRAVITY_WORDS = r"\b(use|käytä) (anti[ -]?gravity|antigravityä|antigravitya)\b|\banti[ -]?gravity[ -]?(mode|tila|tilaan)\b"
GEMINI_WORDS = r"\b(use|käytä) gemini(a|ä)?\b|\bgemini[ -]?(mode|tila|tilaan)\b"
OPENROUTER_WORDS = r"\b(use|käytä) (open ?router|openrouteria?)\b|\bopen ?router[ -]?(mode|tila|tilaan)\b"
PRO_WORDS = r"\b(claude|klood|kloodi)?[ -]?pro[ -]?(mode|tila|tilaan)\b|\b(use|käytä) (claude )?pro\b"
OPENCODE_WORDS = r"\b(use|käytä) opencode(a|ä)?\b|\bopencode[ -]?(mode|tila|tilaan)\b"
EXIT_WORDS = r"^(goodbye|bye|exit|quit|shut down orbi|shut down jarvis|turn yourself off|hei hei|heippa|näkemiin|sulje orbi|sammuta orbi|sulje jarvis|sammuta jarvis)\b"
TO_FINNISH = r"\b(speak finnish|switch to finnish|puhu suomea)\b"
TO_ENGLISH = r"\b(speak english|switch to english|puhu englantia)\b"
NEW_CHAT = r"^(new conversation|new chat|start over|uusi keskustelu|aloita alusta)\b"


_cfg_cache: dict = {}   # the loaded config (Claude Pro reads claude_code_path from it)


def load_config() -> dict:
    global _cfg_cache
    try:
        cfg = json.loads(Path(CONFIG).read_text(encoding="utf-8"))
    except FileNotFoundError:       # first start (or config.json was deleted): start with defaults
        cfg = {}
    except ValueError:              # broken file (cut short): start from the last good copy instead of crashing
        bak = Path(CONFIG).with_name(Path(CONFIG).name + ".bak")
        print(f"  (config.json is broken; using {bak.name})")
        try:
            cfg = json.loads(bak.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            cfg = {}
    if cfg.get("brain") != "local" and cfg.get("brain") not in allowed_modes(cfg):   # the AI you picked last time stays (user, 24 Nov); else Claude Pro
        cfg["brain"] = DEFAULT_MODE if DEFAULT_MODE in allowed_modes(cfg) else "antigravity"
    cfg.pop("work_mode", None)                 # the old work-mode switch is gone: Claude Pro always can do projects
    for old in ("local_ai", "local_ai_keep_loaded", "ollama_model", "ollama_url", "gemini_thinking",
                "deepseek_model", "deepseek_thinking_typed"):
        cfg.pop(old, None)
    _cfg_cache = cfg
    edition.CFG = cfg
    return cfg


def save_config(cfg: dict) -> None:
    """Write in one go (temp file + replace): a crash or full disk mid-write can't leave a broken config.json
    (Orbi wouldn't start). The last good file is kept as config.json.bak."""
    path = Path(CONFIG)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(json.dumps(cfg, indent=2, ensure_ascii=False), encoding="utf-8")
    try:
        if path.exists():
            shutil.copyfile(path, path.with_name(path.name + ".bak"))
    except OSError:
        pass
    for i in range(5):
        try:
            os.replace(tmp, path)
            return
        except PermissionError:
            if i == 4:
                raise
            time.sleep(0.05)


def load_env() -> None:
    """Other settings from .env go to the environment. API keys don't: they live in Windows Credential Manager
    (keystore.py); an old key still in .env is moved there and removed from the file."""
    env = HERE / ".env"
    try:
        keystore.migrate_env(env, set(KEY_NAMES.values()))
    except Exception as e:
        print(f"(couldn't move the key out of .env: {e})")
    if env.exists():
        for line in env.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.strip().startswith("#"):
                k, v = line.split("=", 1)
                v = v.strip().strip('"')
                if v and "paste-your" not in v and k.strip() not in KEY_NAMES.values():
                    os.environ[k.strip()] = v


def api_key(mode: str = "claude") -> str:
    """The API key: Windows Credential Manager first, then a system environment variable."""
    name = KEY_NAMES[mode]
    try:
        value = keystore.load(name)
    except Exception:
        value = ""
    if edition.SIMPLE:              # Free / Plus: only keys saved in Orbi itself (no system-wide env key)
        return value
    return value or os.environ.get(name, "")


def has_key(mode: str) -> bool:
    """API key present (Claude Pro: Claude Code installed)."""
    if mode == "local":
        return True
    if mode == "claude_pro":
        from brain_claude_pro import find_claude
        return find_claude(_cfg_cache) is not None
    if mode == "antigravity":           # agy installed (it uses your Google sign-in, no key)
        from brain_antigravity import find_agy
        return find_agy(_cfg_cache) is not None
    if mode == "opencode":              # opencode installed (free usage models, no key)
        from brain_opencode import find_opencode
        return find_opencode(_cfg_cache) is not None
    return bool(api_key(mode))


from ai_errors import (error_reason, is_transient_busy)  # noqa: F401,E402 (moved 25 Nov, still importable here)


def check_key(mode: str, model: str) -> tuple[bool, str]:
    """Free check: Claude Pro = Claude Code signed in, Claude API = key lists the model. No tokens used, nothing billed.
    Returns (ok, short text for the user)."""
    if mode == "local":
        return True, t("Orbi Tools: built-in local commands ready.", "Orbi Tools: paikalliset komennot valmiina.")
    name = NAMES[mode]
    if mode == "claude_pro":
        from brain_claude_pro import auth_status
        return auth_status(_cfg_cache)
    if mode == "antigravity":
        from brain_antigravity import auth_status as agy_status
        return agy_status(_cfg_cache)
    if mode == "opencode":
        from brain_opencode import auth_status as opc_status
        return opc_status(_cfg_cache)
    if mode == "gemini":
        if not has_key(mode):
            return False, t("Gemini: no API key yet (⚙ Settings > Gemini API key)", "Gemini: API-avainta ei ole vielä (⚙ Asetukset > Gemini API -avain)")
        import brain_gemini
        return brain_gemini.check(api_key(mode), model)
    if mode == "openrouter":
        if not has_key(mode):
            return False, t("OpenRouter: no API key yet (⚙ Settings > OpenRouter API key)",
                            "OpenRouter: API-avainta ei ole vielä (⚙ Asetukset > OpenRouter API -avain)")
        import brain_openrouter
        return brain_openrouter.check(api_key(mode), model)
    if not has_key(mode):
        return False, t(f"{name}: no API key yet (⚙ Settings > Claude API key)", f"{name}: API-avainta ei ole vielä (⚙ Asetukset > Claude API -avain)")
    try:
        import anthropic
        try:
            anthropic.Anthropic(api_key=api_key(mode)).models.retrieve(model)
        except anthropic.NotFoundError:
            return False, t(f"{name}: key OK, but model {model} isn't available", f"{name}: avain OK, mutta mallia {model} ei ole saatavilla")
        return True, t(f"{name}: key OK", f"{name}: avain OK")
    except Exception as e:
        return False, error_reason(name, e)


def fallback_choices() -> list:
    """Models the user can pick as fallback (Settings). Only free / subscription ones: Orbi never falls back to a
    paid API by itself (user's rule). (id, label)"""
    from brain_smart import model_label
    out = []
    modes = allowed_modes(_cfg_cache)
    if "opencode" in modes:
        from brain_opencode import MODELS as OPC
        out += [("opencode:" + m[0], model_label("opencode:" + m[0])) for m in OPC]
    if "antigravity" in modes:
        from brain_antigravity import MODELS as AG, models_for_plan
        out += [("ag:" + m[0], model_label("ag:" + m[0]))
                for m in (models_for_plan(_cfg_cache) if edition.free_only(_cfg_cache) else AG)]
    if "claude_pro" in modes:
        from brain_claude_pro import PRO_MODELS
        out += [("pro:" + m[0], model_label("pro:" + m[0])) for m in PRO_MODELS]
    return out


MODE_OF = {"opencode:": ("opencode", "opencode_model"), "ag:": ("antigravity", "antigravity_model"),
           "pro:": ("claude_pro", "claude_pro_model")}


_COMPLEX_RE = re.compile(
    r"\b(build|create|make|write|refactor|debug|fix|implement|game|website|app|script|codebase|architecture|multi[- ]?file|database)\b",
    re.I,
)
_QUICK_FAST_RE = re.compile(
    r"^(open|close|start|launch|add app|remove app|play|pause|stop|next|prev|previous|volume|mute|unmute|raise|lower|increase|decrease|timer|timers|set|remember|forget|copy|clipboard|show desktop|minimize all|empty recycle|tell me when|let me know when|notify me|what time|what's the time|how is timer|how long left|how much time|date|screenshot|lock|sleep|restart|shutdown|turn |avaa|sulje|lisää ohjelma|poista ohjelma|soita|äänenvoimakkuus|ajastin|paljonko|muista|unohda|nosta|laske|kopioi|leikepöytä|näytä työpöytä|tyhjennä roskakori|ilmoita kun|kerro kun)\b",
    re.I,
)


def suggest_model_switch(text: str, cfg: dict, mode: str, cur_model: str) -> tuple[str, str, str] | None:
    """Return (target_mode, target_model_id, question_text) if prompt complexity mismatches current model, else None."""
    if not cfg.get("smart_model_suggest", True):
        return None
    s = (text or "").strip()
    if not s or len(s) < 3:
        return None
    low = s.lower()
    if _QUICK_FAST_RE.search(low) and len(low.split()) <= 7:
        return None  # fast_commands handles this locally in <10 ms regardless of model

    from brain_smart import model_label
    cur_lbl = model_label(cur_model)
    modes = allowed_modes(cfg)
    is_complex = bool(_COMPLEX_RE.search(low)) and (len(low.split()) >= 4 or len(s) >= 36)

    # 1. Prompt looks too hard / creative for local Orbi Tools or a lightweight model
    if is_complex and (mode == "local" or any(x in cur_model for x in ("hydrogen-low", "flash-low", "haiku"))):
        cand = None
        if "claude_pro" in modes and has_key("claude_pro") and not edition.free_only(cfg):
            cand = ("claude_pro", "claude-opus-5-5", model_label("pro:claude-opus-5-5"))
        elif "antigravity" in modes and has_key("antigravity"):
            import brain_antigravity as ba
            mid = "gemini-4-neon-high" if ba.is_paid_plan(cfg) else "gemini-4-hydrogen-medium"
            cand = ("antigravity", mid, model_label("ag:" + mid))
        elif "opencode" in modes and has_key("opencode"):
            cand = ("opencode", "opencode/deepseek-v4.1-flash-free", model_label("opencode:opencode/deepseek-v4.1-flash-free"))
        if cand and (cand[0] != mode or cand[1] not in cur_model):
            if mode == "local":
                msg = t(
                    f"This looks like a creation/coding task, and Orbi Tools only runs built-in PC commands.\nSwitch to {cand[2]}?",
                    f"Tämä näyttää luonti- tai koodaustehtävältä, ja Orbi Tools ajaa vain paikallisia PC-komentoja.\nVaihdetaanko malliin {cand[2]}?",
                )
            else:
                msg = t(
                    f"This looks like a heavier task for {cur_lbl}.\nSwitch to {cand[2]}?",
                    f"Tämä näyttää raskaammalta tehtävältä mallille {cur_lbl}.\nVaihdetaanko malliin {cand[2]}?",
                )
            return cand[0], cand[1], msg

    # 2. Prompt looks easy/short while running on a heavy/expensive model
    is_expensive = any(x in cur_model for x in ("neon-xhigh", "neon-high", "neon-medium", "opus", "sonnet", "orchestrator")) or mode in ("claude", "gemini")
    is_high_tier = is_expensive or any(x in cur_model for x in ("hydrogen-xhigh", "hydrogen-high", "carbon-high"))
    max_words = 12 if is_expensive else 8
    max_chars = 80 if is_expensive else 55
    if is_high_tier and not is_complex and len(low.split()) <= max_words and len(s) <= max_chars:
        cand = None
        if "antigravity" in modes and has_key("antigravity"):
            cand = ("antigravity", "gemini-4-hydrogen-medium", model_label("ag:gemini-4-hydrogen-medium"))
        elif "opencode" in modes and has_key("opencode"):
            cand = ("opencode", "opencode/deepseek-v4.1-flash-free", model_label("opencode:opencode/deepseek-v4.1-flash-free"))
        if cand and (cand[0] != mode or cand[1] not in cur_model):
            msg = t(
                f"Quick question on a heavy model ({cur_lbl}).\nSwitch to {cand[2]} to save time/quota?",
                f"Lyhyt kysymys raskaalla mallilla ({cur_lbl}).\nVaihdetaanko nopeampaan malliin {cand[2]}?",
            )
            return cand[0], cand[1], msg

    # 3. Ultra-short simple question on a Medium model -> suggest Low to save thinking tokens
    is_medium = any(x in cur_model for x in ("hydrogen-medium", "flash-medium", "carbon-medium", "argon-medium"))
    if is_medium and not is_complex and len(low.split()) <= 5 and len(s) <= 35:
        cand = None
        if "antigravity" in modes and has_key("antigravity"):
            cand = ("antigravity", "gemini-4-hydrogen-low", model_label("ag:gemini-4-hydrogen-low"))
        elif "opencode" in modes and has_key("opencode"):
            cand = ("opencode", "opencode/deepseek-v4.1-flash-free", model_label("opencode:opencode/deepseek-v4.1-flash-free"))
        if cand and (cand[0] != mode or cand[1] not in cur_model):
            msg = t(
                f"Very short question on {cur_lbl}.\nSwitch to {cand[2]} for faster replies?",
                f"Hyvin lyhyt kysymys mallilla {cur_lbl}.\nVaihdetaanko nopeampaan malliin {cand[2]}?",
            )
            return cand[0], cand[1], msg

    return None


LIVE_TEXT = ("claude_pro", "antigravity", "opencode")   # brains that hand over the answer while it is written
DEFAULT_BUSY_WAIT = 180                       # seconds to wait & retry the chosen model during high demand (0 = off)
BUSY_WAIT_CHOICES = (0, 60, 120, 180, 300, 600)


from home_fast import (fast_home_command)  # noqa: F401,E402 (moved 25 Nov, still importable here)


class Assistant:
    EXIT = object()

    def __init__(self, cfg: dict):
        load_env()
        self.cfg = cfg
        skills.CFG = cfg
        lang.CFG = cfg
        self.brains = {}            # "claude_pro" / "claude" -> brain object, created on first use
        start = cfg.get("startup_brain")
        if start != "local" and start not in allowed_modes(cfg):     # e.g. a paid AI while the shared Orbi is on "Free models"
            start = None
        self.mode = start or cfg.get("brain", "antigravity")
        self.last_used_mode = self.mode
        self.last_answer_by = None  # model id of the AI that wrote the last answer (None = app message)
        self.on_tool = None         # callbacks passed to every brain
        self.on_usage = None
        self.on_warn = None         # the watcher's warnings (Claude Pro / Antigravity with their shell on)
        self.on_step = None         # live status: what the CLI does right now ("Reading app.py")
        self.on_step_event = None   # live activity step event dict for ActivityDrawer
        self.on_text = None         # live answer text (Claude Pro only), set by the window for one answer
        self.on_confirm = None      # ask user confirmation for crucial actions / outside folders
        self.on_ui_action = None    # optional UI action callback ("settings", "chats", "usage", "home", ...)
        self.seed = None            # memory of a reopened old chat, given to brains created later
        self._stop_waiting = False  # set by stop() to abort a high-demand wait loop immediately

    @property
    def title(self) -> str:
        return lang.title(self.cfg)

    def brain(self, mode: str):
        """Get (or create) the brain for this mode. Raises if there is no key."""
        if mode not in self.brains:
            if not has_key(mode):
                raise KeyError(KEY_NAMES[mode])
            if mode == "claude":
                from brain_smart import SmartBrain
                self.brains[mode] = SmartBrain(self.cfg)
            elif mode == "gemini":
                from brain_gemini import GeminiBrain
                self.brains[mode] = GeminiBrain(self.cfg)
            elif mode == "openrouter":
                from brain_openrouter import OpenRouterBrain
                self.brains[mode] = OpenRouterBrain(self.cfg)
            elif mode == "antigravity":
                from brain_antigravity import AntigravityBrain
                self.brains[mode] = AntigravityBrain(self.cfg)
            elif mode == "opencode":
                from brain_opencode import OpenCodeBrain
                self.brains[mode] = OpenCodeBrain(self.cfg)
            else:
                from brain_claude_pro import ClaudeProBrain
                self.brains[mode] = ClaudeProBrain(self.cfg)
            if self.seed:
                self.brains[mode].messages = [dict(m) for m in self.seed]
        b = self.brains[mode]
        b.on_tool, b.on_usage = self.on_tool, self.on_usage
        if mode in ("claude", "gemini", "openrouter"):      # API AIs only report tool names: show them as steps too
            b.on_tool = self._api_tool
        b.on_warn, b.on_step = self.on_warn, self.on_step
        b.on_step_event = self.on_step_event
        b.on_confirm = self.on_confirm
        b.on_text = self.on_text if mode in LIVE_TEXT else None
        return b

    def _api_tool(self, name: str) -> None:
        """An API AI (Claude API / Gemini / OpenRouter) runs a tool: tell the window, and show it as a live step."""
        if self.on_step_event:
            import steps as step_text
            try:
                desc = step_text.describe(name, None) or name
            except Exception:
                desc = name
            self._api_steps = True
            self.on_step_event({"type": "start", "name": name, "desc": desc, "cmd": "", "time": time.time()})
        if self.on_tool:
            self.on_tool(name)

    def current_model(self, mode: str | None = None) -> str:
        mode = mode or self.mode
        if mode == "local":
            return "local:orbi-tools"
        if mode == "claude_pro":
            return "pro:" + self.cfg.get("claude_pro_model", "default")
        if mode == "antigravity":
            from brain_antigravity import DEFAULT_MODEL, MODELS
            m = self.cfg.get("antigravity_model")
            return "ag:" + (m if m in [x[0] for x in MODELS] else DEFAULT_MODEL)
        if mode == "opencode":
            from brain_opencode import DEFAULT_MODEL, MODELS
            m = self.cfg.get("opencode_model")
            return "opencode:" + (m if m in [x[0] for x in MODELS] else DEFAULT_MODEL)
        if mode == "gemini":
            from brain_gemini import DEFAULT_MODEL, MODELS
            m = self.cfg.get("gemini_model")
            return m if m in [x[0] for x in MODELS] else DEFAULT_MODEL
        if mode == "openrouter":
            from brain_openrouter import DEFAULT_MODEL, MODELS
            m = self.cfg.get("openrouter_model")
            return "openrouter:" + (m if m in [x[0] for x in MODELS] else DEFAULT_MODEL)
        return self.cfg.get("claude_model", "claude-opus-5-5")

    def missing_key_text(self, mode: str) -> str:
        if mode == "claude_pro":
            return t("Claude Code isn't installed yet. Install it (claude.com/claude-code), run claude once in a terminal "
                     "and log in with your claude.ai account, then restart Orbi.",
                     "Claude Codea ei ole vielä asennettu. Asenna se (claude.com/claude-code), aja claude kerran päätteessä "
                     "ja kirjaudu claude.ai-tililläsi, käynnistä sitten Orbi uudelleen.")
        if mode == "antigravity" and edition.SIMPLE:
            return t("Antigravity isn't installed yet. Double-click Install-Orbi again, then restart Orbi.",
                     "Antigravity ei ole vielä asennettu. Tuplaklikkaa Install-Orbi uudelleen ja käynnistä Orbi uudelleen.")
        if mode == "antigravity":
            return t("Antigravity (agy) isn't installed yet. Install it from antigravity.google, run agy once in a "
                     "terminal and sign in with Google, then restart Orbi.",
                     "Antigravity (agy) ei ole vielä asennettu. Asenna se (antigravity.google), aja agy kerran päätteessä "
                     "ja kirjaudu Google-tilillä, käynnistä sitten Orbi uudelleen.")
        if mode == "gemini":
            return t("No Gemini key yet - get a free one at aistudio.google.com (Get API key), then add it in "
                     "⚙ Settings (top right) > Gemini API key.",
                     "Gemini-avainta ei ole vielä - hae ilmainen avain aistudio.google.com (Get API key) ja lisää se "
                     "⚙ Asetuksista (oikea yläkulma) > Gemini API -avain.")
        if mode == "openrouter":
            return t("No OpenRouter key yet - get a free one at openrouter.ai (Keys > Create key), then add it in "
                     "⚙ Settings (top right) > OpenRouter API key.",
                     "OpenRouter-avainta ei ole vielä - hae ilmainen avain openrouter.ai (Keys > Create key) ja lisää se "
                     "⚙ Asetuksista (oikea yläkulma) > OpenRouter API -avain.")
        return t(f"No {NAMES[mode]} key yet - add it in ⚙ Settings (top right) > Claude API key.",
                 f"{NAMES[mode]}-avainta ei ole vielä - lisää se ⚙ Asetuksista (oikea yläkulma) > Claude API -avain.")

    def set_mode(self, mode: str) -> str:
        self.mode = mode
        self.cfg["brain"] = mode
        save_config(self.cfg)
        if not has_key(mode):
            return self.missing_key_text(mode)
        return t(f"Now using {NAMES[mode]}.", f"Nyt käytössä {NAMES[mode]}.")

    def set_language(self, code: str) -> str:
        lang.apply(self.cfg, code)
        save_config(self.cfg)
        return t("Language: English.", "Kieli: suomi.")

    def new_chat(self) -> None:
        self.seed = None
        import watch
        import folder_access
        watch.reset_session_approvals()
        folder_access.reset()
        for b in self.brains.values():
            b.reset()

    def load_chat(self, memory: list) -> None:
        """Reopened old chat: both AIs remember it (plain text turns)."""
        self.seed = memory
        for b in self.brains.values():
            b.messages = [dict(m) for m in memory]
            if hasattr(b, "contents"):          # Gemini rebuilds its own history from messages
                b.contents = []
            b.last_used = time.time()

    def stop(self) -> None:
        """Immediately stop all running brains and cancel any busy-wait loop."""
        self._stop_waiting = True
        for b in self.brains.values():
            if hasattr(b, "stop"):
                try:
                    b.stop()
                except Exception:
                    pass

    def shutdown(self) -> None:
        """Cleanly terminate any persistent background AI workers/servers when Orbi exits."""
        self.stop()
        for b in self.brains.values():
            if hasattr(b, "close"):
                try:
                    b.close()
                except Exception:
                    pass

    def _after_access(self, b, reply: str, spoken: bool) -> str:
        """The user allowed a folder during the answer (folder_access.py): ask the same AI again right away, now
        with the folder open (its file tools only get folders when a run starts)."""
        import folder_access
        try:
            for _ in range(2):
                added = folder_access.take()
                if not added or self._stop_waiting:
                    break
                reply = b.respond(folder_access.continue_text(added), spoken=spoken)
        finally:
            folder_access.end_request()         # "Allow once" = this request only: the next one asks again
        return reply

    def _respond_with_wait(self, mode: str, text: str, spoken: bool, _backoff=(5, 10, 15, 20)):
        """Call brain.respond(); if the server is temporarily busy during high demand, wait and retry the
        same chosen model (like desktop Antigravity / Claude) up to cfg['busy_wait_seconds']."""
        b = self.brain(mode)
        try:
            return self._after_access(b, b.respond(text, spoken=spoken), spoken)
        except Exception as e:
            max_wait = max(0, int(self.cfg.get("busy_wait_seconds", DEFAULT_BUSY_WAIT)))
            if max_wait <= 0 or not is_transient_busy(e) or self._stop_waiting:
                raise
            from brain_smart import model_label
            mname = model_label(self.current_model(mode))
            max_lbl = f"{max_wait // 60}m" if max_wait >= 60 else f"{max_wait}s"
            started = time.time()
            attempt = 0
            last_err = e
            while not self._stop_waiting:
                elapsed = time.time() - started
                left = max_wait - elapsed
                if left <= 0.5:
                    raise last_err
                delay = min(_backoff[min(attempt, len(_backoff) - 1)], left)
                attempt += 1
                wait_until = time.time() + delay
                last_sec = -1
                while time.time() < wait_until:
                    if self._stop_waiting:
                        raise last_err
                    rem = max(1, int(wait_until - time.time() + 0.9))
                    if rem != last_sec and self.on_step:
                        last_sec = rem
                        done_s = int(time.time() - started)
                        self.on_step(t(
                            f"{mname} is busy — waiting {rem}s to retry ({done_s}s / {max_lbl})…",
                            f"{mname} on ruuhkautunut — odotetaan {rem}s ({done_s}s / {max_lbl})…",
                        ))
                    time.sleep(min(0.25, max(0.05, wait_until - time.time())))
                if self._stop_waiting:
                    raise last_err
                if self.on_step:
                    self.on_step(t(f"Retrying {mname} (attempt {attempt + 1})…",
                                   f"Yritetään uudelleen: {mname} (yritys {attempt + 1})…"))
                try:
                    return self._after_access(b, b.respond(text, spoken=spoken), spoken)
                except Exception as e2:
                    last_err = e2
                    if not is_transient_busy(e2) or self._stop_waiting:
                        raise
            raise last_err

    def _try_fallback(self, text: str, spoken: bool, problems: list):
        """The chosen model failed: try the user's fallback model once (Settings > AI work). None = no answer."""
        fb = self.cfg.get("fallback_model") or ""
        prefix = next((p for p in MODE_OF if fb.startswith(p)), None)
        if not prefix or fb == self.current_model():
            return None
        mode, key = MODE_OF[prefix]
        if mode not in allowed_modes(self.cfg) or not has_key(mode):
            return None
        from brain_smart import model_label
        failed, using = model_label(self.current_model()), model_label(fb)
        if self.on_step:
            self.on_step(t(f"{failed} isn't working, using {using}…", f"{failed} ei toimi, käytetään {using}…"))
        old = self.cfg.get(key)
        self.cfg[key] = fb[len(prefix):]            # for this one answer only; the user's choice stays
        try:
            b = self.brain(mode)
            reply = b.respond(text, spoken=spoken)
        except Exception as e:
            print(f"fallback {fb} error: {type(e).__name__}: {e}")
            problems.append(error_reason(using, e))
            return None
        finally:
            if old is None:
                self.cfg.pop(key, None)
            else:
                self.cfg[key] = old
        self.last_used_mode = mode
        self.last_answer_by = b.last_model or fb
        note = "; ".join(problems)
        prefix_note = t(f"({note} - answered by the fallback {using}.)", f"({note} - vastasi varamalli {using}.)")
        import voice as _voice
        clean_reply, summary = _voice.split_summary(reply)
        out = prefix_note + ("\n\n" if not spoken else " ") + clean_reply
        return f"VOICE: {summary}\n{out}" if summary else out

    def handle(self, text: str, spoken: bool = True):
        """Returns the reply text, or Assistant.EXIT. Sets last_answer_by to the model that answered."""
        self.last_answer_by = None
        self._stop_waiting = False
        low = text.lower().strip()
        if re.search(EXIT_WORDS, low):
            return self.EXIT
        if spoken or len(low.split()) <= 4:     # control phrases only when short / spoken
            if re.search(TO_FINNISH, low):
                return self.set_language("fi")
            if re.search(TO_ENGLISH, low):
                return self.set_language("en")
            if re.search(PRO_WORDS, low) and "claude_pro" in allowed_modes(self.cfg):
                return self.set_mode("claude_pro")
            if re.search(CLAUDE_WORDS, low) and "claude" in allowed_modes(self.cfg):
                return self.set_mode("claude")
            if re.search(ANTIGRAVITY_WORDS, low):
                return self.set_mode("antigravity")
            if re.search(OPENCODE_WORDS, low) and "opencode" in allowed_modes(self.cfg):
                return self.set_mode("opencode")
            if re.search(GEMINI_WORDS, low) and "gemini" in allowed_modes(self.cfg):
                return self.set_mode("gemini")
            if re.search(OPENROUTER_WORDS, low) and "openrouter" in allowed_modes(self.cfg):
                return self.set_mode("openrouter")
            if re.search(NEW_CHAT, low):
                self.new_chat()
                return t("New chat started.", "Uusi keskustelu aloitettu.")

        import fast_commands
        fast = fast_commands.fast_command(text, self.cfg, ui_action=self.on_ui_action)
        if fast is not None:
            self.last_answer_by = "orbi:tools"
            return fast
        if self.mode == "local":
            return t(
                "Orbi Tools mode only runs built-in PC commands (open apps, volume, timers, IKEA lights, screenshots, system status). Pick an AI model from the top menu for chat or coding.",
                "Orbi Tools -tila suorittaa vain sisäänrakennettuja PC-komentoja (sovellukset, äänenvoimakkuus, ajastimet, valot, kuvakaappaus, järjestelmä). Valitse ylävalikosta tekoälymalli keskusteluun tai koodaukseen.",
            )

        # chosen AI first, the other one as automatic backup
        order = [self.mode] + list(BACKUPS[self.mode])
        problems = []
        for mode in order:
            if not has_key(mode):
                problems.append(t(f"{NAMES[mode]}: Claude Code isn't installed", f"{NAMES[mode]}: Claude Codea ei ole asennettu")
                                if mode == "claude_pro" else self.missing_key_text(mode) if mode == "antigravity" else t(f"{NAMES[mode]} has no API key", f"{NAMES[mode]}-avain puuttuu"))
                continue
            try:
                b = self.brain(mode)
                reply = self._respond_with_wait(mode, text, spoken=spoken)
                if getattr(self, "_api_steps", False) and self.on_step_event:
                    self._api_steps = False
                    self.on_step_event({"type": "done", "name": "", "desc": "Completed", "duration": 0.0})
                self.last_used_mode = mode
                self.last_answer_by = b.last_model or self.cfg.get(f"{mode}_model")
                if problems:
                    note = "; ".join(problems)
                    prefix_note = t(f"({note} - answered by {NAMES[mode]}.)", f"({note} - vastasi {NAMES[mode]}.)")
                    import voice as _voice
                    clean_reply, summary = _voice.split_summary(reply)
                    reply = prefix_note + ("\n\n" if not spoken else " ") + clean_reply
                    if summary:
                        reply = f"VOICE: {summary}\n{reply}"
                return reply
            except Exception as e:
                if self._stop_waiting:
                    return ""
                print(f"{mode} error: {type(e).__name__}: {e}")
                problems.append(error_reason(NAMES[mode], e))
        if self._stop_waiting:
            return ""
        reply = self._try_fallback(text, spoken, problems)
        if reply is not None:
            return reply
        if not BACKUPS[self.mode]:
            # never steer to a paid AI (user rule): another free choice or the fallback setting
            return "; ".join(problems) + t(". Try again, pick another AI from the menu at the top, or set a "
                                           "Fallback model in ⚙ Settings.",
                                           ". Yritä uudelleen, valitse ylävalikosta toinen tekoäly tai aseta "
                                           "varamalli ⚙ Asetuksista.")
        return t("No AI could answer: ", "Mikään tekoäly ei pystynyt vastaamaan: ") + "; ".join(problems) + "."
