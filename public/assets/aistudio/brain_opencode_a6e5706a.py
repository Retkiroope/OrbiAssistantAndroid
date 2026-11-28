"""OpenCode brain: answers through the OpenCode CLI (`opencode`), with free usage models
(e.g. DeepSeek V4.1 Flash Free, GLM 5.3 Flash Free, Mimo V2.6 Flash Free).
Works like Antigravity & Claude Pro:
- runs `opencode run "<prompt>" --format json` (no window, headless);
- supports session continuity (--session <id>);
- loop detection and watchdog protection;
- completely free (zero API credits used).
"""
import atexit
import hashlib
import json
import os
import re
import shutil
import socket
import subprocess
import threading
import time
import urllib.error
import urllib.request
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

HERE = Path(__file__).parent
WORK = HERE / "opencode"            # OpenCode working folder
STALL = 180                         # seconds with NO event at all before the model counts as "never answered"
SILENT_WORK = 600                   # after the first event: OpenCode sends nothing while the model writes a big file
                                    # (25 Nov: 166+ s of silence on "make a golf game"), so allow 10 min
STEP_TIMEOUT = 600                  # one tool step (e.g. writing a big file) before it counts as hung
# All three are still capped by Settings > Max time per job.


def stop_text(verdict: str, limit: float) -> str:
    """Why the watchdog stopped OpenCode, in words the user can act on (never "timed out" / "connect":
    core.error_reason would turn those into "can't be reached")."""
    if verdict == "limit":
        return lang.t(f"OpenCode stopped: the job reached the max time per job ({round(limit / 60)} min, Settings). "
                      "Make the max time longer, or split the job into smaller parts",
                      f"OpenCode pysäytettiin: työ ylitti työn enimmäisajan ({round(limit / 60)} min, Asetukset). "
                      "Pidennä aikaa tai jaa työ pienempiin osiin")
    mins = round((STEP_TIMEOUT if verdict == "step" else SILENT_WORK) / 60)
    return lang.t(f"OpenCode stopped: no progress for {mins} min (the job may be too big; try again or split it)",
                  f"OpenCode pysäytettiin: ei edistystä {mins} minuuttiin (työ voi olla liian iso; yritä uudelleen "
                  "tai jaa se osiin)")


def watch_verdict(state: dict, now: float, began: float, limit: float):
    """What the watchdog should do now: None (keep going), "silent" (never answered), "limit" (max job time),
    "stalled" (no progress for SILENT_WORK s) or "step" (one step ran over STEP_TIMEOUT s)."""
    if now - began > limit:
        return "limit"
    if not state["progress"]:
        return "silent" if now - began > STALL else None
    if now - state["last_event"] > SILENT_WORK:
        return "stalled"
    if state.get("step") and now - state.get("step_at", 0) > STEP_TIMEOUT:
        return "step"
    return None
NO_WINDOW = 0x08000000 if os.name == "nt" else 0

MODELS = [
    ("opencode/deepseek-v4.1-flash-free", "DeepSeek V4.1 Flash (OpenCode Free)", "Fast, highly capable reasoning model, completely free."),
    ("opencode/nemotron-3.5-lightning-free", "Nemotron 3.5 Lightning (OpenCode Free)", "Fast NVIDIA Nemotron model, completely free."),
    ("opencode/nemotron-3.5-super-vl-free", "Nemotron 3.5 Super (OpenCode Free)", "Strong NVIDIA flagship Nemotron 3.5 Super model, completely free."),
    ("opencode/mimo-v2.6-flash-free", "Mimo V2.6 Flash (OpenCode Free)", "Balanced reasoning and coding model, free."),
    ("opencode/hy4-flash-free", "HY4 Flash (OpenCode Free)", "Fast multilingual & coding model, completely free."),
    ("opencode/big-pickle", "Big Pickle (OpenCode Free)", "OpenCode's flagship free coding agent model."),
]
DEFAULT_MODEL = "opencode/deepseek-v4.1-flash-free"

FALLBACK = {
    "opencode/deepseek-v4.1-flash-free": ["opencode/nemotron-3.5-lightning-free", "opencode/mimo-v2.6-flash-free"],
    "opencode/nemotron-3.5-lightning-free": ["opencode/deepseek-v4.1-flash-free", "opencode/mimo-v2.6-flash-free"],
    "opencode/nemotron-3.5-super-vl-free": ["opencode/deepseek-v4.1-flash-free", "opencode/nemotron-3.5-lightning-free"],
    "opencode/mimo-v2.6-flash-free": ["opencode/nemotron-3.5-lightning-free", "opencode/deepseek-v4.1-flash-free"],
    "opencode/hy4-flash-free": ["opencode/deepseek-v4.1-flash-free", "opencode/nemotron-3.5-lightning-free"],
    "opencode/big-pickle": ["opencode/deepseek-v4.1-flash-free", "opencode/nemotron-3.5-lightning-free"],
}

_FATAL_ERR_RE = re.compile(
    r"(free usage limit|usage limit reached|model not found|incorrect api key|unauthorized|quota exceeded|rate limit)",
    re.IGNORECASE,
)


