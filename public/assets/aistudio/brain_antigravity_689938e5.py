"""Antigravity brain: answers through Google's Antigravity CLI (`agy`), signed in with your Google account
(no key, no credits). Works like Claude Pro:

- every message runs `agy -p` once (no window), continuing the same conversation (--conversation <id>);
- Orbi's instructions go in antigravity\\AGENTS.md (agy has no system-prompt flag; it reads AGENTS.md / GEMINI.md
  from its working folder), Orbi's PC tools reach it through orbi_mcp.py (antigravity\\.agents\\mcp_config.json);
- PROJECTS: agy's own file tools inside your project folders (--add-dir), same rules as Claude Pro: HANDOFF.md first,
  claim_app (one worker per app), ORBI_LOG + HANDOFF entries; changed files without an entry get one from Orbi.
- its own tools are all on, shell included (user's choice, 24 Nov: "fully open"); Orbi's tools are allowed
  (mcp(orbi/*)) and every action is auto-approved (nobody can answer a prompt in -p mode).
- Google sometimes has "no capacity" for a model (agy then retries silently): if nothing happens for a while,
  Orbi stops it and tries the next good model (only current, strong models: user, 24 Nov).
- tokens per model per day are saved in usage.json for the usage window.
Never picked by itself: only when you choose it in the AI menu.
"""
import json
import os
import re
import shutil
import subprocess
import threading
import time
from pathlib import Path

import edition
import orbi_mcp
import orbi_shell
import lang
import steps as step_text
import thinking
from watch import Watch
import locks
import usage
from brain_smart import IDLE_RESET_SECONDS, build_system, tag
from project_rules import PROJECT_PROMPT_SHORT, needs_project_rules

HERE = Path(__file__).parent
WORK = HERE / "antigravity"         # agy's working folder: AGENTS.md + .agents\mcp_config.json live here
STALL = 180                         # no progress at all for this long = stalled (big file writes can take 60-150 s)
NO_WINDOW = 0x08000000 if os.name == "nt" else 0
MAX_RULE_BYTES = 23000              # agy reads at most 24,000 bytes per AGENTS.md / GEMINI.md

# All Antigravity models (Google sign-in / Antigravity subscription, agent with PC edit capabilities). id, name, description
MODELS = [
    ("gemini-4-neon-xhigh", "Gemini 4 Neon XHigh (Antigravity)", "Maximum reasoning depth for the hardest tasks."),
    ("gemini-4-neon-high", "Gemini 4 Neon High (Antigravity)", "Flagship Gemini 4 with deep reasoning and coding."),
    ("gemini-4-neon-medium", "Gemini 4 Neon (Antigravity)", "Flagship Gemini 4, fast and balanced."),
    ("gemini-4-carbon-high", "Gemini 4 Carbon High (Antigravity)", "Strong all-round Gemini 4 with deep thinking."),
    ("gemini-4-carbon-medium", "Gemini 4 Carbon (Antigravity)", "Balanced Gemini 4 Carbon model."),
    ("gemini-4-argon-medium", "Gemini 4 Argon (Antigravity)", "Fast Gemini 4 Argon model."),
    ("gemini-4-hydrogen-high", "Gemini 4 Hydrogen High (Antigravity)", "Free Gemini 4 with deeper thinking."),
    ("gemini-4-hydrogen-medium", "Gemini 4 Hydrogen (Antigravity)", "Free Gemini 4. Fast, balanced thinking."),
    ("gemini-4-hydrogen-low", "Gemini 4 Hydrogen Low (Antigravity)", "Free Gemini 4, quickest thinking."),
    ("claude-opus-5-5-high", "Claude Opus 5.5 High (Antigravity)", "Anthropic's smartest model via Antigravity."),
    ("claude-opus-5-5-medium", "Claude Opus 5.5 (Antigravity)", "Claude Opus 5.5 balanced via Antigravity."),
    ("claude-sonnet-5-5-high", "Claude Sonnet 5.5 High (Antigravity)", "Fast coding & deep reasoning via Antigravity."),
    ("claude-sonnet-5-5-medium", "Claude Sonnet 5.5 (Antigravity)", "Fast everyday Claude Sonnet 5.5 via Antigravity."),
    ("gemini-3.8-flash-high", "Gemini 3.8 Flash High (Antigravity)", "Deep thinking. Fast with PC tools."),
    ("gemini-3.8-flash-medium", "Gemini 3.8 Flash (Antigravity)", "Google's newest Flash. Fast, balanced thinking."),
    ("gemini-3.8-flash-low", "Gemini 3.8 Flash Low (Antigravity)", "Quickest thinking, almost never busy."),
]
# Free Antigravity plan (26 Nov 2026): Gemini 4 Hydrogen (weekly quota) is the free default. Gemini 3.8 Flash
# leaves the free plan on 30 Nov 2026: then remove it here; until then its fallbacks already go to Hydrogen.
DEFAULT_MODEL = "gemini-4-hydrogen-medium"
FREE_MODEL_IDS = ("gemini-4-hydrogen-high", "gemini-4-hydrogen-medium", "gemini-4-hydrogen-low",
                  "gemini-3.8-flash-high", "gemini-3.8-flash-medium", "gemini-3.8-flash-low")


