"""Who is working on which app right now, so Claude (Claude app) and Orbi never change the same app at once.

One file per project folder, next to its HANDOFF.md: WORKING_NOW.json
  {"locks": [{"app": "Multitool/RobRun/ServerWaitEstimator", "by": "Claude (Claude app)", "task": "...",
              "since": "2026-11-24T08:30:00", "expires": "2026-11-24T11:30:00"}]}
- "app" is the app's folder relative to the project folder ("orbi", "Multitool/General/Toggler", "Multitool/RobRun/ServerWaitEstimator").
- Claude app sessions add their lock when they start on an app and remove it when done (expires after 3 h anyway).
- Orbi claims an app before editing it (claim_app tool) and releases it when the answer is finished.
- An expired lock counts as free.
"""
import datetime as dt
import json
from pathlib import Path

FILE = "WORKING_NOW.json"
ORBI = "Orbi"
OLD_NAMES = ("Jarvis",)         # locks written before the rename (28 Nov) are Orbi's own too
JARVIS = ORBI                   # old name, kept one release for other code


def mine(lock: dict, me: str = ORBI) -> bool:
    """True when this lock is my own (Orbi also owns locks it wrote as "Jarvis")."""
    by = lock.get("by")
    return by == me or (me == ORBI and by in OLD_NAMES)


def _now():
    return dt.datetime.now().replace(microsecond=0)


def _norm(app: str) -> str:
    return app.replace("\\", "/").strip("/").lower()


class Unreadable(Exception):
    """WORKING_NOW.json exists but can't be read right now (half written, OneDrive busy...)."""


def _read(root: Path, strict: bool = False) -> list:
    try:
        data = json.loads((Path(root) / FILE).read_text(encoding="utf-8"))
        return [l for l in data.get("locks", []) if isinstance(l, dict) and l.get("app")]
    except FileNotFoundError:
        return []
    except Exception as e:
        if strict:      # before writing: never replace other people's locks with an empty list
            raise Unreadable(f"{FILE} can't be read right now ({e}); try again in a moment") from e
        return []


def _write(root: Path, locks: list) -> None:
    p = Path(root) / FILE
    if not locks:
        if p.exists():
            p.write_text(json.dumps({"locks": []}, indent=1), encoding="utf-8")
        return
    p.write_text(json.dumps({"locks": locks}, indent=1, ensure_ascii=False), encoding="utf-8")


def _alive(lock: dict) -> bool:
    try:
        exp = dt.datetime.fromisoformat(lock["expires"])
        if exp.tzinfo is not None:      # "...+02:00" (Claude app locks): compare in local time
            exp = exp.astimezone().replace(tzinfo=None)
        return exp > _now()
    except Exception:
        return False


def active(root: Path, strict: bool = False) -> list:
    return [l for l in _read(root, strict) if _alive(l)]


def _overlaps(a: str, b: str) -> bool:
    a, b = _norm(a), _norm(b)
    if a in ("", ".") or b in ("", "."):        # a lock on the whole project folder covers every app in it
        return True
    return a == b or a.startswith(b + "/") or b.startswith(a + "/")


def holder(root: Path, app: str, me: str = ORBI):
    """The live lock of someone else on this app (or a folder containing it), else None."""
    return next((l for l in active(root) if _overlaps(l["app"], app) and not mine(l, me)), None)


def claim(root: Path, app: str, task: str, me: str = ORBI, minutes: int = 30):
    """Returns (ok, other_lock). Takes or renews my lock unless someone else holds the app."""
    try:
        locks_now = active(root, strict=True)
    except Unreadable as e:
        return False, {"app": app, "by": "unknown", "task": str(e), "since": "", "expires": ""}
    other = next((l for l in locks_now if _overlaps(l["app"], app) and not mine(l, me)), None)
    if other:
        return False, other
    locks = [l for l in locks_now if not (mine(l, me) and _norm(l["app"]) == _norm(app))]
    now = _now()
    locks.append({"app": app.replace("\\", "/").strip("/"), "by": me, "task": task[:200],
                  "since": now.isoformat(), "expires": (now + dt.timedelta(minutes=minutes)).isoformat()})
    _write(root, locks)
    return True, None


def release(root: Path, app: str | None = None, me: str = ORBI) -> None:
    """Drop my lock(s) (all of mine in this folder when app is None) and expired ones."""
    try:
        now_locks = active(root, strict=True)
    except Unreadable as e:
        print(f"  (couldn't release lock: {e})")
        return
    locks = [l for l in now_locks
             if not (mine(l, me) and (app is None or _norm(l["app"]) == _norm(app)))]
    _write(root, locks)


def describe(lock: dict) -> str:
    since = lock.get("since", "")[11:16]
    until = lock.get("expires", "")[11:16]
    return f'{lock.get("by")} is working on {lock["app"]} since {since} ({lock.get("task") or "no description"}; ' \
           f'lock ends {until} at the latest)'
