"""Things Orbi can do on your PC. Used by both the smart (Claude) and free brains."""
import ctypes
import datetime as dt
import glob
import json
import os
import re
import subprocess
import sys
import threading
import time
import urllib.parse
from pathlib import Path

from lang import t

MAC = sys.platform == "darwin"      # The shared Orbi on a Mac: the same tools with macOS commands
HERE = Path(__file__).parent
MEMORY_FILE = HERE / "memory.json"

CFG: dict = {}


def say(text: str) -> None:  # replaced by main program with the real voice
    print(text)


def confirm(question: str) -> bool:  # replaced by main program (asks you yes/no)
    return input(f"{question} (y/n) ").strip().lower().startswith("y")


# ---------------------------------------------------------------- apps
def _osa(script: str) -> str:
    """Run AppleScript (Mac only); returns its output."""
    r = subprocess.run(["osascript", "-e", script], capture_output=True, text=True, timeout=20)
    if r.returncode != 0:
        raise RuntimeError(r.stderr.strip() or "osascript failed")
    return r.stdout.strip()


def _open_path(path) -> None:
    if MAC:
        subprocess.Popen(["open", str(path)])
    else:
        os.startfile(path)


MAC_APP_DIRS = ("/Applications", "/Applications/Utilities", "/System/Applications",
                "/System/Applications/Utilities", str(Path.home() / "Applications"))


def _find_mac_app(name: str) -> str | None:
    """Best match for a program name among the Mac's .app bundles."""
    name = name.lower().strip()
    best = None
    for root in MAC_APP_DIRS:
        for path in glob.glob(os.path.join(root, "*.app")):
            stem = Path(path).stem.lower()
            if stem == name:
                return path
            if name in stem and (best is None or len(stem) < len(Path(best).stem)):
                best = path
    return best


def _start(target: str) -> None:
    if MAC:
        if re.match(r"^[a-z][\w+.-]*:", target) or os.path.exists(target):
            subprocess.Popen(["open", target])          # spotify:, ms-settings: style links, files, folders
        else:
            subprocess.Popen(["open", "-a", target])    # an app by name, e.g. "Calculator"
        return
    # os.startfile = what "start" does, but without cmd.exe, which cuts targets at & ^ | and line breaks
    # (e.g. a link like https://...?a=1&b=2 or a folder named "Tom & Jerry")
    os.startfile(target)


def _find_start_menu_shortcut(name: str) -> str | None:
    name = name.lower().strip()
    roots = [
        os.path.expandvars(r"%ProgramData%\Microsoft\Windows\Start Menu\Programs"),
        os.path.expandvars(r"%AppData%\Microsoft\Windows\Start Menu\Programs"),
        str(Path.home() / "Desktop"),
        str(Path.home() / "OneDrive" / "Desktop"),
    ]
    best = None
    for root in roots:
        for path in glob.glob(os.path.join(root, "**", "*.lnk"), recursive=True) + \
                glob.glob(os.path.join(root, "**", "*.url"), recursive=True):
            stem = Path(path).stem.lower()
            if "uninstall" in stem:
                continue
            if stem == name:
                return path
            if name in stem and (best is None or len(stem) < len(Path(best).stem)):
                best = path
    return best


_UWP_CACHE: tuple[float, list[tuple[str, str]]] | None = None


def _start_apps() -> list[tuple[str, str]]:
    """Return [(name_lower, app_id), ...] from Windows Start Apps (cached 60s)."""
    global _UWP_CACHE
    if os.name != "nt":
        return []
    now = time.monotonic()
    if _UWP_CACHE is not None and now - _UWP_CACHE[0] < 60:
        return _UWP_CACHE[1]
    try:
        r = subprocess.run(
            ["powershell", "-NoProfile", "-Command",
             "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; Get-StartApps | ConvertTo-Json -Compress"],
            capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=4,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
        )
        raw = json.loads(r.stdout or "[]")
        if isinstance(raw, dict):
            raw = [raw]
        apps = [(str(item.get("Name") or "").strip(), str(item.get("AppID") or "").strip())
                for item in raw if item.get("Name") and item.get("AppID")]
        _UWP_CACHE = (now, apps)
        return apps
    except Exception:
        return []


def _find_uwp_app(name: str) -> tuple[str, str] | None:
    """Find an installed Microsoft Store / UWP app via Get-StartApps."""
    key = name.lower().strip()
    best = None
    for app_name, app_id in _start_apps():
        low = app_name.lower()
        if "uninstall" in low or app_id.lower().startswith(("http://", "https://")):
            continue
        if low == key:
            return app_name, app_id
        if key in low and (best is None or len(low) < len(best[0])):
            best = (app_name, app_id)
    return best