def _extract_fatal_error(line: str) -> str | None:
    """Detect fatal OpenCode stderr errors (like Free usage limit reached) so we fail fast instead of hanging."""
    if not _FATAL_ERR_RE.search(line):
        return None
    m = re.search(r'error\.error="([^"]+)"', line)
    if m:
        return m.group(1)
    return line.strip()[:200]


class OpenCodeError(RuntimeError):
    pass


def find_opencode(cfg: dict | None = None) -> str | None:
    custom = (cfg or {}).get("opencode_path")
    if custom and Path(custom).exists():
        return custom
    cmd_name = "opencode.cmd" if os.name == "nt" else "opencode"
    found = shutil.which(cmd_name) or shutil.which("opencode")
    if found:
        return found
    appdata = os.environ.get("APPDATA", "")
    if appdata:
        p = Path(appdata) / "npm" / "opencode.cmd"
        if p.exists():
            return str(p)
    return None


# Shared Orbi with shell off: OpenCode's own shell is denied (same as the other AIs there). OpenCode reads extra config from this env var.
NO_SHELL = {"permission": {"bash": "deny"}}


def folder_permission(folders) -> dict:
    """OpenCode's own hard block for folders (user, 25 Nov: OpenCode read the Desktop although it isn't trusted):
    every folder outside the trusted ones is denied ("external_directory"); the AI must call
    request_folder_access (folder_access.py), and after the user allows it the next run has it here.
    Tested on OpenCode 1.19.6: {"*": "deny", "C:/dir/*": "allow"} blocks other folders, allows dir."""
    rules = {"*": "deny"}
    for f in list(folders) + [WORK]:
        p = str(f).replace("\\", "/").rstrip("/")
        rules[p] = "allow"
        rules[p + "/*"] = "allow"
    return {"external_directory": rules}


def run_env(model: str = "", extra: dict | None = None) -> dict:
    """OpenCode's environment. No *_API_KEY variables: if the model ever failed to resolve, OpenCode fell back to its
    default (OpenAI) with the PC's OPENAI_API_KEY (24 Nov: "OpenCode's API key was rejected"). Orbi's OpenCode only
    uses the free models, so it never gets a paid key. The chosen model is also OpenCode's default.
    extra: more OpenCode config (Orbi's rules file + its PC tools as an MCP server)."""
    env = {k: v for k, v in os.environ.items() if not k.upper().endswith("_API_KEY")}
    # 26 Nov: OpenCode's own bash only when Settings says "Always allow (don't ask)" (orbi_shell.mode "native");
    # otherwise it's off and OpenCode uses Orbi's run_command, which asks the user BEFORE the command runs
    cfg = {} if orbi_shell.mode() == "native" else json.loads(json.dumps(NO_SHELL))
    for k, v in (extra or {}).items():
        if k == "permission" and isinstance(v, dict):           # merge: keep bash=deny next to external_directory
            cfg.setdefault("permission", {}).update(v)
        else:
            cfg[k] = v
    # Headless Orbi has no OpenCode terminal TUI to answer the blocking `question` tool:
    # deny it so models ask questions directly in normal chat text instead of hanging forever.
    cfg.setdefault("permission", {})["question"] = "deny"
    if model:
        cfg["model"] = model
    if cfg:
        env["OPENCODE_CONFIG_CONTENT"] = json.dumps(cfg)
    return env


def native_exe(found: str) -> str:
    """npm's opencode.cmd runs through cmd.exe, which cuts the arguments at the first line break (24 Nov: a multi-line
    prompt lost --model). Use the real opencode.exe inside the npm package when it's there."""
    p = Path(found)
    if p.suffix.lower() not in (".cmd", ".bat"):
        return found
    base = p.parent / "node_modules" / "opencode-ai"
    for c in [base / "bin" / "opencode.exe", *sorted(base.glob("node_modules/*/bin/opencode.exe")),
              *sorted((p.parent / "node_modules").glob("opencode-windows-*/bin/opencode.exe"))]:
        if c.is_file():
            return str(c)
    return found


def safe_prompt(prompt: str, exe: str) -> str:
    """Through a .cmd file the prompt must be one line without % or " (cmd.exe would cut or change it)."""
    if Path(exe).suffix.lower() in (".cmd", ".bat"):
        prompt = " ".join(prompt.split()).replace("%", " percent").replace('"', "'")
    return (" " + prompt) if prompt.startswith("-") else prompt      # never read as an option


def auth_status(cfg: dict | None = None) -> tuple[bool, str]:
    if not find_opencode(cfg):
        return False, lang.t("OpenCode isn't installed", "OpenCode ei ole asennettu")
    return True, lang.t("OpenCode: installed", "OpenCode: asennettu")


