"""The AI's in-between texts ("Let me check the file...") are its thinking, not the answer (user, 24 Nov: "the thinking
process is written to Orbi where should only be the answer... collapsed, default closed").

CLI brains (OpenCode, Antigravity) write text between their tool steps. The LAST text is the answer; earlier texts
are kept as thinking, wrapped in markers inside the saved answer, and the chat shows them in a closed section.
"""
OPEN, CLOSE = "<!--thinking-->", "<!--/thinking-->"


def join(thinking: str, answer: str) -> str:
    thinking, answer = (thinking or "").strip(), (answer or "").strip()
    return f"{OPEN}\n{thinking}\n{CLOSE}\n{answer}" if thinking else answer


def split(text: str) -> tuple:
    """(thinking, answer). No markers: ("", text)."""
    text = text if isinstance(text, str) else ""
    if not text.startswith(OPEN) or CLOSE not in text:
        return "", text
    head, _, answer = text.partition(CLOSE)
    return head[len(OPEN):].strip(), answer.strip()


def strip(text: str) -> str:
    """Only the answer."""
    return split(text)[1]


def from_segments(segments: list) -> str:
    """Texts in the order they were written, one per stretch between tool steps -> answer with thinking markers."""
    parts = [s.strip() for s in segments if s and s.strip()]
    if not parts:
        return ""
    return join("\n\n".join(parts[:-1]), parts[-1])
