"""ORBI_LOG.md: Orbi's own log, one per project folder (next to its HANDOFF.md).

User's rule (24 Nov): Orbi's full change details and what it has learned live in ORBI_LOG.md, not in HANDOFF.md.
HANDOFF.md only gets a short pointer entry per change ("details in ORBI_LOG.md"), so Claude in the Claude app
(and any other agent) knows there is something new from Orbi to read.

Layout:
    # ORBI LOG
    (intro)
    ## Learned (Orbi's saved notes)     <- rewritten from memory.json on every remember / forget
    ## Changes                            <- full entries, newest first (written by Claude Pro itself,
                                             or by the auto log in brain_claude_pro.py)
"""
import time
from pathlib import Path

NAME = "ORBI_LOG.md"
LEARNED = "## Learned (Orbi's saved notes)"
CHANGES = "## Changes"

TEMPLATE = f"""# ORBI LOG

Orbi's own log (Claude via Orbi, on the PC). Full details of every change Orbi made and everything it has
learned about the user. HANDOFF.md only has a short pointer entry per change: when you see one, read the matching
entry here. Orbi's changes are marked UNTESTED until the Claude app tests them.

{LEARNED}
_(nothing saved yet)_

{CHANGES}

"""


def path_for(folder) -> Path:
    return Path(folder) / NAME


def _read(p: Path) -> str:
    text = p.read_text(encoding="utf-8") if p.exists() else TEMPLATE
    if LEARNED not in text:
        text = text.rstrip() + f"\n\n{LEARNED}\n_(nothing saved yet)_\n"
    if CHANGES not in text:
        text = text.rstrip() + f"\n\n{CHANGES}\n\n"
    return text


def sync_learned(folders, facts: list) -> None:
    """Rewrite the Learned section in each folder's ORBI_LOG.md from Orbi's saved notes."""
    body = "\n".join(f"- {f}" for f in facts) if facts else "_(nothing saved yet)_"
    body += f"\n\n_Last synced {time.strftime('%Y-%m-%d %H:%M')} (PC time) from orbi/memory.json._"
    for folder in folders:
        if not Path(folder).is_dir():
            continue
        p = path_for(folder)
        text = _read(p)
        start = text.index(LEARNED) + len(LEARNED)
        end = text.find("\n## ", start)
        end = len(text) if end < 0 else end
        p.write_text(text[:start] + "\n" + body + "\n" + text[end:], encoding="utf-8")


def add_change(folder, entry: str) -> None:
    """Put a full change entry at the top of the Changes section (newest first)."""
    p = path_for(folder)
    text = _read(p)
    start = text.index(CHANGES) + len(CHANGES)
    at = text.find("\n### ", start)
    at = len(text) if at < 0 else at + 1
    if at == len(text):
        text = text.rstrip() + "\n\n"
        at = len(text)
    p.write_text(text[:at] + entry.rstrip() + "\n\n" + text[at:], encoding="utf-8")
