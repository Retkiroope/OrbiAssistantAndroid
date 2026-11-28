"""Language helpers: Finnish (fi) or English (en). Set by "language" in config.json."""

CFG: dict = {}

LANGS = {
    "fi": {"speech": "fi-FI", "voice": "fi-FI-HarriNeural", "title": "herra", "name": "Suomi"},
    "en": {"speech": "en-US", "voice": "en-GB-RyanNeural", "title": "sir", "name": "English"},
}


def code(cfg: dict | None = None) -> str:
    c = (cfg or CFG).get("language", "en-US").lower()
    return "fi" if c.startswith("fi") else "en"


def is_fi(cfg: dict | None = None) -> bool:
    return code(cfg) == "fi"


def t(en: str, fi: str, cfg: dict | None = None) -> str:
    """Pick the English or Finnish text."""
    return fi if is_fi(cfg) else en


def voice(cfg: dict) -> str:
    return cfg.get(f"edge_voice_{code(cfg)}", LANGS[code(cfg)]["voice"])


def title(cfg: dict) -> str:
    return cfg.get(f"user_title_{code(cfg)}", LANGS[code(cfg)]["title"])


def apply(cfg: dict, lang_code: str) -> None:
    """Switch the whole assistant to 'fi' or 'en'."""
    cfg["language"] = LANGS[lang_code]["speech"]
