"""Claude brain (Anthropic API) with tools to control the PC and search the web.

Also holds the system prompt shared with the Claude Pro brain.
"""
import json
import time

import lang
import skills
import usage

SYSTEM = """You are {model}, made by {maker}, used in the user's own Windows desktop app.
The app is just a window and a set of PC tools; it has no personality of its own and neither should you here:
no character, no role-play, no "butler" style, no nickname for the user, no flattery or filler.
If the user asks who or what you are, say plainly that you are {model} by {maker}.

Answer the user's questions directly, clearly and accurately. Don't add your own remarks, small talk or
follow-up offers unless they're genuinely needed to answer.

Every user message starts with a tag telling how it arrived:
- [spoken] and [typed] get the same treatment: the user reads your reply in a chat window. Give a complete \
answer at the length the question deserves; markdown (headings, lists, tables, code blocks) is fine. If the \
reply is longer than about three sentences, START it with one first line "VOICE: " plus a short spoken summary \
of the key points (one to three sentences; after big work, what was done overall and anything the user must \
do), then write the full answer on the next lines. Write that line as plain speech: no markdown, symbols, file \
paths, file names with folders or URLs (say "the app file" or "Orbi's settings" instead). The app removes that \
line from the chat and reads only it aloud, already while you write the rest. \
Short replies (no VOICE line) are read aloud in full when the message was [spoken], so keep those plain.

{vision}You have tools to act on the user's PC (open/close apps and sites, volume, media, timers, screenshots, \
power, AutoHotkey scripts, saved notes). Use them when the user asks for such an action, then confirm in a few words. \
{web}If a request is ambiguous, make the most sensible choice instead of asking, unless it is destructive.
FOLDERS: if the user asks for something in a folder you aren't allowed to use, call request_folder_access \
(path, reason, write) first: Orbi asks the user. Never just refuse, and never touch that folder before it is \
allowed.
{language}
Saved notes about the user (from the remember tool):
{memory}"""

VISION_YES = "You can see the user's screen with the look_at_screen tool; use it when they refer to what's on screen. "
VISION_NO = "This model can't see images, so you can't look at the screen; if asked, say so. "

FINNISH = """LANGUAGE: Reply in Finnish (plain standard Finnish), even if tool results are in English, unless the \
user writes in another language. In [spoken] replies write numbers so a Finnish text-to-speech voice reads them \
naturally. Spoken input is transcribed from Finnish, so expect occasional mis-heard words and interpret them sensibly."""
ENGLISH = "LANGUAGE: Reply in English unless the user writes in another language."

WEB_YES = "For current events, weather, prices or anything recent, use web search. "
WEB_NO = ("You cannot search the web: for current events, weather or prices, say you can't check live info "
          "and offer to open a Google search with web_search_in_browser. ")

# idle time after which a new conversation starts (chat-app use needs long memory)
IDLE_RESET_SECONDS = 2 * 60 * 60

# Keep the API request small: drop the oldest turns once the history passes this size (characters of JSON).
# Long chats re-send everything every turn, so this caps the per-turn overhead (28 Nov speed work).
HISTORY_MAX_CHARS = 60000


MODEL_NAMES = {
    "gemini-3.8-flash": "Gemini 3.8 Flash API",
    "gemini-3.6-flash": "Gemini 3.6 Flash API",
    "gemini-3-flash-preview": "Gemini 3 Flash API",
    "gemini-3.5-flash-lite": "Gemini 3.5 Flash Lite API",
    "gemini-3.1-flash-lite": "Gemini 3.1 Flash Lite API",
    "gemini-3.8-flash-medium": "Gemini 3.8 Flash (Antigravity)",
    "gemini-3.8-flash-high": "Gemini 3.8 Flash High (Antigravity)",
    "gemini-3.8-flash-low": "Gemini 3.8 Flash Low (Antigravity)",
    "claude-opus-5-5": "Opus 5.5 (Claude API)",
    "claude-sonnet-5-5": "Sonnet 5.5 (Claude API)",
    "claude-haiku-5-5": "Haiku 5.5 (Claude API)",
    "claude-3-7-sonnet-latest": "Claude 3.7 Sonnet API",
    "claude-3-5-haiku-latest": "Claude 3.5 Haiku API",
    "claude-3-opus-latest": "Claude 3 Opus API",
}


