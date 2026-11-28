"""Short live status lines for what Claude Pro / Antigravity are doing right now ("Reading app.py",
"Running: python -m unittest", "Searching the web: ..."). Shown in Orbi's status line while it works
(user, 24 Nov: "show the real step"). Built from the events the CLIs already send: costs no time or tokens.
"""
from pathlib import PurePath

from lang import t

KINDS = {
    "read": ("Reading {}", "Luen {}"),
    "edit": ("Editing {}", "Muokkaan {}"),
    "write": ("Writing {}", "Kirjoitan {}"),
    "search": ("Searching files {}", "Etsin tiedostoista {}"),
    "list": ("Looking in {}", "Katson kansiota {}"),
    "run": ("Running: {}", "Ajan: {}"),
    "web": ("Searching the web: {}", "Haen netistä: {}"),
    "page": ("Reading web page {}", "Luen verkkosivua {}"),
}

# tool name -> kind (Claude Code names, Antigravity names, OpenCode lowercase names)
TOOL_KIND = {"Read": "read", "Edit": "edit", "MultiEdit": "edit", "Write": "write", "Glob": "search", "Grep": "search",
             "Bash": "run", "PowerShell": "run", "WebSearch": "web", "WebFetch": "page", "NotebookEdit": "edit",
             "view_file": "read", "read_file": "read", "read": "read",
             "replace_file_content": "edit", "multi_replace_file_content": "edit", "edit_file": "edit", "edit": "edit",
             "sed_file": "edit", "notebook_edit": "edit",
             "write_to_file": "write", "write_file": "write", "write": "write", "create_file": "write",
             "grep_search": "search", "find_by_name": "search", "glob": "search", "grep": "search",
             "list_dir": "list", "list_files": "list",
             "run_command": "run", "bash": "run", "shell": "run",
             "search_web": "web", "read_url_content": "page", "open_browser_url": "page", "read_browser_page": "page"}

MCP_FRIENDLY = {
    "open_app": ("Opening {val}", "Avaan: {val}", ("name", "app")),
    "add_app": ("Adding custom app: {val}", "Lisään ohjelman: {val}", ("name",)),
    "remove_app": ("Removing custom app: {val}", "Poistan ohjelman: {val}", ("name",)),
    "close_app": ("Closing {val}", "Suljen: {val}", ("name", "app")),
    "open_url": ("Opening website: {val}", "Avaan sivuston: {val}", ("url", "name")),
    "open_website": ("Opening website: {val}", "Avaan sivuston: {val}", ("url", "name")),
    "look_at_screen": ("Looking at the screen", "Katson näyttöä", ()),
    "claim_app": ("Locking project: {val}", "Lukitsen projektin: {val}", ("app", "task")),
    "ask_project_folder": ("Asking for folder: {val}", "Kysyn kansiota: {val}", ("project", "path")),
    "request_folder_access": ("Asking to use folder: {val}", "Kysyn lupaa kansioon: {val}", ("path",)),
    "remember": ("Saving note: {val}", "Tallennan muistiinpanon: {val}", ("note", "text", "fact")),
    "forget": ("Removing note: {val}", "Poistan muistiinpanon: {val}", ("query", "note", "text")),
    "web_search": ("Searching the web: {val}", "Haen netistä: {val}", ("query", "q")),
    "web_search_in_browser": ("Opening Google search: {val}", "Avaan Google-haun: {val}", ("query", "q")),
    "set_volume": ("Setting volume to {val}%", "Asetan äänenvoimakkuudeksi {val}%", ("level", "volume")),
    "media": ("Media control: {val}", "Mediaohjaus: {val}", ("action", "cmd")),
    "set_timer": ("Setting timer: {val}", "Asetan ajastimen: {val}", ("label", "seconds", "minutes")),
    "get_timers": ("Checking active timers", "Tarkistan ajastimet", ()),
    "cancel_timers": ("Cancelling timer: {val}", "Peruutan ajastimen: {val}", ("label",)),
    "add_timer_checkpoint": ("Setting timer checkpoint", "Asetan ajastimen väli-ilmoituksen", ("seconds_left", "label")),
    "schedule_action": ("Scheduling action: {val}", "Ajastan toiminnon: {val}", ("action_text",)),
    "clipboard": ("Clipboard: {val}", "Leikepöytä: {val}", ("action",)),
    "show_desktop": ("Showing desktop", "Näytetään työpöytä", ()),
    "empty_recycle_bin": ("Emptying Recycle Bin", "Tyhjennetään roskakori", ()),
    "run_ahk": ("Running AHK script: {val}", "Ajan AHK-skriptiä: {val}", ("name", "script")),
    "power": ("Power action: {val}", "Virtatoiminto: {val}", ("action",)),
    "ikea_lights": ("Controlling IKEA lights ({val})", "Ohjaan IKEA-valoja ({val})", ("target", "action")),
}

