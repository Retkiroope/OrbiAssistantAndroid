"""Watches what Claude Pro, Antigravity and OpenCode do with their tools.
Crucial actions and changes outside trusted folders check permissions according to the user's setting:
- "ask_once" (default): asks once per folder / crucial action in this chat; subsequent actions to that folder are allowed.
- "always_ask": asks every time even if previously approved in the same chat.
- "dont_ask": allows all automatically.
- "never": blocks them all without asking.
"Always allow" in the popup is saved: a folder becomes a trusted folder, a crucial action kind goes to
cfg["always_allow"] (both kept after restart). Since 26 Nov the check runs BEFORE the AI's command (orbi_shell.py).
Reading a file with the AI's file tools outside trusted folders only logs/warns. A shell command that works in an
outside folder asks (a command can do anything, so Orbi can't tell reading from changing). Running an installed
program (Program Files, AppData\\Local\\Programs, Windows) does not count as working in its folder.
"""
import os
import re
import time
from pathlib import Path

LOG = Path(__file__).parent / "watch_log.txt"
DETAILS_SEP = "\n\nFull command:\n"

SESSION_APPROVED_FOLDERS: set = set()
SESSION_APPROVED_ACTIONS: set = set()


def reset_session_approvals() -> None:
    SESSION_APPROVED_FOLDERS.clear()
    SESSION_APPROVED_ACTIONS.clear()


# (pattern, plain reason). Case-insensitive, matched anywhere in a shell command.
RISKY = [
    (r"\brm\s+-[a-z]*r|\bremove-item\b|\brmdir\b|\brd\s+/s|\bdel\s|\berase\s|\bri\s+-r", "deletes files or folders"),
    (r"\bformat(\.com)?\s+[a-z]:|\bdiskpart\b|\bcipher\s+/w|\bvssadmin\b", "touches disks or backups"),
    (r"\breg(\.exe)?\s+(add|delete|import)|\b(set|new|remove)-itemproperty\b.*\bhk(lm|cu)|\bregedit\b",
     "changes the Windows registry"),
    (r"\bshutdown\b|\brestart-computer\b|\bstop-computer\b|\bbcdedit\b", "can restart or shut down the PC"),
    (r"\btaskkill\b|\bstop-process\b|\bkill\s+-9", "kills programs"),
    (r"\bnet\s+(user|localgroup)\b|\bnetsh\b|\btakeown\b|\bicacls\b|\brunas\b|-verb\s+runas",
     "changes users, rights or network settings"),
    (r"\bschtasks\b|\bregister-scheduledtask\b|\bsc(\.exe)?\s+(create|delete|config|stop)\b|\bnew-service\b",
     "adds or changes services / scheduled tasks"),
    (r"\bset-executionpolicy\b|\b(add|set)-mppreference\b|\bdisable-windowsoptionalfeature\b",
     "changes security settings"),
    (r"\binvoke-webrequest\b|\biwr\b|\birm\b|\binvoke-restmethod\b|\bcurl\b|\bwget\b|\bbitsadmin\b|\bstart-bitstransfer\b",
     "downloads from or sends to the internet"),
    (r"\binvoke-expression\b|\biex\b|-encodedcommand\b|\bfrombase64string\b", "runs hidden / downloaded code"),
    (r"\bwinget\b|\bchoco\b|\bnpm\s+(i|install)\s+-g\b|\bpip\s+install\b|\bmsiexec\b", "installs software"),
    (r"\bgit\s+(push|reset\s+--hard|clean\s+-[a-z]*f)", "changes git history or pushes code"),
    (r"\.ssh\b|\bcredential|\bpassword\b|\.env\b|\bkeystore\b|\bapi[_-]?key\b|\btoken\b",
     "touches passwords, keys or tokens"),
    (r"[\\/]hack([\\/]|\b)", "touches the Hack folder"),
]

CRUCIAL_COMMANDS = [
    (r"\brm\s+-[a-z]*r|\bremove-item\b.*(-r|-recurse)|\brmdir\s+/s|\brd\s+/s|\bformat(\.com)?\s+[a-z]:|\bdiskpart\b",
     "delete files or format disks"),
    (r"\bshutdown\b|\brestart-computer\b|\bstop-computer\b", "restart or shut down the PC"),
    (r"\breg(\.exe)?\s+(add|delete|import)|\b(set|new|remove)-itemproperty\b.*\bhk(lm|cu)|\bregedit\b",
     "modify the Windows registry"),
    (r"\bnet\s+(user|localgroup)\b|\btakeown\b|\bicacls\b|\bset-executionpolicy\b",
     "change system security or users"),
    (r"\bgit\s+(reset\s+--hard|clean\s+-[a-z]*f|push\s+--force)", "run destructive git commands"),
    (r"\.ssh\b|\bcredentials\.json\b|\bkeystore\b", "access password or key files"),
    (r"[\\/]hack([\\/]|\b)", "modify files in the Hack folder"),
]