RULES_FILE = WORK / "orbi_rules.md"       # Orbi's system prompt, given to OpenCode as an "instructions" file
TOOLS_LINE = ("\n\nTOOLS: Orbi's PC tools are the ones named orbi_* (for example orbi_open_app, "
              "orbi_set_volume). When the user asks you to do something on the PC, CALL the matching tool; "
              "never just say you did it or explain how to do it. "
              "NEVER call the built-in `question` tool (Orbi has no terminal prompt for it): if you need to "
              "ask the user a question or confirm a choice, write the question directly in your chat reply.")
SHELL_LINE_OC = ("\n\nSHELL: your shell is orbi_run_command (PowerShell). OpenCode's own bash is switched off. Orbi may "
                 "ask the user first (outside the trusted folders or crucial actions); if you get DENIED, don't retry "
                 "it another way: continue with the rest or tell the user.")


def orbi_config(cfg: dict, model: str) -> dict:
    """25 Nov: OpenCode got no Orbi rules and no Orbi PC tools, so models (Nemotron...) only talked.
    Now: the shared Orbi system prompt as an instructions file + orbi_mcp as a remote MCP server."""
    prompt = build_system(cfg, "opencode:" + model, vision=False) + TOOLS_LINE
    if edition.SIMPLE:
        prompt += edition.rules()
    if orbi_shell.mode(cfg) == "orbi":
        prompt += SHELL_LINE_OC
    WORK.mkdir(parents=True, exist_ok=True)
    RULES_FILE.write_text(prompt, encoding="utf-8")
    server = orbi_mcp.start()["mcpServers"][orbi_mcp.SERVER_NAME]
    return {"instructions": [str(RULES_FILE)],
            "mcp": {orbi_mcp.SERVER_NAME: {"type": "remote", "url": server["url"],
                                             "headers": server.get("headers", {}), "enabled": True,
                                             "timeout": 600000}}}     # run_command may wait for the user / a long job


jarvis_config = orbi_config     # old name (before the 28 Nov rename)


def tool_call(part: dict) -> tuple[str, dict]:
    """(name, input) of a tool event. OpenCode 1.19 sends part.tool + part.state.input (not tool_name/parameters),
    so before 25 Nov Orbi saw every OpenCode tool as nameless: no Live Steps, no safety Watch, no loop check."""
    state = part.get("state") if isinstance(part.get("state"), dict) else {}
    name = str(part.get("tool") or part.get("tool_name") or part.get("name") or "")
    params = state.get("input") or part.get("parameters") or part.get("input") or {}
    if not isinstance(params, dict):
        params = {}
    if "filePath" in params and "path" not in params:
        params = {**params, "path": params["filePath"]}
    return name, params


def _extract_cmd_str(name: str, params: dict) -> str:
    if not isinstance(params, dict):
        return name
    cmd = params.get("command") or params.get("CommandLine") or params.get("Command")
    if cmd:
        return str(cmd).strip().splitlines()[0][:60]
    p = params.get("file_path") or params.get("path") or params.get("target_file")
    if p:
        return f"{name} {Path(str(p)).name}"
    return name


def _format_question_payload(data: dict) -> str:
    """Extract readable Markdown question text from OpenCode's `question` tool / `question.asked` event."""
    if not isinstance(data, dict):
        return ""
    blocks = []
    qs = data.get("questions")
    if isinstance(qs, list) and qs:
        for item in qs:
            if not isinstance(item, dict):
                continue
            hdr = str(item.get("header") or "").strip()
            qtxt = str(item.get("question") or item.get("prompt") or item.get("text") or "").strip()
            lines_out = []
            if hdr and hdr.lower() not in qtxt.lower():
                lines_out.append(f"**{hdr}**")
            if qtxt:
                lines_out.append(qtxt)
            opts = item.get("options")
            if isinstance(opts, list) and opts:
                for opt in opts:
                    if isinstance(opt, dict):
                        lbl = str(opt.get("label") or opt.get("value") or "").strip()
                        desc = str(opt.get("description") or "").strip()
                        if lbl:
                            lines_out.append(f"- **{lbl}**" + (f" — {desc}" if desc else ""))
                    elif str(opt).strip():
                        lines_out.append(f"- {str(opt).strip()}")
            if lines_out:
                blocks.append("\n".join(lines_out))
    if not blocks:
        direct = str(data.get("question") or data.get("prompt") or data.get("message") or "").strip()
        if direct:
            blocks.append(direct)
    return "\n\n".join(blocks).strip()


