"""Antigravity (agy) helpers: its rules text, permissions, and reading its stream steps (changed files, watcher,
step names, timing). Split out of brain_antigravity.py (25 Nov); brain_antigravity re-exports every name.
"""
import json
from pathlib import Path

import edition
import orbi_mcp
import steps as step_text


EDIT_HINTS = ("write", "replace", "edit", "sed_file", "notebook_edit")


FILE_KEYS = ("file_path", "filePath", "TargetFile", "target_file", "path", "AbsolutePath", "file")


def settings_json(cfg: dict | None = None) -> str:
    # 26 Nov: agy's own shell only when Settings says "Always allow (don't ask)" (orbi_shell.mode "native").
    # Otherwise it's off and agy uses Orbi's run_command tool (orbi_shell.py): Orbi checks / asks BEFORE the
    # command runs, then agy continues with the answer.
    import orbi_shell
    if orbi_shell.mode(cfg) == "native":
        return json.dumps({"permissions": {"allow": [f"mcp({orbi_mcp.SERVER_NAME}/*)", "command(*)"]}})
    return json.dumps({"permissions": {"allow": [f"mcp({orbi_mcp.SERVER_NAME}/*)"], "deny": ["command(*)"]}})


SHELL_NOTE = ("\n- YOUR SHELL is Orbi's run_command tool (orbi server): agy's own run_command is switched off. Orbi runs\n"
              "  the PowerShell command and gives you the output. Orbi may first ask the user (outside the trusted\n"
              "  folders or crucial actions). If you get DENIED, don't retry it another way: continue or tell the user.")


def rules_prompt(text: str, cfg: dict | None = None) -> str:
    """Claude Pro's project rules, with agy's tool names and log name."""
    from brain_claude_pro import SHELL_LINE
    import orbi_shell
    orbi = orbi_shell.mode(cfg) == "orbi"
    return (text.replace(SHELL_LINE, SHELL_LINE.replace(
                "Read, Edit, Write, Glob, Grep and a shell (Bash)",
                "your own file tools (view_file, list_dir, find_by_name, grep_search, replace_file_content, write_to_file)\n"
                "  and a shell (" + ("Orbi's run_command tool" if orbi else "run_command") + ")")
                + (SHELL_NOTE if orbi else ""))
            .replace("(Glob for its folder / main files;", "(find_by_name / list_dir for its folder / main files;")
            .replace("Claude (via Orbi)", "Antigravity (via Orbi)")
            .replace("Edit/Write", "file edit")) + CANT_DO


# agy has many tools of its own (browser automation, sub-agents...). Without this it can spend minutes trying
# workarounds for things Orbi can't do, e.g. "write something in the open Notepad" (user, 24 Nov: never answered).
CANT_DO = """
- QUICK ANSWERS: for PC commands use Orbi's tools first (open_app, open_website, set_volume, get_datetime...).
  If no Orbi tool fits (e.g. typing into another app's window), use your shell: PowerShell or AutoHotkey
  (AutoHotkey v2 is installed). Don't use your own browser tools, sub-agents or scheduling for PC commands. If it
  still can't be done, say so in one sentence at once. Keep answers short unless the user asks for project work.
- SPEED: never start a game or window program to test it and wait for it: it runs until someone closes it and
  you sit waiting. Check code with quick commands instead (python -m py_compile, a short import check), then tell
  the user how to try it. Don't install packages unless needed. Each step costs time: read files once, then edit."""


def _time_step(timing: dict, idx, stype: str, s: dict) -> None:
    """Keep each step's kind and how long it took (agy sends duration_seconds)."""
    if idx is None:
        return
    info = s.get("tool_info") or {}
    name = str(info.get("name") or s.get("tool_name") or stype)
    label = step_text.describe(name, info.get("parameters")) or name
    old = timing.get(idx) or {}
    dur = s.get("duration_seconds")
    timing[idx] = {"type": stype, "label": old.get("label") or label,
                   "secs": float(dur) if isinstance(dur, (int, float)) else old.get("secs", 0.0)}


def transcript_file(conversation: str) -> Path:
    """agy's own log of one conversation (found 24 Nov); it shows the 503 retries stream-json doesn't."""
    return (Path.home() / ".gemini" / "antigravity-cli" / "brain" / conversation / ".system_generated" / "logs"
            / "transcript.jsonl")


def _changed_files(step: dict) -> list:
    """Best effort: file paths in a step that edits / writes a file."""
    kind = json.dumps({k: v for k, v in step.items() if k != "text_delta"}).lower()
    if not any(h in kind for h in EDIT_HINTS):
        return []
    found = []

    def walk(x):
        if isinstance(x, dict):
            for k, v in x.items():
                if k in FILE_KEYS and isinstance(v, str) and len(v) > 2:
                    found.append(v)
                else:
                    walk(v)
        elif isinstance(x, list):
            for v in x:
                walk(v)
    walk(step)
    return found


def _watch_step(watch, step: dict) -> bool:
    """Shell commands and file paths of one agy tool step -> the watcher. Returns False if blocked."""
    info = step.get("tool_info") or {}
    name = str(info.get("name") or step.get("tool_name") or "").lower()
    params = info.get("parameters") or {}
    if not isinstance(params, dict) or name == "call_mcp_tool":      # Orbi's own tools are fine
        return True
    if "command" in name:
        cmd = params.get("CommandLine") or params.get("command") or params.get("Command") or \
            " ".join(str(v) for v in params.values() if isinstance(v, str))
        if not watch.command(str(cmd)):
            return False
        cwd = params.get("Cwd") or params.get("cwd")
        if cwd and not watch.workdir(str(cwd)):
            return False
        return True
    writing = any(h in name for h in EDIT_HINTS)
    for k, v in params.items():
        if isinstance(v, str) and (k in FILE_KEYS or "path" in k.lower() or "file" in k.lower() or "dir" in k.lower()):
            if not watch.path(v, writing):
                return False
    return True


def _tool_name(step: dict) -> str:
    for k in ("tool_name", "tool", "name"):
        v = step.get(k)
        if isinstance(v, str):
            return v
        if isinstance(v, dict) and isinstance(v.get("name"), str):
            return v["name"]
    return ""


def _extract_cmd_str(name: str, params: dict) -> str:
    if not isinstance(params, dict):
        return name
    cmd = params.get("CommandLine") or params.get("command") or params.get("Command")
    if cmd:
        return str(cmd).strip().splitlines()[0][:60]
    p = params.get("file_path") or params.get("path") or params.get("AbsolutePath") or params.get("TargetFile")
    if p:
        return f"{name} {Path(str(p)).name}"
    return name