def is_paid_plan(cfg: dict | None = None) -> bool:
    """True when the user selected Antigravity Paid subscription (default is Free; choice is saved in config.json)."""
    # One switch only (user, 25 Nov): Settings > AI MODELS. "All models" = every Antigravity model (subscription
    # ones too), "Free models" = the free models (Gemini 4 Hydrogen + 3.8 Flash). The old separate "antigravity_plan" setting is gone.
    return not edition.free_only(cfg or {})


def models_for_plan(cfg: dict | None = None) -> list:
    """All subscription models when Paid, or the free models (Gemini 4 Hydrogen + 3.8 Flash) when Free."""
    if is_paid_plan(cfg):
        return MODELS
    return [m for m in MODELS if m[0] in FREE_MODEL_IDS]
# when the chosen model has no capacity or quota issues:
FALLBACK = {
    "gemini-4-neon-xhigh": ["gemini-4-neon-high", "gemini-4-neon-medium"],
    "gemini-4-neon-high": ["gemini-4-neon-medium", "gemini-4-carbon-medium"],
    "gemini-4-neon-medium": ["gemini-4-carbon-medium", "gemini-3.8-flash-medium"],
    "gemini-4-carbon-high": ["gemini-4-carbon-medium", "gemini-3.8-flash-medium"],
    "gemini-4-carbon-medium": ["gemini-4-argon-medium", "gemini-3.8-flash-medium"],
    "gemini-4-argon-medium": ["gemini-4-hydrogen-medium", "gemini-3.8-flash-medium"],
    "gemini-4-hydrogen-high": ["gemini-4-hydrogen-medium", "gemini-3.8-flash-high"],
    "gemini-4-hydrogen-medium": ["gemini-4-hydrogen-low", "gemini-3.8-flash-medium"],
    "gemini-4-hydrogen-low": ["gemini-4-hydrogen-medium", "gemini-3.8-flash-low"],
    "claude-opus-5-5-high": ["claude-opus-5-5-medium", "claude-sonnet-5-5-high"],
    "claude-opus-5-5-medium": ["claude-sonnet-5-5-medium", "gemini-4-neon-medium"],
    "claude-sonnet-5-5-high": ["claude-sonnet-5-5-medium", "gemini-4-neon-medium"],
    "claude-sonnet-5-5-medium": ["gemini-4-neon-medium", "gemini-3.8-flash-medium"],
    "gemini-3.8-flash-high": ["gemini-4-hydrogen-high", "gemini-3.8-flash-medium"],
    "gemini-3.8-flash-medium": ["gemini-4-hydrogen-medium", "gemini-3.8-flash-low"],
    "gemini-3.8-flash-low": ["gemini-4-hydrogen-low", "gemini-3.8-flash-medium"],
}

BUSY_RE = re.compile(r"no capacity|\b503\b|resource[_ ]exhausted|overloaded|\bunavailable\b|third-party quota reached", re.I)
BUSY_LIMIT = 3        # "no capacity" retries inside one answer before Orbi moves to the next model (24 Nov:
                      # 7 of 10 minutes went to Google's 503 retry waits)
RESUME = ("(Orbi: the previous model was busy, so you now run on another model. Continue the user's request "
          "from where it stopped; files already changed stay changed, check them first.)")

from agy_steps import (EDIT_HINTS, FILE_KEYS, settings_json, rules_prompt, CANT_DO, _time_step, transcript_file, _changed_files, _watch_step, _tool_name, _extract_cmd_str, SHELL_NOTE)  # noqa: F401,E402 (moved 25 Nov, still importable here)


