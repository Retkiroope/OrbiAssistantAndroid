"""Instant local fast-path (<0.2 s, zero AI tokens, zero extra models) for unmistakable PC commands.

Handles everyday commands directly in Python without cold-starting an AI CLI:
- IKEA lights (delegates to home_fast.py)
- Orbi UI actions (settings, chats, usage, home/lights, voice mute, pin window)
- Volume & mute, media playback (play/pause, next, previous, stop)
- Timers (hours/minutes/seconds + optional label, EN & FI)
- Date & time, system status, screenshots, power (lock / cancel shutdown / confirmed sleep-restart-shutdown)
- Open/close apps, open websites, Google search, YouTube search, open folders
- AutoHotkey scripts (list / run exact script)
- Saved notes recall, quick offline calculator, USD/EUR conversion, unit conversions, local IP, coin/dice

Anything ambiguous, conversational, or coding/project-related returns None so the chosen AI handles it normally.
"""
import ast
import operator
import random
import re
import socket
from pathlib import Path

import edition
import home_fast
import skills
from lang import t

# Common app names allowed for instant open/close in addition to cfg["app_aliases"].
COMMON_APPS = {
    "chrome", "google chrome", "browser", "edge", "microsoft edge", "firefox", "brave", "opera",
    "notepad", "calculator", "calc", "paint", "mspaint", "task manager", "taskmgr",
    "file explorer", "explorer", "settings", "windows settings",
    "command prompt", "cmd", "powershell", "terminal", "windows terminal",
    "vs code", "vscode", "visual studio code",
    "spotify", "discord", "steam", "vlc", "obs", "obs studio",
    "snipping tool", "word", "excel", "powerpoint", "outlook", "teams", "slack", "telegram", "whatsapp",
    "blender", "audacity", "gimp", "7zip", "winrar",
    "multitool", "toggler", "server wait estimator", "server wait",
    # Finnish everyday app names -> target
    "laskin", "muistio", "selain", "tiedostonhallinta", "tehtävienhallinta", "komentokehote",
}
FI_APP_MAP = {
    "laskin": "calculator",
    "muistio": "notepad",
    "selain": "browser",
    "tiedostonhallinta": "explorer",
    "tehtävienhallinta": "task manager",
    "komentokehote": "command prompt",
    "google chrome": "chrome",
    "microsoft edge": "edge",
    "windows settings": "settings",
    "vscode": "vs code",
}

KNOWN_FOLDERS = {
    "downloads", "documents", "desktop", "pictures", "music", "videos", "movies",
    "lataukset", "tiedostot", "työpöytä", "kuvat", "musiikki", "videot", "elokuvat",
}

DOMAIN_RE = re.compile(r"^(?:https?://)?(?:www\.)?[a-z0-9](?:[a-z0-9\-]{0,61}[a-z0-9])?(?:\.[a-z0-9\-]+)*\.(?:com|org|net|io|dev|ai|app|gg|tv|fi|se|de|uk|eu|co|edu|gov|me|xyz|info)(?:/\S*)?$", re.I)

# Polite prefixes stripped before matching ("please open chrome", "could you pause the music", "voisitko avata...")
POLITE_RE = re.compile(
    r"^(?:hey\s+orbi[\s,]+|orbi[\s,]+)?(?:please\s+|plz\s+|can\s+you\s+|can\s+u\s+|could\s+you\s+|"
    r"could\s+u\s+|would\s+you\s+|voisitko\s+|voitko\s+|ole\s+hyvä\s+ja\s+)+",
    re.I,
)
TRAIL_POLITE_RE = re.compile(r"[\s,]+(?:please|plz|thanks|thank you|kiitos)[.!?]*$", re.I)

# Common EN/FI speech-to-text phonetic mishearings repaired before local routing
_PHONETIC_FIXES: dict[str, str] = {
    "spotifai": "spotify",
    "spotifi": "spotify",
    "spoti fai": "spotify",
    "spottify": "spotify",
    "yutuubi": "youtube",
    "juutuubi": "youtube",
    "juutuub": "youtube",
    "you tube": "youtube",
    "vatsappi": "whatsapp",
    "watsappi": "whatsapp",
    "wat sapp": "whatsapp",
    "what's app": "whatsapp",
    "diskord": "discord",
    "diskordi": "discord",
    "kroom": "chrome",
    "kroome": "chrome",
    "kroomi": "chrome",
    "tiims": "teams",
    "tiimsi": "teams",
    "slek": "slack",
    "slekki": "slack",
    "stiimi": "steam",
    "stiim": "steam",
    "blutuut": "bluetooth",
    "blutuutti": "bluetooth",
    "vaifai": "wifi",
    "wi fi": "wifi",
    "notepäd": "notepad",
    "note pad": "notepad",
    "vs koodi": "vs code",
    "vee äs koodi": "vs code",
    "guugle": "google",
    "guuglaa": "googlaa",
    "volymi": "volyymi",
    "voluumi": "volyymi",
    "skriinshotti": "screenshot",
}
_PHONETIC_RE = re.compile(
    r"(?<!\w)(" + "|".join(re.escape(k) for k in sorted(_PHONETIC_FIXES, key=len, reverse=True)) + r")(?!\w)",
    re.I,
)


def repair_phonetics(text: str) -> str:
    """Repair common EN/FI speech recognition mishearings (e.g. 'spotifai' -> 'spotify')."""
    if not text:
        return text
    return _PHONETIC_RE.sub(lambda m: _PHONETIC_FIXES[m.group(1).lower()], text)


# Safe AST math evaluator
_BIN_OPS = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.FloorDiv: operator.floordiv,
    ast.Mod: operator.mod,
    ast.Pow: operator.pow,
}
_UNARY_OPS = {ast.UAdd: operator.pos, ast.USub: operator.neg}