def open_app(name: str) -> str:
    key = name.lower().strip()
    alias = CFG.get("app_aliases", {}).get(key)
    if alias:
        _start(alias)
        return t(f"Opened {name}.", f"Avasin: {name}.")
    if MAC:
        app = _find_mac_app(key)
        if app:
            subprocess.Popen(["open", app])
            return t(f"Opened {Path(app).stem}.", f"Avasin: {Path(app).stem}.")
        return t(f"I couldn't find an app called {name}.", f"En löytänyt ohjelmaa nimeltä {name}.")
    shortcut = _find_start_menu_shortcut(key)
    if shortcut:
        os.startfile(shortcut)
        return t(f"Opened {Path(shortcut).stem}.", f"Avasin: {Path(shortcut).stem}.")
    # Only hand it to Windows if it really exists, otherwise Windows shows an error popup
    import shutil
    if re.fullmatch(r"[\w.\-]+", key) and (shutil.which(key) or shutil.which(key + ".exe")):
        _start(key)
        return t(f"Opened {name}.", f"Avasin: {name}.")
    uwp = _find_uwp_app(key)
    if uwp:
        app_name, app_id = uwp
        subprocess.Popen(["explorer.exe", f"shell:AppsFolder\\{app_id}"])
        return t(f"Opened {app_name}.", f"Avasin: {app_name}.")
    return t(f"I couldn't find an app called {name}. You can add it to app_aliases in config.json.",
             f"En löytänyt ohjelmaa nimeltä {name}. Voit lisätä sen config.jsonin app_aliases-kohtaan.")


def add_app_alias(name: str, path: str) -> str:
    """Save a custom app shortcut (name -> file path/URI) so open_app/close_app can launch it."""
    key = (name or "").strip().lower()
    target = (path or "").strip().strip('"')
    if not key or not target:
        return t("Give both an app name and its file path.", "Anna sekä ohjelman nimi että polku.")
    aliases = CFG.setdefault("app_aliases", {})
    aliases[key] = target
    try:
        from core import save_config
        save_config(CFG)
    except Exception:
        pass
    return t(f"Added app '{key}' ({target}).", f"Lisätty ohjelma '{key}' ({target}).")


def remove_app_alias(name: str) -> str:
    """Remove a custom app shortcut from app_aliases."""
    key = (name or "").strip().lower()
    aliases = CFG.get("app_aliases", {})
    if key not in aliases:
        return t(f"No custom app named '{name}'.", f"Omaa ohjelmaa '{name}' ei löydy.")
    aliases.pop(key, None)
    try:
        from core import save_config
        save_config(CFG)
    except Exception:
        pass
    return t(f"Removed app '{key}'.", f"Poistettu ohjelma '{key}'.")


def _process_name(alias: str) -> str:
    """App alias -> the part of its process name: "spotify:" -> spotify, "steam://open/main" -> steam,
    "C:\\Games\\Foo\\foo.exe" -> foo, "ms-settings:" -> systemsettings."""
    a = alias.strip().strip('"').lower()
    m = re.match(r"^([a-z][\w+.-]+):", a)       # a link (2+ letters, so not a C:\ path)
    if m:
        scheme = m.group(1)
        return {"ms-settings": "systemsettings"}.get(scheme, scheme)
    a = re.split(r"[\\/]", a)[-1]               # a full path: just the file name
    return a.removesuffix(".exe").removesuffix(".lnk")


def close_app(name: str) -> str:
    import psutil

    key = name.lower().strip()
    if not key:                                 # "" would match every program
        return t("Which program should I close?", "Minkä ohjelman suljen?")
    exe = CFG.get("app_aliases", {}).get(key, key)
    exe = _process_name(exe)
    if not exe:
        return t(f"No running program matching {name}.", f"Ohjelma {name} ei ole käynnissä.")
    pids = [p.pid for p in psutil.process_iter(["name"])
            if p.info["name"] and exe in p.info["name"].lower().replace(".exe", "")]
    if not pids:
        return t(f"No running program matching {name}.", f"Ohjelma {name} ei ole käynnissä.")
    if MAC:                                     # ask the app to quit normally (it can save work)
        names = {psutil.Process(pid).name() for pid in pids}
        for n in names:
            try:
                _osa('quit app "' + n.replace('"', "").replace("\\", "") + '"')
            except Exception as e:
                print(f"  (couldn't quit {n}: {e})")
        return t(f"Asked {name} to close.", f"Pyysin ohjelmaa {name} sulkeutumaan.")
    for pid in pids:
        # no /f: asks the program to close normally so it can save work
        subprocess.run(["taskkill", "/pid", str(pid), "/t"], capture_output=True)
    return t(f"Asked {name} to close.", f"Pyysin ohjelmaa {name} sulkeutumaan.")


# ---------------------------------------------------------------- web
def _browser():
    """webbrowser, imported on first use: importing it costs ~25 ms at start."""
    import webbrowser
    return webbrowser


def open_website(site: str) -> str:
    key = site.lower().strip()
    url = CFG.get("website_aliases", {}).get(key)
    if not url:
        url = site if re.match(r"^https?://", site) else f"https://{site.strip()}"
    _browser().open(url)
    return t(f"Opened {url}.", f"Avasin sivun {key}.")


