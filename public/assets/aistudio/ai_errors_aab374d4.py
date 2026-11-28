"""Why an AI request failed, in plain words (error_reason), and whether it is worth waiting and retrying
(is_transient_busy). Split out of core.py (25 Nov); core re-exports both.
"""
import re
import sys

import edition
from lang import t


def error_reason(name: str, e: Exception) -> str:
    """Short, human explanation of why an AI request failed."""
    msg = f"{type(e).__name__} {e}".lower()
    if isinstance(e, FileNotFoundError) and "antigravity" in msg:
        return t(f"{name} isn't installed", f"{name} ei ole asennettu")
    if "third-party quota" in msg:
        m_reset = re.search(r"resets in [0-9a-zA-Z ]+", str(e), re.I)
        extra = f" ({m_reset.group(0).strip()})" if m_reset else ""
        return t(f"{name}: Claude/third-party quota reached{extra} — switch to a Gemini model or Claude Code",
                 f"{name}: Claude-kiintiö on täynnä{extra} — vaihda Gemini-malliin tai Claude Codeen")
    if "no capacity" in msg:
        import core
        from brain_antigravity import is_paid_plan
        if is_paid_plan(core._cfg_cache):
            return t(f"{name}: Google's servers are temporarily overloaded for this model, try again soon",
                     f"{name}: Googlen palvelimet ovat hetkellisesti ruuhkautuneet tälle mallille, yritä pian uudelleen")
        return t(f"{name}: Google has no free capacity for these models right now, try again soon",
                 f"{name}: Googlella ei ole juuri nyt kapasiteettia näille malleille, yritä hetken päästä")
    if "antigravity" in msg and re.search(r"sign(ed)?[ -]?in|log(ged)?[ -]?in|unauthenticated|oauth|credential|\b401\b", msg):
        if edition.SHARED and sys.platform == "darwin":
            return t("Antigravity isn't signed in. Double-click Install-Orbi again: it signs you in",
                     "Antigravity ei ole kirjautunut. Tuplaklikkaa Install-Orbi uudelleen: se kirjaa sinut sisään")
        if edition.SIMPLE:
            return t(f"Antigravity isn't signed in. Open \"{edition.NAME} - Google sign-in\" from the Start menu",
                     f"Antigravity ei ole kirjautunut. Avaa Käynnistä-valikosta \"{edition.NAME} - Google sign-in\"")
        return t(f"{name} isn't signed in: run agy once in a terminal", f"{name} ei ole kirjautunut: aja agy kerran päätteessä")
    if isinstance(e, FileNotFoundError) and "claude" in msg:
        return t(f"{name}: Claude Code isn't installed", f"{name}: Claude Codea ei ole asennettu")
    if "not logged in" in msg or "/login" in msg or "please log in" in msg:
        return t(f"{name}: Claude Code isn't signed in", f"{name}: Claude Code ei ole kirjautunut")
    if "free usage limit" in msg or "free limit" in msg:
        return t(f"{name}: the free limit is used up for now (see the usage window)",
                 f"{name}: ilmainen raja on täynnä toistaiseksi (katso käyttöikkuna)")
    if "usage limit" in msg or "limit reached" in msg or "hit your limit" in msg or "out of extra usage" in msg:
        return t(f"{name}: your plan's usage limit is reached for now", f"{name}: tilauksesi käyttöraja on täynnä toistaiseksi")
    if "authentication" in msg or "api key" in msg or "api_key" in msg or " 401" in msg:
        if name in ("OpenCode", "Antigravity", "Claude Pro"):      # these use no key of Orbi's: show the real error
            return t(f"{name} was refused access", f"{name} sai pääsyn evätyksi") + f" ({str(e)[:120]})"
        return t(f"{name}'s API key was rejected", f"{name}-avain hylättiin")
    if "credit balance" in msg or "insufficient balance" in msg or "billing" in msg or " 402" in msg:
        return t(f"{name}'s account is out of credit", f"{name}-tilin saldo on loppu")
    if "ratelimit" in msg or " 429" in msg or "rate limit" in msg or "quota" in msg:
        return t(f"{name} is rate-limited right now", f"{name} on juuri nyt rajoitettu (liikaa pyyntöjä)")
    if "overloaded" in msg or " 529" in msg or " 503" in msg or " 500" in msg:
        return t(f"{name} is overloaded", f"{name} on ylikuormittunut")
    if "opencode stopped:" in msg or "opencode pysäytettiin:" in msg:   # the watchdog's own words say what to do
        return str(e)
    if "connect" in msg or "timeout" in msg or "timed out" in msg:
        return t(f"{name} can't be reached", f"{name}-palveluun ei saada yhteyttä")
    return t(f"{name} had a problem", f"{name}-palvelussa oli ongelma")


def is_transient_busy(e: Exception) -> bool:
    """True when an error is temporary server overload / high demand worth waiting and retrying."""
    msg = f"{type(e).__name__} {e}".lower()
    if any(p in msg for p in ("free usage limit", "third-party quota", "quota reached", "not installed",
                              "not logged in", "api key", "api_key",
                              " 401", " 402", "credit balance", "cancelled", "blocked by user", "model not found")):
        return False
    if getattr(e, "busy", False) and not getattr(e, "stuck_loop", False) and not getattr(e, "permission_denied", False):
        return True
    return any(p in msg for p in ("no capacity", " 503", " 529", "overloaded", "rate limit", "ratelimit",
                                  " 429", "resource_exhausted", "temporarily unavailable", "server busy",
                                  "too many requests"))