def _safe_eval(node):
    if isinstance(node, ast.Expression):
        return _safe_eval(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)):
        return node.value
    if isinstance(node, ast.UnaryOp) and type(node.op) in _UNARY_OPS:
        return _UNARY_OPS[type(node.op)](_safe_eval(node.operand))
    if isinstance(node, ast.BinOp) and type(node.op) in _BIN_OPS:
        a, b = _safe_eval(node.left), _safe_eval(node.right)
        if isinstance(node.op, ast.Pow) and (abs(b) > 100 or abs(a) > 1e6):
            raise ValueError("exponent too large")
        return _BIN_OPS[type(node.op)](a, b)
    raise ValueError("unsupported expression")


def _fmt_num(val: float) -> str:
    if abs(val - round(val)) < 1e-9:
        return f"{int(round(val)):,}".replace(",", " ")
    return f"{val:,.4f}".rstrip("0").rstrip(".").replace(",", " ")


def _try_math_or_convert(raw: str, low: str, cfg: dict) -> str | None:
    # Percentage: "15% of 280", "20 percent of 500"
    m = re.fullmatch(r"(?:what(?:'?s| is)\s+|calculate\s+|paljonko\s+on\s+)?(\d+(?:[.,]\d+)?)\s*(?:%|percent|prosenttia)\s+(?:of|luvusta)\s+(\d+(?:[.,]\d+)?)", low)
    if m:
        p = float(m.group(1).replace(",", "."))
        base = float(m.group(2).replace(",", "."))
        return f"{_fmt_num(p)}% of {_fmt_num(base)} = {_fmt_num(base * p / 100)}."

    # Currency: "$19.99 in eur", "100 usd to eur", "50 eur to usd", "20 dollaria euroina"
    rate = float(cfg.get("usd_to_eur", 0.87) or 0.87)
    m = re.fullmatch(
        r"(?:what(?:'?s| is)\s+|convert\s+|paljonko\s+on\s+)?"
        r"(?:\$\s*(\d+(?:[.,]\d+)?)|(\d+(?:[.,]\d+)?)\s*(usd|dollars?|dollaria|eur|euros?|euroa|€))\s*"
        r"(?:to|in|as|->|euroina|dollareina)\s*(eur|euros?|euroina|€|usd|dollars?|dollareina|\$)?",
        low,
    )
    if m:
        if m.group(1) is not None:
            amt, src, dst = float(m.group(1).replace(",", ".")), "usd", (m.group(4) or "eur")
        else:
            amt, src, dst = float(m.group(2).replace(",", ".")), m.group(3), (m.group(4) or "")
        src_is_usd = src.startswith(("usd", "dollar")) or src == "$"
        dst_is_eur = dst.startswith(("eur", "€")) or ("euroina" in low)
        dst_is_usd = dst.startswith(("usd", "dollar", "$")) or ("dollareina" in low)
        if src_is_usd and (dst_is_eur or not dst_is_usd):
            eur = amt * rate
            return t(f"${amt:.2f} ≈ €{eur:.2f} (rate {rate:.2f}).", f"{amt:.2f} USD ≈ {eur:.2f} EUR (kurssi {rate:.2f}).")
        if not src_is_usd and (dst_is_usd or not dst_is_eur):
            usd = amt / rate if rate else 0.0
            return t(f"€{amt:.2f} ≈ ${usd:.2f} (rate {rate:.2f}).", f"{amt:.2f} EUR ≈ {usd:.2f} USD (kurssi {rate:.2f}).")

    # Unit conversions: km<->mi, kg<->lb, cm<->in, m<->ft, c<->f
    m = re.fullmatch(
        r"(?:what(?:'?s| is)\s+|convert\s+)?(-?\d+(?:[.,]\d+)?)\s*°?\s*"
        r"(km|kilometers?|kilometres?|mi|miles?|kg|kilograms?|kiloa|lbs?|pounds?|cm|in|inch|inches|m|meters?|metres?|ft|feet|foot|c|celsius|f|fahrenheit)"
        r"\s+(?:to|in|as)\s+°?(km|kilometers?|kilometres?|mi|miles?|kg|kilograms?|lbs?|pounds?|cm|in|inch|inches|m|meters?|metres?|ft|feet|foot|c|celsius|f|fahrenheit)",
        low,
    )
    if m:
        v = float(m.group(1).replace(",", "."))
        u1, u2 = m.group(2), m.group(3)
        norm = lambda u: (
            "km" if u.startswith("km") or u.startswith("kilom") else
            "mi" if u.startswith("mi") else
            "kg" if u.startswith("kg") or u.startswith("kilo") else
            "lb" if u.startswith(("lb", "pound")) else
            "cm" if u == "cm" else
            "in" if u.startswith("in") else
            "m" if u.startswith("m") else
            "ft" if u.startswith(("ft", "f")) and u not in ("f", "fahrenheit") else
            "c" if u in ("c", "celsius") else
            "f" if u in ("f", "fahrenheit") else u
        )
        a, b = norm(u1), norm(u2)
        conv = {
            ("km", "mi"): lambda x: x * 0.621371,
            ("mi", "km"): lambda x: x * 1.60934,
            ("kg", "lb"): lambda x: x * 2.20462,
            ("lb", "kg"): lambda x: x * 0.453592,
            ("cm", "in"): lambda x: x / 2.54,
            ("in", "cm"): lambda x: x * 2.54,
            ("m", "ft"): lambda x: x * 3.28084,
            ("ft", "m"): lambda x: x * 0.3048,
            ("c", "f"): lambda x: x * 9 / 5 + 32,
            ("f", "c"): lambda x: (x - 32) * 5 / 9,
        }
        if (a, b) in conv:
            res = conv[(a, b)](v)
            return f"{_fmt_num(v)} {a} = {_fmt_num(res)} {b}."

    # Pure arithmetic: "what is 245 * 18", "calculate (12 + 8) / 4", "= 5 * 5", "paljonko on 12 kertaa 8"
    expr = re.sub(r"^(?:what(?:'?s| is)\s+|calculate\s+|calc\s+|compute\s+|paljonko\s+on\s+|laske\s+|=\s*)", "", low).strip(" ?")
    if expr and len(expr) <= 80:
        expr_clean = (
            expr.replace(",", ".")
            .replace("×", "*").replace("÷", "/")
            .replace(" multiplied by ", " * ").replace(" times ", " * ").replace(" kertaa ", " * ")
            .replace(" divided by ", " / ").replace(" jaettuna ", " / ")
            .replace(" plus ", " + ").replace(" minus ", " - ").replace(" miinus ", " - ")
        )
        expr_clean = re.sub(r"(?<=\d)\s*x\s*(?=\d)", " * ", expr_clean)
        if re.fullmatch(r"[\d\s.+\-*/()%^]+", expr_clean) and re.search(r"[+\-*/%^]", expr_clean) and re.search(r"\d", expr_clean):
            expr_clean = expr_clean.replace("^", "**")
            try:
                val = _safe_eval(ast.parse(expr_clean, mode="eval"))
                return f"{expr} = {_fmt_num(val)}."
            except Exception:
                pass
    return None