class AntigravityError(RuntimeError):
    pass


def find_agy(cfg: dict | None = None) -> str | None:
    custom = (cfg or {}).get("agy_path")
    if custom and Path(custom).exists():
        return custom
    found = shutil.which("agy")
    if found:
        return found
    if os.name != "nt":                 # Mac / Linux installer: ~/.local/bin/agy (apps don't get the shell's PATH)
        p = Path.home() / ".local" / "bin" / "agy"
        return str(p) if p.exists() else None
    p = Path(os.environ.get("LOCALAPPDATA", Path.home() / "AppData" / "Local")) / "agy" / "bin" / "agy.exe"
    return str(p) if p.exists() else None


def auth_status(cfg: dict | None = None) -> tuple:
    """Free check (no tokens): is agy installed. (Its Google sign-in can only be seen by asking it something.)"""
    if not find_agy(cfg):
        return False, lang.t("Antigravity isn't installed", "Antigravity ei ole asennettu")
    return True, lang.t("Antigravity: installed", "Antigravity: asennettu")


# Shared Orbi (edition.SIMPLE): no projects, only the Documents folder; shell per Settings. Rules: edition.rules().


def write_timing(model: str, request: str, timing: dict, total: float, status: str) -> None:
    """One block per answer in antigravity\\timing_log.txt, to see where the time goes (user: "why so slow")."""
    think = sum(v["secs"] for v in timing.values() if v["type"] == "agent_response")
    tools = sum(v["secs"] for v in timing.values() if v["type"] != "agent_response")
    slow = sorted(timing.values(), key=lambda v: -v["secs"])[:5]
    lines = [time.strftime("%Y-%m-%d %H:%M:%S") + f" {model} {status} {total:.0f} s, {len(timing)} steps "
             f"(model writing/thinking {think:.0f} s, tools {tools:.0f} s, start+waiting {max(0, total - think - tools):.0f} s)",
             "  asked: " + " ".join(str(request).split())[:100]]
    lines += [f"  {v['secs']:6.1f} s  {v['label'][:90]}" for v in slow if v["secs"] >= 1]
    try:
        log = WORK / "timing_log.txt"
        old = log.read_text(encoding="utf-8").splitlines()[-300:] if log.exists() else []
        log.write_text("\n".join(old + lines) + "\n", encoding="utf-8")
    except OSError as e:
        print(f"  (timing log failed: {e})")


def write_rules(prompt: str) -> list:
    """Orbi's instructions as AGENTS.md (+ GEMINI.md if too long for one file). Returns the files written."""
    WORK.mkdir(parents=True, exist_ok=True)
    data = prompt.encode("utf-8")
    parts = [data[:MAX_RULE_BYTES], data[MAX_RULE_BYTES:2 * MAX_RULE_BYTES]]
    out = []
    for name, part in zip(("AGENTS.md", "GEMINI.md"), parts):
        f = WORK / name
        if part:
            f.write_text(part.decode("utf-8", errors="ignore"), encoding="utf-8")
            out.append(f)
        elif f.exists():
            f.unlink()
    return out


def write_mcp_config(mcp: dict) -> Path:
    server = mcp["mcpServers"][orbi_mcp.SERVER_NAME]
    folder = WORK / ".agents"
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / "mcp_config.json"           # holds the per-start password of the local tool server
    path.write_text(json.dumps({"mcpServers": {orbi_mcp.SERVER_NAME: {
        "serverUrl": server["url"], "headers": server["headers"], "timeoutSeconds": 600}}}, indent=1), encoding="utf-8")
    return path


