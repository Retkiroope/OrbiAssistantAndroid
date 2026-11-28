"""OpenRouter brain: OpenRouter's free auto-router ("openrouter/free"), with the same PC tools and project file
tools as the Gemini API brain (user, 28 Nov: "it works every time on my phone and it's fast").

The router picks a free model at random for each request, only from the free models that support what the
request needs (tool calling, images). Uses OpenRouter's OpenAI-style REST API directly (no extra package).
The key is kept in Windows Credential Manager ("Orbi/OPENROUTER_API_KEY"), like the Claude and Gemini keys.
Free: no cost, but free models have lower rate limits. No shell, so its project changes are UNTESTED.
Picked by hand in the AI menu (never switched to by itself, never a backup).
"""
import json
import time
import urllib.error
import urllib.request

import file_tools
import lang
import skills
from brain_gemini import GeminiBrain, _project_tools, project_prompt as _gemini_project_prompt
from brain_smart import IDLE_RESET_SECONDS, build_system, tag

API = "https://openrouter.ai/api/v1/chat/completions"
KEY_URL = "https://openrouter.ai/api/v1/key"
DEFAULT_MODEL = "openrouter/free"     # OpenRouter's Free Models Router (openrouter.ai/openrouter/free, Nov 2026)
# OpenRouter models. id, name, description
MODELS = [("openrouter/free", "OpenRouter Auto Free",
           "OpenRouter picks a free model for each request (only ones that can use Orbi's tools). Free, fast.")]
HEADERS = {"HTTP-Referer": "https://orbiassistant.app", "X-Title": "Orbi"}   # app name on OpenRouter's side
TIMEOUT = 90
MAX_ROUNDS = 10


class OpenRouterError(RuntimeError):
    pass


def tool_declarations() -> list:
    """Orbi's tools in the OpenAI 'tools' format."""
    out = []
    for name, (_, desc, schema) in {**skills.TOOLS, **_project_tools()}.items():
        params = schema if schema.get("properties") else {"type": "object", "properties": {}}
        out.append({"type": "function", "function": {"name": name, "description": desc, "parameters": params}})
    return out


def result_messages(call_id: str, result) -> list:
    """skills.run_tool result -> a 'tool' message (+ a user message with the screenshot: tool messages are text only)."""
    if not isinstance(result, list):
        return [{"role": "tool", "tool_call_id": call_id, "content": str(result)}]
    text = " ".join(str(b.get("text", "")) for b in result if b.get("type") == "text") or "done"
    out = [{"role": "tool", "tool_call_id": call_id, "content": text}]
    images = [b["source"] for b in result if b.get("type") == "image"]
    if images:
        out.append({"role": "user", "content": [{"type": "text", "text": "(screenshot from the tool above)"}] +
                    [{"type": "image_url", "image_url": {"url": f"data:{s['media_type']};base64,{s['data']}"}}
                     for s in images]})
    return out


def project_prompt(cfg: dict, folders: list) -> str:
    return _gemini_project_prompt(cfg, folders).replace("Gemini (via Orbi)", "OpenRouter (via Orbi)")


def _args(raw) -> dict:
    if isinstance(raw, dict):
        return raw
    try:
        val = json.loads(raw or "{}")
        return val if isinstance(val, dict) else {}
    except ValueError:
        return {}