def _parse_duration_secs(low: str) -> int:
    units = re.findall(
        r"(\d+(?:[.,]\d+)?)[\s-]*(hours?|hrs?|h|tuntia|tunti|tunnin|minutes?|mins?|m|minuuttia|minuutti|minuutin|seconds?|secs?|s|sekuntia|sekunti|sekunnin)\b",
        low,
    )
    if not units:
        return 0
    total = 0.0
    for num_s, unit in units:
        val = float(num_s.replace(",", "."))
        if unit.startswith(("h", "tunt")):
            total += val * 3600
        elif unit.startswith("m"):
            total += val * 60
        else:
            total += val
    return int(round(total))


def _try_timer(low: str) -> str | None:
    # Match: "set a timer for 5 minutes", "5 minute timer", "timer 1h 20m for pasta",
    # "remind me in 10 minutes to check oven", "ajastin 5 minuuttia", "5 minuutin ajastin"
    # Also: "how is timer doing", "active timers", "cancel timer", or "tell me when 10 minutes left"
    if (skills._timers or re.search(r"\b(timer|ajastin)\b", low)) and re.search(
        r"\b(tell me|let me know|notify|warn|remind me|ilmoita|kerro|muistuta)\b.*\b(when|at|kun)\b.*\b(left|remaining|jäljellä)\b",
        low,
    ):
        secs = _parse_duration_secs(low)
        if secs > 0:
            return skills.add_timer_checkpoint(secs)

    has_timer_word = bool(re.search(r"\b(timer|timers|ajastin|ajastimet|ajastinta|remind me in|muistuta)\b", low))
    if not has_timer_word:
        if skills._timers and len(low.split()) <= 6:
            if re.search(
                r"\b(how much|how long|time|paljonko|kuinka paljon|aikaa?)\b.*\b(left|remaining|elapsed|jäljellä|kulunut)\b|"
                r"^(?:time|aika|paljonko)\s*(?:left|remaining|elapsed|jäljellä|kulunut)\??$",
                low.strip(),
            ):
                return skills.get_timers()
            if re.fullmatch(r"(?:cancel|stop|delete|clear|peru|peruuta|poista|pysäytä)\s+(?:it|that|se|tämä)", low.strip()):
                return skills.cancel_timers()
        return None
    if re.search(
        r"\b(how|doing|going|active|my|left|remaining|elapsed|status|check|show|list|paljonko|jäljellä|kulunut|tila|näytä|miten|käynnissä)\b|"
        r"^(?:the\s+)?(?:timers?|ajastin|ajastimet)\??$",
        low.strip(),
    ):
        return skills.get_timers()
    if re.search(r"\b(cancel|stop|delete|clear|peru|peruuta|poista|pysäytä)\b", low):
        return skills.cancel_timers()
    secs = _parse_duration_secs(low)
    if secs <= 0:
        return None
    label = ""
    lm = re.search(r"(?:\bfor|\bto|\bcalled|\bnamed|\bpäästä)\s+([a-zäöå0-9][a-zäöå0-9 '\-]{1,40})$", low)
    if lm:
        cand = lm.group(1).strip()
        if not re.fullmatch(r"\d+\s*(hours?|hrs?|h|minutes?|mins?|m|seconds?|secs?|s|tuntia|minuuttia|sekuntia).*", cand) and not re.search(r"\b(and|then|ja)\b", cand):
            label = cand
    return skills.set_timer(secs, label)