PATH_KEYS = ("file_path", "path", "AbsolutePath", "TargetFile", "DirectoryPath", "SearchPath", "SearchDirectory",
             "notebook_path", "File")
CMD_KEYS = ("command", "CommandLine", "Command")
QUERY_KEYS = ("pattern", "query", "Query", "Pattern", "SearchQuery")
URL_KEYS = ("url", "Url", "URL")


def _first(args: dict, keys) -> str:
    for k in keys:
        v = args.get(k)
        if isinstance(v, str) and v.strip():
            return v.strip()
    return ""


def _short(text: str, n: int = 100) -> str:
    text = " ".join(str(text).split())
    return text if len(text) <= n else text[:n - 1] + "…"


def _friendly_command(cmd: str) -> tuple[str, str]:
    """Translates raw shell commands into plain human language + tech hint."""
    import re
    raw = cmd.strip()
    c_low = raw.lower()

    # Extract target file / directory name if present (handles -Path "C:\...", 'C:/...', etc.)
    p_match = re.search(r'[\'"]?([a-zA-Z]:[^\r\n\'"]+|\b[a-zA-Z0-9_\-\.\\]+\.[a-zA-Z0-9]+)[\'"]?', raw)
    file_name = PurePath(p_match.group(1).replace("\\", "/")).name if p_match else ""

    if any(k in c_low for k in ("get-content", "cat ", "type ")):
        tgt = file_name or "file"
        return f"Reading file: {tgt}", f"Luen tiedostoa: {tgt}"
    if any(k in c_low for k in ("set-content", "out-file", "add-content")):
        tgt = file_name or "file"
        return f"Writing file: {tgt}", f"Kirjoitan tiedostoon: {tgt}"
    if any(k in c_low for k in ("select-string", "grep ", "findstr")):
        return f"Searching in files ({file_name or 'code'})", f"Etsin koodista ({file_name or 'tiedostot'})"
    if any(k in c_low for k in ("get-childitem", "dir ", "ls ")):
        return "Listing files in directory", "Listaan kansion tiedostoja"
    if "unittest" in c_low or "pytest" in c_low or "run_tests" in c_low:
        return "Running automated tests", "Ajan testejä"
    if c_low.startswith("python "):
        return f"Running Python ({file_name or 'script'})", f"Ajan Python-skriptiä ({file_name or 'skripti'})"
    if c_low.startswith("git "):
        return "Checking git status & diff", "Tarkistan git-tilannetta"
    if c_low.startswith("npm "):
        return "Running npm command", "Ajan npm-komentoa"

    short_cmd = _short(raw, 70)
    return f"Running: {short_cmd}", f"Ajan: {short_cmd}"


def describe(tool: str, args: dict | None = None) -> str | None:
    """One status line for a tool call, or None when it isn't one of the CLIs' own tools."""
    kind = TOOL_KIND.get(tool)
    if not kind:
        return None
    args = args if isinstance(args, dict) else {}
    if kind == "run":
        cmd = _first(args, CMD_KEYS) or ""
        en_desc, fi_desc = _friendly_command(cmd)
        if cmd and not en_desc.startswith("Running:"):
            cmd_short = _short(cmd.splitlines()[0], 60)
            en_desc = f"{en_desc}  ({cmd_short})"
            fi_desc = f"{fi_desc}  ({cmd_short})"
        return t(en_desc, fi_desc)
    elif kind in ("web",):
        target = _short(_first(args, QUERY_KEYS), 50)
    elif kind == "page":
        url = _first(args, URL_KEYS)
        target = url.split("//", 1)[-1].split("/", 1)[0] if url else ""
    elif kind == "search":
        q = _first(args, QUERY_KEYS)
        target = f"({_short(q, 40)})" if q else ""
    else:
        p = _first(args, PATH_KEYS)
        target = PurePath(p.replace("\\", "/")).name if p else ""
    en, fi = KINDS[kind]
    return t(en.format(target), fi.format(target)).strip().rstrip(":")