class OpenCodeBrain:
    def __init__(self, cfg: dict | None = None):
        self.cfg = cfg or {}
        self.session_id: str | None = None
        self.last_used = 0.0
        self.last_model = "opencode:" + DEFAULT_MODEL
        self.on_tool = None
        self.on_step = None
        self.on_text = None
        self.on_usage = None
        self.on_warn = None
        self.on_step_event = None
        self._current_proc: subprocess.Popen | None = None
        self._srv_proc: subprocess.Popen | None = None
        self._srv_port: int | None = None
        self._srv_key: tuple | None = None
        self._cancelled = False
        self._seed_history: list[dict] = []
        WORK.mkdir(exist_ok=True)
        atexit.register(self.close)

    def current_model(self) -> str:
        m = self.cfg.get("opencode_model")
        return m if m in [x[0] for x in MODELS] else DEFAULT_MODEL

    def reset(self):
        self.session_id = None
        self.last_used = 0.0
        self._seed_history = []
        self._last_shell_mode = None

    def _close_server(self) -> None:
        proc = getattr(self, "_srv_proc", None)
        self._srv_proc = None
        self._srv_port = None
        self._srv_key = None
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

    def close(self) -> None:
        """Stop the warm background opencode serve process (called on Orbi exit)."""
        self._close_server()

    def _abort_server_session(self) -> None:
        if self._srv_port and self.session_id:
            try:
                req = urllib.request.Request(
                    f"http://127.0.0.1:{self._srv_port}/session/{self.session_id}/abort",
                    data=b"{}", headers={"Content-Type": "application/json"}, method="POST",
                )
                urllib.request.urlopen(req, timeout=2).close()
            except Exception:
                pass

    def stop(self):
        """Immediately abort current running process tree or warm server turn."""
        orbi_shell.stop_all()             # commands Orbi runs for the AI (run_command)
        self._cancelled = True
        self._abort_server_session()
        proc = self._current_proc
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

    def _ensure_server(self, model: str, folders: list[Path], extra: dict) -> str | None:
        """Keep one headless `opencode serve` warm in the background (~1s turns instead of ~7s cold starts).
        Returns 'http://127.0.0.1:<port>' if ready, else None to fall back to `opencode run`."""
        if not self.cfg.get("warm_cli", True):
            return None
        found = find_opencode(self.cfg)
        if not found:
            return None
        exe = native_exe(found)
        try:
            rules_sig = hashlib.md5(RULES_FILE.read_bytes()).hexdigest() if RULES_FILE.exists() else ""
        except OSError:
            rules_sig = ""
        key = (tuple(str(f) for f in folders), orbi_shell.mode(self.cfg), bool(edition.SIMPLE), rules_sig)
        if self._srv_proc is not None and self._srv_proc.poll() is None and self._srv_key == key and self._srv_port:
            try:
                with socket.create_connection(("127.0.0.1", self._srv_port), timeout=0.2):
                    return f"http://127.0.0.1:{self._srv_port}"
            except OSError:
                pass
        self._close_server()
        try:
            with socket.socket() as s:
                s.bind(("127.0.0.1", 0))
                port = s.getsockname()[1]
            cwd = str(folders[0]) if folders and Path(folders[0]).is_dir() else str(WORK)
            proc = subprocess.Popen(
                [exe, "serve", "--hostname", "127.0.0.1", "--port", str(port), "--log-level", "ERROR"],
                cwd=cwd, env=run_env(model, extra),
                stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                creationflags=NO_WINDOW,
            )
            if not isinstance(getattr(proc, "pid", None), int):
                return None
            for _ in range(120):        # up to 6 s for first boot (normally ~0.8 s)
                if proc.poll() is not None or self._cancelled:
                    break
                try:
                    with socket.create_connection(("127.0.0.1", port), timeout=0.15):
                        self._srv_proc, self._srv_port, self._srv_key = proc, port, key
                        return f"http://127.0.0.1:{port}"
                except OSError:
                    time.sleep(0.05)
            self._srv_proc = proc
            self._close_server()
        except Exception:
            self._close_server()
        return None

    def _run_via_server(self, url: str, full_prompt: str, model: str, watch: Watch) -> str:
        """Send a prompt to the warm `opencode serve` HTTP API with live SSE step + text streaming."""
        from brain_claude_pro import job_seconds
        limit = job_seconds(self.cfg)
        if not self.session_id:
            req = urllib.request.Request(f"{url}/session", data=b"{}",
                                         headers={"Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(req, timeout=15) as resp:
                ses = json.loads(resp.read().decode("utf-8", errors="replace"))
            self.session_id = ses.get("id")
        sid = self.session_id
        if not sid:
            raise OpenCodeError("OpenCode server did not return a session id")

        state = {
            "progress": False, "stalled": False, "step": None, "step_at": 0.0,
            "last_event": time.time(), "stuck_loop": False, "fatal_err": None,
            "permission_denied": False, "denied_cmd": "", "stuck_cmd": "",
            "asked_question": "",
        }
        repeat_call = {"sig": None, "count": 0}
        seen_tools: set = set()
        seen_text_len: dict[str, int] = {}
        stop_sse = threading.Event()
        sse_resp_holder: list = []

        def sse_loop():
            try:
                req_ev = urllib.request.Request(f"{url}/event", headers={"Accept": "text/event-stream"})
                resp_ev = urllib.request.urlopen(req_ev, timeout=limit + 30)
                sse_resp_holder.append(resp_ev)
                for raw_line in resp_ev:
                    if stop_sse.is_set() or self._cancelled:
                        break
                    ln = raw_line.decode("utf-8", errors="replace").strip()
                    if not ln.startswith("data:"):
                        continue
                    try:
                        ev = json.loads(ln[5:].strip())
                    except ValueError:
                        continue
                    props = ev.get("properties") or {}
                    if props.get("sessionID") and props.get("sessionID") != sid:
                        continue
                    etype = ev.get("type") or ""
                    state["progress"] = True
                    state["last_event"] = time.time()
                    if etype == "session.error":
                        err_txt = json.dumps(props.get("error") or props)
                        fatal = _extract_fatal_error(err_txt) or err_txt[:200]
                        state["fatal_err"] = fatal
                        continue
                    if etype == "question.asked":
                        q_md = _format_question_payload(props)
                        if q_md:
                            state["asked_question"] = q_md
                        req_id = props.get("id") or props.get("requestID")
                        if req_id:
                            try:
                                r_rej = urllib.request.Request(
                                    f"{url}/question/{req_id}/reject",
                                    data=b"{}", headers={"Content-Type": "application/json"}, method="POST",
                                )
                                urllib.request.urlopen(r_rej, timeout=3).close()
                            except Exception:
                                self._abort_server_session()
                        else:
                            self._abort_server_session()
                        continue
                    if etype != "message.part.updated":
                        continue
                    part = props.get("part") or {}
                    if part.get("sessionID") and part.get("sessionID") != sid:
                        continue
                    ptype = part.get("type")
                    pid = part.get("id") or ""
                    if ptype == "text":
                        # Stream assistant deltas live for voice (ignore user's own prompt text)
                        delta = props.get("delta")
                        full_t = part.get("text") or ""
                        if full_t == full_prompt:
                            continue
                        if delta and self.on_text:
                            self.on_text("delta", str(delta))
                            seen_text_len[pid] = len(full_t)
                        elif self.on_text and len(full_t) > seen_text_len.get(pid, 0):
                            prev = seen_text_len.get(pid, 0)
                            self.on_text("delta", full_t[prev:])
                            seen_text_len[pid] = len(full_t)
                    elif ptype in ("tool", "tool_use", "tool_call"):
                        st = part.get("state") if isinstance(part.get("state"), dict) else {}
                        status = st.get("status")
                        if pid and pid not in seen_tools and st.get("input"):
                            seen_tools.add(pid)
                            t_name, t_params = tool_call(part)
                            if t_name.lower() in ("question", "ask_user", "askuserquestion"):
                                q_md = _format_question_payload(t_params)
                                if q_md:
                                    state["asked_question"] = q_md
                                def _abort_if_stuck():
                                    time.sleep(1.5)
                                    if not stop_sse.is_set() and not self._cancelled:
                                        self._abort_server_session()
                                threading.Thread(target=_abort_if_stuck, daemon=True).start()
                                continue
                            allowed = True
                            if t_name.startswith(orbi_mcp.SERVER_NAME + "_"):
                                pass
                            elif any(s in t_name.lower() for s in ("run", "bash", "shell", "cmd", "exec")):
                                cmd_s = t_params.get("command") or t_params.get("CommandLine") or ""
                                allowed = watch.command(str(cmd_s)) and watch.workdir(str(t_params.get("workdir") or ""))
                            elif any(s in t_name.lower() for s in ("write", "edit", "create", "save")):
                                path = t_params.get("path") or t_params.get("file_path") or ""
                                allowed = watch.path(str(path), True)
                            elif any(s in t_name.lower() for s in ("read", "view", "list")):
                                path = t_params.get("path") or t_params.get("file_path") or ""
                                allowed = watch.path(str(path), False)
                            if not allowed:
                                state["permission_denied"] = True
                                state["denied_cmd"] = _extract_cmd_str(t_name, t_params)
                                if getattr(self, "on_step_event", None):
                                    self.on_step_event({"type": "skipped", "name": t_name,
                                                        "desc": step_text.describe(t_name, t_params) or t_name,
                                                        "cmd": state["denied_cmd"]})
                                self._abort_server_session()
                                break
                            sig = (t_name, json.dumps(t_params, sort_keys=True))
                            repeat_call["count"] = repeat_call["count"] + 1 if sig == repeat_call["sig"] else 1
                            repeat_call["sig"] = sig
                            if repeat_call["count"] >= 3:
                                state["stuck_loop"] = True
                                state["stuck_cmd"] = _extract_cmd_str(t_name, t_params)
                                self._abort_server_session()
                                break
                            live_desc = step_text.describe(t_name, t_params) or step_text.describe_step(t_name, t_params)
                            if live_desc and getattr(self, "on_step", None):
                                self.on_step(live_desc)
                                state["step"], state["step_at"] = live_desc, time.time()
                            if live_desc and getattr(self, "on_step_event", None):
                                self.on_step_event({"type": "start", "name": t_name, "desc": live_desc,
                                                    "cmd": _extract_cmd_str(t_name, t_params), "time": time.time()})
                            if self.on_tool and not t_name.startswith(orbi_mcp.SERVER_NAME + "_"):
                                self.on_tool(t_name)
                        elif status in ("completed", "error") and state.get("step"):
                            if getattr(self, "on_step_event", None):
                                ran = time.time() - state.get("step_at", time.time())
                                self.on_step_event({"type": "error" if status == "error" else "done",
                                                    "name": "", "desc": state["step"], "duration": round(ran, 1)})
                            state["step"] = None
            except Exception:
                pass

        threading.Thread(target=sse_loop, daemon=True, name="opencode-sse").start()
        prov, mid = model.split("/", 1) if "/" in model else ("opencode", model)
        body = json.dumps({
            "model": {"providerID": prov, "modelID": mid},
            "parts": [{"type": "text", "text": full_prompt}],
        }, ensure_ascii=False).encode("utf-8")
        try:
            req = urllib.request.Request(f"{url}/session/{sid}/message", data=body,
                                         headers={"Content-Type": "application/json"}, method="POST")
            with urllib.request.urlopen(req, timeout=limit + 10) as resp:
                ans = json.loads(resp.read().decode("utf-8", errors="replace"))
        except urllib.error.HTTPError as e:
            err_body = ""
            try:
                err_body = e.read().decode("utf-8", errors="replace")[:300]
            except Exception:
                pass
            fatal = _extract_fatal_error(err_body)
            raise OpenCodeError(fatal or f"OpenCode server error {e.code}: {err_body}")
        except Exception as e:
            if self._cancelled:
                raise OpenCodeError("Cancelled by user")
            raise OpenCodeError(str(e))
        finally:
            stop_sse.set()
            for r_ev in sse_resp_holder:
                try:
                    r_ev.close()
                except Exception:
                    pass

        if self._cancelled:
            raise OpenCodeError("Cancelled by user")
        if state["permission_denied"]:
            err = OpenCodeError(f"Action '{state['denied_cmd']}' was blocked by user")
            err.permission_denied = True
            err.denied_cmd = state["denied_cmd"]
            raise err
        if state["stuck_loop"]:
            err = OpenCodeError(f"Command '{state['stuck_cmd']}' repeated 3 times and was skipped")
            err.stuck_loop = True
            err.stuck_cmd = state["stuck_cmd"]
            raise err

        info = ans.get("info") or {}
        if info.get("error"):
            err_raw = json.dumps(info["error"]) if not isinstance(info["error"], str) else info["error"]
            fatal = _extract_fatal_error(err_raw) or err_raw[:240]
            raise OpenCodeError(fatal)

        segs = [""]
        for p in ans.get("parts") or []:
            pt = p.get("type")
            if pt == "text" and p.get("text"):
                segs[-1] += p["text"]
            elif pt in ("tool", "tool_use", "tool_call") and segs[-1].strip():
                segs.append("")
        reply = thinking.from_segments(segs)
        self.last_model = "opencode:" + model
        if not reply:
            if state.get("asked_question"):
                return state["asked_question"]
            if state.get("fatal_err"):
                raise OpenCodeError(state["fatal_err"])
            raise OpenCodeError(f"{model} returned an empty response")
        try:
            usage.record_opencode(model)
            if self.on_usage:
                self.on_usage()
        except Exception as e:
            print(f"  (opencode usage tracking failed: {e})")
        return reply

    def load_chat(self, history: list[dict]):
        self.session_id = None          # fresh session seeded with current transcript
        self._seed_history = list(history or [])

    def _command(self, prompt: str, model: str, folders: list[Path]) -> list[str]:
        exe = native_exe(find_opencode(self.cfg) or "opencode")
        cmd = [exe, "run", "--model", model, "--format", "json", "--auto", "--print-logs", "--log-level", "ERROR"]
        if self.session_id:
            cmd.extend(["--session", self.session_id])
        if folders:
            cmd.extend(["--dir", str(folders[0])])
        return cmd + [safe_prompt(prompt, exe)]

    def _build_prompt(self, text: str, spoken: bool) -> str:
        prompt_parts = []
        if self._seed_history and not self.session_id:
            prompt_parts.append("(Previous conversation context for continuity:")
            for m in self._seed_history[-10:]:
                role = "User" if m.get("role") == "user" else "Orbi"
                prompt_parts.append(f"{role}: {m.get('text', '')}")
            prompt_parts.append("End of previous context.)\n")
            self._seed_history = []
        prompt_parts.append(tag(text, spoken))     # [spoken] / [typed], as the shared system prompt expects
        return "\n".join(prompt_parts)

    def respond(self, text: str, spoken: bool = False, raw: bool = False) -> str:
        model = self.current_model()
        chain = [model] + [m for m in FALLBACK.get(model, []) if m != model]
        if self.cfg.get("fallback_model"):      # the user picked one fallback in Settings: Orbi uses that one
            chain = [model]
        last_err = None

        for attempt_model in chain:
            for retry in range(2):
                try:
                    return self._run(text, spoken, attempt_model, raw=raw)
                except Exception as e:
                    last_err = e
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
                            f"tool or approach if needed, and only revisit this step later if strictly required to finish.)"
                        )
                        raw = True
                        if retry == 0:
                            continue
                    print(f"OpenCode {attempt_model} failed: {e}")
                    if self._cancelled:
                        raise
                    break

        if last_err:
            raise last_err
        raise OpenCodeError("No response from OpenCode")

    def _run(self, text: str, spoken: bool, model: str, raw: bool = False) -> str:
        self._cancelled = False
        from brain_claude_pro import project_folders
        folders = edition.trusted_folders(self.cfg) if edition.SIMPLE else project_folders(self.cfg)
        if edition.SIMPLE:
            import folder_access
            folder_access.register_public_tools(self.cfg)

        full_prompt = text if raw else self._build_prompt(text, spoken)
        if edition.SIMPLE and not raw:     # Free / Plus: no shell, Documents only (OpenCode has no system prompt)
            full_prompt = "(Orbi rules:" + edition.rules() + ")\n\n" + full_prompt
        cur_mode = orbi_shell.mode(self.cfg)
        prev_mode = getattr(self, "_last_shell_mode", None)
        if self.session_id and prev_mode and cur_mode != prev_mode:
            if cur_mode == "native":
                full_prompt = ("(Orbi: permissions were changed to Always allow. Your own built-in bash tool "
                               "is now ON and Orbi's MCP run_command tool has been removed.)\n") + full_prompt
            elif cur_mode == "orbi":
                full_prompt = ("(Orbi: permissions changed. Your built-in bash tool is now OFF; "
                               "use Orbi's MCP run_command tool instead.)\n") + full_prompt
            elif cur_mode == "off":
                full_prompt = "(Orbi: shell commands are now OFF.)\n" + full_prompt
        self._last_shell_mode = cur_mode
        cmd = self._command(full_prompt, model, folders)
        extra = orbi_config(self.cfg, model)
        extra["permission"] = folder_permission(folders)       # hard block outside the trusted folders
        orbi_mcp.on_tool = self.on_tool
        watch = Watch(folders + [WORK], "OpenCode", getattr(self, "on_warn", None),
                      getattr(self, "on_confirm", None), self.cfg)
        orbi_mcp.EXTRA.pop("approve_action", None)
        orbi_shell.register(orbi_mcp.EXTRA, cur_mode == "orbi")   # run_command: asks BEFORE it runs
        orbi_shell.WATCH = watch

        srv_url = self._ensure_server(model, folders, extra)
        if srv_url:
            return self._run_via_server(srv_url, full_prompt, model, watch)

        proc = subprocess.Popen(cmd, cwd=str(WORK), env=run_env(model, extra),
                                stdin=subprocess.DEVNULL, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                                creationflags=NO_WINDOW, encoding="utf-8", errors="replace")
        self._current_proc = proc
        err_lines = []
        state = {
            "progress": False, "stalled": False, "step": None, "step_at": 0.0,
            "last_event": time.time(), "stuck_loop": False, "fatal_err": None,
            "asked_question": "",
        }

        def read_stderr():
            for raw_err in proc.stderr:
                err_lines.append(raw_err)
                fatal = _extract_fatal_error(raw_err)
                if fatal and not state["fatal_err"]:
                    state["fatal_err"] = fatal
                    try:
                        proc.kill()
                    except Exception:
                        pass

        threading.Thread(target=read_stderr, daemon=True, name="opencode-stderr").start()
        repeat_call = {"sig": None, "count": 0}

        from brain_claude_pro import job_seconds
        limit, began = job_seconds(self.cfg), time.time()

        def watchdog():
            while proc.poll() is None:
                if orbi_shell.busy():           # Orbi runs a command / waits for the user's answer: not stalled
                    state["last_event"] = time.time()
                    if state.get("step"):
                        state["step_at"] = time.time()
                verdict = watch_verdict(state, time.time(), began, limit)
                if verdict:
                    state["stalled"] = verdict
                    state["silent"] = verdict == "silent"
                    proc.kill()
                    return
                time.sleep(0.5)

        threading.Thread(target=watchdog, daemon=True, name="opencode-watchdog").start()

        accumulated_text = [""]     # one text per stretch between tool steps: the last one is the answer
        session_id = None
        started = time.time()

        try:
            for line in proc.stdout:
                line = line.strip()
                if not line:
                    continue
                state["progress"] = True
                state["last_event"] = time.time()

                try:
                    ev = json.loads(line)
                except ValueError:
                    continue

                ev_type = ev.get("type")
                if ev.get("sessionID"):
                    session_id = ev["sessionID"]

                part = ev.get("part") or {}
                part_type = part.get("type") or ev_type

                if part_type == "text" or ev_type == "text":
                    chunk = part.get("text") or ev.get("text") or ""
                    if chunk:
                        accumulated_text[-1] += chunk
                        if self.on_text:
                            self.on_text("delta", chunk)

                elif part_type in ("tool_use", "tool_call", "tool") or ev_type in ("tool_use", "tool_call"):
                    if accumulated_text[-1].strip():
                        accumulated_text.append("")     # text before a tool step = thinking
                    t_name, t_params = tool_call(part)
                    if t_name.lower() in ("question", "ask_user", "askuserquestion"):
                        q_md = _format_question_payload(t_params)
                        if q_md:
                            state["asked_question"] = q_md
                            proc.kill()
                            break
                    allowed = True
                    if t_name.startswith(orbi_mcp.SERVER_NAME + "_"):
                        pass            # Orbi's own PC tools: they run inside Orbi with its own checks
                    elif any(s in t_name.lower() for s in ("run", "bash", "shell", "cmd", "exec")):
                        cmd = t_params.get("command") or t_params.get("CommandLine") or ""
                        allowed = watch.command(str(cmd)) and watch.workdir(str(t_params.get("workdir") or ""))
                    elif any(s in t_name.lower() for s in ("write", "edit", "create", "save")):
                        path = t_params.get("path") or t_params.get("file_path") or ""
                        allowed = watch.path(str(path), True)
                    elif any(s in t_name.lower() for s in ("read", "view", "list")):
                        path = t_params.get("path") or t_params.get("file_path") or ""
                        allowed = watch.path(str(path), False)
                    if not allowed:
                        short_cmd = _extract_cmd_str(t_name, t_params)
                        if getattr(self, "on_step_event", None):
                            self.on_step_event({"type": "skipped", "name": t_name, "desc": f"{step_text.describe(t_name, t_params) or t_name}", "cmd": short_cmd})
                        if getattr(self, "on_step", None):
                            self.on_step(lang.t("Action blocked by user, continuing with remaining tasks…",
                                                "Käyttäjä esti toiminnon, jatketaan muita tehtäviä…"))
                        proc.kill()
                        e = OpenCodeError(f"Action '{short_cmd}' was blocked by user")
                        e.permission_denied = True
                        e.denied_cmd = short_cmd
                        raise e

                    sig = (t_name, json.dumps(t_params, sort_keys=True))
                    if sig == repeat_call["sig"]:
                        repeat_call["count"] += 1
                    else:
                        repeat_call["sig"] = sig
                        repeat_call["count"] = 1

                    if repeat_call["count"] >= 3:
                        state["stuck_loop"] = True
                        short_cmd = _extract_cmd_str(t_name, t_params)
                        state["stuck_cmd"] = short_cmd
                        if getattr(self, "on_step_event", None):
                            self.on_step_event({"type": "skipped", "name": t_name, "desc": f"{step_text.describe(t_name, t_params) or t_name}", "cmd": short_cmd})
                        if getattr(self, "on_step", None):
                            self.on_step(lang.t("Command repeated, skipping to continue remaining tasks…",
                                                "Komento toistui, ohitetaan ja jatketaan muita tehtäviä…"))
                        proc.kill()
                        break

                    step = step_text.describe(t_name, t_params)
                    live_desc = step or step_text.describe_step(t_name, t_params)
                    if live_desc and getattr(self, "on_step", None):
                        self.on_step(live_desc)
                        state["step"] = live_desc
                        state["step_at"] = time.time()
                    if live_desc and getattr(self, "on_step_event", None):
                        self.on_step_event({"type": "start", "name": t_name, "desc": live_desc, "cmd": _extract_cmd_str(t_name, t_params), "time": time.time()})
                    if self.on_tool and not t_name.startswith(orbi_mcp.SERVER_NAME + "_"):   # orbi_mcp reports those
                        self.on_tool(t_name)

                elif part_type in ("step_finish", "step-finish"):
                    if getattr(self, "on_step_event", None) and state.get("step"):
                        ran = time.time() - state.get("step_at", time.time())
                        self.on_step_event({"type": "done", "name": "", "desc": state["step"], "duration": round(ran, 1)})
                    state["step"] = None

            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()
        finally:
            if proc.poll() is None:
                proc.kill()
            self._current_proc = None

        if self._cancelled:
            raise OpenCodeError("Cancelled by user")

        if session_id:
            self.session_id = session_id

        reply = thinking.from_segments(accumulated_text)   # earlier texts go to a closed "Thinking" section
        self.last_model = "opencode:" + model

        if not reply and state.get("asked_question"):
            return state["asked_question"]
        if not reply and state.get("fatal_err"):
            raise OpenCodeError(state["fatal_err"])
        if not reply and state.get("silent"):
            raise OpenCodeError(f"{model} did not answer at all in {STALL} s (not working right now)")
        if not reply and state.get("stalled"):
            raise OpenCodeError(stop_text(state["stalled"], limit))
        if not reply and state.get("stuck_loop"):
            err = OpenCodeError(f"Command '{state.get('stuck_cmd', 'repeated')}' was repeated 3 times and was skipped")
            err.stuck_loop = True
            err.stuck_cmd = state.get("stuck_cmd", "")
            raise err
        if not reply:
            err_tail = " ".join("".join(err_lines).split())[-200:]
            raise OpenCodeError(err_tail or f"OpenCode exited without an answer (code {proc.returncode})")

        try:
            usage.record_opencode(model)
            if self.on_usage:
                self.on_usage()
        except Exception as e:
            print(f"  (opencode usage tracking failed: {e})")

        return reply