def _try_volume(low: str) -> str | None:
    # Exact level: "volume 50", "set volume to 40%", "äänenvoimakkuus 35"
    m = re.fullmatch(
        r"(?:(?:set|change|put|turn|aseta)\s+)?(?:the\s+)?(?:system\s+|pc\s+|master\s+)?(?:volume|sound|audio|äänenvoimakkuus|volyymi)(?:\s+(?:to|at|tasolle))?\s+(\d{1,3})\s*(?:%|percent|prosenttia)?",
        low,
    )
    if m:
        return skills.set_volume("set", int(m.group(1)))

    # Volume up / down with optional step
    m = re.fullmatch(
        r"(?:(?:turn|raise|increase|boost|nosta)\s+)?(?:the\s+)?(?:system\s+|pc\s+|master\s+)?(?:volume|sound|audio|äänenvoimakkuutta|ääntä)\s+(?:up|higher|kovemmalle|ylös)(?:\s+(?:by\s+)?(\d{1,3})\s*%?)?|"
        r"(?:(?:turn\s+up|raise|increase|boost|nosta)\s+(?:the\s+)?(?:system\s+|pc\s+|master\s+)?(?:volume|sound|audio|äänenvoimakkuutta|ääntä)|louder|kovemmalle|ääntä\s+kovemmalle)(?:\s+(?:by\s+)?(\d{1,3})\s*%?)?",
        low,
    )
    if m:
        step = int(m.group(1) or m.group(2) or 10)
        return skills.set_volume("up", step)

    m = re.fullmatch(
        r"(?:(?:turn|lower|decrease|reduce|laske|hiljennä)\s+)?(?:the\s+)?(?:system\s+|pc\s+|master\s+)?(?:volume|sound|audio|äänenvoimakkuutta|ääntä)\s+(?:down|lower|hiljemmalle|alas)(?:\s+(?:by\s+)?(\d{1,3})\s*%?)?|"
        r"(?:(?:turn\s+down|lower|decrease|reduce|laske|hiljennä)\s+(?:the\s+)?(?:system\s+|pc\s+|master\s+)?(?:volume|sound|audio|äänenvoimakkuutta|ääntä)|quieter|softer|hiljemmalle|ääntä\s+hiljemmalle)(?:\s+(?:by\s+)?(\d{1,3})\s*%?)?",
        low,
    )
    if m:
        step = int(m.group(1) or m.group(2) or 10)
        return skills.set_volume("down", step)

    if re.fullmatch(r"mute(?:\s+(?:the\s+)?(?:sound|audio|volume|pc|computer|speakers))?|mykistä(?:\s+(?:äänet|kone))?|äänet\s+pois", low):
        return skills.set_volume("mute")
    if re.fullmatch(r"unmute(?:\s+(?:the\s+)?(?:sound|audio|volume|pc|computer|speakers))?|poista\s+mykistys|äänet\s+päälle", low):
        return skills.set_volume("unmute")
    if re.fullmatch(r"(?:what(?:'s| is)\s+(?:the\s+)?)?volume|check\s+volume|mikä\s+(?:on\s+)?äänenvoimakkuus", low):
        return skills.set_volume("get")
    return None


def _try_media(low: str) -> str | None:
    if re.fullmatch(r"(?:pause|play|resume|play[\s/]+pause)(?:\s+(?:the\s+)?(?:music|song|track|video|media|spotify|playback))?|tauko|pysäytä\s+musiikki|jatka\s+(?:musiikkia|toistoa)", low):
        return skills.media_control("play_pause")
    if re.fullmatch(r"(?:next|skip)(?:\s+(?:the\s+)?(?:song|track|video|music))?|seuraava(?:\s+(?:kappale|biisi))?", low):
        return skills.media_control("next")
    if re.fullmatch(r"(?:previous|prev|last)(?:\s+(?:song|track|video))?|go\s+back\s+a\s+(?:song|track)|edellinen(?:\s+(?:kappale|biisi))?", low):
        return skills.media_control("previous")
    if re.fullmatch(r"stop\s+(?:the\s+)?(?:music|media|playback|song|track)|lopeta\s+(?:musiikki|toisto)|pysäytä\s+toisto", low):
        return skills.media_control("stop")
    return None


def _resolve_custom_folder(name: str, cfg: dict) -> Path | None:
    """Resolve shortcuts like 'ahk', 'orbi', 'public', or a direct folder in project_folders / Desktop."""
    key = name.lower().strip()
    if not key:
        return None
    if key in KNOWN_FOLDERS:
        return None  # skills.open_folder handles KNOWN_FOLDERS directly
    if key == "orbi":
        return Path(__file__).parent
    if key == "public":
        p = Path(__file__).parent / "public"
        if p.is_dir():
            return p
    for root in list(cfg.get("ahk_folders") or []) + list(cfg.get("project_folders") or []):
        rp = Path(root)
        if not rp.is_dir():
            continue
        if rp.name.lower() == key:
            return rp
        sub = rp / name
        if sub.is_dir():
            return sub
        # Case-insensitive direct child match
        try:
            for child in rp.iterdir():
                if child.is_dir() and child.name.lower() == key:
                    return child
        except OSError:
            pass
    return None