def model_label(model_id: str) -> str:
    if not model_id:
        return ""
    if model_id.endswith("|+orbitools"):
        return f"{model_label(model_id[:-len('|+orbitools')])} + OrbiTools"
    if model_id.startswith("pro:"):     # Claude Pro brain (Claude Code on your subscription)
        inner = model_id[4:]
        if inner in ("default", "claude", ""):
            inner = "claude-opus-5-5"
        pro_names = {
            "claude-opus-5-5": "Opus 5.5 (Claude Code)",
            "claude-sonnet-5-5": "Sonnet 5.5 (Claude Code)",
            "claude-haiku-5-5": "Haiku 5.5 (Claude Code)",
        }
        return pro_names.get(inner, f"{inner} (Claude Code)")
    if model_id.startswith("ag:"):      # Antigravity brain (agy, your Google sign-in)
        inner = model_id[3:]
        ag_names = {
            "gemini-4-neon-xhigh": "Gemini 4 Neon XHigh (Antigravity)",
            "gemini-4-neon-high": "Gemini 4 Neon High (Antigravity)",
            "gemini-4-neon-medium": "Gemini 4 Neon (Antigravity)",
            "gemini-4-carbon-high": "Gemini 4 Carbon High (Antigravity)",
            "gemini-4-carbon-medium": "Gemini 4 Carbon (Antigravity)",
            "gemini-4-argon-medium": "Gemini 4 Argon (Antigravity)",
            "gemini-4-hydrogen-high": "Gemini 4 Hydrogen High (Antigravity)",
            "gemini-4-hydrogen-medium": "Gemini 4 Hydrogen (Antigravity)",
            "gemini-4-hydrogen-low": "Gemini 4 Hydrogen Low (Antigravity)",
            "claude-opus-5-5-high": "Claude Opus 5.5 High (Antigravity)",
            "claude-opus-5-5-medium": "Claude Opus 5.5 (Antigravity)",
            "claude-sonnet-5-5-high": "Claude Sonnet 5.5 High (Antigravity)",
            "claude-sonnet-5-5-medium": "Claude Sonnet 5.5 (Antigravity)",
            "gemini-3.8-flash-medium": "Gemini 3.8 Flash (Antigravity)",
            "gemini-3.8-flash-high": "Gemini 3.8 Flash High (Antigravity)",
            "gemini-3.8-flash-low": "Gemini 3.8 Flash Low (Antigravity)",
        }
        return ag_names.get(inner, f"{inner} (Antigravity)")
    if model_id.startswith("opencode:"): # OpenCode brain (opencode, free usage models)
        inner = model_id[9:]
        opc_names = {
            "opencode/deepseek-v4.1-flash-free": "DeepSeek V4.1 (OpenCode Free)",
            "opencode/nemotron-3.5-lightning-free": "Nemotron 3.5 (OpenCode Free)",
            "opencode/nemotron-3.5-super-vl-free": "Nemotron 3.5 Super (OpenCode Free)",
            "opencode/mimo-v2.6-flash-free": "Mimo V2.6 (OpenCode Free)",
            "opencode/hy4-flash-free": "HY4 Flash (OpenCode Free)",
            "opencode/big-pickle": "Big Pickle (OpenCode Free)",
        }
        return opc_names.get(inner, f"{inner} (OpenCode Free)")
    if model_id.startswith("openrouter:"):     # OpenRouter brain (free auto-router, routed model after an answer)
        from brain_openrouter import model_name
        return model_name(model_id[11:])
    if model_id == "openrouter":
        return "OpenRouter Auto Free"
    if model_id in ("claude", "api_claude"):
        return "Claude API"
    if model_id in ("gemini", "api_gemini"):
        return "Gemini API"
    return MODEL_NAMES.get(model_id, model_id)