def _unpack_mcp(tool: str, args: dict) -> tuple[str, dict]:
    """Unwrap call_mcp_tool / mcp__server__tool into (inner_tool_name, inner_args)."""
    import json
    if tool == "call_mcp_tool":
        inner = str(args.get("ToolName") or args.get("tool_name") or args.get("name") or "").strip()
        raw = args.get("Arguments") or args.get("arguments") or {}
        if isinstance(raw, str):
            try:
                raw = json.loads(raw)
            except ValueError:
                raw = {}
        return inner, (raw if isinstance(raw, dict) else {})
    if tool.startswith("mcp__"):
        return tool.split("__")[-1], args
    return "", {}


def describe_step(tool: str, args: dict | None = None, step_type: str = "") -> str | None:
    """Rich human-readable line for Live Steps (covers CLI tools, MCP tools, subagents, and status updates).
    Returns None for empty / internal metadata steps so Live Steps never shows useless 'Task' rows."""
    tool = (tool or "").strip()
    args = args if isinstance(args, dict) else {}
    if tool == "orbi_run_command":          # OpenCode's name for Orbi's shell tool
        tool = "run_command"

    # 1. Standard file / shell / web tools
    std = describe(tool, args)
    if std:
        return std

    # 2. MCP tool calls (call_mcp_tool or mcp__orbi__*)
    if tool == "call_mcp_tool" or tool.startswith("mcp__"):
        inner, iargs = _unpack_mcp(tool, args)
        if not inner:
            return None
        if inner == "run_command":          # Orbi's own shell tool (orbi_shell.py, 26 Nov)
            return describe(inner, iargs)
        if inner in MCP_FRIENDLY:
            en_tpl, fi_tpl, val_keys = MCP_FRIENDLY[inner]
            val = ""
            for k in val_keys:
                v = iargs.get(k)
                if v is not None and str(v).strip():
                    val = _short(str(v).strip(), 50)
                    break
            if "{val}" in en_tpl:
                if val:
                    return t(en_tpl.format(val=val), fi_tpl.format(val=val))
                return t(en_tpl.replace(": {val}", "").replace(" {val}", ""),
                         fi_tpl.replace(": {val}", "").replace(" {val}", ""))
            return t(en_tpl, fi_tpl)
        # Unknown MCP tool: humanize name + first helpful parameter
        nice = inner.replace("_", " ").capitalize()
        hint = _first(iargs, ("name", "app", "path", "file_path", "query", "url", "task", "project"))
        if hint:
            hint = PurePath(hint.replace("\\", "/")).name if ("\\" in hint or "/" in hint) else _short(hint, 45)
            return f"{nice}: {hint}"
        return nice

    # 3. Antigravity / Claude status & subagent tools
    low = tool.lower()
    if low == "update_focus":
        f = _short(str(args.get("focus") or ""), 75)
        return f or None
    if low == "update_steps":
        items = args.get("steps") or []
        if isinstance(items, list):
            active = [s.get("title") for s in items if isinstance(s, dict) and s.get("status") == "in_progress" and s.get("title")]
            if active:
                return _short(str(active[0]), 75)
        return None
    if low in ("invoke_subagent", "agent", "task"):
        role = _first(args, ("Role", "role", "subagent_type", "description", "Description"))
        prompt = _first(args, ("Prompt", "prompt"))
        if role:
            return t(f"Helper ({_short(role, 55)})", f"Apuri ({_short(role, 55)})")
        if prompt:
            return t(f"Helper: {_short(prompt, 55)}", f"Apuri: {_short(prompt, 55)}")
        return None

    # 4. Empty tool name (internal checkpoint / thinking metadata) -> skip!
    if not tool:
        return None

    # 5. Any other named tool: humanize + file/command/query hint
    nice = tool.replace("_", " ").capitalize()
    p = _first(args, PATH_KEYS)
    if p:
        return f"{nice}: {PurePath(p.replace(chr(92), '/')).name}"
    q = _first(args, CMD_KEYS + QUERY_KEYS + ("description", "title", "name"))
    if q:
        return f"{nice}: {_short(q, 55)}"
    return nice