_START = r"""(?:(?<![\w/.:])/[a-z]/|(?<![a-z])[a-zA-Z]:[\\/]|\\\\[a-z0-9_.$-]+\\|~[\\/]|%[a-z_]+%[\\/]|\$env:[a-z_]+[\\/])"""
_PATH = re.compile(_START + r"""[^\s"'|;<>`]*""", re.I)
_QUOTED = re.compile(r"""(["'])(""" + _START + r"""[^"'\r\n|<>`]*)\1""", re.I)

# Installed programs: running one (e.g. Python311\python.exe -c "...") is not "working in" its folder (26 Nov:
# the program's own path made every Antigravity python command look "outside"). What it does is still checked.
_PROGRAM_DIRS = (r"c:\program files", r"c:\program files (x86)", r"c:\windows",
                 str(Path.home() / "AppData" / "Local" / "Programs").lower(),
                 str(Path.home() / "AppData" / "Local" / "Microsoft" / "WindowsApps").lower())


def _norm(p: str) -> str:
    return str(p).replace("/", "\\").rstrip("\\").lower()


def _expand(p: str) -> str:
    """$env:TEMP\\x, %TEMP%\\x and ~\\x -> real paths, so they can be compared with the trusted folders."""
    p = re.sub(r"\$env:([a-z_]+)", r"%\1%", p, flags=re.I)
    p = re.sub(r"^/([a-z])/", lambda m: m.group(1).upper() + ":\\", p, flags=re.I)     # Git Bash: /c/Users/...
    return os.path.expanduser(os.path.expandvars(p))


def _paths(cmd: str) -> list:
    """Every path in a command. Quoted paths may hold spaces ("C:\\Program Files\\...")."""
    found = [m.group(2) for m in _QUOTED.finditer(cmd)]
    rest = _QUOTED.sub(" ", cmd)
    found += _PATH.findall(rest)
    return [_expand(p.rstrip(".,:)")) for p in found if len(p) > 3]


def _is_program(p: str) -> bool:
    n = _norm(p)
    return n.endswith((".exe", ".com")) and any(n.startswith(d + "\\") for d in _PROGRAM_DIRS)


def _folder_of(p: str) -> str:
    try:
        q = Path(p)
        return str(q.parent if q.suffix or not q.is_dir() else q)
    except Exception:
        return str(p)


def _short(cmd: str, limit: int = 160) -> str:
    flat = " ".join(str(cmd).split())
    return (flat[:limit].rstrip() + "…") if len(flat) > limit else flat