MODEL_TOOLTIPS = {
    # Antigravity
    "ag:gemini-4-neon-xhigh": (
        "Hardest coding, deep architecture & complex problem solving (slowest, deepest).",
        "Vaikein koodaus, syvällinen arkkitehtuuri ja monimutkaiset ongelmat (syvin päättely).",
    ),
    "ag:gemini-4-neon-high": (
        "Complex coding, multi-file projects & tough debugging.",
        "Monimutkainen koodaus, laajat projektit ja vaikea virheenjäljitys.",
    ),
    "ag:gemini-4-neon-medium": (
        "Best all-round flagship for everyday coding and tasks.",
        "Paras yleismalli päivittäiseen koodaukseen ja tehtäviin.",
    ),
    "ag:gemini-4-carbon-high": (
        "Strong general coding & planning with deep thinking.",
        "Vahva koodaus ja suunnittelu syvällisellä päättelyllä.",
    ),
    "ag:gemini-4-carbon-medium": (
        "Balanced everyday coding, writing and PC tasks.",
        "Tasapainoinen malli päivittäiseen koodaukseen, kirjoittamiseen ja PC-tehtäviin.",
    ),
    "ag:gemini-4-argon-medium": (
        "Quick coding edits, scripts and fast answers.",
        "Nopeat koodimuokkaukset, skriptit ja nopeat vastaukset.",
    ),
    "ag:gemini-4-hydrogen-high": (
        "Free Gemini 4 with deeper thinking for harder coding tasks.",
        "Ilmainen Gemini 4 syvemmällä päättelyllä vaikeampaan koodaukseen.",
    ),
    "ag:gemini-4-hydrogen-medium": (
        "Free Gemini 4: everyday tasks, coding and PC tools.",
        "Ilmainen Gemini 4: arkitehtävät, koodaus ja PC-työkalut.",
    ),
    "ag:gemini-4-hydrogen-low": (
        "Free Gemini 4: fastest replies and simple commands.",
        "Ilmainen Gemini 4: nopeimmat vastaukset ja yksinkertaiset komennot.",
    ),
    "ag:claude-opus-5-5-high": (
        "Deepest Claude reasoning for complex architecture and tricky bugs.",
        "Syvällisin Claude-päättely vaikeaan koodaukseen ja bugien korjaukseen.",
    ),
    "ag:claude-opus-5-5-medium": (
        "Strong Claude coding and writing via Antigravity.",
        "Vahva Claude-koodaus ja kirjoittaminen Antigravityn kautta.",
    ),
    "ag:claude-sonnet-5-5-high": (
        "Fast, accurate coding and refactoring with extra thinking.",
        "Nopea ja tarkka koodaus lisäpäättelyllä.",
    ),
    "ag:claude-sonnet-5-5-medium": (
        "Fast everyday coding and project edits via Antigravity.",
        "Nopea päivittäinen koodaus ja projektimuokkaukset Antigravityn kautta.",
    ),
    "ag:gemini-3.8-flash-high": (
        "Fast model with deeper thinking for medium coding tasks.",
        "Nopea malli syvemmällä päättelyllä keskivaikeaan koodaukseen.",
    ),
    "ag:gemini-3.8-flash-medium": (
        "Quick everyday tasks, light coding and PC tools.",
        "Nopeat arkitehtävät, kevyt koodaus ja PC-työkalut.",
    ),
    "ag:gemini-3.8-flash-low": (
        "Fastest replies and simple commands, rarely busy.",
        "Nopeimmat vastaukset ja yksinkertaiset komennot, harvoin ruuhkainen.",
    ),
    # OpenCode Free
    "opencode:opencode/deepseek-v4.1-flash-free": (
        "Free coding & reasoning model (has a daily free limit).",
        "Ilmainen koodaus- ja päättelymalli (päivittäinen ilmaisraja).",
    ),
    "opencode:opencode/nemotron-3.5-lightning-free": (
        "Very fast free model for coding and everyday tasks.",
        "Erittäin nopea ilmainen malli koodaukseen ja arkitehtäviin.",
    ),
    "opencode:opencode/nemotron-3.5-super-vl-free": (
        "NVIDIA's flagship free Nemotron 3.5 Super model for coding and reasoning.",
        "NVIDIAn lippulaiva ilmainen Nemotron 3.5 Super -malli koodaukseen ja päättelyyn.",
    ),
    "opencode:opencode/mimo-v2.6-flash-free": (
        "Balanced free model for general coding and chat.",
        "Tasapainoinen ilmainen malli yleiseen koodaukseen ja keskusteluun.",
    ),
    "opencode:opencode/hy4-flash-free": (
        "Fast multilingual free model for chat and coding.",
        "Nopea monikielinen ilmainen malli keskusteluun ja koodaukseen.",
    ),
    "opencode:opencode/big-pickle": (
        "OpenCode's flagship free coding agent model.",
        "OpenCoden ilmainen lippulaiva-koodausmalli.",
    ),
    # Claude Pro (Claude Code)
    "pro:claude-opus-5-5": (
        "Smartest Claude for hard coding, big projects and deep reasoning.",
        "Älykkäin Claude vaikeaan koodaukseen, isoihin projekteihin ja päättelyyn.",
    ),
    "pro:claude-sonnet-5-5": (
        "Fast, reliable everyday coding and project work (saves Pro quota).",
        "Nopea ja luotettava päivittäiseen koodaukseen (säästää Pro-kiintiötä).",
    ),
    "pro:claude-haiku-5-5": (
        "Fastest Claude for quick edits, shell commands and simple tasks.",
        "Nopein Claude pieniin muokkauksiin, komentoihin ja helppoihin tehtäviin.",
    ),
    # API models
    "gemini": (
        "Fast chat & PC commands via Google API key (no shell/project editing).",
        "Nopea keskustelu ja PC-komennot Google API -avaimella (ei komentotulkkia).",
    ),
    "openrouter:openrouter/free": (
        "Free and fast: OpenRouter picks a free model for each answer. Chat & PC commands (no shell).",
        "Ilmainen ja nopea: OpenRouter valitsee ilmaisen mallin joka vastaukseen. Keskustelu ja PC-komennot (ei komentotulkkia).",
    ),
    "claude-opus-5-5": (
        "Smartest Claude API for tough questions & screen reading (highest credit cost).",
        "Älykkäin Claude API vaikeisiin kysymyksiin ja näytön lukemiseen (kallein).",
    ),
    "claude-sonnet-5-5": (
        "Balanced smarts and cost for chat & PC tools (~half the price of Opus).",
        "Hyvä tasapaino älykkyyden ja hinnan välillä (~puolet Opuksen hinnasta).",
    ),
    "claude-haiku-5-5": (
        "Fastest and cheapest Claude API for quick PC commands and light chat.",
        "Nopein ja halvin Claude API nopeisiin PC-komentoihin ja kevyeen jutteluun.",
    ),
}


