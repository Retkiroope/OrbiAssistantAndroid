"""Claude Pro brain: answers through Claude Code (the `claude` command) signed in with your claude.ai
Pro/Max subscription, so it uses your plan's usage limits instead of API credits.

How it works: every message runs `claude -p` once (no window), continuing the same Claude Code session
(--session-id / --resume), so the conversation is remembered. Orbi's PC tools reach Claude Code through
orbi_mcp.py (a small local MCP server inside Orbi); Claude Code's own WebSearch / WebFetch do the web.
Claude Code's own tools are on too: file tools and the shell (Bash) - user's choice, 24 Nov ("fully open").
PROJECTS: Claude Pro can always work on your own projects when you ask (no switch): file tools
(Read/Edit/Write/Glob/Grep) and the shell (Bash): it can change your apps, run programs, tests and scripts. If it can't find a project it opens a folder
picker (ask_project_folder) and continues once you pick one. It always reads the project's HANDOFF.md first (Claude
in the Claude app is the main developer; Orbi must know what's done) and logs every change there; if a turn
changed files without a HANDOFF.md entry, Orbi adds one itself.
Each answer's rate-limit info (5-hour session and weekly use) is saved in usage.json for the usage window.
"""
import atexit
import json
import os
import shutil
import subprocess
import threading
import time
import uuid
from pathlib import Path

import edition
import orbi_mcp
import orbi_shell
import lang
import steps as step_text
from watch import Watch
import locks
import usage
from brain_smart import IDLE_RESET_SECONDS, build_system, tag

HERE = Path(__file__).parent
WORK = HERE / "claude_pro"          # Claude Code's working folder (its sessions are filed under it)
MAX_MINUTES = 30                    # default max time per job (Settings > AI work; user, 24 Nov: "set it to 30min")
MINUTE_CHOICES = (10, 15, 20, 30, 45, 60)


def job_seconds(cfg: dict | None) -> int:
    """Max seconds one Claude Pro / Antigravity job may take (cfg max_job_minutes, 5..120 min)."""
    try:
        m = int((cfg or {}).get("max_job_minutes", MAX_MINUTES))
    except (TypeError, ValueError):
        m = MAX_MINUTES
    return max(5, min(120, m)) * 60
NO_WINDOW = 0x08000000 if os.name == "nt" else 0   # CREATE_NO_WINDOW: no console flashes from pythonw

# Never let Claude Code fall back to API billing: without these it uses your claude.ai login.
BILLING_ENV = ("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "ANTHROPIC_BASE_URL", "CLAUDE_CODE_USE_BEDROCK",
               "CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY")

# shown in the model menu & usage window
PRO_MODELS = [("claude-opus-5-5", "Opus 5.5 (Claude Code)"),
              ("claude-sonnet-5-5", "Sonnet 5.5 (Claude Code)"),
              ("claude-haiku-5-5", "Haiku 5.5 (Claude Code)")]

WEB_TOOLS = {"WebSearch": "web_search", "WebFetch": "web_search"}
FILE_TOOLS = ("Read", "Edit", "Write", "Glob", "Grep")
SHELL_TOOLS = ("Bash",)   # shell fully on (user, 24 Nov)
from project_rules import (SHELL_LINE, PROJECT_PROMPT, ASK_FOLDER_DESC, ASK_FOLDER_SCHEMA,  # noqa: F401,E402
                           CLAIM_DESC, CLAIM_SCHEMA, _inside, _handoff_for, log_missing_handoff)



def find_claude(cfg: dict | None = None) -> str | None:
    """Path of the claude command, or None if Claude Code isn't installed."""
    custom = (cfg or {}).get("claude_code_path")
    if custom and Path(custom).exists():
        return custom
    found = shutil.which("claude")
    if found:
        return found
    home = Path.home()
    for p in (home / ".local" / "bin" / "claude.exe", home / ".claude" / "local" / "claude.exe",
              Path(os.environ.get("APPDATA", home)) / "npm" / "claude.cmd",
              home / ".local" / "bin" / "claude"):
        if p.exists():
            return str(p)
    return None


def _env() -> dict:
    env = dict(os.environ)
    for k in BILLING_ENV:
        env.pop(k, None)
    return env


