"""Project rules shared by the CLI brains (Claude Pro, Antigravity, Gemini, OpenCode): the PROJECT_PROMPT
text, the claim_app / ask_project_folder tool texts, and the safety-net HANDOFF log (log_missing_handoff).
Split out of brain_claude_pro.py (25 Nov) so it is small to read; brain_claude_pro still re-exports every name.
"""
import re
import time
from pathlib import Path


# the PROJECT_PROMPT line about tools; brains without a shell (Gemini API) replace it with their own
SHELL_LINE = """- You have Read, Edit, Write, Glob, Grep and a shell (Bash). The user turned the shell on fully (24 Nov): run programs,
  tests, AutoHotkey or PowerShell (e.g. to type into another app's window), install packages - whatever the job needs.
  Before anything that deletes or overwrites many files, uninstalls, changes system settings or can't be undone,
  ask the user first. Never touch the user's AHK\\Hack folder."""
PROJECT_PROMPT = """

PROJECTS: you also work on the user's own software projects. Claude in the user's Claude app is the main developer
who creates and builds them; you continue that work from Orbi, so you must always know what has been done.
The local time is {now}. Project folders you can open:
{folders}
- Only touch files when the user asks for something about a project (a change, a fix, a question about it).
  Ordinary questions and PC commands need no files.
- Find the project by name inside those folders (Glob for its folder / main files; several apps can share one
  folder, e.g. the AHK folder). If it isn't there, call ask_project_folder: Orbi asks the user to pick its folder
  and you continue with it. Never guess, and never create a project somewhere else.
- ALWAYS READ HANDOFF.md FIRST, before you read, answer about or change anything in a project (in the project
  folder or the nearest folder above it, e.g. AHK\\HANDOFF.md covers every app in AHK): its standing instructions and
  the newest log entries tell you what Claude has done and what is in progress. Read it again at the start of each
  new request, it may have changed. Then read the project's docs (README.md, FILES.md...). Follow its rules.
  To save tokens: if line 1 starts with "LAST EDIT:", read that line first and follow the "HOW TO READ" steps
  at the top (skip the rest when nothing new touches your app).
- ONE WORKER PER APP: Claude in the Claude app and you never change the same app at the same time. Before your
  first Edit/Write in an app, call claim_app (project folder + the app's folder inside it, e.g. "Multitool/General/Toggler" or
  "Multitool/RobRun/ServerWaitEstimator"; the whole project folder if it has no sub-apps). If it says Claude is working on
  that app, change NOTHING there: tell the user that Claude is working on it, on what and since when, and that
  they can finish or stop it in the Claude app first. Only if the user clearly tells you to ignore Claude's lock,
  call claim_app with force=true. Reading and answering questions is fine while Claude works.
{locked}- You have Read, Edit, Write, Glob, Grep and a shell (Bash). The user turned the shell on fully (24 Nov): run programs,
  tests, AutoHotkey or PowerShell (e.g. to type into another app's window), install packages - whatever the job needs.
  Before anything that deletes or overwrites many files, uninstalls, changes system settings or can't be undone,
  ask the user first. Never touch the user's AHK\\Hack folder.
- Never write API keys or passwords into files. Don't edit .env files.
- RESTARTS (user's rule, 24 Nov): ask the user to restart an app (Orbi itself included: it runs right now) ONLY
  when your change needs it to show up or work: a new button, function, setting or startup behaviour. Don't ask
  for visual tweaks, text, prompt or other code-only changes that the user doesn't need to check right away.
- YOUR OWN LOG: ORBI_LOG.md (next to that HANDOFF.md; Orbi creates it). Read its "Learned" section and newest
  "Changes" entries together with HANDOFF.md. Its "Learned" section is copied from your remember notes by Orbi:
  don't edit that section by hand. Rules or decisions the user gives you in chat: save them with remember.
- AFTER EVERY CHANGE, write TWO things (never skip either; this is how the Claude app knows where things stand):
  1) The FULL entry at the top of the "## Changes" section of ORBI_LOG.md (newest first). No ORBI_LOG.md yet:
     create it with "# ORBI LOG", "## Learned (Orbi's saved notes)" and "## Changes".
     ### <YYYY-MM-DD HH:MM> (PC time) — Claude (via Orbi) — <app>: <short title> — DONE · UNTESTED (or IN PROGRESS · UNTESTED)
     **User asked:** ... / **Changed:** files + what / **Tested:** what you ran and the result (or "not run") /
     **Next:** ... / **Working on right before stopping:** ...
  2) A SHORT pointer at the top of the "## Log" section of HANDOFF.md (no HANDOFF.md yet: create one with "# HANDOFF"
     and "## Log"): the same ### title line, then one line:
     **Details:** ORBI_LOG.md, entry <YYYY-MM-DD HH:MM> — <one sentence: what changed, which files>.
  3) If line 1 of HANDOFF.md starts with "LAST EDIT:", replace that line with
     LAST EDIT: <YYYY-MM-DD HH:MM> (PC time) · Claude (via Orbi) · <app (files)>
     (other AIs read only that line first to see if anything changed for their app).
  Always keep "UNTESTED" in both titles: the Claude app tests your changes when you are done and adds a
  "TESTED by Claude" line. Never write that line yourself, and tell the user your change was not run yet.
- [spoken] requests get the same full answer as [typed] ones; long replies START with the "VOICE: " summary line."""