class AntigravityBrain:
    provider = "antigravity"

    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.exe = find_agy(cfg)
        if not self.exe:
            raise FileNotFoundError("Antigravity (agy) is not installed")
        self.conversation = None
        self._seed: list = []
        self.last_used = time.time()
        self.on_tool = None
        self.on_usage = None
        self.on_text = None
        self.last_model = None
        self.folders_added: list = []
        self._current_proc: subprocess.Popen | None = None
        self._cancelled = False
        self._last_shell_mode: str | None = None
        self.on_step_event = None
        WORK.mkdir(exist_ok=True)

    def stop(self) -> None:
        """Immediately abort current running process tree and prevent any retries/fallback."""
        orbi_shell.stop_all()             # commands Orbi runs for the AI (run_command)
        self._cancelled = True
        proc = getattr(self, "_current_proc", None)
        if proc and proc.poll() is None:
            if os.name == "nt":
                try:
                    subprocess.Popen(["taskkill", "/F", "/T", "/PID", str(proc.pid)],
                                     stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, creationflags=NO_WINDOW)
                except Exception:
                    pass
            try:
                proc.kill()
            except Exception:
                pass

    @property
    def messages(self) -> list:
        return self._seed

    @messages.setter
    def messages(self, value: list) -> None:
        self._seed = list(value or [])
        self.conversation = None
        self.conversation = None

    def reset(self):
        self._seed = []
        self.conversation = None
        self._last_shell_mode = None

    @property
    def model(self) -> str:
        m = self.cfg.get("antigravity_model")
        return m if m in [x[0] for x in MODELS] else DEFAULT_MODEL

    def _prompt(self, text: str, spoken: bool) -> str:
        msg = tag(text, spoken)
        if self.conversation or not self._seed:
            return msg
        lines = [lang.t("(Earlier part of this conversation, reopened from the chat history:)",
                        "(Tämän keskustelun aiempi osa, avattu keskusteluhistoriasta:)")]
        for m in self._seed[-20:]:
            who = "User" if m.get("role") == "user" else "Assistant"
            content = m.get("content")
            if not isinstance(content, str):
                content = " ".join(b.get("text", "") for b in content if isinstance(b, dict))
            lines.append(f"{who}: {content[:1500]}")
        return "\n\n".join(lines) + "\n\n" + lang.t("(New message:)", "(Uusi viesti:)") + "\n" + msg

    def _command(self, prompt: str, model: str, folders: list) -> list:
        from brain_claude_pro import job_seconds
        cmd = [self.exe, "-p", prompt, "--output-format", "stream-json", "--print-timeout", f"{job_seconds(self.cfg)}s",
               "--model", model, "--settings", settings_json(self.cfg), "--dangerously-skip-permissions",
               "--disable-slash-commands"]
        for f in folders:
            cmd += ["--add-dir", str(f)]
        if self.conversation:
            cmd += ["--conversation", self.conversation]
        return cmd

    def respond(self, text: str, spoken: bool = True) -> str:
        if time.time() - self.last_used > IDLE_RESET_SECONDS:
            self.reset()
        self.last_used = time.time()
        self.request = text
        try:
            reply = self._run_with_fallback(text, spoken)
            for _ in range(2):   # a project folder was picked during the answer: continue now that it's open
                if not self.folders_added:
                    break
                added = ", ".join(self.folders_added)
                reply = self._run_with_fallback(
                    f"(Orbi: the user picked the folder {added}; it is open to you now. Read its HANDOFF.md (and "
                    f"ORBI_LOG.md if there is one) first; log your changes in its ORBI_LOG.md (full entry) and "
                    f"HANDOFF.md (short pointer), creating them there if missing. Then continue the user's request.)",
                    spoken, raw=True)
            return reply
        finally:
            from brain_claude_pro import project_folders
            for f in ([] if edition.SIMPLE else project_folders(self.cfg)):
                try:
                    locks.release(f)
                except Exception as e:
                    print(f"  (couldn't release lock in {f}: {e})")

    def _run_with_fallback(self, text: str, spoken: bool, raw: bool = False) -> str:
        self._cancelled = False
        models = [self.model] + FALLBACK.get(self.model, [])
        if self.cfg.get("fallback_model") or int(self.cfg.get("busy_wait_seconds", 0)) > 0:
            # wait for the chosen model first (core._respond_with_wait), then use Settings fallback if still busy
            models = [self.model]
        last = None
        for i, model in enumerate(models):
            if self._cancelled:
                raise AntigravityError("Cancelled by user")
            self._has_next = i < len(models) - 1
            for retry in range(2):
                if self._cancelled:
                    raise AntigravityError("Cancelled by user")
                try:
                    return self._run(text, spoken, model, raw)
                except AntigravityError as e:
                    last = e
                    if self._cancelled:
                        raise
                    if getattr(e, "permission_denied", False):
                        denied_cmd = getattr(e, "denied_cmd", "") or "action"
                        text = (
                            f"(Orbi: The user did NOT give permission for: '{denied_cmd}'. "
                            f"This action was blocked. Skip it and proceed with any other remaining tasks "
                            f"in the user's request that can be accomplished without this action, or explain to the user.)"
                        )
                        raw = True
                        if retry == 0:
                            continue
                    if getattr(e, "stuck_loop", False):
                        stuck_cmd = getattr(e, "stuck_cmd", "") or "repeated command"
                        text = (
                            f"(Orbi: The command '{stuck_cmd}' was repeated and is blocked. "
                            f"Do NOT call this exact command again. Skip this step for now and continue with all other "
                            f"tasks or edits in the user's request that can be done without it. Use an alternative "
                            f"tool or approach if needed, and only revisit this step later if required to progress.)"
                        )
                        raw = True
                        if retry == 0:
                            continue
                    if not getattr(e, "busy", False) or (i == len(models) - 1 and retry == 1):
                        raise
                    if getattr(e, "resume", False) and not getattr(e, "stuck_loop", False) and not getattr(e, "permission_denied", False):
                        text, raw = RESUME, True
                    break
        raise last

    def _live(self, kind: str, text: str = "") -> None:
        if self.on_text:
            try:
                self.on_text(kind, text)
            except Exception as ex:
                print(f"  (live text failed: {ex})")

    def _run(self, text: str, spoken: bool, model: str, raw: bool = False) -> str:
        from brain_claude_pro import (ASK_FOLDER_DESC, ASK_FOLDER_SCHEMA, CLAIM_DESC, CLAIM_SCHEMA, PROJECT_PROMPT,
                                      job_seconds, log_missing_handoff, project_folders)
        limit = job_seconds(self.cfg)
        self.folders_added = []
        if edition.SIMPLE:
            folders = edition.trusted_folders(self.cfg)
            write_rules(build_system(self.cfg, "ag:" + model) + edition.rules(self.cfg)
                        + (SHELL_NOTE if orbi_shell.mode(self.cfg) == "orbi" else ""))
            orbi_mcp.EXTRA.pop("ask_project_folder", None)
            orbi_mcp.EXTRA.pop("claim_app", None)
            import folder_access
            folder_access.register_public_tools(self.cfg)      # list / read / search files (agy's own need the shell)
        else:
            folders = project_folders(self.cfg)
            held = [f"  - in {f}: " + locks.describe(l) + "\n" for f in folders for l in locks.active(f)
                    if not locks.mine(l)]
            locked = ("- LOCKED RIGHT NOW (don't change these apps):\n" + "".join(held)) if held else ""
            if needs_project_rules(text, folders):
                project_text = rules_prompt(PROJECT_PROMPT.format(
                    now=time.strftime("%Y-%m-%d %H:%M"),
                    folders="\n".join(f"  - {f}" for f in folders) or "  (none yet)",
                    locked=locked), self.cfg)
            else:
                # ordinary question / PC command: skip the ~4.5 KB project rules for this turn
                project_text = PROJECT_PROMPT_SHORT.format(
                    folders="\n".join(f"  - {f}" for f in folders) or "  (none yet)") + CANT_DO
                if orbi_shell.mode(self.cfg) == "orbi":
                    project_text += SHELL_NOTE
            write_rules(build_system(self.cfg, "ag:" + model) + project_text)
            orbi_mcp.EXTRA["ask_project_folder"] = (self._ask_project_folder, ASK_FOLDER_DESC, ASK_FOLDER_SCHEMA)
            orbi_mcp.EXTRA["claim_app"] = (self._claim_app, CLAIM_DESC, CLAIM_SCHEMA)
        write_mcp_config(orbi_mcp.start())
        orbi_mcp.on_tool = self.on_tool
        own = Path.home() / ".gemini" / "antigravity-cli"     # agy's own notes/scratch folder: not "outside"
        watch = Watch(folders + [WORK, own], "Antigravity", getattr(self, "on_warn", None),
                      getattr(self, "on_confirm", None), self.cfg)   # checks permissions on crucial actions
        cur_mode = orbi_shell.mode(self.cfg)
        orbi_mcp.EXTRA.pop("approve_action", None)
        orbi_shell.register(orbi_mcp.EXTRA, cur_mode == "orbi")   # run_command: asks BEFORE it runs
        orbi_shell.WATCH = watch

        mode_note = ""
        if self.conversation and self._last_shell_mode and cur_mode != self._last_shell_mode:
            if cur_mode == "native":
                mode_note = ("(Orbi: permissions were changed to Always allow. Your own built-in run_command "
                             "is now ON and Orbi's MCP run_command tool has been removed. Use your own run_command.)\n")
            elif cur_mode == "orbi":
                mode_note = ("(Orbi: permissions changed. Your built-in run_command is now OFF; "
                             "use Orbi's MCP run_command tool instead.)\n")
            elif cur_mode == "off":
                mode_note = "(Orbi: shell commands are now OFF.)\n"
        self._last_shell_mode = cur_mode

        before = self.conversation
        prompt = mode_note + (text if raw else self._prompt(text, spoken))
        proc = subprocess.Popen(self._command(prompt, model, folders), cwd=str(WORK),
                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
        self._current_proc = proc
        err_lines: list = []
        threading.Thread(target=lambda: err_lines.extend(proc.stderr), daemon=True).start()
        state = {"progress": False, "stalled": False, "step": None, "step_at": 0.0, "step_idx": None,
                 "busy_hits": 0, "busy_out": False, "stuck_loop": False, "last_activity": time.time()}
        repeat_call = {"sig": None, "count": 0}

        def busy_hit(n: int) -> None:
            """Google answered "no capacity" (503); agy waits about a minute and retries on its own (24 Nov: 7 of 10
            minutes went to that). Show it, and after BUSY_LIMIT hits move on to the next model."""
            state["busy_hits"] += n
            state["step"] = None
            if getattr(self, "on_step", None):
                self.on_step(lang.t(f"Google's servers are busy, waiting… ({state['busy_hits']})",
                                    f"Googlen palvelimet ruuhkautuneet, odotan… ({state['busy_hits']})"))
            if state["busy_hits"] >= BUSY_LIMIT and getattr(self, "_has_next", False) and not state["busy_out"]:
                state["busy_out"] = True
                proc.kill()

        trail = {"file": None, "pos": None}

        def read_transcript() -> None:
            """agy hides its 503 retries from stream-json; they are only in its own transcript file."""
            conv = self.conversation
            if not conv:
                return
            f = transcript_file(conv)
            if trail["file"] != f:
                trail["file"], trail["pos"] = f, (f.stat().st_size if (f.exists() and before == conv) else 0)
            try:
                if not f.exists() or f.stat().st_size <= trail["pos"]:
                    return
                with f.open("rb") as fh:
                    fh.seek(trail["pos"])
                    new = fh.read()
                trail["pos"] += len(new)
            except OSError:
                return
            hits = sum(1 for ln in new.splitlines() if re.search(rb"(?i)no capacity|\b503\b", ln))
            if hits:
                busy_hit(hits)

        def watchdog():
            start, told, checked = time.time(), 0, 0.0
            while proc.poll() is None:
                now = time.time()
                waited = now - start
                if orbi_shell.busy():           # Orbi runs a command / waits for the user's answer: not stalled
                    state["last_activity"] = now
                    if state.get("step"):
                        state["step_at"] = now
                if now - checked > 2:
                    checked = now
                    read_transcript()
                step, ran = state.get("step"), now - state.get("step_at", 0)
                if step and ran >= 60 and int(ran // 60) != told and getattr(self, "on_step", None):
                    told = int(ran // 60)           # a step that hangs is visible: "Running: ... · still going, 3 min"
                    self.on_step(step + lang.t(f" · still going, {told} min", f" · kesken, {told} min"))

                # 1. Hung tool step (> 180s without completing)
                if step and ran > 180:
                    state["stalled"] = True
                    state["busy_out"] = True
                    if getattr(self, "on_step", None):
                        self.on_step(lang.t("Tool call timed out, trying next model…",
                                            "Työkalukomento aikakatkaistiin, kokeillaan seuraavaa…"))
                    proc.kill()
                    return

                # 2. Complete silence/inactivity > STALL (60s)
                silence = now - state.get("last_activity", start)
                if silence > STALL:
                    state["stalled"] = True
                    state["busy_out"] = True
                    if getattr(self, "on_step", None):
                        self.on_step(lang.t("Model stalled, trying next model…",
                                            "Malli jumiutui, kokeillaan seuraavaa…"))
                    proc.kill()
                    return

                if waited > limit + 30:
                    state["stalled"] = True
                    proc.kill()
                    return
                time.sleep(0.5)
        threading.Thread(target=watchdog, daemon=True, name="agy-watchdog").start()

        changed: list = []
        result, steps, live_step = None, {}, None
        said: dict = {}                  # text per answer step: the last one is the answer, earlier ones thinking
        timing, started = {}, time.time()
        try:
            for line in proc.stdout:
                state["last_activity"] = time.time()
                try:
                    ev = json.loads(line)
                except ValueError:
                    continue
                kind = ev.get("event") or ev.get("type")
                if kind == "init":
                    self.conversation = ev.get("conversation_id") or self.conversation
                elif kind == "step_update":
                    s = ev.get("step_update") or {}
                    self.conversation = s.get("conversation_id") or self.conversation
                    stype = s.get("step_type") or ""
                    if stype == "user_input":
                        continue
                    if stype in ("error_message", "system_message") and BUSY_RE.search(json.dumps(s)):
                        busy_hit(1)
                        if state["busy_out"]:
                            break
                        continue
                    state["progress"] = True
                    idx = s.get("step_index")
                    _time_step(timing, idx, stype, s)
                    step_state = s.get("state")
                    if stype == "agent_response" or (step_state in ("DONE", "ERROR") and idx == state.get("step_idx")):
                        if getattr(self, "on_step_event", None) and state.get("step"):
                            ran = time.time() - state.get("step_at", time.time())
                            ev_type = "error" if step_state == "ERROR" else "done"
                            self.on_step_event({"type": ev_type, "name": state.get("step_name", ""), "desc": state["step"], "duration": round(ran, 1)})
                        state["step"] = None            # that tool step is over
                    elif idx not in steps:
                        state["step_idx"] = idx
                    if stype == "agent_response":
                        if live_step != idx:
                            live_step = idx
                            self._live("message")
                        if s.get("text_delta"):
                            self._live("delta", s["text_delta"])
                            said[idx] = said.get(idx, "") + s["text_delta"]
                    elif idx not in steps:
                        steps[idx] = stype
                        info = s.get("tool_info") or {}
                        t_name = str(info.get("name") or s.get("tool_name") or "")
                        t_params = info.get("parameters") or {}
                        if not _watch_step(watch, s):
                            state["permission_denied"] = True
                            state["busy_out"] = True
                            short_cmd = _extract_cmd_str(t_name, t_params)
                            state["denied_cmd"] = short_cmd
                            if getattr(self, "on_step_event", None):
                                self.on_step_event({"type": "skipped", "name": t_name, "desc": f"{step_text.describe(t_name, t_params) or t_name}", "cmd": short_cmd})
                            if getattr(self, "on_step", None):
                                self.on_step(lang.t("Action blocked by user, continuing with remaining tasks…",
                                                    "Käyttäjä esti toiminnon, jatketaan muita tehtäviä…"))
                            proc.kill()
                            break
                        sig = (t_name, json.dumps(t_params, sort_keys=True))
                        if sig == repeat_call["sig"]:
                            repeat_call["count"] += 1
                        else:
                            repeat_call["sig"] = sig
                            repeat_call["count"] = 1
                        if repeat_call["count"] >= 3:
                            state["stuck_loop"] = True
                            state["busy_out"] = True
                            short_cmd = _extract_cmd_str(t_name, t_params)
                            state["stuck_cmd"] = short_cmd
                            if getattr(self, "on_step_event", None):
                                self.on_step_event({"type": "skipped", "name": t_name, "desc": f"{step_text.describe(t_name, t_params) or t_name}", "cmd": short_cmd})
                            if getattr(self, "on_step", None):
                                self.on_step(lang.t(f"Command repeated, skipping to continue remaining tasks…",
                                                    f"Komento toistui, ohitetaan ja jatketaan muita tehtäviä…"))
                            proc.kill()
                            break

                        step = step_text.describe(t_name, t_params)
                        live_desc = step or step_text.describe_step(t_name, t_params, stype)
                        if step and getattr(self, "on_step", None):
                            self.on_step(step)          # the real step in the status line (user, 24 Nov)
                            state["step"], state["step_at"], state["step_name"] = step, time.time(), t_name
                            continue_shown = False
                        elif live_desc:
                            state["step"], state["step_at"], state["step_name"] = live_desc, time.time(), t_name
                            if getattr(self, "on_step", None):
                                self.on_step(live_desc)
                            continue_shown = False
                        else:
                            continue_shown = True
                        if live_desc and getattr(self, "on_step_event", None):
                            self.on_step_event({"type": "start", "name": t_name, "desc": live_desc, "cmd": _extract_cmd_str(t_name, t_params), "time": time.time()})
                        name = (_tool_name(s) or stype).lower()
                        shown = ("web_search" if "web" in name or "url" in name else
                                 "edit_file" if any(h in name for h in EDIT_HINTS) else
                                 "read_file" if any(h in name for h in ("view", "file", "dir", "grep", "find")) else None)
                        if self.on_tool and shown and continue_shown:   # Orbi's own tools report themselves
                            self.on_tool(shown)
                    for f in _changed_files(s):
                        if f not in changed:
                            changed.append(f)
                elif kind == "result":
                    result = ev.get("result") or ev
                    break
            proc.wait(timeout=15)
        except subprocess.TimeoutExpired:
            pass
        finally:
            if proc.poll() is None:
                proc.kill()
            self._current_proc = None

        err = " ".join("".join(err_lines).split())
        res = result or {}
        write_timing(model, text, timing, time.time() - started, str(res.get("status") or "stopped"))
        combined_low = (err + json.dumps(res)).lower()
        quota_hit = "third-party quota reached" in combined_low or ("quota reached" in combined_low and "resets in" in combined_low)
        server_busy = (not quota_hit) and (state["busy_hits"] > 0 or "no capacity" in combined_low
                       or " 503" in err or "quota reached" in combined_low
                       or "resource_exhausted" in combined_low)
        busy = (not quota_hit) and (state["stalled"] or state["busy_out"] or state.get("stuck_loop") or state.get("permission_denied") or server_busy)
        u = res.get("usage") or {}
        try:
            usage.record_antigravity(model, u, busy=server_busy)
            if self.on_usage:
                self.on_usage()
        except Exception as e:
            print(f"  (usage tracking failed: {e})")
        self.last_model = "ag:" + model
        reply = str(res.get("response") or "").strip()
        texts = [said[k] for k in sorted(said, key=lambda k: (k is None, k)) if said[k].strip()]
        if len(texts) > 1 and reply.endswith(texts[-1].strip()):    # earlier texts = thinking (closed in the chat)
            reply = thinking.join(reply[:-len(texts[-1].strip())], texts[-1])
        if changed and not edition.SIMPLE:
            try:
                log_missing_handoff(folders + [Path(f) for f in self.folders_added], changed,
                                    getattr(self, "request", text), reply)
            except Exception as e:
                print(f"  (HANDOFF auto-log failed: {e})")
        if self._cancelled:
            e = AntigravityError("Cancelled by user")
            e.busy = False
            raise e
        if res.get("status") != "SUCCESS":
            why = res.get("error") or err[-300:] or f"stopped (exit code {proc.returncode})"
            if isinstance(why, dict):
                why = why.get("short_error") or why.get("message") or json.dumps(why)
            if quota_hit:
                msg = f"Antigravity: {why}"
            elif server_busy:
                msg = "Antigravity: no capacity for " + model
            elif state["stalled"]:
                msg = f"Antigravity: {model} took over {STALL}s without output (timed out)"
            else:
                msg = f"Antigravity: {why}"
            e = AntigravityError(msg)
            e.busy = busy
            e.stuck_loop = state.get("stuck_loop", False)
            e.stuck_cmd = state.get("stuck_cmd", "")
            e.permission_denied = state.get("permission_denied", False)
            e.denied_cmd = state.get("denied_cmd", "")
            e.resume = busy and (state["busy_out"] or e.stuck_loop or e.permission_denied) and bool(steps) and bool(self.conversation)
            if busy and not e.resume and not e.stuck_loop and not e.permission_denied:
                self.conversation = before      # the retry with another model continues the old conversation
            raise e
        return reply or lang.t("(no text in the answer)", "(vastauksessa ei tekstiä)")


def _ask_project_folder(self, project: str, path: str = "") -> str:
    from brain_claude_pro import _ask_project_folder as ask
    return ask(self, project, path)


def _claim_app(self, project_folder: str, app: str, task: str = "", force: bool = False) -> str:
    from brain_claude_pro import _claim_app as claim
    return claim(self, project_folder, app, task, force)


AntigravityBrain._ask_project_folder = _ask_project_folder
AntigravityBrain._claim_app = _claim_app