class OpenRouterBrain(GeminiBrain):
    """Reuses the Gemini brain's file tools, claim_app and HANDOFF auto-log; only the API talk differs."""
    provider = "openrouter"

    def __init__(self, cfg: dict):
        self.cfg = cfg
        import core
        self.key = core.api_key("openrouter")
        self.messages: list = []        # plain {"role", "content"} turns (shared with reopened chats)
        self.contents: list = []        # OpenRouter's own history (keeps tool calls); load_chat clears it
        self.last_used = time.time()
        self.on_tool = None
        self.on_usage = None
        self.on_text = None
        self.last_model = None

    @property
    def model(self) -> str:
        m = self.cfg.get("openrouter_model")
        return m if m in dict((x[0], 1) for x in MODELS) else DEFAULT_MODEL

    def _seed(self) -> None:
        """A reopened old chat (plain messages) becomes OpenRouter history once."""
        if self.contents or not self.messages:
            return
        for m in self.messages:
            content = m.get("content")
            if not isinstance(content, str):
                content = " ".join(b.get("text", "") for b in content if isinstance(b, dict))
            if content:
                self.contents.append({"role": "assistant" if m.get("role") == "assistant" else "user",
                                      "content": content})

    def _post(self, body: dict) -> dict:
        req = urllib.request.Request(API, data=json.dumps(body).encode("utf-8"), method="POST",
                                     headers={"Content-Type": "application/json",
                                              "Authorization": f"Bearer {self.key}", **HEADERS})
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
                data = json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            try:
                msg = json.loads(e.read().decode("utf-8")).get("error", {}).get("message", "")
            except Exception:
                msg = ""
            if e.code == 429:
                raise OpenRouterError(f"OpenRouter 429 rate limit: free models are busy or your free daily "
                                      f"limit is used up ({msg or 'too many requests'})") from None
            raise OpenRouterError(f"OpenRouter {e.code}: {msg or e.reason}") from None
        if isinstance(data.get("error"), dict):        # an error can also come back with HTTP 200
            err = data["error"]
            raise OpenRouterError(f"OpenRouter {err.get('code', '')}: {err.get('message', 'error')}".strip())
        if self.on_usage:
            try:
                self.on_usage()
            except Exception:
                pass
        return data

    def respond(self, text: str, spoken: bool = True) -> str:
        if time.time() - self.last_used > IDLE_RESET_SECONDS:
            self.reset()
        self.last_used = time.time()
        self._seed()
        start = len(self.contents)
        self.contents.append({"role": "user", "content": tag(text, spoken)})
        from brain_claude_pro import project_folders
        folders = project_folders(self.cfg)
        self.files = file_tools.Files(folders, self.cfg.get("file_tools_skip"))
        system = (build_system(self.cfg, "openrouter:" + self.model, web_search=False, vision=True)
                  + project_prompt(self.cfg, folders))
        reply = ""
        try:
            for _ in range(MAX_ROUNDS):
                data = self._post({"model": self.model,
                                   "messages": [{"role": "system", "content": system}] + self.contents,
                                   "tools": tool_declarations()})
                self.last_model = "openrouter:" + (data.get("model") or self.model)
                choices = data.get("choices") or []
                if not choices:
                    raise OpenRouterError("OpenRouter gave no answer")
                msg = choices[0].get("message") or {}
                calls = [c for c in (msg.get("tool_calls") or []) if c.get("function")]
                keep = {"role": "assistant", "content": msg.get("content") or ""}
                if calls:
                    keep["tool_calls"] = calls
                self.contents.append(keep)
                if not calls:
                    reply = (msg.get("content") or "").strip()
                    break
                for call in calls:
                    name, args = call["function"].get("name", ""), _args(call["function"].get("arguments"))
                    print(f"  [openrouter doing] {name} {args}")
                    if self.on_tool:
                        self.on_tool(name)
                    self.contents += result_messages(call.get("id", ""), self._run_tool(name, args))
            self.messages += [{"role": "user", "content": tag(text, spoken)},
                              {"role": "assistant", "content": reply}]
            return reply or lang.t("(no text in the answer)", "(vastauksessa ei tekstiä)")
        except Exception:
            del self.contents[start:]           # keep the history valid after a failed request
            raise
        finally:
            self._after_answer(folders, text, reply)


def model_name(model_id: str) -> str:
    """'openrouter/free' -> 'OpenRouter Auto Free'; a routed model 'vendor/name:free' -> 'name (OpenRouter Free)'."""
    names = {m[0]: m[1] for m in MODELS}
    if model_id in names:
        return names[model_id]
    short = model_id.split("/", 1)[-1]
    if short.endswith(":free"):
        short = short[:-5]
    return f"{short} (OpenRouter Free)"


def check(key: str, model: str = DEFAULT_MODEL) -> tuple:
    """Free check (no tokens): is the key valid? Returns (ok, text)."""
    req = urllib.request.Request(KEY_URL, headers={"Authorization": f"Bearer {key}", **HEADERS})
    try:
        with urllib.request.urlopen(req, timeout=20):
            return True, lang.t("OpenRouter: key OK", "OpenRouter: avain OK")
    except urllib.error.HTTPError as e:
        if e.code in (401, 403):
            return False, lang.t("OpenRouter's API key was rejected", "OpenRouter-avain hylättiin")
        return False, lang.t(f"OpenRouter: check failed ({e.code})", f"OpenRouter: tarkistus epäonnistui ({e.code})")
    except Exception:
        return False, lang.t("OpenRouter can't be reached", "OpenRouter-palveluun ei saada yhteyttä")