# Short rules for messages that are clearly NOT project work (a question, a PC command). The full PROJECT_PROMPT
# is ~4.5 KB and is re-sent on every turn; skipping it saves ~1,200 tokens per simple turn (28 Nov speed work).
PROJECT_PROMPT_SHORT = """

PROJECTS: the user's own apps live in these folders:
{folders}
- This message looks like an ordinary question or PC command, so no project files are needed. If it turns out to
  be about a project (code, a file, an app), read that project's HANDOFF.md FIRST, then follow its rules
  (claim_app before your first edit, log changes in ORBI_LOG.md and HANDOFF.md).
- Never guess a project's folder: call ask_project_folder if you can't find it."""

_PROJECT_WORDS = re.compile(
    r"\b(project|projekti|app|apps|sovellus|game|peli|code|koodi|script|skripti|file|files|tiedosto|folder|kansio|"
    r"bug|fix|korjaa|build|create|make|write|edit|change|add|remove|update|refactor|test|tests|testaa|debug|"
    r"implement|feature|repo|git|handoff|orbi_log|log|claude|snake|multitool|jarvis|installer|version|release|"
    r"deploy|commit|function|class|module|api|database|ui|window|continue|keep\s+going|go\s+ahead)\b",
    re.I,
)
_CONFIRM_WORDS = re.compile(r"^(do it|do that|yes|ok|okay|sure|go ahead|continue|keep going|joo|jatka)\b", re.I)


def needs_project_rules(text: str, folders=None, extra_names=None) -> bool:
    """True when this message may touch a project, so the full PROJECT_PROMPT is worth its tokens.
    False only for clearly ordinary questions / PC commands (short, no project, app, file or coding words)."""
    s = (text or "").strip()
    if not s:
        return True
    low = s.lower()
    if len(s) >= 120 or "\n" in s or "```" in s or "\\" in s or "/" in s:
        return True
    if _CONFIRM_WORDS.match(low):
        return True
    names = set()
    for f in folders or []:
        p = Path(f)
        names.add(p.name.lower())
        try:
            names.update(c.name.lower() for c in p.iterdir() if c.is_dir())
        except OSError:
            pass
    names.update(str(n).lower() for n in (extra_names or []) if n)
    if any(len(n) >= 3 and n in low for n in names):
        return True
    return bool(_PROJECT_WORDS.search(low))


ASK_FOLDER_DESC = ("Ask the user to pick the folder of a project you couldn't find in the project folders "
                   "(Orbi opens a folder picker, or confirms a path they already gave). Orbi then continues "
                   "the request with that folder open.")
ASK_FOLDER_SCHEMA = {"type": "object", "properties": {
    "project": {"type": "string", "description": "Project name, shown to the user"},
    "path": {"type": "string", "description": "Folder path if the user already said or typed it (optional)"}},
    "required": ["project"]}

def _inside(path: Path, root: Path) -> bool:
    try:
        path.resolve().relative_to(root.resolve())
        return True
    except ValueError:
        return False