def auth_status(cfg: dict | None = None) -> tuple[bool, str]:
    """Free check (no tokens): is Claude Code installed and signed in with a subscription?"""
    exe = find_claude(cfg)
    name = "Claude Pro"
    if not exe:
        return False, lang.t(f"{name}: Claude Code isn't installed on this PC",
                             f"{name}: Claude Codea ei ole asennettu tälle koneelle")
    try:
        r = subprocess.run([exe, "auth", "status", "--json"], capture_output=True, text=True, timeout=30,
                           env=_env(), creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
        info = json.loads(r.stdout or "{}")
    except Exception as e:
        return False, lang.t(f"{name}: couldn't run Claude Code ({type(e).__name__})",
                             f"{name}: Claude Codea ei saatu käynnistettyä ({type(e).__name__})")
    if not info.get("loggedIn"):
        return False, lang.t(f"{name}: Claude Code isn't signed in - open a terminal, run claude and log in with your claude.ai account",
                             f"{name}: Claude Code ei ole kirjautunut - avaa pääte, aja claude ja kirjaudu claude.ai-tililläsi")
    method = str(info.get("authMethod", "")).lower()
    if "key" in method and "oauth" not in method:
        return False, lang.t(f"{name}: Claude Code is signed in with an API key (credits) - run claude, /logout, then log in with your claude.ai account",
                             f"{name}: Claude Code on kirjautunut API-avaimella (krediitit) - aja claude, /logout ja kirjaudu claude.ai-tililläsi")
    plan = info.get("subscriptionType") or info.get("subscription") or ""
    plan = f" ({plan})" if plan else ""
    return True, lang.t(f"{name}: Claude Code signed in{plan}", f"{name}: Claude Code kirjautunut{plan}")


_flag_cache: dict = {}


def _supports(exe: str, flag: str) -> bool:
    """Does this Claude Code version know a flag? (checked once, from --help)"""
    if (exe, flag) not in _flag_cache:
        try:
            r = subprocess.run([exe, "--help"], capture_output=True, text=True, timeout=30, env=_env(),
                               creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
            _flag_cache[(exe, flag)] = flag in (r.stdout or "")
        except Exception:
            _flag_cache[(exe, flag)] = False
    return _flag_cache[(exe, flag)]


class ClaudeProError(RuntimeError):
    pass


def _extract_cmd_str(name: str, params: dict) -> str:
    if not isinstance(params, dict):
        return name
    cmd = params.get("command") or params.get("CommandLine") or params.get("Command")
    if cmd:
        return str(cmd).strip().splitlines()[0][:60]
    p = params.get("file_path") or params.get("path")
    if p:
        return f"{name} {Path(str(p)).name}"
    return name


class ClaudeProBrain:
    provider = "claude_pro"

    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.exe = find_claude(cfg)
        if not self.exe:
            raise FileNotFoundError("Claude Code (claude) is not installed")
        self.session_id = None      # Claude Code session holding this conversation
        self.started = False        # True once the session exists (then --resume)
        self._seed: list = []       # reopened old chat, given to the next new session as text
        self.last_used = time.time()
        self.on_tool = None
        self.on_usage = None
        self.on_text = None         # on_text(kind, text): the answer while it is being written ("delta" / "message")
        self.last_model = None
        self.seen_model = None      # model Claude Code really used (for "default")
        self.folders_added: list = []   # project folders the user picked during this answer
        self._current_proc: subprocess.Popen | None = None
        self._warm_proc: subprocess.Popen | None = None
        self._warm_key: tuple | None = None
        self._warm_err: list = []
        self._cancelled = False
        self.on_step_event = None
        WORK.mkdir(exist_ok=True)
        atexit.register(self.close)

    def _kill_proc(self, proc) -> None:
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

    def _close_warm(self) -> None:
        proc = getattr(self, "_warm_proc", None)
        self._warm_proc = None
        self._warm_key = None
        self._warm_err = []
        if proc is not None:
            try:
                if proc.stdin and not proc.stdin.closed:
                    proc.stdin.close()
            except Exception:
                pass
            self._kill_proc(proc)

    def close(self) -> None:
        """Terminate any warm persistent Claude Code worker cleanly (called on Orbi exit)."""
        self._close_warm()

    def stop(self) -> None:
        """Immediately abort current running process tree and prevent any retries."""
        orbi_shell.stop_all()             # commands Orbi runs for the AI (run_command)
        self._cancelled = True
        self._kill_proc(getattr(self, "_current_proc", None))
        self._close_warm()

    # Assistant.load_chat() sets .messages to plain user/assistant turns of an old chat
    @property
    def messages(self) -> list:
        return self._seed

    @messages.setter
    def messages(self, value: list) -> None:
        self._close_warm()
        self._seed = list(value or [])
        self.session_id, self.started = None, False

    def reset(self):
        self._close_warm()
        self._seed = []
        self.session_id, self.started = None, False

    @property
    def model(self) -> str:
        return self.cfg.get("claude_pro_model", "default")

    @property
    def handshake(self) -> bool:
        """This Claude Code can ask Orbi before a tool runs (--permission-prompt-tool + "manual" mode)."""
        return _supports(self.exe, "--permission-prompt-tool") and _supports(self.exe, '"manual"')

    def _prompt(self, text: str, spoken: bool) -> str:
        msg = tag(text, spoken)
        if self.started or not self._seed:
            return msg
        lines = [lang.t("(Earlier part of this conversation, reopened from the chat history:)",
                        "(Tämän keskustelun aiempi osa, avattu keskusteluhistoriasta:)")]
        for m in self._seed:
            who = "User" if m.get("role") == "user" else "Assistant"
            content = m.get("content")
            if not isinstance(content, str):
                content = " ".join(b.get("text", "") for b in content if isinstance(b, dict))
            lines.append(f"{who}: {content}")
        return "\n\n".join(lines) + "\n\n" + lang.t("(New message:)", "(Uusi viesti:)") + "\n" + msg

    def _command(self, model: str, effort: str, system_file: Path, mcp_file: Path, persistent: bool = False) -> list:
        tools = ["WebSearch", "WebFetch"] + list(FILE_TOOLS) + (list(SHELL_TOOLS) if edition.shell_on(self.cfg) else [])
        if self.handshake:
            # 26 Nov: Bash / Edit / Write are not pre-allowed: Claude Code asks Orbi first (orbi_shell.approve_action),
            # Orbi shows its popup if needed, and the tool runs only after "Allow". Reading stays free.
            allowed = [t_ for t_ in tools if t_ not in ("Bash", "Edit", "Write")]
            perm = ["--permission-mode", "manual",
                    "--permission-prompt-tool", f"mcp__{orbi_mcp.SERVER_NAME}__approve_action"]
        else:
            allowed, perm = tools, ["--permission-mode", "dontAsk"]
        cmd = [self.exe, "-p", "--output-format", "stream-json", "--verbose",
               *(["--input-format", "stream-json"] if persistent else []),
               "--system-prompt-file", str(system_file), "--system-prompt-snapshot", "off",
               "--mcp-config", str(mcp_file), "--strict-mcp-config",
               "--tools", ",".join(tools),
               "--allowedTools", ",".join([f"mcp__{orbi_mcp.SERVER_NAME}"] + allowed),
               *perm,
               "--setting-sources", "", "--disable-slash-commands",
               "--effort", effort]
        for folder in project_folders(self.cfg):
            cmd += ["--add-dir", str(folder)]
        if self.on_text and _supports(self.exe, "--include-partial-messages"):
            cmd += ["--include-partial-messages"]   # text arrives while Claude writes (Orbi speaks along)
        if model and model != "default":
            cmd += ["--model", model]
        cmd += ["--resume", self.session_id] if self.started else ["--session-id", self.session_id]
        return cmd

    def respond(self, text: str, spoken: bool = True) -> str:
        if time.time() - self.last_used > IDLE_RESET_SECONDS:
            self.reset()
        self.last_used = time.time()
        if not self.session_id:
            self.session_id = str(uuid.uuid4())
        self.request = text                 # the user's words, for Orbi's own HANDOFF entries
        try:
            for attempt in range(2):
                try:
                    reply = self._run(text, spoken)
                    break
                except ClaudeProError as e:
                    if getattr(e, "permission_denied", False) and attempt == 0:
                        denied_cmd = getattr(e, "denied_cmd", "") or "action"
                        text = (
                            f"(Orbi: The user did NOT give permission for: '{denied_cmd}'. "
                            f"This action was blocked. Skip it and proceed with any other remaining tasks "
                            f"in the user's request that can be accomplished without this action, or explain to the user.)"
                        )
                        continue
                    if getattr(e, "stuck_loop", False) and attempt == 0:
                        stuck_cmd = getattr(e, "stuck_cmd", "") or "repeated command"
                        text = (
                            f"(Orbi: The command '{stuck_cmd}' was repeated and is blocked. "
                            f"Do NOT call this exact command again. Skip it for now and continue with all other "
                            f"tasks or edits in the user's request that can be done without it. Use an alternative "
                            f"tool or approach if needed, and only revisit this step later if strictly required to finish.)"
                        )
                        continue
                    if not (self.started and "no conversation found" in str(e).lower()):
                        raise
                    self.session_id, self.started = str(uuid.uuid4()), False   # session file gone: start over
                    reply = self._run(text, spoken)
                    break
            for _ in range(2):   # a project folder was picked during the answer: continue now that it's open
                if not self.folders_added:
                    break
                added = ", ".join(self.folders_added)
                reply = self._run(f"(Orbi: the user picked the folder {added}; it is open to you now. "
                                  f"Read its HANDOFF.md (and ORBI_LOG.md if there is one) first; log your changes in "
                                  f"its ORBI_LOG.md (full entry) and HANDOFF.md (short pointer), creating them there if "
                                  f"missing. Then continue the user's request.)", spoken, raw=True)
            return reply
        finally:
            for f in ([] if edition.SIMPLE else project_folders(self.cfg)):     # this answer is finished: Orbi no longer works on any app
                try:
                    locks.release(f)
                except Exception as e:
                    print(f"  (couldn't release lock in {f}: {e})")

    def _finish_later(self, proc) -> None:
        """After the answer: let Claude Code exit by itself (it can take a few seconds), killed after 30 s.
        Before this, Orbi waited for that exit, so every answer was shown and spoken seconds late."""
        def reap():
            try:
                for _ in proc.stdout:       # keep reading so it never blocks on a full pipe
                    pass
                proc.wait(timeout=30)
            except Exception:
                pass
            if proc.poll() is None:
                proc.kill()
        self._closing = proc
        threading.Thread(target=reap, daemon=True, name="claude-exit").start()

    def _stream_event(self, e: dict) -> None:
        """Partial message from Claude Code: hand new answer text to Orbi's voice right away."""
        if not self.on_text:
            return
        try:
            if e.get("type") == "message_start":
                self.on_text("message", "")
            elif e.get("type") == "content_block_delta":
                d = e.get("delta") or {}
                if d.get("type") == "text_delta" and d.get("text"):
                    self.on_text("delta", d["text"])
        except Exception as ex:
            print(f"  (live text failed: {ex})")

    def _run(self, text: str, spoken: bool, raw: bool = False) -> str:
        old = getattr(self, "_closing", None)
        if old is not None and old.poll() is None:     # last answer's process still closing: let it save first
            try:
                old.wait(timeout=5)
            except Exception:
                pass
        effort = self.cfg.get("claude_effort", "low") if spoken else self.cfg.get("claude_effort_typed", "medium")
        label_model = self.model if self.model != "default" else (self.seen_model or "claude")
        system_file = WORK / "system_prompt.txt"
        folders = project_folders(self.cfg)
        held = [f"  - in {f}: " + locks.describe(l) + "\n" for f in folders for l in locks.active(f)
                if not locks.mine(l)]
        locked = ("- LOCKED RIGHT NOW (don't change these apps):\n" + "".join(held)) if held else ""
        self.folders_added = []
        if edition.SIMPLE:          # shared Orbi: Documents only, no projects, shell per Settings
            prompt = build_system(self.cfg, label_model) + edition.rules(self.cfg)
            orbi_mcp.EXTRA.pop("ask_project_folder", None)
            orbi_mcp.EXTRA.pop("claim_app", None)
            import folder_access
            folder_access.register_public_tools(self.cfg)
        else:
            prompt = build_system(self.cfg, label_model) + PROJECT_PROMPT.format(
                now=time.strftime("%Y-%m-%d %H:%M"), folders="\n".join(f"  - {f}" for f in folders) or "  (none yet)",
                locked=locked)
            orbi_mcp.EXTRA["ask_project_folder"] = (self._ask_project_folder, ASK_FOLDER_DESC, ASK_FOLDER_SCHEMA)
            orbi_mcp.EXTRA["claim_app"] = (self._claim_app, CLAIM_DESC, CLAIM_SCHEMA)
        system_file.write_text(prompt, encoding="utf-8")
        mcp_file = WORK / "mcp_config.json"     # holds a per-start password for the local tool server
        mcp_file.write_text(json.dumps(orbi_mcp.start(always_load=bool(self.cfg.get("mcp_always_load", True)))),
                            encoding="utf-8")
        orbi_mcp.on_tool = self.on_tool
        watch = Watch(folders + [WORK], "Claude Pro", getattr(self, "on_warn", None),
                      getattr(self, "on_confirm", None), self.cfg)   # checks permissions on crucial actions
        handshake = self.handshake
        orbi_mcp.EXTRA.pop("run_command", None)         # Claude has its own Bash (asked through approve_action)
        if handshake:
            orbi_mcp.EXTRA["approve_action"] = (orbi_shell.approve_action, orbi_shell.APPROVE_DESC,
                                                orbi_shell.APPROVE_SCHEMA)
        orbi_shell.WATCH = watch

        persistent = bool(self.cfg.get("warm_cli", True)) and _supports(self.exe, "--input-format")
        warm_key = (self.model, effort, tuple(str(f) for f in folders), handshake,
                    edition.shell_on(self.cfg), bool(self.on_text), self.session_id)
        reused = (persistent and self._warm_proc is not None and self._warm_proc.poll() is None
                  and self._warm_key == warm_key)
        if reused:
            proc = self._warm_proc
            err_lines = self._warm_err
        else:
            self._close_warm()
            proc = subprocess.Popen(self._command(self.model, effort, system_file, mcp_file, persistent=persistent),
                                    cwd=str(WORK),
                                    stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                    env=_env(), creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
            err_lines = []
            threading.Thread(target=lambda p=proc, el=err_lines: el.extend(p.stderr), daemon=True).start()
            if persistent:
                self._warm_proc, self._warm_key, self._warm_err = proc, warm_key, err_lines
        self._current_proc = proc
        self._cancelled = False
        killer = threading.Timer(job_seconds(self.cfg), proc.kill)
        changed: list = []                  # files Claude edited / wrote this turn
        killer.start()
        result, model = None, None
        repeat_call = {"sig": None, "count": 0}
        user_msg = text if raw else self._prompt(text, spoken)
        try:
            if persistent:
                payload = json.dumps({"type": "user", "message": {"role": "user", "content": user_msg}},
                                     ensure_ascii=False) + "\n"
                try:
                    proc.stdin.write(payload)
                    proc.stdin.flush()
                except OSError:
                    # Stale warm worker exited between turns: respawn cleanly once
                    self._close_warm()
                    proc = subprocess.Popen(self._command(self.model, effort, system_file, mcp_file, persistent=True),
                                            cwd=str(WORK),
                                            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                            env=_env(), creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
                    err_lines = []
                    threading.Thread(target=lambda p=proc, el=err_lines: el.extend(p.stderr), daemon=True).start()
                    self._warm_proc, self._warm_key, self._warm_err = proc, warm_key, err_lines
                    self._current_proc = proc
                    proc.stdin.write(payload)
                    proc.stdin.flush()
            else:
                proc.stdin.write(user_msg)
                proc.stdin.close()
            for line in proc.stdout:
                try:
                    ev = json.loads(line)
                except ValueError:
                    continue
                kind = ev.get("type")
                if kind == "system" and ev.get("subtype") == "init":
                    model = ev.get("model") or model
                    self.started = True             # session exists now: next message resumes it
                elif kind == "assistant":
                    msg = ev.get("message") or {}
                    model = msg.get("model") or model
                    for block in msg.get("content") or []:
                        if block.get("type") != "tool_use":
                            continue
                        name = block.get("name")
                        args = block.get("input") or {}
                        sig = (str(name), json.dumps(args, sort_keys=True))
                        if sig == repeat_call["sig"]:
                            repeat_call["count"] += 1
                        else:
                            repeat_call["sig"] = sig
                            repeat_call["count"] = 1
                        if repeat_call["count"] >= 3:
                            short_cmd = _extract_cmd_str(name, args)
                            if getattr(self, "on_step_event", None):
                                self.on_step_event({"type": "skipped", "name": name, "desc": f"{step_text.describe(name, args) or name}", "cmd": short_cmd})
                            if getattr(self, "on_step", None):
                                self.on_step(lang.t("Command repeated, skipping to continue remaining tasks…",
                                                    "Komento toistui, ohitetaan ja jatketaan muita tehtäviä…"))
                            proc.kill()
                            e = ClaudeProError(f"Command '{short_cmd}' repeated 3 times and was skipped")
                            e.stuck_loop = True
                            e.stuck_cmd = short_cmd
                            raise e
                        allowed = True
                        if name in SHELL_TOOLS:
                            allowed = watch.command(str(args.get("command", "")), ask=not handshake)
                        elif name in FILE_TOOLS:
                            allowed = watch.path(str(args.get("file_path") or args.get("path") or ""),
                                                 name in ("Edit", "Write"), ask=not handshake)
                        if not allowed:
                            short_cmd = _extract_cmd_str(name, args)
                            if getattr(self, "on_step_event", None):
                                self.on_step_event({"type": "skipped", "name": name, "desc": f"{step_text.describe(name, args) or name}", "cmd": short_cmd})
                            if getattr(self, "on_step", None):
                                self.on_step(lang.t("Action blocked by user, continuing with remaining tasks…",
                                                    "Käyttäjä esti toiminnon, jatketaan muita tehtäviä…"))
                            proc.kill()
                            e = ClaudeProError(f"Action '{short_cmd}' was blocked by user")
                            e.permission_denied = True
                            e.denied_cmd = short_cmd
                            raise e
                        if name in ("Edit", "Write"):
                            path = (block.get("input") or {}).get("file_path", "")
                            if path and path not in changed:
                                changed.append(path)
                        step = step_text.describe(name, args)
                        live_desc = step or step_text.describe_step(name, args)
                        if live_desc and getattr(self, "on_step", None):
                            self.on_step(live_desc)      # the real step in the status line (user, 24 Nov)
                        if live_desc and getattr(self, "on_step_event", None):
                            self.on_step_event({"type": "start", "name": name, "desc": live_desc, "cmd": _extract_cmd_str(name, args), "time": time.time()})
                        elif self.on_tool and (name in WEB_TOOLS or name in FILE_TOOLS):
                            self.on_tool(WEB_TOOLS.get(name) or ("edit_file" if name in ("Edit", "Write") else "read_file"))
                elif kind == "stream_event":
                    self._stream_event(ev.get("event") or {})
                elif kind == "rate_limit_event":
                    usage.record_pro_limits(ev.get("rate_limit_info") or {})
                elif kind == "result":
                    result = ev
                    if getattr(self, "on_step_event", None):
                        self.on_step_event({"type": "done", "name": "", "desc": "Completed", "duration": 0.0})
                    break                   # answer is ready: don't wait for Claude Code to shut down
            if result is None:
                proc.wait(timeout=10)
        finally:
            timed_out = not killer.is_alive() and proc.returncode not in (0, None)
            killer.cancel()
            keep_warm = (persistent and result is not None and not self._cancelled
                         and not self.folders_added and proc.poll() is None)
            if keep_warm:
                pass                        # keep Claude Code warm for instant next turn (~1s instead of ~5s)
            elif not persistent and result is not None and proc.poll() is None:
                self._finish_later(proc)    # Claude Code closes its tool server + saves in the background
            else:
                if persistent:
                    self._close_warm()
                elif proc.poll() is None:
                    proc.kill()
            self._current_proc = None

        if result is None:
            tail = " ".join("".join(err_lines).split())[-300:]
            if timed_out:
                raise TimeoutError("Claude Code timed out")
            raise ClaudeProError(tail or f"Claude Code stopped (exit code {proc.returncode})")
        if model:
            self.seen_model = model
        self.last_model = "pro:" + (model or label_model)
        try:
            usage.record_pro(model or label_model, result.get("usage") or {})
            if self.on_usage:
                self.on_usage()
        except Exception as e:
            print(f"  (usage tracking failed: {e})")
        reply = str(result.get("result") or "").strip()
        if changed and not edition.SIMPLE:
            try:
                log_missing_handoff(folders + [Path(f) for f in self.folders_added], changed,
                                    getattr(self, "request", text), reply)
            except Exception as e:
                print(f"  (HANDOFF auto-log failed: {e})")
        if result.get("is_error"):
            raise ClaudeProError(reply or str(result.get("subtype", "error")))
        return reply or lang.t("(no text in the answer)", "(vastauksessa ei tekstiä)")




def project_folders(cfg: dict) -> list:
    """Folders Claude Pro may work in: "project_folders" in config.json (default: the AHK folder(s)).
    Free / Plus: only the user's Documents folder."""
    if edition.SIMPLE:
        return edition.trusted_folders(cfg)
    if "project_folders" not in cfg:
        cfg["project_folders"] = list(cfg.get("ahk_folders") or [str(HERE.parent)])
    import folder_access                    # + folders the user allowed once this session
    out = [Path(f) for f in cfg["project_folders"] if Path(f).is_dir()]
    return out + [f for f in folder_access.session_folders() if str(f).lower() not in {str(o).lower() for o in out}]


pick_folder = None      # set by the window: pick_folder(title) -> path or "" (dialog runs on the UI thread)


def add_project_folder(cfg: dict, path: str) -> bool:
    import core
    p = str(Path(path).resolve())
    if not Path(p).is_dir():
        return False
    folders = cfg.setdefault("project_folders", [])
    if p not in folders:
        folders.append(p)
        core.save_config(cfg)
    return True


def _ask_project_folder(self, project: str, path: str = "") -> str:
    import skills
    if path and Path(path).is_dir():
        if not skills.confirm(lang.t(f"Let Claude work on {project} in {path}?",
                                     f"Saako Claude työskennellä projektissa {project} kansiossa {path}?")):
            return "The user said no. Don't open that folder."
        chosen = path
    else:
        if not pick_folder:
            return "Orbi can't show a folder picker right now. Ask the user to type the folder path."
        chosen = pick_folder(lang.t(f"Where is {project}? Pick its folder", f"Missä {project} on? Valitse sen kansio"))
        if not chosen:
            return "The user cancelled the folder picker. Ask them where the project is, or stop."
    if not add_project_folder(self.cfg, chosen):
        return f"{chosen} isn't a folder."
    self.folders_added.append(str(Path(chosen).resolve()))
    return (f"The user picked {chosen}; it's saved as a project folder. End this answer now with one short "
            f"sentence; Orbi continues the request right away with that folder open.")


ClaudeProBrain._ask_project_folder = _ask_project_folder


def _claim_app(self, project_folder: str, app: str, task: str = "", force: bool = False) -> str:
    root = next((f for f in project_folders(self.cfg) if _inside(Path(project_folder), f) and _inside(f, Path(project_folder))), None)
    if root is None:
        return f"{project_folder} is not one of the project folders."
    app = "." if app.strip() in ("", ".", "/") else app
    other = locks.holder(root, app)
    if other and not force:
        return ("NOT CLAIMED. " + locks.describe(other) + ". Don't change this app; tell the user what Claude is "
                "doing and that they can finish or stop it in the Claude app first (or tell you to ignore the lock).")
    if other and force:
        print(f"  (user overrode lock: {locks.describe(other)})")
        kept = [l for l in locks.active(root) if l is not other and l != other]
        locks._write(root, kept)
    locks.claim(root, app, task or str(getattr(self, "request", ""))[:60] or "work")
    return f"OK, {app} is yours until this answer ends."


ClaudeProBrain._claim_app = _claim_app
