"""Old chats: every conversation you see in the window is saved to chats.json (only on this PC),
so you can reopen it from the Chats ▾ button. App notes (key checks, errors) are not saved.
The newest 50 chats are kept."""
import json
import os
import time
from datetime import datetime
from pathlib import Path

import thinking

FILE = Path(__file__).parent / "chats.json"
KEEP = 50


def _load(for_write: bool = False) -> list:
    try:
        with open(FILE, "r", encoding="utf-8") as f:
            data = json.load(f)
        if not isinstance(data, list):
            raise ValueError("chats.json is not a list")
        return data
    except FileNotFoundError:
        return []
    except Exception:
        if for_write:
            # Broken file: keep it aside instead of saving over every old chat. If it can't be moved
            # (locked, e.g. OneDrive busy), this raises and nothing is saved this time.
            os.replace(FILE, FILE.with_name(f"chats_broken_{datetime.now():%Y%m%d_%H%M%S}.json"))
        return []


def _save(chats: list) -> None:
    tmp = str(FILE) + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(chats[-KEEP:], f, indent=1, ensure_ascii=False)
    for i in range(5):                  # Windows: the Chats window may be reading the file this very moment
        try:
            os.replace(tmp, FILE)
            return
        except PermissionError:
            if i == 4:
                raise
            time.sleep(0.05)


def recent(limit: int = 20) -> list:
    """Newest first, only chats that have at least one message."""
    return [c for c in reversed(_load()) if c.get("msgs")][:limit]


def get(chat_id: str):
    return next((c for c in _load() if c.get("id") == chat_id), None)


def delete(chat_id: str) -> bool:
    """Remove one chat from chats.json. True if it was there."""
    chats = _load(for_write=True)
    left = [c for c in chats if c.get("id") != chat_id]
    if len(left) == len(chats):
        return False
    _save(left)
    return True


def label(chat: dict) -> str:
    try:
        when = datetime.fromisoformat(chat["started"]).strftime("%d.%m %H:%M")
    except Exception:
        when = "?"
    title = chat.get("title") or "…"
    return f"{when}  ·  {title}"


class ChatLog:
    """The conversation on screen right now."""

    def __init__(self):
        self.id = None

    def start(self) -> None:
        self.id = None          # a record is created when the first message arrives

    def resume(self, chat_id: str) -> None:
        self.id = chat_id

    def add(self, role: str, text: str, model: str = "", ts: str = "") -> None:
        if role not in ("user", "jarvis") or not text:
            return
        try:
            chats = _load(for_write=True)
            chat = next((c for c in chats if c.get("id") == self.id), None) if self.id else None
            if chat is None:
                self.id = f"c{int(time.time() * 1000)}"
                chat = {"id": self.id, "started": datetime.now().isoformat(timespec="seconds"), "title": "", "msgs": []}
                chats.append(chat)
            else:               # most recently used goes last (= shown first)
                chats.remove(chat)
                chats.append(chat)
            if role == "user" and not chat["title"]:
                one_line = " ".join(text.split())
                chat["title"] = one_line[:40] + ("…" if len(one_line) > 40 else "")
            chat["msgs"].append({"role": role, "text": text, "model": model, "ts": ts or datetime.now().strftime("%H:%M")})
            _save(chats)
        except Exception as e:      # never break the chat because of the history file
            print(f"chat history: {e}")


def memory(msgs: list) -> list:
    """Plain user/assistant turns for the AI, so it remembers a reopened chat.
    Starts with the user, alternates, ends with an answer."""
    out = []
    for m in msgs:
        role = "user" if m.get("role") == "user" else "assistant"
        text = thinking.strip(m["text"])          # the AI gets the answers back, not its old thinking
        if out and out[-1]["role"] == role:
            out[-1]["content"] += "\n\n" + text
        elif out or role == "user":
            out.append({"role": role, "content": text})
    if out and out[-1]["role"] == "user":
        out.pop()
    return out