def web_search_in_browser(query: str) -> str:
    _browser().open("https://www.google.com/search?q=" + urllib.parse.quote(query))
    return t(f"Searched Google for {query}.", f"Haettu Googlesta: {query}.")


def play_on_youtube(query: str) -> str:
    _browser().open("https://www.youtube.com/results?search_query=" + urllib.parse.quote(query))
    return t(f"Opened YouTube results for {query}.", f"YouTube-haku avattu: {query}.")


def open_folder(folder: str) -> str:
    known = {
        "downloads": Path.home() / "Downloads", "lataukset": Path.home() / "Downloads",
        "tiedostot": Path.home() / "Documents",
        "kuvat": Path.home() / "Pictures", "musiikki": Path.home() / "Music", "videot": Path.home() / "Videos",
        "documents": Path.home() / "Documents",
        "desktop": Path.home() / "OneDrive" / "Desktop" if (Path.home() / "OneDrive" / "Desktop").exists()
        else Path.home() / "Desktop",
        "movies": Path.home() / "Movies", "elokuvat": Path.home() / "Movies",
        "pictures": Path.home() / "Pictures",
        "music": Path.home() / "Music",
        "videos": Path.home() / "Videos",
    }
    known["työpöytä"] = known["desktop"]        # was always OneDrive\Desktop, missing on PCs without OneDrive
    path = known.get(folder.lower().strip(), Path(folder))
    if not path.exists():
        return t(f"Folder not found: {folder}", f"Kansiota ei löytynyt: {folder}")
    _open_path(path)
    return t(f"Opened {path}.", f"Avasin kansion {path.name}.")


# ---------------------------------------------------------------- sound / media
VK = {"mute": 0xAD, "down": 0xAE, "up": 0xAF, "next": 0xB0, "previous": 0xB1,
      "stop": 0xB2, "play_pause": 0xB3}


def _press(vk: int, times: int = 1) -> None:
    for _ in range(times):
        ctypes.windll.user32.keybd_event(vk, 0, 0, 0)
        ctypes.windll.user32.keybd_event(vk, 0, 2, 0)


def _endpoint():
    from pycaw.pycaw import AudioUtilities

    speakers = AudioUtilities.GetSpeakers()
    if hasattr(speakers, "EndpointVolume"):
        return speakers.EndpointVolume
    from ctypes import POINTER, cast
    from comtypes import CLSCTX_ALL
    from pycaw.pycaw import IAudioEndpointVolume

    iface = speakers.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
    return cast(iface, POINTER(IAudioEndpointVolume))