class Watch:
    """One per answer. Warns on risky actions; asks permission for crucial actions / outside folder changes."""

    def __init__(self, roots, who: str, on_warn=None, on_confirm=None, cfg: dict | None = None):
        self.roots_raw = [str(r) for r in roots]
        self.roots = [_norm(r) for r in roots]
        self.who = who
        self.on_warn = on_warn
        self.on_confirm = on_confirm
        self.cfg = cfg or {}
        self.seen = set()
        self.warnings: list = []

    def inside(self, path: str) -> bool:
        p = _norm(path)
        return any(p == r or p.startswith(r + "\\") for r in self.roots)

    def _warn(self, text: str) -> None:
        if text in self.seen:
            return
        self.seen.add(text)
        self.warnings.append(text)
        try:
            log_line = " ".join(text.split(DETAILS_SEP, 1)[0].split())
            with LOG.open("a", encoding="utf-8") as f:
                f.write(time.strftime("%Y-%m-%d %H:%M:%S ") + log_line + "\n")
        except OSError:
            pass
        if self.on_warn:
            try:
                self.on_warn(text)
            except Exception as e:
                print(f"  (watch warning failed: {e})")

    def _check_permission(self, reason: str, folder: str | None = None, kind: str | None = None) -> bool:
        mode = (self.cfg or {}).get("permission_mode", "ask_once")
        if mode == "dont_ask":
            return True
        if mode == "never":
            self._warn(f"Blocked (Settings: never allow): {self.who} {reason}")
            return False
        if kind and kind in ((self.cfg or {}).get("always_allow") or []):
            return True                 # "Always allow" picked in the popup earlier (saved)

        norm_folder = _norm(folder) if folder else None
        if mode == "ask_once":
            if norm_folder and any(norm_folder == _norm(f) or norm_folder.startswith(_norm(f) + "\\")
                                   for f in SESSION_APPROVED_FOLDERS):
                return True
            if not norm_folder and reason in SESSION_APPROVED_ACTIONS:
                return True

        if not self.on_confirm:
            return True

        question = f"{self.who} {reason}."
        try:
            res = self.on_confirm(question, folder=folder, always=bool(kind))     # popup gets "Always allow"
        except TypeError:
            res = self.on_confirm(question, folder=folder)
        approved, add_trusted = (res[0], res[1]) if isinstance(res, tuple) else (bool(res), False)

        if approved:
            if norm_folder:
                SESSION_APPROVED_FOLDERS.add(folder)
            else:
                SESSION_APPROVED_ACTIONS.add(reason)
            if add_trusted and folder:
                self.roots.append(_norm(folder))      # the popup's window saved it as a trusted folder
            elif add_trusted and kind:
                self._save_always(kind)
            return True
        return False

    def _save_always(self, kind: str) -> None:
        allow = list(self.cfg.get("always_allow") or [])
        if kind not in allow:
            allow.append(kind)
            self.cfg["always_allow"] = allow
            try:
                from core import save_config
                save_config(self.cfg)
            except Exception as e:
                print(f"  (couldn't save 'always allow': {e})")

    def command(self, cmd: str, ask: bool = True) -> bool:
        """A shell command the AI wants to run. Returns True if allowed, False if permission denied.
        ask=False: only warn (the permission was already checked before it ran)."""
        if not cmd:
            return True
        full = str(cmd).strip()
        short = _short(full, 160)
        extra = (DETAILS_SEP + full) if (len(" ".join(full.split())) > 160 or "\n" in full) else ""
        reasons = []
        for pat, why in RISKY:
            m = re.search(pat, full, re.I)
            if m:
                hit = " ".join(m.group(0).split())[:40]
                reasons.append(f"{why} (matched: {hit})" if hit else why)
        outside = [p for p in _paths(full) if not self.inside(p) and not _is_program(p)
                   and not p.lower().startswith("c:\\windows\\system32")]
        if outside:
            reasons.append("works outside your trusted folders (" + ", ".join(sorted(set(outside))[:3]) + ")")
        if reasons:
            self._warn(f"{self.who} ran a command that {'; '.join(reasons)}: {short}{extra}")
        if not ask:
            return True

        crucial_reason = next((why for pat, why in CRUCIAL_COMMANDS if re.search(pat, full, re.I)), None)
        if crucial_reason:
            if not self._check_permission(f"wants to run a command that will {crucial_reason}: {short}{extra}",
                                          kind=crucial_reason):
                return False

        # A shell command can read, change or delete anything, so Orbi can't tell "only looking" from "changing".
        # Any command that works in an outside folder asks (once per folder in "ask_once"), 26 Nov: before this,
        # only commands that clearly wrote there asked; the rest just warned, even with "Ask once per folder" on.
        folders = []
        for p in outside:
            f = _folder_of(p)
            if f.lower() not in (x.lower() for x in folders):
                folders.append(f)
        for f in folders:
            if not self._check_permission(f"wants to run a command in {f}, outside your trusted folders: {short}{extra}",
                                          folder=f):
                return False
        return True

    def workdir(self, path: str) -> bool:
        """The folder a shell command runs in. Outside the trusted folders = the command works there: ask."""
        if not path:
            return True
        p = _expand(str(path))
        if not re.match(r"^([a-zA-Z]:[\\/]|\\\\)", p) or self.inside(p):
            return True
        self._warn(f"{self.who} ran a command in a folder outside your trusted folders: {p}")
        return self._check_permission(f"wants to run commands in {p}, outside your trusted folders", folder=p)

    def path(self, path: str, writing: bool, ask: bool = True) -> bool:
        """A file the AI read (writing=False) or changed (writing=True). Returns True if allowed, False if denied."""
        if not path or not re.match(r"^([a-zA-Z]:[\\/]|\\\\)", str(path)):
            return True
        why = None
        folder = None
        is_crucial = False

        if not self.inside(path):
            why = "outside your trusted folders"
            try:
                p = Path(path)
                folder = str(p.parent if p.suffix or not p.is_dir() else p)
            except Exception:
                folder = str(path)
            if writing:
                is_crucial = True
        elif re.search(r"[\\/]hack([\\/]|$)", str(path), re.I):
            why = "in the Hack folder"
            if writing:
                is_crucial = True
        elif re.search(r"(^|[\\/])(\.env|credentials\.json|secrets\.json)$|\.(key|pem)$", str(path), re.I):
            why = "a key / password file"
            if writing:
                is_crucial = True

        if why:
            self._warn(f"{self.who} {'changed' if writing else 'read'} a file {why}: {path}")

        if is_crucial and writing and ask:
            allowed = self._check_permission(f"wants to modify a file {why}: {path}",
                                             folder=folder if why.startswith("outside") else None,
                                             kind=None if why.startswith("outside") else f"change a file {why}")
            if not allowed:
                return False

        return True