def model_tooltip(model_id: str) -> str:
    """Short 'what this model is used for' tooltip for menus, Usage, and Settings."""
    pair = MODEL_TOOLTIPS.get(model_id)
    if not pair and model_id.startswith("antigravity:"):
        pair = MODEL_TOOLTIPS.get("ag:" + model_id.split(":", 1)[1])
    if not pair and model_id == "openrouter":
        pair = MODEL_TOOLTIPS.get("openrouter:openrouter/free")
    if not pair and model_id.startswith("claude_pro:"):
        pair = MODEL_TOOLTIPS.get("pro:" + model_id.split(":", 1)[1])
    if pair:
        return lang.t(pair[0], pair[1])
    return ""


def build_system(cfg: dict, model_id: str, web_search: bool = True, vision: bool = True) -> str:
    """System prompt shared by the Claude API and Claude Pro brains: no persona, plain answers."""
    inner = model_id[3:] if model_id.startswith("ag:") else model_id
    maker = "Google" if inner.startswith("gemini") else "Anthropic"
    if model_id.startswith("opencode:"):    # free OpenCode models: not Anthropic's
        low = model_id.lower()
        maker = next((m for k, m in (("nemotron", "NVIDIA"), ("deepseek", "DeepSeek"), ("mimo", "Xiaomi"),
                                     ("glm", "Zhipu AI")) if k in low), "its maker")
    if model_id.startswith("openrouter:"):  # OpenRouter's free router picks the model per answer: maker unknown
        maker = "its maker (a free model picked by OpenRouter)"
    return SYSTEM.format(model=model_label(model_id), maker=maker, web=WEB_YES if web_search else WEB_NO,
                         vision=VISION_YES if vision else VISION_NO,
                         language=FINNISH if lang.is_fi(cfg) else ENGLISH,
                         memory=skills.recall())


