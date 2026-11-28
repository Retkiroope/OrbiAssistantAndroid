"""Orbi's PC tools as a tiny MCP server, for the Claude Pro brain (brain_claude_pro.py).

Claude Code connects to it over HTTP on 127.0.0.1 only, with a random password per start, so every tool
runs inside the Orbi process itself: the yes/no dialog (shut down...), timers and spoken notes all work
exactly like with the API brains. No extra Python packages needed.
"""
import json
import secrets
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import skills

PROTOCOL = "2025-06-18"
SERVER_NAME = "orbi"          # Claude Code calls the tools mcp__orbi__<name>

on_tool = None                  # optional callback(tool_name), set by the brain
EXTRA: dict = {}                # extra tools from the brain: name -> (function, description, input schema)
_server = None
_token = ""
_lock = threading.Lock()


def _tools() -> list:
    return [{"name": n, "description": d, "inputSchema": s} for n, (_, d, s) in {**skills.TOOLS, **EXTRA}.items()]


def _content(result) -> list:
    """skills.run_tool result (text, or Anthropic-style blocks with an image) -> MCP content."""
    if not isinstance(result, list):
        return [{"type": "text", "text": str(result)}]
    out = []
    for b in result:
        if b.get("type") == "image":
            src = b["source"]
            out.append({"type": "image", "data": src["data"], "mimeType": src["media_type"]})
        else:
            out.append({"type": "text", "text": str(b.get("text", ""))})
    return out


def handle(msg: dict):
    """One JSON-RPC message -> response dict (None for notifications)."""
    if "id" not in msg:
        return None
    method, params, mid = msg.get("method"), msg.get("params") or {}, msg["id"]
    if method == "initialize":
        result = {"protocolVersion": params.get("protocolVersion") or PROTOCOL,
                  "capabilities": {"tools": {"listChanged": False}},
                  "serverInfo": {"name": SERVER_NAME, "version": "1.0"}}
    elif method == "ping":
        result = {}
    elif method == "tools/list":
        result = {"tools": _tools()}
    elif method == "tools/call":
        name, args = params.get("name", ""), params.get("arguments") or {}
        if name in EXTRA:
            print(f"  [pro doing] {name} {args}")
            try:
                res = str(EXTRA[name][0](**args))
            except Exception as e:
                res = f"Error running {name}: {e}"
            return {"jsonrpc": "2.0", "id": mid, "result": {"content": [{"type": "text", "text": res}],
                                                            "isError": res.startswith("Error running")}}
        if name not in skills.TOOLS:
            return {"jsonrpc": "2.0", "id": mid, "error": {"code": -32602, "message": f"Unknown tool {name}"}}
        print(f"  [pro doing] {name} {args}")
        if on_tool:
            try:
                on_tool(name)
            except Exception:
                pass
        res = skills.run_tool(name, args)
        result = {"content": _content(res),
                  "isError": isinstance(res, str) and res.startswith(f"Error running {name}")}
    else:
        return {"jsonrpc": "2.0", "id": mid, "error": {"code": -32601, "message": f"Method not found: {method}"}}
    return {"jsonrpc": "2.0", "id": mid, "result": result}


class _Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):      # keep the console quiet
        pass

    def _send(self, code: int, body: bytes = b"", ctype: str = "application/json"):
        self.send_response(code)
        if body:
            self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)

    def _authorized(self) -> bool:
        return secrets.compare_digest(self.headers.get("Authorization", ""), f"Bearer {_token}")

    def do_POST(self):
        if self.path.rstrip("/") != "/mcp" or not self._authorized():
            return self._send(401 if self.path.rstrip("/") == "/mcp" else 404)
        try:
            data = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0) or 0)) or b"null")
        except Exception:
            return self._send(400, json.dumps({"jsonrpc": "2.0", "id": None,
                                               "error": {"code": -32700, "message": "Parse error"}}).encode())
        batch = isinstance(data, list)
        replies = [r for r in (handle(m) for m in (data if batch else [data]) if isinstance(m, dict)) if r]
        if not replies:
            return self._send(202)
        self._send(200, json.dumps(replies if batch else replies[0]).encode("utf-8"))

    def do_GET(self):               # no server-to-client stream needed
        self._send(405)

    def do_DELETE(self):
        self._send(200)


def start(always_load: bool = True) -> dict:
    """Start once (port picked by Windows) and return Claude Code's --mcp-config contents.

    always_load=True marks Orbi's server as "alwaysLoad" (Claude Code docs, MCP tool search): its tools are
    loaded upfront instead of being deferred behind a ToolSearch step, so every PC command saves a whole
    round-trip. Costs the tool schemas (~11 KB) in every request; turn it off with cfg mcp_always_load=false.
    The Antigravity and OpenCode configs build their own entry, so they never see this key."""
    global _server, _token
    with _lock:
        if _server is None:
            _token = secrets.token_urlsafe(24)
            _server = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
            _server.daemon_threads = True
            threading.Thread(target=_server.serve_forever, daemon=True, name="orbi-mcp").start()
        port = _server.server_address[1]
    entry = {"type": "http", "url": f"http://127.0.0.1:{port}/mcp",
             "headers": {"Authorization": f"Bearer {_token}"}}
    if always_load:
        entry["alwaysLoad"] = True
    return {"mcpServers": {SERVER_NAME: entry}}
