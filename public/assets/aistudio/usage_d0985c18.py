"""Counts tokens and estimates cost of every AI request (saved in usage.json).

This is an estimate from list prices; your real bill is at platform.claude.com -> Usage / Cost.
Claude Pro answers (Claude Code on your subscription) are counted but cost nothing; their plan limits are kept too.
"""
import datetime as dt
import json
import os
import threading
import time
from pathlib import Path

FILE = Path(__file__).parent / "usage.json"

# USD per million tokens: input, output, cache read, cache write (5 min)
PRICES = {
    "claude-opus-5-5":   (4.00, 20.00, 0.20, 5.00),
    "claude-sonnet-5-5": (2.00, 10.00, 0.10, 2.50),
    "claude-haiku-5-5":  (0.10, 0.50, 0.01, 0.125),
    "claude-fable-5-2":  (8.00, 40.00, 0.20, 10.00),
    "claude-opus-5":     (5.00, 25.00, 0.50, 6.25),
    "claude-sonnet-5":   (2.00, 10.00, 0.20, 2.50),
    "claude-opus-4-8":   (5.00, 25.00, 0.50, 6.25),
    # Gemini API paid tier, ai.google.dev/pricing (checked 24 Nov 2026): intro price until 31 Dec 2026, doubles 1 Jan 2027
    "gemini-3.8-flash":  (0.75, 3.75, 0.075, 0.75),
}
WEB_SEARCH_USD = 10.00 / 1000   # per search

MODELS = [  # shown in the usage menu
    ("claude-opus-5-5", "Opus 5.5 Claude", "Smartest. Best for questions, screen reading, tricky requests."),
    ("claude-sonnet-5-5", "Sonnet 5.5 Claude", "Almost as smart, about half the price."),
    ("claude-haiku-5-5", "Haiku 5.5 Claude", "Fast and very cheap. Great for PC commands and simple chat."),
]
_lock = threading.Lock()


def _empty():
    return {"requests": 0, "input": 0, "output": 0, "cache_read": 0, "cache_write": 0,
            "searches": 0, "usd": 0.0}


PROVIDERS = ("claude", "claude_pro")   # claude_pro = Claude Code on your subscription (no cost)


def provider_of(model: str) -> str:
    return "claude"


def _write(data: dict) -> None:
    """Write in one go (temp file + replace), so a crash or a full disk never leaves half a file."""
    tmp = FILE.with_name(FILE.name + ".tmp")
    tmp.write_text(json.dumps(data, indent=1), encoding="utf-8")
    for i in range(5):                  # Windows: the window may be reading the file this very moment
        try:
            os.replace(tmp, FILE)
            return
        except PermissionError:
            if i == 4:
                raise
            time.sleep(0.05)


def _load(for_write: bool = False) -> dict:
    try:
        data = json.loads(FILE.read_text(encoding="utf-8"))
        if not isinstance(data, dict):
            raise ValueError("not a dict")
    except FileNotFoundError:
        data = {"days": {}, "last": None}
    except Exception:
        if for_write:
            # Broken file: keep it aside instead of overwriting the whole history with one answer.
            # If it can't even be moved (locked), this raises and nothing is saved this time.
            FILE.replace(FILE.with_name(f"usage_broken_{dt.datetime.now():%Y%m%d_%H%M%S}.json"))
        data = {"days": {}, "last": None}
    if "by" not in data:   # older file: everything so far was Claude
        data["by"] = {"claude": json.loads(json.dumps(data.get("days", {}))), "claude_pro": {}}
    for p in PROVIDERS:
        data["by"].setdefault(p, {})
    data.setdefault("last_by", {})
    data["by"].pop("deepseek", None)        # DeepSeek was removed on 24 Nov 2026
    data["last_by"].pop("deepseek", None)
    return data


def price_for(model: str):
    for key, p in PRICES.items():
        if model.startswith(key):
            return p
    return PRICES["claude-opus-5-5"]


