"""Orbi's own shell tool + permission handshake for the AI tools (user, 26 Nov).

The AIs (Antigravity, OpenCode) used to run commands with their own shell; Orbi only saw them after they ran,
so it could warn but not really ask first. Now their own shell is switched off and they get Orbi's run_command
tool (through Orbi's MCP server). Orbi checks the command FIRST (watch.py + the Settings permission choice),
shows the popup if needed, and runs the command only after "Allow". The AI waits for the answer, then continues.

Claude Pro keeps its own Bash, but Claude Code asks Orbi before every Bash / Edit / Write through
approve_action (--permission-prompt-tool): the same check, before anything runs.
"""
import json
import os
import subprocess
import tempfile
import threading
from pathlib import Path

NO_WINDOW = 0x08000000 if os.name == "nt" else 0
MAX_OUT = 30000                 # characters of output given back to the AI

WATCH = None                    # the current answer's watch.Watch (set by the brain while it runs)
_procs: set = set()
_lock = threading.Lock()
_busy = [0]                     # run_command / approve_action calls going on (the brains' stall checks wait)


def busy() -> bool:
    return _busy[0] > 0


class _Busy:
    def __enter__(self):
        with _lock:
            _busy[0] += 1

    def __exit__(self, *a):
        with _lock:
            _busy[0] -= 1

RUN_DESC = ("Run a shell command on the user's Windows PC (PowerShell) and get its output. This is your shell: "
            "use it for programs, tests, scripts, git, AutoHotkey... Orbi may ask the user first (outside the "
            "trusted folders or a crucial action); if the user says no you get 'DENIED': don't retry that, "
            "continue with the rest or tell the user.")
RUN_SCHEMA = {"type": "object", "properties": {
    "command": {"type": "string", "description": "PowerShell command(s) to run"},
    "cwd": {"type": "string", "description": "Folder to run in (optional, full path)"},
    "timeout_seconds": {"type": "integer", "description": "Stop after this many seconds (default 120, max 1800)"}},
    "required": ["command"]}

APPROVE_DESC = "Orbi's permission check (used by Claude Code itself, not by you)."
APPROVE_SCHEMA = {"type": "object", "properties": {
    "tool_name": {"type": "string"}, "input": {"type": "object"}, "tool_use_id": {"type": "string"}},
    "required": ["tool_name", "input"]}

DENIED = ("DENIED: the user did not allow this ({what}). Do NOT try it again in another way. Continue with the "
          "rest of the task that doesn't need it, or tell the user what you couldn't do.")


def run_command(command: str, cwd: str = "", timeout_seconds: int = 120) -> str:
    with _Busy():
        return _run_command(command, cwd, timeout_seconds)


def approve_action(tool_name: str, input: dict | None = None, tool_use_id: str = "", **_) -> str:
    """Claude Code's --permission-prompt-tool: answer allow / deny BEFORE the tool runs."""
    with _Busy():
        return _approve(tool_name, input if isinstance(input, dict) else {})


def _run_command(command: str, cwd: str, timeout_seconds) -> str:
    w = WATCH
    if w is None:
        return "Error: Orbi isn't running an answer right now."
    if not w.command(str(command)) or (cwd and not w.workdir(str(cwd))):
        return DENIED.format(what=" ".join(str(command).split())[:120])
    folder = cwd if cwd and Path(cwd).is_dir() else (w.roots_raw[0] if w.roots_raw else None)
    script = "[Console]::OutputEncoding = [Text.Encoding]::UTF8; $ProgressPreference = 'SilentlyContinue'\r\n" + str(command) + "\r\n"
    try:
        timeout = max(5, min(int(timeout_seconds or 120), 1800))
    except (TypeError, ValueError):
        timeout = 120
    # Use a temporary .ps1 file with UTF-8 BOM instead of `-Command -` over stdin: Windows PowerShell 5.1
    # silently drops multi-line blocks (try/catch, if, here-strings) piped to `-Command -` unless terminated
    # by a blank line, exiting 0 with no output (26 Nov bug).
    tmp_path = None
    try:
        fd, tmp_path = tempfile.mkstemp(prefix="orbi_cmd_", suffix=".ps1")
        with os.fdopen(fd, "wb") as f:
            f.write(b"\xef\xbb\xbf" + script.encode("utf-8"))
        proc = subprocess.Popen(["powershell", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                                 "-File", tmp_path], cwd=folder, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, creationflags=NO_WINDOW, encoding="utf-8",
                                errors="replace")
    except OSError as e:
        if tmp_path:
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
        return f"Error: couldn't start PowerShell: {e}"
    with _lock:
        _procs.add(proc)
    try:
        out, _ = proc.communicate(timeout=timeout)
        code = proc.returncode
    except subprocess.TimeoutExpired:
        _kill(proc)
        out, code = (proc.communicate()[0] if proc.stdout else ""), None
    finally:
        with _lock:
            _procs.discard(proc)
        if tmp_path:
            try:
                os.unlink(tmp_path)
            except OSError:
                pass
    out = (out or "").strip()
    if len(out) > MAX_OUT:
        out = out[:MAX_OUT // 2] + f"\n... ({len(out) - MAX_OUT} characters cut) ...\n" + out[-MAX_OUT // 2:]
    head = f"(stopped after {timeout} s)" if code is None else f"exit code {code}"
    return head + ("\n" + out if out else " (no output)")


def _approve(tool_name: str, args: dict) -> str:
    w = WATCH
    ok = True
    if w is not None:
        if tool_name == "Bash":
            ok = w.command(str(args.get("command", "")))
        elif tool_name in ("Edit", "Write", "MultiEdit", "NotebookEdit"):
            ok = w.path(str(args.get("file_path") or args.get("notebook_path") or ""), True)
        elif tool_name in ("Read", "Glob", "Grep"):
            ok = w.path(str(args.get("file_path") or args.get("path") or ""), False)
    if ok:
        return json.dumps({"behavior": "allow", "updatedInput": args})
    what = str(args.get("command") or args.get("file_path") or tool_name)
    return json.dumps({"behavior": "deny", "message": DENIED.format(what=" ".join(what.split())[:120])})


def mode(cfg: dict | None = None) -> str:
    """Which shell Antigravity / OpenCode get: "off" (shell off), "native" (their own shell: Settings says
    "Always allow (don't ask)", so nothing needs asking; user 26 Nov) or "orbi" (Orbi's run_command, asks first)."""
    import edition
    if not edition.shell_on(cfg):
        return "off"
    return "native" if edition._cfg(cfg).get("permission_mode", "ask_once") == "dont_ask" else "orbi"


def register(extra: dict, shell: bool) -> None:
    """Antigravity / OpenCode: Orbi's run_command in orbi_mcp.EXTRA when the shell is on (else none)."""
    if shell:
        extra["run_command"] = (run_command, RUN_DESC, RUN_SCHEMA)
    else:
        extra.pop("run_command", None)


def _kill(proc) -> None:
    try:
        if os.name == "nt":
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(proc.pid)], capture_output=True,
                           creationflags=NO_WINDOW, timeout=10)
        proc.kill()
    except Exception:
        pass


def stop_all() -> None:
    """Stop pressed: end every command Orbi is running for the AI."""
    with _lock:
        procs = list(_procs)
    for p in procs:
        _kill(p)