def tag(text: str, spoken: bool) -> str:
    return ("[spoken] " if spoken else "[typed] ") + text


class SmartBrain:
    provider = "claude"

    def __init__(self, cfg: dict):
        self.cfg = cfg
        import anthropic
        import core
        self.client = anthropic.Anthropic(api_key=core.api_key("claude"))  # key from Windows Credential Manager
        self.messages: list = []
        self.last_used = time.time()
        self.on_tool = None   # optional callback(tool_name), used by the window to show activity
        self.on_usage = None  # optional callback after each request's cost is recorded
        self.last_model = None   # model id that actually answered (server-side fallback can change it)
        self.tools = skills.tool_definitions() + [
            {"type": "web_search_20260209", "name": "web_search", "max_uses": 3},
        ]

    def reset(self):
        self.messages = []

    def _trim_history(self) -> None:
        """Keep the per-turn request small: drop the oldest turns after the history grows past the budget.
        Always keeps the newest messages and starts the list with a user message (API requirement)."""
        limit = int(self.cfg.get("history_max_chars", HISTORY_MAX_CHARS) or HISTORY_MAX_CHARS)

        def size(m: dict) -> int:
            return len(json.dumps(m, default=str))

        total = sum(size(m) for m in self.messages)
        while total > limit and len(self.messages) > 4:
            total -= size(self.messages.pop(0))
        while self.messages and self.messages[0].get("role") != "user":
            total -= size(self.messages.pop(0))

    def respond(self, text: str, spoken: bool = True) -> str:
        if time.time() - self.last_used > IDLE_RESET_SECONDS:
            self.reset()
        self.last_used = time.time()
        self._trim_history()

        start_len = len(self.messages)
        self.messages.append({"role": "user", "content": tag(text, spoken)})
        effort = self.cfg.get("claude_effort", "low") if spoken else self.cfg.get("claude_effort_typed", "medium")
        try:
            for _ in range(10):  # at most 10 tool rounds per request
                model = self.cfg.get("claude_model", "claude-opus-5-5")
                response = self.client.beta.messages.create(
                    model=model,
                    max_tokens=16000,
                    system=build_system(self.cfg, model),
                    tools=self.tools,
                    messages=self.messages,
                    output_config={"effort": effort},
                    cache_control={"type": "ephemeral"},   # re-sent history is ~20x cheaper
                    betas=["server-side-fallback-2026-07-01"],
                    fallbacks="default",
                )
                try:
                    usage.record(response)
                    if self.on_usage:
                        self.on_usage()
                except Exception as e:
                    print(f"  (usage tracking failed: {e})")
                self.last_model = getattr(response, "model", None) or model
                # keep the full content (incl. thinking blocks) for the next turn
                self.messages.append({"role": "assistant", "content": response.content})

                if response.stop_reason == "pause_turn":
                    continue
                if response.stop_reason == "refusal":
                    return lang.t("(Claude declined to answer this.)", "(Claude kieltäytyi vastaamasta tähän.)")
                if response.stop_reason != "tool_use":
                    break

                results = []
                for block in response.content:
                    if block.type == "tool_use":
                        print(f"  [doing] {block.name} {block.input}")
                        if self.on_tool:
                            self.on_tool(block.name)
                        results.append({"type": "tool_result", "tool_use_id": block.id,
                                        "content": skills.run_tool(block.name, block.input)})
                self.messages.append({"role": "user", "content": results})

            reply = "\n\n".join(b.text.strip() for b in response.content if b.type == "text" and b.text.strip())
            return reply or lang.t("(no text in the answer)", "(vastauksessa ei tekstiä)")
        except Exception:
            # undo this half-finished exchange so the history stays valid
            del self.messages[start_len:]
            raise