def record(response) -> dict:
    """Add one Claude API response's usage. Returns the cost entry for that response."""
    u = response.usage
    stu = getattr(u, "server_tool_use", None)
    return record_tokens(getattr(response, "model", "") or "",
                         input_tokens=getattr(u, "input_tokens", 0) or 0,
                         output_tokens=getattr(u, "output_tokens", 0) or 0,
                         cache_read=getattr(u, "cache_read_input_tokens", 0) or 0,
                         cache_write=getattr(u, "cache_creation_input_tokens", 0) or 0,
                         searches=(getattr(stu, "web_search_requests", 0) or 0) if stu is not None else 0)


def record_tokens(model: str, input_tokens=0, output_tokens=0, cache_read=0, cache_write=0, searches=0) -> dict:
    """Add one request's token counts (any provider)."""
    entry = {"requests": 1, "input": max(0, input_tokens), "output": output_tokens, "cache_read": cache_read,
             "cache_write": cache_write, "searches": searches}
    pi, po, pr, pw = price_for(model)
    entry["usd"] = (entry["input"] * pi + entry["output"] * po + entry["cache_read"] * pr
                    + entry["cache_write"] * pw) / 1e6 + (entry["searches"] * WEB_SEARCH_USD if pi else 0)

    day = dt.date.today().isoformat()
    with _lock:
        data = _load(for_write=True)
        prov = provider_of(model)
        for d in (data["days"].setdefault(day, _empty()), data["by"][prov].setdefault(day, _empty())):
            for k in entry:
                d[k] = d.get(k, 0) + entry[k]
        cm = data.setdefault("claude_models", {}).setdefault(day, {}).setdefault(model, {"requests": 0, "input": 0, "output": 0})
        cm["requests"] = cm.get("requests", 0) + 1
        cm["input"] = cm.get("input", 0) + entry["input"]
        cm["output"] = cm.get("output", 0) + entry["output"]
        data["last"] = dict(entry, model=model, time=dt.datetime.now().strftime("%H:%M:%S"))
        data["last_by"][prov] = data["last"]
        _write(data)
    return entry


def record_pro(model: str, u: dict) -> None:
    """One Claude Pro answer (Claude Code on your subscription): counted, but costs nothing extra."""
    entry = {"requests": 1, "input": u.get("input_tokens", 0) or 0, "output": u.get("output_tokens", 0) or 0,
             "cache_read": u.get("cache_read_input_tokens", 0) or 0,
             "cache_write": u.get("cache_creation_input_tokens", 0) or 0,
             "searches": (u.get("server_tool_use") or {}).get("web_search_requests", 0) or 0, "usd": 0.0}
    day = dt.date.today().isoformat()
    with _lock:
        data = _load(for_write=True)
        d = data["by"]["claude_pro"].setdefault(day, _empty())
        for k in entry:
            d[k] = d.get(k, 0) + entry[k]
        cp = data.setdefault("pro_models", {}).setdefault(day, {}).setdefault(model, {"answers": 0, "input": 0, "output": 0})
        cp["answers"] = cp.get("answers", 0) + 1
        cp["input"] = cp.get("input", 0) + entry["input"]
        cp["output"] = cp.get("output", 0) + entry["output"]
        data["last_by"]["claude_pro"] = dict(entry, model=model, time=dt.datetime.now().strftime("%H:%M:%S"))
        _write(data)


def record_pro_limits(info: dict) -> None:
    """Save the plan limits Claude Code reports after each answer (5-hour session + weekly, 0..1 used)."""
    if not info:
        return
    try:                                # called in the middle of an answer: never break it
        with _lock:
            data = _load(for_write=True)
            data["pro_limits"] = dict(info, seen=dt.datetime.now().isoformat(timespec="seconds"))
            _write(data)
    except Exception as e:
        print(f"  (couldn't save plan limits: {e})")