def _try_open_close_web(raw: str, low: str, cfg: dict, ui_action=None) -> str | None:
    # Add/remove custom app shortcuts: "add app multitool C:\...\Multitool.exe", "remove app multitool"
    m_add = re.fullmatch(
        r"(?:add|register)\s+(?:custom\s+)?app\s+([a-zäöå0-9_\-]+)\s+(.+)|"
        r"lisää\s+(?:oma\s+)?ohjelma\s+([a-zäöå0-9_\-]+)\s+(.+)",
        raw, re.I,
    )
    if m_add:
        name = (m_add.group(1) or m_add.group(3) or "").strip()
        path = (m_add.group(2) or m_add.group(4) or "").strip()
        return skills.add_app_alias(name, path)
    m_rm = re.fullmatch(r"(?:remove|delete)\s+(?:custom\s+)?app\s+([a-zäöå0-9_\-]+)|poista\s+(?:oma\s+)?ohjelma\s+([a-zäöå0-9_\-]+)", low)
    if m_rm:
        return skills.remove_app_alias(m_rm.group(1) or m_rm.group(2))
    # Orbi's own UI windows (instant, zero UIA needed!)
    if ui_action is not None:
        if re.fullmatch(r"(?:open|show|avaa|näytä)\s+(?:this\s+)?(?:orbi(?:'s|s)?|app(?:'s)?|this\s+app(?:'s)?)\s+settings(?:\s+window|\s+page)?|(?:open|avaa)\s+orbin\s+asetukset|orbi\s+settings|orbin\s+asetukset", low):
            ui_action("settings")
            return t("Opened Orbi settings.", "Avasin Orbin asetukset.")
        if re.fullmatch(r"(?:open|show|avaa|näytä)\s+(?:orbi\s+)?(?:chats|old\s+chats|chat\s+history|keskustelut|vanhat\s+keskustelut)", low):
            ui_action("chats")
            return t("Opened Chats.", "Avasin keskustelut.")
        if re.fullmatch(r"(?:open|show|avaa|näytä)\s+(?:orbi\s+)?(?:usage|token\s+usage|limits|käyttö|käyttötiedot)", low):
            ui_action("usage")
            return t("Opened Usage.", "Avasin käyttötiedot.")
        if not edition.SIMPLE and re.fullmatch(r"(?:open|show|avaa|näytä)\s+(?:orbi\s+)?(?:home|smart\s+home|lights\s+panel|lights\s+window|koti|valopaneeli)", low):
            ui_action("home")
            return t("Opened Home controls.", "Avasin kodin hallinnan.")
        if re.fullmatch(r"(?:mute|turn\s+off|disable|mykistä)\s+(?:orbi(?:'s)?\s+)?voice|mute\s+orbi|orbin\s+ääni\s+pois", low):
            ui_action("mute_voice")
            return t("Orbi voice muted.", "Orbin ääni mykistetty.")
        if re.fullmatch(r"(?:unmute|turn\s+on|enable)\s+(?:orbi(?:'s)?\s+)?voice|unmute\s+orbi|orbin\s+ääni\s+päälle", low):
            ui_action("unmute_voice")
            return t("Orbi voice enabled.", "Orbin ääni päällä.")
        if re.fullmatch(r"(?:pin|keep\s+on\s+top|kiinnitä)\s+(?:orbi|window|orbi\s+window|ikkuna)|always\s+on\s+top", low):
            ui_action("pin")
            return t("Pinned Orbi on top.", "Orbi kiinnitetty päällimmäiseksi.")
        if re.fullmatch(r"(?:unpin|irrota)\s+(?:orbi|window|orbi\s+window|ikkuna)", low):
            ui_action("unpin")
            return t("Unpinned Orbi.", "Orbin kiinnitys poistettu.")

    # Google search: "google <query>", "search google for <query>", "googlaa <query>", "hae googlesta <query>"
    m = re.match(r"^(?:google|search\s+google\s+for|search\s+(?:the\s+)?web\s+for|googlaa|hae\s+googlesta)\s+(.+)$", raw, re.I)
    if m:
        q = m.group(1).strip().rstrip("?")
        if q and len(q) <= 160:
            return skills.web_search_in_browser(q)

    # YouTube search/play: "play <query> on youtube", "youtube <query>", "soita <query> youtubessa"
    m = re.match(r"^(?:play|search|soita|etsi)\s+(.+?)\s+(?:on\s+youtube|in\s+youtube|youtubessa|youtubesta)$", raw, re.I)
    if not m:
        m = re.match(r"^(?:youtube|search\s+youtube\s+for|etsi\s+youtubesta)\s+(.+)$", raw, re.I)
    if m:
        q = m.group(1).strip().rstrip("?")
        if q and len(q) <= 160:
            return skills.play_on_youtube(q)

    # Open folder / app / website: "open <target>", "launch <target>", "start <target>", "go to <target>", "avaa <target>"
    m = re.match(r"^(?:open|launch|start|go\s+to|avaa|käynnistä|mene\s+sivulle)\s+(?:my\s+|the\s+)?(.+)$", low)
    if m:
        target = m.group(1).strip().rstrip(".!?")
        if not target or len(target.split()) > 5:
            return None
        # Avoid hijacking questions like "open settings using windows UI" or "open chrome and search..."
        if re.search(r"\b(using|with|via|and|then|without|in\s+python|script|code|file|bug|ja|sitten)\b", target):
            return None

        # 1) Explicit "folder" / "kansio" suffix or known system folder
        folder_key = re.sub(r"\s+(?:folder|directory|dir|kansio)$", "", target).strip()
        if target.endswith((" folder", " directory", " dir", " kansio")) or folder_key in KNOWN_FOLDERS:
            if folder_key in KNOWN_FOLDERS:
                return skills.open_folder(folder_key)
            custom = _resolve_custom_folder(folder_key, cfg)
            if custom is not None:
                return skills.open_folder(str(custom))

        # 2) Configured website alias, built-in Orbi website, or explicit domain/URL
        web_aliases = {k.lower(): v for k, v in (cfg.get("website_aliases") or {}).items()}
        web_target = re.sub(r"\s+(?:website|web\s*site|web\s*page|webpage|site|homepage|home\s*page|sivut|nettisivut|verkkosivut)$", "", target).strip()
        if web_target in ("orbi", "orbi assistant", "orbi desktop", "orbin") and (target != web_target or low.startswith("go to ")):
            return skills.open_website("https://orbiassistant.app")
        if target in web_aliases or DOMAIN_RE.fullmatch(target):
            return skills.open_website(target)
        if web_target and (web_target in web_aliases or DOMAIN_RE.fullmatch(web_target)):
            return skills.open_website(web_target)

        # 3) Configured app alias, common app name, or any installed Start Menu / Desktop app shortcut
        app_aliases = {k.lower(): v for k, v in (cfg.get("app_aliases") or {}).items()}
        mapped = FI_APP_MAP.get(target, target)
        if target in app_aliases or mapped in app_aliases or target in COMMON_APPS or mapped in COMMON_APPS:
            return skills.open_app(target if target in app_aliases else mapped)
        if not low.startswith("go to ") and len(target) >= 3:
            if not skills.MAC and skills._find_start_menu_shortcut(mapped):
                return skills.open_app(mapped)
            if skills.MAC and skills._find_mac_app(mapped):
                return skills.open_app(mapped)

    # Close app: "close <app>", "quit <app>", "kill <app>", "sulje <app>", "sammuta <app>"
    m = re.match(r"^(?:close|quit|exit|kill|sulje|sammuta)\s+(?:the\s+)?(.+)$", low)
    if m:
        target = m.group(1).strip().rstrip(".!?")
        if target in ("orbi", "jarvis", "yourself", "this app"):
            return None
        app_aliases = {k.lower(): v for k, v in (cfg.get("app_aliases") or {}).items()}
        mapped = FI_APP_MAP.get(target, target)
        if target in app_aliases or mapped in app_aliases or target in COMMON_APPS or mapped in COMMON_APPS:
            return skills.close_app(target if target in app_aliases else mapped)

    return None


