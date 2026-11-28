"""Which Orbi this is.

SHARED = the public Orbi (the one people get; called just "Orbi", Windows and Mac), made by
public\\build_public.py. It is the same code with a file named PUBLIC_EDITION.txt next to this one (older packages
had SHARED_EDITION.txt, FREE_EDITION.txt or PLUS_EDITION.txt: those count too, so an update over them works). It replaced the separate
Jarvis Free and Jarvis Plus (user, 25 Nov). The shared Orbi:
- has a "Free models / All models" switch in Settings (cfg "model_set", default "free"):
  free = Antigravity's free models (Gemini 4 Hydrogen, 3.8 Flash) + OpenCode's free models; all = every AI (Claude Pro, Claude API,
  Gemini API too). AIs that aren't set up open the setup helper (ai_setup.py) when picked.
- has no project work (no HANDOFF, ORBI_LOG, locks or project folders) and nothing about the AHK folder.
- files in Documents only. Full shell access is OFF by default (Settings switch, cfg "shell_access").
SIMPLE = SHARED: the "made for other people" rules (no projects, Documents only).
The normal Orbi has no marker file, so nothing changes for it: all models, full shell, projects.
FREE / PLUS stay as names for old code paths: FREE = SHARED with free models only right now, PLUS = SHARED.
"""
import os
from pathlib import Path

HERE = Path(__file__).parent
# a file, so is_file (Windows ignores case: never give a folder a marker's name)
SHARED = any((HERE / n).is_file() for n in ("PUBLIC_EDITION.txt", "SHARED_EDITION.txt", "FREE_EDITION.txt",
                                            "PLUS_EDITION.txt"))
SIMPLE = SHARED
PLUS = SHARED           # old name: "the shareable edition"

# Names. The shared Orbi is called just "Orbi" everywhere people see it (user, 25 Nov: "free version is a bad
# name, it's just Orbi, the public version"). Hidden ids say "Public" so they never clash with the user's own
# full Jarvis on the same PC. Older "Jarvis Free" installs are moved over by the installer.
NAME = "Orbi"                                           # shortcut / app name people see (Desktop, Start menu)
VERSION = "1.4.0"                                       # user-facing app version (Store MSIX: 1.4.0.0)
OLD_NAME = "Jarvis Free"                                # shortcut names of older shared packages (removed on update)
# Startup + Pause key shortcuts: the full Orbi already uses "Orbi.lnk" there, so the shared one needs its own
STARTUP_NAME = "Orbi (public)" if SHARED else "Orbi"
APP_ID = "Orbi.Public" if SHARED else "Orbi.Assistant"   # taskbar group (hidden)
TAG = "Orbi.Public" if SHARED else "Orbi"                # prefix of the Windows mutex / event names, saved keys (hidden)

FREE_MODES = ("antigravity", "opencode", "gemini", "openrouter")   # "Free models": no payment (Gemini API and
                                                                    # OpenRouter Auto Free use a free key)

# The loaded config (core.load_config sets it), so code without a cfg at hand can read the switches.
CFG: dict = {}


def _cfg(cfg):
    return CFG if cfg is None else cfg


def free_only(cfg: dict | None = None) -> bool:
    """True when Settings > AI MODELS says "Free models". Default: Free in the shared Orbi, All in the user's own
    (the own Orbi got the same switch too, user 25 Nov)."""
    return _cfg(cfg).get("model_set", "free" if SHARED else "all") != "all"


def shell_on(cfg: dict | None = None) -> bool:
    """Full shell access for the AIs. The user's own Orbi: always on. Shared Orbi: off unless switched on."""
    return (not SHARED) or bool(_cfg(cfg).get("shell_access", False))


class _Free:
    """edition.FREE reads like the old constant, but follows the Settings switch."""
    def __bool__(self):
        return free_only()


FREE = _Free()


# Rules every AI gets in the shared Orbi (Antigravity, Claude Pro, Gemini API, OpenCode).
# {docs} = trusted_folders(): Documents + the folders the user added in Settings > TRUSTED FOLDERS.
RULES = """

FILES: you may read and write files only in the user's trusted folders (Documents and the ones they added):
  {docs}
To look at files there use Orbi's tools list_files, read_file and search_files (you DO have them: never say you
can't list or read a folder). To create or change files use your own write / edit tools.
For any other folder call request_folder_access first (Orbi asks the user); never just refuse.
{shell}
Before you delete or overwrite a file, ask the user first. Never write passwords or keys into files.
The user may not be good with computers: explain things in short, simple, friendly sentences.
Keep answers short unless the user asks for more."""

NO_SHELL_RULE = """You have NO shell / command line: never try to run programs or commands. For PC actions use Orbi's tools
(open_app, open_website, set_volume, get_datetime, set_timer...). If no tool fits, say in one short sentence that
you can't do that, at once. Don't use your own browser tools, sub-agents or scheduling for PC commands."""

SHELL_RULE = """You have a shell, but use Orbi's tools first (open_app, open_website, set_volume, get_datetime, set_timer...).
Use the shell only when no tool fits. Never run commands that delete, install or change system settings without
asking the user first. Don't use your own browser tools, sub-agents or scheduling for PC commands."""


def rules(cfg: dict | None = None) -> str:
    docs = "\n  ".join(str(f) for f in trusted_folders(cfg))
    return RULES.format(docs=docs, shell=SHELL_RULE if shell_on(cfg) else NO_SHELL_RULE)


def trusted_folders(cfg: dict | None = None) -> list:
    """Shared Orbi: the folders the AIs may use. Documents always, plus the ones added in Settings
    (cfg "project_folders", user 25 Nov: "add more folders to trusted folders when using Free models")."""
    out = [documents()]
    try:                                    # + folders the user allowed once (folder_access.py)
        import folder_access
        extra = list(folder_access.session_folders())
    except Exception:
        extra = []
    for f in list(_cfg(cfg).get("project_folders") or []) + extra:
        p = Path(f)
        if p.is_dir() and all(str(p).lower() != str(o).lower() for o in out):
            out.append(p)
    return out


def documents() -> Path:
    """The user's Documents folder (OneDrive-redirected too), the only folder the AIs may use in FREE / PLUS."""
    try:
        import ctypes
        from ctypes import wintypes
        buf = ctypes.create_unicode_buffer(wintypes.MAX_PATH)
        if ctypes.windll.shell32.SHGetFolderPathW(None, 5, None, 0, buf) == 0 and buf.value:   # CSIDL_PERSONAL
            return Path(buf.value)
    except Exception:
        pass
    return Path(os.path.expanduser("~")) / "Documents"