PRO_WINDOWS = (("five_hour", "5-hour session", "5 tunnin jakso"), ("seven_day", "Week (all models)", "Viikko (kaikki mallit)"),
               ("seven_day_opus", "Week (Opus)", "Viikko (Opus)"), ("seven_day_sonnet", "Week (Sonnet)", "Viikko (Sonnet)"))


def pro_limits() -> dict | None:
    """Last known Claude Pro limits: {"seen": iso time, "status": ..., "windows": {name: {"used": 0..1,
    "resets": datetime | None}}}. A window whose reset time has passed shows as 0 % used."""
    info = _load().get("pro_limits")
    if not info:
        return None
    now = dt.datetime.now().timestamp()
    wins = {}
    for name, w in (info.get("unifiedWindows") or {}).items():
        if not isinstance(w, dict):
            continue
        resets = w.get("resetsAt")
        used = float(w.get("utilization") or 0)
        was_reset = None                    # the window reset after the last answer: real use is unknown until the next one
        if resets and resets <= now:
            used, was_reset, resets = 0.0, dt.datetime.fromtimestamp(resets), None
        wins[name] = {"used": used, "resets": dt.datetime.fromtimestamp(resets) if resets else None,
                      "status": w.get("status", ""), "was_reset": was_reset}
    if not wins and info.get("rateLimitType"):      # older Claude Code: only the closest limit
        resets = info.get("resetsAt")
        wins[info["rateLimitType"]] = {"used": float(info.get("utilization") or 0),
                                       "resets": dt.datetime.fromtimestamp(resets) if resets and resets > now else None,
                                       "status": info.get("status", "")}
    return {"seen": info.get("seen"), "status": info.get("status", ""), "windows": wins}


def summary(provider: str | None = None) -> dict:
    """Totals for today, this month and all time, plus the last request.
    provider=None or "claude": Claude API (paid); "claude_pro": Claude Pro answers (no cost)."""
    data = _load()
    today = dt.date.today().isoformat()
    month = today[:7]
    provider = provider or "claude"
    days = data["by"][provider]
    last = data["last_by"].get(provider)
    out = {"today": _empty(), "month": _empty(), "all": _empty(), "last": last, "days_used": len(days)}
    for day, d in days.items():
        targets = ["all"] + (["month"] if day.startswith(month) else []) + (["today"] if day == today else [])
        for t in targets:
            for k, v in d.items():
                out[t][k] = out[t].get(k, 0) + v
    return out


# ---------------------------------------------------------------- Gemini (free tier)
# free + current models only; paid and old/weak ones aren't shown (user, 24 Nov). 28 Nov: + the ones the phone app uses
GEMINI_FREE = ("gemini-3.8-flash", "gemini-3.6-flash", "gemini-3-flash-preview", "gemini-3.5-flash-lite",
               "gemini-3.1-flash-lite")


def gemini_day(now=None) -> str:
    """Google's free daily limits reset at midnight Pacific time: count by that day."""
    now = now or dt.datetime.now(dt.timezone.utc)
    try:
        from zoneinfo import ZoneInfo
        return now.astimezone(ZoneInfo("America/Los_Angeles")).date().isoformat()
    except Exception:                                   # no time zone data on this PC: use UTC-8
        return (now.astimezone(dt.timezone.utc) - dt.timedelta(hours=8)).date().isoformat()