def _try_ahk(low: str) -> str | None:
    if edition.SIMPLE:
        return None
    if re.fullmatch(r"(?:list|show|what\s+are\s+my)\s+(?:the\s+)?(?:ahk|autohotkey)\s+scripts|listaa\s+(?:ahk-?)?skriptit", low):
        return skills.list_ahk_scripts()
    m = re.match(r"^(?:run|start|execute|aja|käynnistä)\s+(?:the\s+)?(?:ahk\s+|autohotkey\s+)?(?:script\s+|skripti\s+)?([a-z0-9_\-\s]{2,40})$", low)
    if m:
        cand = m.group(1).strip().replace(" ", "")
        scripts = skills._ahk_scripts()
        if cand in scripts:
            return skills.run_ahk_script(cand)
    return None


def _try_misc(low: str) -> str | None:
    # Date / time
    if re.fullmatch(
        r"(?:what(?:'s|\s+is)?\s+(?:the\s+)?)?(?:current\s+)?(?:time|date)(?:\s+(?:is\s+it|now|today))?|"
        r"what\s+day\s+(?:is\s+it|is\s+today)|today(?:'s)?\s+date|"
        r"(?:paljonko|mikä)\s+kello\s+on|kello|mikä\s+(?:päivä|päivämäärä)(?:\s+tänään)?(?:\s+on)?",
        low,
    ):
        return skills.get_datetime()

    # System status
    if re.fullmatch(
        r"(?:check\s+|show\s+|what(?:'s| is)\s+(?:my\s+|the\s+)?)?"
        r"(?:system\s+status|pc\s+status|computer\s+status|cpu\s+usage|ram\s+usage|memory\s+usage|"
        r"disk\s+space|storage\s+space|battery(?:\s+(?:level|status|percent))?|"
        r"järjestelmän\s+tila|koneen\s+tila|akun\s+tila|akku|muistin\s+käyttö|levytila)",
        low,
    ):
        return skills.system_status()

    # Screenshot
    if re.fullmatch(r"(?:take\s+(?:a\s+)?)?screenshot|capture\s+(?:the\s+)?screen|(?:ota\s+)?kuvakaappaus", low):
        return skills.take_screenshot()

    # Power (destructive ones still prompt via skills.confirm)
    if re.fullmatch(r"lock(?:\s+(?:the\s+)?(?:screen|pc|computer|windows))?|lukitse(?:\s+(?:kone|näyttö))?", low):
        return skills.power("lock")
    if re.fullmatch(r"(?:cancel|abort|stop)\s+(?:the\s+)?(?:shutdown|restart)|(?:peru|peruuta)\s+sammutus", low):
        return skills.power("cancel_shutdown")
    if re.fullmatch(r"(?:put\s+(?:the\s+)?)?(?:pc|computer)\s+(?:to\s+)?sleep|sleep\s+(?:pc|computer)|laita\s+kone\s+lepotilaan", low):
        return skills.power("sleep")
    if re.fullmatch(r"(?:restart|reboot)\s+(?:the\s+)?(?:pc|computer)|käynnistä\s+kone\s+uudelleen", low):
        return skills.power("restart")
    if re.fullmatch(r"(?:shut\s*down)\s+(?:the\s+)?(?:pc|computer)|sammuta\s+kone", low):
        return skills.power("shutdown")

    # Remember / Recall / Forget notes
    if re.fullmatch(r"what\s+do\s+you\s+remember|(?:show|list)\s+(?:my\s+)?(?:saved\s+)?notes|mitä\s+muistat|näytä\s+muistiinpanot", low):
        return skills.recall()
    m_rem = re.fullmatch(r"(?:remember(?:\s+that)?|muista(?:\s+että)?)\s+(.+)", low)
    if m_rem:
        return skills.remember(m_rem.group(1).strip())
    m_fgt = re.fullmatch(r"(?:forget(?:\s+about)?|unohda)\s+(.+)", low)
    if m_fgt:
        return skills.forget(m_fgt.group(1).strip())

    # Local IP address (instant, zero network packets)
    if re.fullmatch(r"(?:what(?:'s| is)\s+)?(?:my\s+)?(?:local\s+)?ip(?:\s+address)?|mikä\s+(?:on\s+)?(?:minun\s+)?ip(?:-osoite|-osoitteeni)?", low):
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                s.connect(("8.8.8.8", 80))
                ip = s.getsockname()[0]
            return t(f"Local IP address: {ip}.", f"Paikallinen IP-osoite: {ip}.")
        except OSError:
            return t("Couldn't determine local IP address.", "Paikallista IP-osoitetta ei saatu selville.")

    # Flip a coin / roll dice
    if re.fullmatch(r"(?:flip|toss)\s+(?:a\s+)?coin|heitä\s+kolikkoa?", low):
        res = random.choice((t("Heads", "Kruuna"), t("Tails", "Klaava")))
        return f"{res}."
    m = re.fullmatch(r"roll\s+(?:a\s+)?(?:dice|die)|roll\s+(\d*)d(\d+)|heitä\s+noppaa?", low)
    if m:
        count = max(1, min(20, int(m.group(1) or 1))) if m.group(2) else 1
        sides = max(2, min(1000, int(m.group(2)))) if m.group(2) else 6
        rolls = [random.randint(1, sides) for _ in range(count)]
        if count == 1:
            return t(f"Rolled {rolls[0]} (d{sides}).", f"Noppa: {rolls[0]} (d{sides}).")
        return t(f"Rolled {', '.join(map(str, rolls))} (total {sum(rolls)}).",
                 f"Nopat: {', '.join(map(str, rolls))} (yhteensä {sum(rolls)}).")

    # Clipboard
    if re.fullmatch(r"(?:what(?:'s| is)\s+(?:in|on)\s+(?:my\s+)?)?clipboard|(?:read|show|check)\s+(?:my\s+)?clipboard|(?:lue|näytä)\s+leikepöytä", low):
        return skills.clipboard("get")
    if re.fullmatch(r"clear\s+(?:my\s+)?clipboard|tyhjennä\s+leikepöytä", low):
        return skills.clipboard("clear")
    if re.search(r"\b(and|then|ja)\b", low):
        parts = [p.strip() for p in re.split(r"\s*(?:,\s*(?:and\s+|then\s+)?|\band\s+then\b|\bthen\b|\band\b|\bja\b)\s*", low) if p.strip()]
        if len(parts) >= 2 and all(_LOCAL_ACTION_RE.search(p) or re.search(r"\b(timer|ajastin|screenshot|clipboard|desktop|recycle|remember|note|copy|kopioi)\b", p) for p in parts):
            return None
    m_cp = re.fullmatch(r"(?:copy|kopioi)\s+(.+?)(?:\s+to\s+clipboard|\s+leikepöydälle)?", low)
    if m_cp and m_cp.group(1).strip() not in ("that", "this", "it"):
        return skills.clipboard("set", m_cp.group(1).strip())

    # Show desktop / minimize all
    if re.fullmatch(r"show\s+(?:the\s+)?desktop|minimize\s+all(?:\s+windows)?|näytä\s+työpöytä|pienennä\s+kaikki(?:\s+ikkunat)?", low):
        return skills.show_desktop()

    # Empty recycle bin
    if re.fullmatch(r"empty\s+(?:the\s+)?recycle\s+bin|tyhjennä\s+roskakori", low):
        return skills.empty_recycle_bin()
    return None


