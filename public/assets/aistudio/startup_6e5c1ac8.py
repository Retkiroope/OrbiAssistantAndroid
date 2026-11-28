# startup.py - Orbi "Start with Windows": a shortcut in your Startup folder.
# On = the shortcut exists: at login Orbi opens minimized on the taskbar (hold the talk key
# to use it; the voice popup shows what you said). Off = the shortcut is deleted.
# Nothing else in Windows is changed.
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
import edition       # noqa: E402
NAME = edition.STARTUP_NAME + ".lnk"     # "Orbi (public).lnk" in the public Orbi (no clash with the full Orbi)
OLD_NAMES = (edition.OLD_NAME + ".lnk",) if edition.SHARED else ()   # older shared packages: moved to NAME


MAC = sys.platform == "darwin"      # Mac: a LaunchAgent (~/Library/LaunchAgents) instead of a Startup shortcut
MAC_LABEL = "fi.orbi." + ("public" if edition.SHARED else "full")   # = the public app's bundle id


def startup_dir():
    if MAC:
        return os.path.expanduser("~/Library/LaunchAgents")
    return os.path.join(os.environ.get("APPDATA", ""), r"Microsoft\Windows\Start Menu\Programs\Startup")


def link_path():
    if not MAC:
        for old in OLD_NAMES:                   # "Jarvis Free.lnk" from an older package -> the new name
            p = os.path.join(startup_dir(), old)
            if os.path.exists(p):
                try:
                    os.replace(p, os.path.join(startup_dir(), NAME))
                except OSError:
                    pass
    return os.path.join(startup_dir(), MAC_LABEL + ".plist" if MAC else NAME)


def _set_mac(on):
    import plistlib
    path = link_path()
    if not on:
        if os.path.exists(path):
            os.remove(path)
        return True, ""
    os.makedirs(startup_dir(), exist_ok=True)
    with open(path, "wb") as f:
        plistlib.dump({"Label": MAC_LABEL, "RunAtLoad": True, "WorkingDirectory": HERE,
                       # through the "Orbi" app (installer), so the microphone permission is the app's own
                       "ProgramArguments": ["/usr/bin/open", "-b", MAC_LABEL, "--args", "--minimized"] if edition.SHARED
                       else [sys.executable, os.path.join(HERE, "Orbi.pyw"), "--minimized"]}, f)
    return True, ""


def enabled():
    return os.path.exists(link_path())


def _pythonw():
    exe = sys.executable
    if exe.lower().endswith("python.exe"):
        cand = exe[:-10] + "pythonw.exe"
        if os.path.exists(cand):
            return cand
    return exe


def _q(s):
    return "'" + s.replace("'", "''") + "'"          # PowerShell single-quoted string


def set_enabled(on):
    """Returns (ok, message)."""
    if MAC:
        try:
            return _set_mac(on)
        except Exception as e:
            return False, str(e)
    try:
        if not on:
            if enabled():
                os.remove(link_path())
            return True, ""
        icon = os.path.join(HERE, "icon.ico")
        ps = ("$s=(New-Object -ComObject WScript.Shell).CreateShortcut(" + _q(link_path()) + ");"
              "$s.TargetPath=" + _q(_pythonw()) + ";"
              "$s.Arguments=" + _q('"' + os.path.join(HERE, "Orbi.pyw") + '" --minimized') + ";"
              "$s.WorkingDirectory=" + _q(HERE) + ";"
              + ("$s.IconLocation=" + _q(icon) + ";" if os.path.exists(icon) else "")
              + "$s.Save()")
        r = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", ps],
                           capture_output=True, text=True, timeout=20,
                           creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        if r.returncode != 0 or not enabled():
            return False, (r.stderr or "shortcut was not created").strip()[:200]
        return True, ""
    except Exception as e:
        return False, str(e)