def set_volume(action: str, level: int | None = None) -> str:
    """action: set | up | down | mute | unmute | get"""
    if MAC:
        return _mac_volume(action, level)
    try:
        vol = _endpoint()
        if action == "set" and level is not None:
            vol.SetMute(0, None)
            vol.SetMasterVolumeLevelScalar(max(0, min(100, int(level))) / 100, None)
        elif action == "up":
            vol.SetMasterVolumeLevelScalar(min(1.0, vol.GetMasterVolumeLevelScalar() + (level or 10) / 100), None)
        elif action == "down":
            vol.SetMasterVolumeLevelScalar(max(0.0, vol.GetMasterVolumeLevelScalar() - (level or 10) / 100), None)
        elif action == "mute":
            vol.SetMute(1, None)
            return t("Muted.", "Mykistetty.")
        elif action == "unmute":
            vol.SetMute(0, None)
            return t("Unmuted.", "Mykistys poistettu.")
        v = round(vol.GetMasterVolumeLevelScalar() * 100)
        return t(f"Volume is {v} percent.", f"Äänenvoimakkuus on {v} prosenttia.")
    except Exception:
        # fallback: media keys (each press is about 2%)
        if action in ("up", "down"):
            _press(VK[action], max(1, (level or 10) // 2))
        elif action in ("mute", "unmute"):
            _press(VK["mute"])
        return t(f"Volume {action}.", "Äänenvoimakkuutta säädetty.")


def _mac_volume(action: str, level) -> str:
    """macOS volume through AppleScript (no extra packages, no permission prompt)."""
    now = int(_osa("output volume of (get volume settings)") or 0)
    if action == "set" and level is not None:
        _osa(f"set volume output volume {max(0, min(100, int(level)))} without output muted")
    elif action in ("up", "down"):
        step = (level or 10) * (1 if action == "up" else -1)
        _osa(f"set volume output volume {max(0, min(100, now + step))}")
    elif action == "mute":
        _osa("set volume with output muted")
        return t("Muted.", "Mykistetty.")
    elif action == "unmute":
        _osa("set volume without output muted")
        return t("Unmuted.", "Mykistys poistettu.")
    v = int(_osa("output volume of (get volume settings)") or 0)
    return t(f"Volume is {v} percent.", f"Äänenvoimakkuus on {v} prosenttia.")


MAC_PLAYERS = ("Spotify", "Music")
MAC_MEDIA = {"play_pause": "playpause", "next": "next track", "previous": "previous track", "stop": "pause"}


def media_control(action: str) -> str:
    """action: play_pause | next | previous | stop"""
    if action not in VK:
        return t(f"Unknown media action {action}.", "Tuntematon toisto-komento.")
    if MAC:     # Macs have no media-key API for apps: control Spotify or Apple Music when one runs
        import psutil
        running = {p.info["name"] for p in psutil.process_iter(["name"])}
        player = next((p for p in MAC_PLAYERS if p in running), None)
        if not player:
            return t("No music app (Spotify or Music) is running.", "Musiikkisovellus (Spotify tai Musiikki) ei ole auki.")
        _osa(f'tell application "{player}" to {MAC_MEDIA[action]}')
    else:
        _press(VK[action])
    return t(f"Media {action.replace('_', '/')}.", {"play_pause": "Toisto/tauko.", "next": "Seuraava kappale.", "previous": "Edellinen kappale.", "stop": "Toisto pysäytetty."}[action])


# ---------------------------------------------------------------- system
def get_datetime() -> str:
    now = dt.datetime.now()
    days = ["maanantai", "tiistai", "keskiviikko", "torstai", "perjantai", "lauantai", "sunnuntai"]
    months = ["tammikuuta", "helmikuuta", "maaliskuuta", "huhtikuuta", "toukokuuta", "kesäkuuta", "heinäkuuta",
              "elokuuta", "syyskuuta", "lokakuuta", "marraskuuta", "joulukuuta"]
    return t(now.strftime("It's %H:%M on %A, %d %B %Y."),
             f"Kello on {now.hour}.{now.minute:02d}, {days[now.weekday()]} {now.day}. {months[now.month - 1]} {now.year}.")


def system_status() -> str:
    import psutil

    cpu = psutil.cpu_percent(interval=0.5)
    ram = psutil.virtual_memory()
    disk = psutil.disk_usage("/" if MAC else "C:\\")
    parts = [t(f"CPU {cpu:.0f}%", f"prosessori {cpu:.0f} prosenttia"),
             t(f"RAM {ram.percent:.0f}% used ({ram.used / 2**30:.1f} of {ram.total / 2**30:.1f} GB)",
               f"muisti {ram.percent:.0f} prosenttia käytössä ({ram.used / 2**30:.0f} / {ram.total / 2**30:.0f} gigatavua)"),
             t(f"{'disk' if MAC else 'C drive'} {disk.percent:.0f}% full ({disk.free / 2**30:.0f} GB free)",
               f"{'levy' if MAC else 'C-asema'} {disk.percent:.0f} prosenttia täynnä ({disk.free / 2**30:.0f} gigatavua vapaana)")]
    bat = psutil.sensors_battery()
    if bat:
        parts.append(t(f"battery {bat.percent:.0f}%{' charging' if bat.power_plugged else ''}",
                       f"akku {bat.percent:.0f} prosenttia{' latautuu' if bat.power_plugged else ''}"))
    top = sorted(psutil.process_iter(["name", "memory_info"]),
                 key=lambda p: p.info["memory_info"].rss if p.info["memory_info"] else 0, reverse=True)[:3]
    parts.append(t("biggest memory users: ", "eniten muistia käyttävät: ") + ", ".join(p.info["name"].removesuffix(".exe") for p in top))
    s = "; ".join(parts) + "."
    return s[0].upper() + s[1:]


def take_screenshot() -> str:
    from PIL import ImageGrab

    folder = Path.home() / "Pictures" / "Orbi Screenshots"
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / dt.datetime.now().strftime("screenshot_%Y-%m-%d_%H-%M-%S.png")
    ImageGrab.grab(all_screens=True).save(path)
    return t(f"Screenshot saved to {path}.", "Kuvakaappaus tallennettu Kuvat-kansioon.")


def look_at_screen(monitor: str = "all", grid: bool = False) -> list:
    """Screenshot sent to the AI as an image so it can see the screen."""
    import base64
    import io

    from PIL import ImageGrab
    import gui_control

    img = ImageGrab.grab(all_screens=(monitor == "all"))
    img.thumbnail((1568, 1568))          # big enough to read text, not wasteful
    if grid:
        img = gui_control.draw_coordinate_grid(img)
    buf = io.BytesIO()
    img.convert("RGB").save(buf, format="JPEG", quality=85)
    b = gui_control.screen_bounds()
    note = (
        f"Screenshot of the user's screen (image {img.width}x{img.height}; "
        f"virtual desktop {b['width']}x{b['height']} at ({b['left']}, {b['top']}); "
        f"primary screen {b['primary_width']}x{b['primary_height']})."
    )
    if grid:
        note += " Normalized 0-1000 coordinate grid overlaid (use normalized=True with mouse_action)."
    return [
        {"type": "image", "source": {"type": "base64", "media_type": "image/jpeg",
                                     "data": base64.b64encode(buf.getvalue()).decode()}},
        {"type": "text", "text": note},
    ]


def power(action: str, skip_confirm: bool = False) -> str:
    """action: lock | sleep | restart | shutdown | cancel_shutdown"""
    if MAC:
        return _mac_power(action, skip_confirm=skip_confirm)
    if action == "lock":
        ctypes.windll.user32.LockWorkStation()
        return t("Locked.", "Kone lukittu.")
    if action == "cancel_shutdown":
        subprocess.run(["shutdown", "/a"], capture_output=True)
        for e in list(_timers):
            if e.get("is_action") and re.search(r"\b(shut\s*down|restart|reboot|sleep|sammuta|käynnistä|lepotila)\b", e.get("label", ""), re.I):
                e["timer"].cancel()
                _timers.remove(e)
        return t("Shutdown cancelled.", "Sammutus peruttu.")
    if action not in ("sleep", "restart", "shutdown"):
        return t(f"Unknown power action {action}.", "Tuntematon virtatoiminto.")
    fi_action = {"sleep": "laitan koneen lepotilaan", "restart": "käynnistän koneen uudelleen",
                 "shutdown": "sammutan koneen"}[action]
    if not skip_confirm and not confirm(t(f"Are you sure you want me to {action} the computer?", f"Haluatko varmasti, että {fi_action}?")):
        return t("The user said no, so nothing was done.", "Käyttäjä vastasi ei, joten mitään ei tehty.")
    if action == "sleep":
        subprocess.run(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"])
    elif action == "restart":
        subprocess.run(["shutdown", "/r", "/t", "30"])
        return t("Restarting in 30 seconds. Say 'cancel shutdown' to stop it.", "Käynnistän uudelleen 30 sekunnin päästä. Sano peru sammutus, jos haluat estää sen.")
    else:
        subprocess.run(["shutdown", "/s", "/t", "30"])
        return t("Shutting down in 30 seconds. Say 'cancel shutdown' to stop it.", "Sammutan 30 sekunnin päästä. Sano peru sammutus, jos haluat estää sen.")
    return t(f"{action} done.", "Tehty.")


def _mac_power(action: str, skip_confirm: bool = False) -> str:
    if action == "lock":
        subprocess.run(["pmset", "displaysleepnow"])     # screen off; the Mac asks for the password to come back
        return t("Locked.", "Kone lukittu.")
    if action == "cancel_shutdown":
        return t("There is no pending shutdown on a Mac.", "Macissa ei ole odottavaa sammutusta.")
    if action not in ("sleep", "restart", "shutdown"):
        return t(f"Unknown power action {action}.", "Tuntematon virtatoiminto.")
    fi_action = {"sleep": "laitan koneen lepotilaan", "restart": "käynnistän koneen uudelleen",
                 "shutdown": "sammutan koneen"}[action]
    if not skip_confirm and not confirm(t(f"Are you sure you want me to {action} the computer?", f"Haluatko varmasti, että {fi_action}?")):
        return t("The user said no, so nothing was done.", "Käyttäjä vastasi ei, joten mitään ei tehty.")
    if action == "sleep":
        subprocess.run(["pmset", "sleepnow"])
    else:       # the Mac asks open apps to save first, like the Apple menu does
        _osa('tell application "System Events" to ' + ("restart" if action == "restart" else "shut down"))
    return t(f"{action} done.", "Tehty.")


# ---------------------------------------------------------------- timers
_timers: list[dict] = []
on_timer_event = None  # optional callback(kind: str, text: str) wired by the UI


def _emit_timer(kind: str, text: str = "") -> None:
    if on_timer_event is not None:
        try:
            on_timer_event(kind, text)
        except Exception:
            pass


def active_timers_info() -> list[dict]:
    """Return active timers/scheduled actions with remaining seconds for the UI countdown."""
    now = time.monotonic()
    out = []
    for e in list(_timers):
        if e["ends"] > now and e["timer"].is_alive():
            out.append({"label": e.get("label") or "", "remaining": max(0, int(round(e["ends"] - now))),
                        "is_action": bool(e.get("is_action"))})
    return out


def _fmt_duration(seconds: int) -> tuple[str, str]:
    seconds = max(0, int(round(seconds)))
    if seconds == 0:
        return "0 seconds", "0 sekuntia"
    m, s = divmod(seconds, 60)
    h, m = divmod(m, 60)
    en = " ".join(f"{v} {n}" for v, n in ((h, "hours" if h != 1 else "hour"),
                                          (m, "minutes" if m != 1 else "minute"),
                                          (s, "seconds" if s != 1 else "second")) if v)
    fi = " ".join(f"{v} {n}" for v, n in ((h, "tuntia" if h != 1 else "tunti"),
                                          (m, "minuuttia" if m != 1 else "minuutti"),
                                          (s, "sekuntia" if s != 1 else "sekunti")) if v)
    return en, fi


def set_timer(seconds: int, label: str = "") -> str:
    seconds = int(seconds)
    if seconds <= 0:
        return t("The timer needs a time longer than zero.", "Ajastimelle tarvitaan aika, joka on yli nolla.")

    entry: dict = {"label": label, "started": time.monotonic(), "ends": time.monotonic() + seconds,
                   "seconds": seconds, "checkpoints": []}

    def ring():
        if entry in _timers:
            _timers.remove(entry)
        for cp in entry.get("checkpoints", ()):
            cp.cancel()
        msg = t(f"Timer done{': ' + label if label else ''}.", f"Ajastin valmis{': ' + label if label else ''}.")
        _emit_timer("done", msg)
        say(msg)

    timer = threading.Timer(seconds, ring)
    timer.daemon = True
    entry["timer"] = timer
    _timers.append(entry)
    timer.start()
    _emit_timer("start", label)
    en, fi = _fmt_duration(seconds)
    return t(f"Timer set for {en}{' for ' + label if label else ''}.",
             f"Ajastin asetettu: {fi}{', ' + label if label else ''}.")


def get_timers() -> str:
    """List active timers with remaining and elapsed time."""
    now = time.monotonic()
    active = [e for e in list(_timers) if e["ends"] > now and e["timer"].is_alive()]
    if not active:
        return t("No active timers.", "Ei aktiivisia ajastimia.")
    _emit_timer("start", "")
    lines = []
    for i, e in enumerate(active, 1):
        rem_en, rem_fi = _fmt_duration(max(0, int(round(e["ends"] - now))))
        el_en, el_fi = _fmt_duration(max(0, int(round(now - e["started"]))))
        lbl = f" ({e['label']})" if e.get("label") else f" #{i}" if len(active) > 1 else ""
        lines.append(t(f"Timer{lbl}: {rem_en} left (elapsed {el_en}).",
                       f"Ajastin{lbl}: {rem_fi} jäljellä (kulunut {el_fi})."))
    return "\n".join(lines)


def cancel_timers(label: str = "") -> str:
    """Cancel active timers (matching label if given, else all)."""
    low = (label or "").strip().lower()
    cancelled = 0
    for e in list(_timers):
        if not low or low in (e.get("label") or "").lower():
            e["timer"].cancel()
            for cp in e.get("checkpoints", ()):
                cp.cancel()
            if e in _timers:
                _timers.remove(e)
            cancelled += 1
    if not cancelled:
        return t("No active timers to cancel.", "Ei aktiivisia ajastimia peruutettavaksi.")
    _emit_timer("update", "")
    return t(f"Cancelled {cancelled} timer(s)." if cancelled > 1 else "Timer cancelled.",
             f"Peruutettu {cancelled} ajastinta." if cancelled > 1 else "Ajastin peruutettu.")


def add_timer_checkpoint(seconds_left: int, label: str = "") -> str:
    """Schedule a spoken checkpoint reminder when `seconds_left` remain on an active timer."""
    seconds_left = int(seconds_left)
    if seconds_left <= 0:
        return t("The checkpoint time needs to be longer than zero.", "Väli-ilmoituksen ajan täytyy olla yli nolla.")
    now = time.monotonic()
    active = [e for e in list(_timers) if e["ends"] > now and e["timer"].is_alive()]
    if not active:
        return t("No active timers.", "Ei aktiivisia ajastimia.")
    low = (label or "").strip().lower()
    target = next((e for e in reversed(active) if not low or low in (e.get("label") or "").lower()), None)
    if target is None:
        return t(f"No active timer matching '{label}'.", f"Ei aktiivista ajastinta nimellä '{label}'.")
    rem = target["ends"] - now
    if seconds_left >= rem:
        rem_en, rem_fi = _fmt_duration(int(round(rem)))
        return t(f"Only {rem_en} left on your timer already.", f"Ajastimessa on jäljellä enää {rem_fi}.")
    en, fi = _fmt_duration(seconds_left)
    lbl = target.get("label") or ""
    lbl_en = f" ({lbl})" if lbl else ""

    def notify():
        say(t(f"{en} left on your timer{lbl_en}.", f"Ajastimessa{lbl_en} jäljellä {fi}."))

    cp = threading.Timer(rem - seconds_left, notify)
    cp.daemon = True
    cp.start()
    target.setdefault("checkpoints", []).append(cp)
    return t(f"I'll tell you when {en} are left{lbl_en}.", f"Ilmoitan, kun jäljellä on {fi}{lbl_en}.")


def schedule_action(seconds: int, action_text: str, cfg: dict | None = None, ui_action=None) -> str:
    """Run any local Orbi command (`action_text`) after `seconds` delay."""
    seconds = int(seconds)
    if seconds <= 0:
        return t("The delay needs to be longer than zero.", "Viiveen täytyy olla yli nolla.")
    low = action_text.lower().strip()
    power_act = None
    if re.search(r"\b(shut\s*down|sammuta)\b", low):
        power_act = "shutdown"
    elif re.search(r"\b(restart|reboot|käynnistä)\b", low):
        power_act = "restart"
    elif re.search(r"\b(sleep|lepotila|lepotilaan)\b", low):
        power_act = "sleep"
    if power_act:
        fi_act = {"sleep": "laitan koneen lepotilaan", "restart": "käynnistän koneen uudelleen", "shutdown": "sammutan koneen"}[power_act]
        en_delay, fi_delay = _fmt_duration(seconds)
        if not confirm(t(f"Schedule {power_act} in {en_delay}?", f"Ajastetaanko: {fi_act} {fi_delay} päästä?")):
            return t("Cancelled — nothing scheduled.", "Peruutettu — mitään ei ajastettu.")

    entry: dict = {
        "label": action_text,
        "started": time.monotonic(),
        "ends": time.monotonic() + seconds,
        "seconds": seconds,
        "checkpoints": [],
        "is_action": True,
    }

    def fire():
        if entry in _timers:
            _timers.remove(entry)
        for cp in entry.get("checkpoints", ()):
            cp.cancel()
        if power_act:
            res = power(power_act, skip_confirm=True)
        else:
            import fast_commands
            res = fast_commands.fast_command(action_text, cfg or CFG, ui_action=ui_action) or ""
        if res:
            say(res)

    timer = threading.Timer(seconds, fire)
    timer.daemon = True
    entry["timer"] = timer
    _timers.append(entry)
    timer.start()
    _emit_timer("start", action_text)
    en, fi = _fmt_duration(seconds)
    return t(f"Scheduled '{action_text}' in {en}.", f"Ajastettu '{action_text}' {fi} päästä.")


# ---------------------------------------------------------------- AutoHotkey
def _ahk_scripts() -> dict[str, Path]:
    found = {}
    for folder in CFG.get("ahk_folders", []):
        for p in Path(folder).rglob("*.ahk") if Path(folder).exists() else []:
            found[p.stem.lower()] = p
    return found


def list_ahk_scripts() -> str:
    names = sorted(_ahk_scripts())
    return (t("AutoHotkey scripts: ", "AutoHotkey-skriptit: ") + ", ".join(names)) if names else \
        t("No AutoHotkey scripts found in the configured folders.", "AutoHotkey-skriptejä ei löytynyt.")


def run_ahk_script(name: str) -> str:
    scripts = _ahk_scripts()
    key = name.lower().strip().removesuffix(".ahk")
    match = scripts.get(key) or next((p for n, p in scripts.items() if key in n or n in key), None)
    if not match:
        return t(f"No script matching {name}. ", f"Skriptiä {name} ei löytynyt. ") + list_ahk_scripts()
    os.startfile(match)
    return t(f"Started {match.name}.", f"Käynnistin skriptin {match.stem}.")


# ---------------------------------------------------------------- memory
def _load_memory(strict: bool = False) -> list[str]:
    """strict (before saving): a file that exists but can't be read raises, so the notes are never
    replaced by an empty list."""
    try:
        data = json.loads(MEMORY_FILE.read_text(encoding="utf-8"))
        if not isinstance(data, list):
            raise ValueError("memory.json is not a list")
        return data
    except FileNotFoundError:
        return []
    except Exception:
        if strict:
            raise
        return []


def _share_memory(facts: list) -> None:
    """Copy the saved notes into ORBI_LOG.md in every project folder, so Claude (Claude app) sees them too."""
    try:
        import edition
        if edition.SIMPLE:          # Free / Plus have no project folders / logs
            return
        import orbi_log
        folders =CFG.get("project_folders") or CFG.get("ahk_folders") or [str(HERE.parent)]
        orbi_log.sync_learned(folders, facts)
    except Exception as e:
        print(f"  (couldn't copy notes to ORBI_LOG.md: {e})")


def remember(fact: str) -> str:
    clean = " ".join(fact.split())
    if not clean:
        return t("There was nothing to remember.", "Ei mitään muistettavaa.")
    facts = _load_memory(strict=True)
    low = clean.lower()
    if any(" ".join(f.split()).lower() == low for f in facts):
        return t(f"I already remember that: {clean}", f"Muistan sen jo: {clean}")
    facts.append(clean)
    MEMORY_FILE.write_text(json.dumps(facts, indent=2, ensure_ascii=False), encoding="utf-8")
    _share_memory(facts)
    return t(f"I'll remember that: {clean}", f"Muistan sen: {clean}")


def recall() -> str:
    facts = _load_memory()
    return (t("Things I remember: ", "Muistan nämä: ") + "; ".join(facts)) if facts else \
        t("I don't have anything saved yet.", "Minulla ei ole vielä mitään tallessa.")


def forget(fact: str) -> str:
    if not fact.strip():                        # "" is inside every note: would delete them all
        return t("Tell me which note to forget.", "Kerro, minkä asian unohdan.")
    facts = _load_memory(strict=True)
    kept = [f for f in facts if fact.lower() not in f.lower()]
    MEMORY_FILE.write_text(json.dumps(kept, indent=2), encoding="utf-8")
    _share_memory(kept)
    return t(f"Forgot {len(facts) - len(kept)} item(s).", f"Unohdin {len(facts) - len(kept)} asiaa.")


def ikea_lights(action: str = "list", target: str = "all", brightness: int | None = None) -> str:
    """List or control IKEA TRÅDFRI lamps and rooms (on, off, toggle, brightness 0-100)."""
    import tradfri_lights
    return tradfri_lights.control(CFG, action=action, target=target, brightness=brightness)


def clipboard(action: str = "get", text: str = "") -> str:
    """Read, copy to, or clear the system clipboard."""
    act = (action or "get").lower().strip()
    if act == "get":
        if MAC:
            r = subprocess.run(["pbpaste"], capture_output=True, text=True)
            val = r.stdout
        else:
            r = subprocess.run(["powershell", "-NoProfile", "-Command", "Get-Clipboard -Raw"],
                               capture_output=True, text=True, creationflags=0x08000000)
            val = r.stdout
        val = (val or "").strip()
        if not val:
            return t("Your clipboard is empty.", "Leikepöytä on tyhjä.")
        preview = val if len(val) <= 300 else val[:297] + "..."
        return t(f"Clipboard: {preview}", f"Leikepöytä: {preview}")
    if act == "clear":
        if MAC:
            subprocess.run(["pbcopy"], input="", text=True)
        else:
            subprocess.run(["powershell", "-NoProfile", "-Command", "Set-Clipboard -Value $null"],
                               capture_output=True, creationflags=0x08000000)
        return t("Clipboard cleared.", "Leikepöytä tyhjennetty.")
    if act == "set":
        if MAC:
            subprocess.run(["pbcopy"], input=text, text=True)
        else:
            subprocess.run(["powershell", "-NoProfile", "-Command", "$input | Set-Clipboard"],
                           input=text, text=True, capture_output=True, creationflags=0x08000000)
        return t("Copied to clipboard.", "Kopioitu leikepöydälle.")
    return t(f"Unknown clipboard action: {act}", f"Tuntematon leikepöytätoiminto: {act}")


def show_desktop() -> str:
    """Minimize all windows / show the desktop."""
    if MAC:
        _osa('tell application "System Events" to key code 103')
    else:
        # Win+D toggle desktop
        ctypes.windll.user32.keybd_event(0x5B, 0, 0, 0)  # LWIN down
        ctypes.windll.user32.keybd_event(0x44, 0, 0, 0)  # D down
        ctypes.windll.user32.keybd_event(0x44, 0, 2, 0)  # D up
        ctypes.windll.user32.keybd_event(0x5B, 0, 2, 0)  # LWIN up
    return t("Showing desktop.", "Näytetään työpöytä.")


def empty_recycle_bin() -> str:
    """Empty the Windows Recycle Bin (asks for confirmation first)."""
    if MAC:
        return t("Recycle bin cleanup is Windows-only.", "Roskakorin tyhjennys toimii vain Windowsissa.")
    if not confirm(t("Are you sure you want to empty the Recycle Bin?", "Haluatko varmasti tyhjentää roskakorin?")):
        return t("Cancelled — Recycle Bin left untouched.", "Peruutettu — roskakoriin ei koskettu.")
    # SHERB_NOCONFIRMATION (0x1) | SHERB_NOPROGRESSUI (0x2) | SHERB_NOSOUND (0x4)
    ctypes.windll.shell32.SHEmptyRecycleBinW(None, None, 0x07)
    return t("Recycle Bin emptied.", "Roskakori tyhjennetty.")


def run_local_commands(commands) -> str:
    """Run several of Orbi's instant local commands in ONE tool call (saves 2-4 AI turns).

    commands: a list of short command strings, each like a normal Orbi request
    ("open chrome", "set volume to 40", "pause music", "open youtube.com", "timer 5 minutes").
    Each one runs through the same local fast-path as a spoken/typed command (destructive ones still ask)."""
    import fast_commands
    if isinstance(commands, str):
        commands = re.split(r"\s*(?:;|\n|\band\s+then\b|\bthen\b)\s*", commands)
    if not isinstance(commands, (list, tuple)):
        return "Error: commands must be a list of short command strings."
    cmds = [str(c).strip() for c in commands if str(c).strip()]
    if not cmds:
        return "Error: no commands given."
    out = []
    for c in cmds[:8]:
        if len(c) > 180:
            out.append(f"Skipped (too long): {c[:50]}...")
            continue
        r = fast_commands.fast_command(c, CFG)
        out.append(r if r is not None else f"Not a local Orbi command: {c}")
    return "\n".join(out)


from gui_control import keyboard_action, mouse_action, window_action  # noqa: E402, F401
from uia_control import uia_action, uia_tree  # noqa: E402, F401


import tool_table                   # noqa: E402 (the tool table, moved 25 Nov)
_s = tool_table._s
TOOLS = tool_table.build(sys.modules[__name__])


def tool_definitions() -> list[dict]:
    return [{"name": n, "description": d, "input_schema": s} for n, (_, d, s) in TOOLS.items()]


def run_tool(name: str, args: dict):
    """Returns a string, or a list of content blocks (e.g. an image)."""
    if name not in TOOLS:
        return f"Unknown tool {name}."
    try:
        result = TOOLS[name][0](**(args or {}))
        return result if isinstance(result, list) else str(result)
    except Exception as e:
        return f"Error running {name}: {e}"