def gemini_reset_local(now=None) -> dt.datetime:
    """Local time of the next Pacific midnight (when the free daily limits reset)."""
    now = now or dt.datetime.now(dt.timezone.utc)
    try:
        from zoneinfo import ZoneInfo
        pt = now.astimezone(ZoneInfo("America/Los_Angeles"))
        nxt = (pt + dt.timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
    except Exception:
        pt = now.astimezone(dt.timezone(dt.timedelta(hours=-8)))
        nxt = (pt + dt.timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
    return nxt.astimezone().replace(tzinfo=None)


def _free_model(model: str) -> str:
    for m in GEMINI_FREE:
        if model.startswith(m):
            return m
    return model


def record_gemini(model: str, meta: dict | None = None, limited: bool = False) -> None:
    """One Gemini request (free tier: costs nothing). limited=True: Google said the free limit is used up (429)."""
    meta = meta or {}
    model = _free_model(model)
    day = gemini_day()
    with _lock:
        data = _load(for_write=True)
        g = data.setdefault("gemini", {})
        d = g.setdefault(day, {}).setdefault(model, {"requests": 0, "input": 0, "output": 0})
        if limited:
            d["limited_at"] = dt.datetime.now().strftime("%H:%M")
        else:
            d["requests"] += 1
            d["input"] += int(meta.get("promptTokenCount", 0) or 0)
            d["output"] += int(meta.get("candidatesTokenCount", 0) or 0) + int(meta.get("thoughtsTokenCount", 0) or 0)
        for old in sorted(g)[:-14]:                     # keep two weeks
            g.pop(old, None)
        _write(data)


def gemini_today() -> dict:
    """{model: {"requests", "input", "output", "limited_at"?}} for the current Pacific day, every free model."""
    day = _load().get("gemini", {}).get(gemini_day(), {})
    return {m: dict({"requests": 0, "input": 0, "output": 0}, **day.get(m, {})) for m in GEMINI_FREE}


def record_antigravity(model: str, u: dict, busy: bool = False) -> None:
    """One Antigravity answer (Google sign-in, free). busy=True: Google had no capacity for the model."""
    day = dt.date.today().isoformat()
    with _lock:
        data = _load(for_write=True)
        g = data.setdefault("antigravity", {})
        d = g.setdefault(day, {}).setdefault(model, {"answers": 0, "input": 0, "output": 0})
        if busy:
            d["busy_at"] = dt.datetime.now().strftime("%H:%M")
        else:
            d["answers"] += 1
            d["input"] += int((u or {}).get("input_tokens", 0) or 0)
            d["output"] += int((u or {}).get("output_tokens", 0) or 0) + int((u or {}).get("thinking_tokens", 0) or 0)
        for old in sorted(g)[:-14]:
            g.pop(old, None)
        _write(data)


def antigravity_today() -> dict:
    """{model: {"answers", "input", "output", "busy_at"?}} for today."""
    return dict(_load().get("antigravity", {}).get(dt.date.today().isoformat(), {}))


def record_opencode(model: str, u: dict | None = None) -> None:
    """One OpenCode answer (free models, zero credits)."""
    day = dt.date.today().isoformat()
    with _lock:
        data = _load(for_write=True)
        g = data.setdefault("opencode", {})
        d = g.setdefault(day, {}).setdefault(model, {"answers": 0, "input": 0, "output": 0})
        d["answers"] += 1
        d["input"] += int((u or {}).get("input_tokens", 0) or 0)
        d["output"] += int((u or {}).get("output_tokens", 0) or 0)
        _write(data)


def opencode_today() -> dict:
    """{model: {"answers", "input", "output"}} for today."""
    return dict(_load().get("opencode", {}).get(dt.date.today().isoformat(), {}))


def claude_models_today() -> dict:
    """{model: {"requests", "input", "output"}} for today."""
    return dict(_load().get("claude_models", {}).get(dt.date.today().isoformat(), {}))


def pro_models_today() -> dict:
    """{model: {"answers", "input", "output"}} for today."""
    return dict(_load().get("pro_models", {}).get(dt.date.today().isoformat(), {}))


def reset() -> None:
    with _lock:
        old = _load(for_write=True)
        limits = old.get("pro_limits")          # plan limits aren't a counter: keep them
        fresh = {"days": {}, "last": None, "by": {p: {} for p in PROVIDERS}, "last_by": {}}
        if limits:
            fresh["pro_limits"] = limits
        for free in ("gemini", "antigravity"):  # free-limit counters aren't money: keep them
            if old.get(free):
                fresh[free] = old[free]
        _write(fresh)
