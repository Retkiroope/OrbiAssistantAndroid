"""Folder access requests: "Can Orbi use this folder?" (user, 25 Nov: the AI only refused folders outside the
trusted ones; they wanted Orbi to ASK, for reading and for changing).

Every AI gets the tool request_folder_access (skills.TOOLS). When the AI needs a folder that isn't trusted, it calls
the tool; Orbi shows the Confirm dialog (Block / Allow once / Allow & add to trusted folders):
- Allow once: the folder is usable for THIS request only; the next request asks again (user, 25 Nov: "it should
  ask every time if not allowed and added to trusted").
- Allow & add: saved in Settings > TRUSTED FOLDERS (cfg "project_folders").
- Block: the AI is told no.
The AI then ends its answer and core.Assistant asks it again right away with the folder open (the AIs' own file
tools only get their folders when a run starts, so a new run is needed).
Used by both the user's own Orbi and the public one.
"""
from pathlib import Path

from lang import t

SESSION: list = []          # folders allowed once: for the current request only (end_request clears them)
_PENDING: list = []         # allowed during the current answer: core continues the request with them


def ask(question: str, folder: str):         # replaced by the window: Confirm dialog -> (allowed, add_to_trusted)
    return False, False


def _norm(p) -> str:
    return str(p).rstrip("\\/").lower()


def _inside(path: Path, roots) -> bool:
    p = _norm(path)
    return any(p == _norm(r) or p.startswith(_norm(r) + "\\") or p.startswith(_norm(r) + "/") for r in roots)


def trusted(cfg: dict) -> list:
    """Folders the AIs may use right now (trusted + allowed once)."""
    import edition
    if edition.SIMPLE:
        roots = edition.trusted_folders(cfg)
    else:
        from brain_claude_pro import project_folders
        roots = project_folders(cfg)
    return [Path(r) for r in roots] + [Path(s) for s in SESSION if Path(s).is_dir()]


def session_folders() -> list:
    return [Path(s) for s in SESSION if Path(s).is_dir()]


def request(cfg: dict, path: str, reason: str = "", write: bool = False) -> str:
    """The tool. Returns plain text for the AI."""
    try:
        p = Path(path).expanduser()
        folder = p if p.is_dir() else p.parent
        folder = folder.resolve()
    except Exception:
        return f"'{path}' is not a valid path. Ask the user which folder they mean."
    if not folder.is_dir():
        return f"The folder {folder} doesn't exist. Ask the user which folder they mean."
    if _inside(folder, trusted(cfg)):
        return f"{folder} is already allowed. Go ahead."
    what = t("change files in", "muokata tiedostoja kansiossa") if write else t("use", "käyttää kansiota")
    why = f" ({reason})" if reason else ""
    question = t(f"Can Orbi {what} {folder}?{why}", f"Saako Orbi {what} {folder}?{why}")
    allowed, add = ask(question, str(folder))
    if not allowed:
        return (f"The user said NO to {folder}. Don't use that folder. Tell the user in one short sentence and "
                f"continue without it.")
    import watch
    watch.SESSION_APPROVED_FOLDERS.add(str(folder))      # changes there don't ask a second time
    if add:
        from brain_claude_pro import add_project_folder
        add_project_folder(cfg, str(folder))
    elif str(folder) not in SESSION:
        SESSION.append(str(folder))
    _PENDING.append(str(folder))
    return (f"The user allowed {folder}. End this answer NOW with one short sentence (no other tools): Orbi "
            f"continues the request right away with that folder open to you.")


def take() -> list:
    """Folders allowed during the last answer (and clears the list)."""
    out = list(dict.fromkeys(_PENDING))
    _PENDING.clear()
    return out


def continue_text(folders: list) -> str:
    return (f"(Orbi: the user allowed access to {', '.join(folders)}; it is open to you now. Continue the user's "
            f"request from where you stopped. Don't ask for that folder again.)")


def end_request() -> None:
    """The request is answered: "Allow once" folders are closed again (next time Orbi asks again)."""
    import watch
    for f in SESSION:
        watch.SESSION_APPROVED_FOLDERS.discard(f)
    SESSION.clear()
    _PENDING.clear()


def reset() -> None:
    """New chat: "allow once" folders are forgotten."""
    SESSION.clear()
    _PENDING.clear()


DESC = ("Ask the user for access to a folder that is not in your trusted folders, BEFORE reading or changing "
        "anything there. Orbi shows the user Allow once / Allow & add to trusted folders / Block. If allowed, end "
        "your answer with one short sentence: Orbi continues the request with the folder open.")
SCHEMA = {"type": "object", "properties": {
    "path": {"type": "string", "description": "The folder (or a file in it) you need"},
    "reason": {"type": "string", "description": "Short reason shown to the user, e.g. 'to read your photos list'"},
    "write": {"type": "boolean", "description": "true if you need to create / change / delete files there"}},
    "required": ["path"]}

RULE = ("\nFOLDERS: you may use only the trusted folders above. If the user asks for anything in another folder, call "
        "request_folder_access(path, reason, write) FIRST (Orbi asks the user); never just refuse, and never "
        "touch the folder before the user allows it.")


# ---------------------------------------------------------------- public Orbi: Orbi's own read tools
# With the shell off, Antigravity said it had no tool to list a folder (25 Nov test), so the public Orbi gives the
# CLI AIs Orbi's own read-only file tools (file_tools.py) through its MCP server, limited to the trusted folders
# (+ the ones allowed once). Changing files still uses the AI's own write tools (and watch.py checks them).
READ_TOOLS = ("list_files", "read_file", "search_files")


def register_public_tools(cfg: dict) -> None:
    import file_tools
    import orbi_mcp

    def make(name):
        def run(**args):
            files = file_tools.Files(trusted(cfg), cfg.get("file_tools_skip"))
            try:
                return getattr(files, name)(**args)
            except ValueError as e:
                return (f"{e}. If the user wants that folder, call request_folder_access first.")
        return run

    for name in READ_TOOLS:
        desc, schema = file_tools.SCHEMAS[name]
        desc = desc.replace("project folder", "trusted folder").replace("the project's files", "the trusted folders")
        orbi_mcp.EXTRA[name] = (make(name), desc, schema)