def _try_open_and_play(low: str, cfg: dict) -> str | None:
    """Handle 'open Spotify and start playing [a random song]' locally in <1 s."""
    m = re.fullmatch(
        r"(?:open|launch|start|avaa|käynnistä)\s+(spotify|vlc|music|apple\s+music)\s+(?:and|ja)\s+"
        r"(?:start\s+playing|play|resume|laita\s+(?:musiikki|toisto)\s+päälle|aloita\s+toisto|soita)"
        r"(?:\s+(?:a\s+|some\s+)?(?:random\s+)?(?:music|song|track|songs|tracks|musiikkia))?",
        low,
    )
    if not m:
        return None
    app_name = m.group(1).strip()
    r1 = skills.open_app(app_name)
    import time
    time.sleep(0.4)
    r2 = skills.media_control("play_pause")
    return f"{r1} {r2}"


_DELAY_DUR_RE = (
    r"(?:\d+(?:[.,]\d+)?[\s-]*(?:hours?|hrs?|h|tuntia|tunti|tunnin|minutes?|mins?|m|minuuttia|minuutti|minuutin|seconds?|secs?|s|sekuntia|sekunti|sekunnin)\s*)+"
)
_LOCAL_ACTION_RE = re.compile(
    r"\b(volume|mute|unmute|louder|quieter|play|pause|next|skip|prev|previous|stop|open|close|start|launch|"
    r"minimi[sz]e|maximi[sz]e|restore|focus|pienennä|suurenna|palauta|siirry|"
    r"lock|sleep|restart|reboot|shut\s*down|screenshot|light|lights|lamp|"
    r"äänenvoimakkuus|mykistä|tauko|soita|avaa|sulje|lukitse|lepotila|käynnistä|sammuta|kuvakaappaus|valot)\b",
    re.I,
)


_BROWSERS = r"(?:google\s+chrome|chrome|microsoft\s+edge|edge|firefox|brave|opera|selain|browser)"


def _try_open_and_search(raw: str, low: str, cfg: dict) -> str | None:
    """Handle 'open chrome and search for X' as ONE local step (<1 s) instead of 2-3 AI turns."""
    m = re.fullmatch(
        r"(?:open|launch|start|avaa|käynnistä)\s+(" + _BROWSERS + r")\s+(?:and|ja)\s+"
        r"(?:search(?:\s+(?:the\s+web|google))?(?:\s+for)?|google|hae(?:\s+googlesta)?)\s+(.+)",
        raw, re.I,
    )
    if not m:
        return None
    browser = m.group(1).strip().lower()
    query = m.group(2).strip().rstrip("?.!")
    if not query or len(query) > 160:
        return None
    import time
    r1 = skills.open_app(FI_APP_MAP.get(browser, browser))
    time.sleep(0.4)
    r2 = skills.web_search_in_browser(query)
    return f"{r1} {r2}"


_WINDOW_VERBS = r"(?:minimi[sz]e|maximi[sz]e|restore|focus|activate|bring\s+up|switch\s+to|pienennä|suurenna|palauta|siirry|vaihda)"
_WINDOW_SKIP = {"all", "all windows", "everything", "every window", "desktop", "the desktop", "kaikki",
                "kaikki ikkunat", "työpöytä", "window", "the window", "it", "this", "that"}


