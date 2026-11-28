"""Word help for speech drafts (user's wish, 24 Nov).

- Tap an underlined word in the text box to pick another word, like the iPhone keyboard. The choices come from
  Google's other guesses for the same recording, and from fixes you made before.
- Orbi learns from your fixes: when you change the same heard word to the same word twice, it fixes it by itself
  next time (that word is underlined in green so you can see it). Change it back once and the rule is dropped.
- Saved per speech language in word_fixes.json (only on this PC). ⋮ > Word fixes... shows and removes them.
"""
import difflib
import json
import os
import re
from pathlib import Path

FILE = Path(__file__).parent / "word_fixes.json"
AUTO_AFTER = 2          # same fix this many times -> automatic
MAX_PHRASE = 3          # words on each side of one fix
WORD = re.compile(r"[\w'’-]+", re.UNICODE)
COMMON = {"the", "and", "but", "for", "you", "are", "was", "this", "that", "with", "not", "can", "its", "it's",
          "ja", "on", "ei", "se", "että", "kun", "mutta", "tai"}     # never fixed automatically


# ---------------------------------------------------------------- storage
def _load() -> dict:
    try:
        data = json.loads(FILE.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def _save(data: dict) -> None:
    tmp = str(FILE) + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1, ensure_ascii=False)
    os.replace(tmp, FILE)


def fixes(lang: str) -> dict:
    """{heard (lower case): {right: count}}"""
    return _load().get(lang, {})


def rules(lang: str) -> list:
    """[(heard, right, count)] for the fixes that are automatic, most used first."""
    out = []
    for heard, rights in fixes(lang).items():
        right, n = max(rights.items(), key=lambda kv: kv[1])
        if n >= AUTO_AFTER:
            out.append((heard, right, n))
    return sorted(out, key=lambda r: -r[2])


def all_fixes(lang: str) -> list:
    """[(heard, right, count)] every remembered fix, most used first (for the Word fixes window)."""
    return sorted(((h, r, n) for h, rights in fixes(lang).items() for r, n in rights.items()), key=lambda x: -x[2])


def remove(lang: str, heard: str, right: str | None = None) -> None:
    data = _load()
    table = data.get(lang, {})
    if heard in table:
        if right is None:
            table.pop(heard)
        else:
            table[heard].pop(right, None)
            if not table[heard]:
                table.pop(heard)
    data[lang] = table
    _save(data)


# ---------------------------------------------------------------- words
def tokens(text: str) -> list:
    return WORD.findall(text or "")


def _match_case(src: str, word: str) -> str:
    if src[:1].isupper() and word[:1].islower():
        return word[:1].upper() + word[1:]
    return word


def apply(text: str, lang: str) -> tuple:
    """Automatic fixes on freshly heard text -> (fixed text, [(heard, right)])."""
    done = []
    for heard, right, _ in sorted(rules(lang), key=lambda r: -len(r[0])):   # longer phrases first
        pat = re.compile(r"(?<![\w'’-])" + r"\s+".join(map(re.escape, heard.split())) + r"(?![\w'’-])",
                         re.IGNORECASE)
        if pat.search(text):
            text = pat.sub(lambda m: _match_case(m.group(0), right), text)
            done.append((heard, right))
    return text, done


def alternatives(best: str, others: list) -> dict:
    """Other words Google heard at the same place: {word lower: [other words]}."""
    out: dict = {}
    b = tokens(best)
    for other in others or []:
        o = tokens(other)
        sm = difflib.SequenceMatcher(a=[w.lower() for w in b], b=[w.lower() for w in o], autojunk=False)
        for op, i1, i2, j1, j2 in sm.get_opcodes():
            if op != "replace" or i2 - i1 > MAX_PHRASE or j2 - j1 > MAX_PHRASE:
                continue
            alt = " ".join(o[j1:j2])
            if i2 - i1 > 1:             # several heard words -> one choice replaces them all ("rob run" -> "Robrun")
                alt += "\t" + " ".join(b[i1:i2])
            for w in b[i1:i2]:
                lst = out.setdefault(w.lower(), [])
                if alt.split("\t")[0].lower() != w.lower() and alt not in lst:
                    lst.append(alt)
    return out


def suggestions(word: str, lang: str, alts: dict) -> list:
    """Choices for one tapped word: your earlier fixes for it, then Google's other guesses.
    A choice "new\theard words" replaces all of those heard words."""
    low = word.lower()
    out = list(alts.get(low, []))
    for right, _ in sorted(fixes(lang).get(low, {}).items(), key=lambda kv: -kv[1]):
        if right.lower() != low and right not in out:
            out.insert(0, right)
    return [_match_case(word, s) for s in out][:6]


def split_choice(choice: str) -> tuple:
    """'Robrun\trob run' -> ('Robrun', 'rob run'); a plain word -> (word, None)."""
    new, _, phrase = choice.partition("\t")
    return new, (phrase or None)


def learn(heard: str, sent: str, lang: str, auto: list | None = None) -> list:
    """Compare what the recognizer wrote with what you sent and remember the word changes.
    auto = fixes Orbi made itself: if you changed one back, that rule is dropped. Returns [(heard, right)]."""
    h, s = tokens(heard), tokens(sent)
    if not h or not s:
        return []
    hl, sl = [w.lower() for w in h], [w.lower() for w in s]
    sm = difflib.SequenceMatcher(a=hl, b=sl, autojunk=False)
    changed = sum(max(i2 - i1, j2 - j1) for op, i1, i2, j1, j2 in sm.get_opcodes() if op != "equal")
    if changed > max(MAX_PHRASE, len(h) // 2):   # rewritten, not corrected: learn nothing
        return []
    data = _load()
    table = data.setdefault(lang, {})
    learned = []
    for op, i1, i2, j1, j2 in sm.get_opcodes():
        if op != "replace" or i2 - i1 > MAX_PHRASE or j2 - j1 > MAX_PHRASE:
            continue
        wrong, right = " ".join(hl[i1:i2]), " ".join(s[j1:j2])
        if wrong == right.lower() or any(c.isdigit() for c in wrong + right) or len(wrong) < 3 or wrong in COMMON:
            continue
        rights = table.setdefault(wrong, {})
        rights[right] = rights.get(right, 0) + 1
        learned.append((wrong, right))
    sent_low = " " + " ".join(sl) + " "
    for wrong, right in auto or []:     # you put the heard word back -> stop fixing it
        if f" {wrong} " in sent_low and f" {right.lower()} " not in sent_low and wrong in table:
            table[wrong].pop(right, None)
            if not table[wrong]:
                table.pop(wrong)
    _save(data)
    return learned