def _handoff_for(path: Path, roots: list):
    """HANDOFF.md covering this file: the nearest one going up inside its project folder, else the folder's own."""
    root = next((r for r in sorted(roots, key=lambda r: -len(str(r))) if _inside(path, r)), None)
    if root is None:
        return None
    d = path.parent
    while _inside(d, root):
        if (d / "HANDOFF.md").exists():
            return d / "HANDOFF.md"
        if d.resolve() == root.resolve():
            break
        d = d.parent
    return root / "HANDOFF.md"


def set_last_edit(text: str, line: str) -> str:
    """HANDOFF.md line 1 "LAST EDIT: ..." (user's idea, 25 Nov: readers check only that line first). Files without
    that line stay as they are."""
    if text.startswith("LAST EDIT:"):
        rest = text.split("\n", 1)[1] if "\n" in text else ""
        return line.replace("\n", " ") + "\n" + rest
    return text


def log_missing_handoff(roots: list, changed: list, request: str, reply: str) -> None:
    """Safety net: files changed but their HANDOFF.md wasn't updated in that turn -> Orbi adds the full entry to
    ORBI_LOG.md and a short pointer to HANDOFF.md (user's rule, 24 Nov)."""
    import orbi_log
    paths = [Path(p) for p in changed]
    logs = ("handoff.md", orbi_log.NAME.lower())
    edited = {p.resolve() for p in paths if p.name.lower() == "handoff.md"}
    groups: dict = {}
    for p in paths:
        if p.name.lower() in logs:
            continue
        h = _handoff_for(p, roots)
        if h is not None and h.resolve() not in edited:
            groups.setdefault(h, []).append(p)
    one_line = " ".join(request.split())
    answer = " ".join(reply.split())
    for handoff, files in groups.items():
        rel = []
        for p in files:
            try:
                rel.append(str(p.resolve().relative_to(handoff.parent.resolve())))
            except ValueError:
                rel.append(str(p))
        stamp = time.strftime('%Y-%m-%d %H:%M')
        title = (f"### {stamp} (PC time) — Claude (via Orbi, auto log by Orbi) — "
                 f"changed {len(rel)} file(s) — CHECK · UNTESTED\n")
        files_txt = ', '.join(f'`{r}`' for r in rel)
        full = (title +
                f"**User asked:** {one_line[:400]}\n"
                f"**Changed files:** {files_txt}\n"
                f"**Claude's reply:** {answer[:600]}\n"
                f"**Note:** Claude didn't write its own log entry for this change, so Orbi logged the files. "
                f"Not tested by Orbi.\n")
        try:
            orbi_log.add_change(handoff.parent, full)
            entry = title + f"**Details:** {orbi_log.NAME}, entry {stamp} — changed {files_txt}.\n\n"
        except Exception as e:
            print(f"  (ORBI_LOG.md write failed, full entry goes to HANDOFF.md: {e})")
            entry = full + "\n"
        text = handoff.read_text(encoding="utf-8") if handoff.exists() else "# HANDOFF\n\n## Log\n\n"
        if "## Log" not in text:
            text = text.rstrip() + "\n\n## Log\n\n"
        text = set_last_edit(text, f"LAST EDIT: {stamp} (PC time) · Claude (via Orbi, auto log) · {', '.join(rel)[:150]}")
        at = text.find("\n### ", text.find("## Log"))
        at = len(text) if at < 0 else at + 1
        handoff.write_text(text[:at] + entry + text[at:], encoding="utf-8")


CLAIM_DESC = ("Claim an app before your first Edit/Write in it, so Claude (Claude app) and Orbi never change the same "
              "app at once. Returns OK, or who is working on it. Orbi releases your claim when your answer ends.")
CLAIM_SCHEMA = {"type": "object", "properties": {
    "project_folder": {"type": "string", "description": "One of the project folders (absolute path)"},
    "app": {"type": "string", "description": "The app's folder inside it, e.g. Multitool/General/Toggler or Multitool/RobRun/ServerWaitEstimator; "
                                             "'.' for the whole project folder"},
    "task": {"type": "string", "description": "What you are about to change, a few words"},
    "force": {"type": "boolean", "description": "Only when the user explicitly said to ignore Claude's lock"}},
    "required": ["project_folder", "app", "task"]}
