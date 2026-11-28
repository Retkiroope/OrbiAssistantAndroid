"""Instant (<1 s, zero AI tokens) shortcuts for short IKEA light commands (own Orbi only).
Split out of core.py (25 Nov); core re-exports fast_home_command.
"""
import re

import edition


def fast_home_command(text: str, cfg: dict) -> str | None:
    """Instant (<1 s, zero AI tokens) shortcut for unmistakable short IKEA light commands.
    Returns reply string if handled, or None to let the selected AI model handle it."""
    if edition.SIMPLE:
        return None
    low = " ".join(text.lower().strip().split())
    if not low or len(low.split()) > 10:
        return None

    # --- IKEA TRÅDFRI all-lights shortcuts (only when paired) ---
    if re.search(r"\b(all lights|lights|ikea lights|valot|kaikki valot)\b", low):
        import tradfri_lights
        if tradfri_lights.is_paired(cfg):
            pct = re.search(r"\b(\d{1,3})\s*%?", low)
            bright = int(pct.group(1)) if pct and 0 <= int(pct.group(1)) <= 100 else None
            if re.search(r"\b(all|kaikki)\b", low) or re.fullmatch(r"(turn\s+)?(on|off)\s+(the\s+)?(ikea\s+)?lights|(the\s+)?(ikea\s+)?lights\s+(on|off)|valot\s+(päälle|pois)", low):
                if re.search(r"\b(off|pois)\b", low):
                    return tradfri_lights.control(cfg, action="off", target="all")
                if re.search(r"\b(on|päälle|dim|set|himmennä)\b", low) or bright is not None:
                    return tradfri_lights.control(cfg, action="on", target="all", brightness=bright)
    return None