def _try_window(low: str, cfg: dict) -> str | None:
    """Minimize / maximize / restore / focus a window by app name, locally (<0.1 s, no AI turn)."""
    m = re.fullmatch(_WINDOW_VERBS + r"\s+(?:the\s+|to\s+)?(?:window\s+)?(.+)", low)
    if not m:
        return None
    verb = low.split()[0]
    target = m.group(1).strip().rstrip(".!?")
    if not target or target in _WINDOW_SKIP or len(target.split()) > 4 or re.search(r"\b(and|then|ja)\b", target):
        return None
    if re.match(r"minimi[sz]e|pienennä", verb):
        return skills.window_action("minimize", target)
    if re.match(r"maximi[sz]e|suurenna", verb):
        return skills.window_action("maximize", target)
    # restore / focus / switch to: only a known app, so "restore the backup" still goes to the AI
    aliases = {k.lower() for k in (cfg.get("app_aliases") or {})}
    mapped = FI_APP_MAP.get(target, target)
    if target not in aliases and mapped not in aliases and target not in COMMON_APPS and mapped not in COMMON_APPS:
        return None
    return skills.window_action("restore" if re.match(r"restore|palauta", verb) else "focus", mapped)


def _try_delayed(raw: str, low: str, cfg: dict, ui_action=None) -> str | None:
    """Schedule any local Orbi command in the future, e.g. 'set volume to 50 in 5 minutes' or 'shut down PC in 30m'."""
    if re.search(r"\b(timer|timers|ajastin|ajastimet|ajastinta|remind me|muistuta|tell me when|ilmoita kun)\b", low):
        return None
    action_text = ""
    dur_text = ""
    # Suffix: "<action> in <duration>" or "<action> <duration> päästä"
    m_suf = re.fullmatch(rf"(.+?)\s+(?:in\s+({_DELAY_DUR_RE})|({_DELAY_DUR_RE})\s*päästä)", low)
    if m_suf:
        action_text = m_suf.group(1).strip()
        dur_text = (m_suf.group(2) or m_suf.group(3) or "").strip()
    else:
        # Prefix: "in <duration>[,] <action>" or "<duration> päästä[,] <action>"
        m_pre = re.fullmatch(rf"(?:in\s+({_DELAY_DUR_RE})|({_DELAY_DUR_RE})\s*päästä)[,\s]+(.+)", low)
        if m_pre:
            dur_text = (m_pre.group(1) or m_pre.group(2) or "").strip()
            action_text = m_pre.group(3).strip()
    if not action_text or not dur_text or not _LOCAL_ACTION_RE.search(action_text):
        return None
    secs = _parse_duration_secs(dur_text)
    if secs <= 0:
        return None
    return skills.schedule_action(secs, action_text, cfg, ui_action=ui_action)


def _chained_parts(low: str) -> list[str]:
    if not re.search(r"\b(and|then|ja)\b", low):
        return []
    parts = [p.strip() for p in re.split(r"\s*(?:,\s*(?:and\s+|then\s+)?|\band\s+then\b|\bthen\b|\band\b|\bja\b)\s*", low) if p.strip()]
    if 2 <= len(parts) <= 6 and all(_LOCAL_ACTION_RE.search(p) or re.search(r"\b(timer|ajastin|screenshot|clipboard|desktop|recycle|remember|note|copy|kopioi)\b", p) for p in parts):
        return parts
    return []


def _run_single_fast(cleaned: str, low: str, cfg: dict, ui_action=None) -> str | None:
    for fn in (
        lambda: _try_open_and_play(low, cfg),
        lambda: _try_volume(low),
        lambda: _try_media(low),
        lambda: _try_timer(low),
        lambda: _try_delayed(cleaned, low, cfg, ui_action=ui_action),
        lambda: _try_misc(low),
        lambda: _try_window(low, cfg),
        lambda: _try_open_close_web(cleaned, low, cfg, ui_action=ui_action),
        lambda: _try_ahk(low),
        lambda: _try_math_or_convert(cleaned, low, cfg),
    ):
        res = fn()
        if res is not None:
            return res
    return None


def fast_command(text: str, cfg: dict, ui_action=None) -> str | None:
    """Try to handle an unmistakable everyday PC command locally (<0.2 s, 0 tokens).
    Returns reply text if handled, or None to pass the request to the AI."""
    if not text or not isinstance(text, str):
        return None
    if cfg and cfg.get("fast_commands", True) is False:
        return None
    raw = " ".join(text.strip().split())
    if not raw or "\n" in text or len(raw) > 180:
        return None
    raw = repair_phonetics(raw)

    # 1. IKEA lights shortcut (dev Orbi)
    home = home_fast.fast_home_command(raw, cfg)
    if home is not None:
        return home

    # Strip polite filler for cleaner matching
    cleaned = POLITE_RE.sub("", raw).strip()
    cleaned = TRAIL_POLITE_RE.sub("", cleaned).strip()
    low = cleaned.lower().rstrip(".!?").strip()
    if not low:
        return None

    # Never hijack multi-clause or coding/explanation requests
    if any(sep in low for sep in (" because ", " instead of ", " how do i ", " how to ", " why does ", " why is ", " explain ")):
        return None

    res = _try_open_and_play(low, cfg)
    if res is not None:
        return res

    res = _try_open_and_search(raw, low, cfg)
    if res is not None:
        return res

    # Chained local commands: e.g. "set volume to 30 and pause music", "mute and lock the pc"
    parts = _chained_parts(low)
    if parts:
        outs = []
        for p in parts:
            r = _run_single_fast(p, p, cfg, ui_action=ui_action)
            if r is None:
                return None
            outs.append(r)
        return " ".join(outs)

    return _run_single_fast(cleaned, low, cfg, ui_action=ui_action)

# ORBI_COMBOS_HOOK
try:
    import sys as _orbi_sys, orbi_combos as _orbi_cb
    _orbi_cb.install_combo_hook(_orbi_sys.modules[__name__])
except Exception as _cbe:
    print(f'  (combos hook skipped: {_cbe})')
