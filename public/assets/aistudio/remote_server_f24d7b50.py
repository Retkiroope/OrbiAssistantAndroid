"""Orbi Remote (Beta) — personal dev only (gated by `not edition.SIMPLE`).
Lightweight LAN HTTP server so you can send commands, view chat + Live Steps, and switch models
from your Android phone's browser (or Tailscale).
"""
from __future__ import annotations

import hmac
import json
import secrets
import socket
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Callable
from urllib.parse import parse_qs, urlparse

DEFAULT_PORT = 8765


def local_ip() -> str:
    """Return this PC's LAN IPv4 address (no packets sent)."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("8.8.8.8", 80))
        return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"
    finally:
        s.close()


def ensure_pin(cfg: dict) -> str:
    pin = str(cfg.get("remote_pin") or "").strip()
    if len(pin) < 4:
        pin = f"{secrets.randbelow(900000) + 100000}"
        cfg["remote_pin"] = pin
    return pin


def new_pin(cfg: dict) -> str:
    pin = f"{secrets.randbelow(900000) + 100000}"
    cfg["remote_pin"] = pin
    return pin


_HTML = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<meta name="theme-color" content="#121316">
<title>Orbi Remote (Beta)</title>
<style>
  :root { --bg:#121316; --card:#1c1d21; --hi:#24262b; --bd:#2b2d33; --txt:#f1f3f5; --mut:#9aa0aa; --lime:#b6ff00; --amber:#ffb020; --red:#ff5252; }
  * { box-sizing:border-box; font-family: system-ui, -apple-system, Segoe UI, sans-serif; }
  body { margin:0; background:var(--bg); color:var(--txt); display:flex; flex-direction:column; height:100dvh; }
  header { display:flex; align-items:center; gap:8px; padding:10px 14px; background:var(--card); border-bottom:1px solid var(--bd); }
  .dot { width:10px; height:10px; border-radius:50%; background:var(--lime); flex:none; }
  .dot.busy { background:var(--amber); }
  .title { font-weight:700; font-size:14px; letter-spacing:.8px; }
  .beta { font-size:10px; font-weight:700; color:var(--lime); border:1px solid rgba(182,255,0,.35); padding:2px 6px; border-radius:99px; }
  .status { margin-left:auto; font-size:12px; color:var(--mut); }
  .bar { display:flex; gap:6px; padding:8px 12px; overflow-x:auto; border-bottom:1px solid var(--bd); background:#16171b; }
  .chip { background:var(--card); color:var(--txt); border:1px solid var(--bd); border-radius:99px; padding:5px 11px; font-size:12px; white-space:nowrap; cursor:pointer; }
  .chip:active { background:var(--hi); }
  .steps { padding:8px 12px; background:#18191d; border-bottom:1px solid var(--bd); font-size:12px; max-height:130px; overflow-y:auto; display:none; }
  .steps.show { display:block; }
  .step { display:flex; gap:8px; padding:3px 0; color:var(--txt); }
  .chat { flex:1; overflow-y:auto; padding:12px; display:flex; flex-direction:column; gap:10px; }
  .msg { max-width:88%; padding:10px 13px; border-radius:14px; font-size:14px; line-height:1.45; white-space:pre-wrap; word-break:break-word; }
  .msg.user { align-self:flex-end; background:#22262d; border:1px solid #2c313a; border-bottom-right-radius:4px; }
  .msg.jarvis { align-self:flex-start; background:var(--card); border:1px solid var(--bd); border-left:3px solid var(--lime); }
  .msg.note { align-self:center; font-size:11px; color:var(--mut); background:rgba(255,255,255,.04); padding:4px 10px; border-radius:99px; }
  .msg.warn { align-self:stretch; max-width:100%; background:#241c0d; border:1px solid #5c4518; color:var(--amber); }
  .who { font-size:10px; color:var(--amber); font-weight:700; margin-bottom:3px; }
  footer { display:flex; gap:8px; padding:10px 12px; background:var(--card); border-top:1px solid var(--bd); }
  input, select { background:var(--bg); color:var(--txt); border:1px solid var(--bd); border-radius:12px; padding:10px 12px; font-size:14px; }
  #cmd { flex:1; min-width:0; }
  button.primary { background:var(--lime); color:#0b0c0e; border:none; border-radius:12px; padding:0 16px; font-weight:700; font-size:14px; cursor:pointer; }
  button.stop { background:#2a1518; color:var(--red); border:1px solid var(--red); border-radius:12px; padding:0 12px; font-weight:700; display:none; }
  #pinGate { position:fixed; inset:0; background:rgba(12,13,16,.96); display:flex; align-items:center; justify-content:center; padding:24px; }
  .gateCard { background:var(--card); border:1px solid var(--bd); border-radius:16px; padding:20px; width:100%; max-width:340px; display:flex; flex-direction:column; gap:12px; }
</style>
</head>
<body>
<header>
  <span class="dot" id="dot"></span>
  <span class="title">ORBI</span>
  <span class="beta">REMOTE BETA</span>
  <span class="status" id="status">Connecting...</span>
</header>
<div class="bar">
  <button class="chip" onclick="toggleSteps()">Steps (<span id="sc">0</span>)</button>
  <button class="chip" onclick="sendQuick('status')">PC Status</button>
  <button class="chip" onclick="sendQuick('play pause')">Play/Pause</button>
  <button class="chip" onclick="sendQuick('mute')">Mute</button>
  <button class="chip" onclick="newChat()">New Chat</button>
  <button class="chip" onclick="resetPin()">PIN</button>
</div>
<div class="steps" id="steps"></div>
<div class="chat" id="chat"></div>
<footer>
  <input id="cmd" placeholder="Message Orbi..." autocomplete="off">
  <button class="chip" id="micBtn" onclick="dictate()" title="Voice">Mic</button>
  <button class="stop" id="stopBtn" onclick="stopRun()">Stop</button>
  <button class="primary" onclick="send()">Send</button>
</footer>
<div id="pinGate" style="display:none">
  <div class="gateCard">
    <div style="font-weight:700;font-size:16px">Orbi Remote (Beta)</div>
    <div style="font-size:12px;color:var(--mut)">Enter the 6-digit pairing PIN shown in Orbi Settings &rarr; Remote (Beta).</div>
    <input id="pinIn" type="password" inputmode="numeric" placeholder="Pairing PIN">
    <div id="pinErr" style="color:var(--red);font-size:12px;display:none">Wrong PIN</div>
    <button class="primary" style="padding:10px" onclick="savePin()">Connect</button>
  </div>
</div>
<script>
let pin = localStorage.getItem('orbi_pin') || '';
let showSteps = false, lastLen = -1;
const $ = id => document.getElementById(id);

function api(path, body) {
  return fetch(path, {
    method: body ? 'POST' : 'GET',
    headers: { 'Content-Type': 'application/json', 'X-Orbi-Pin': pin },
    body: body ? JSON.stringify(body) : undefined
  });
}

function savePin() {
  pin = $('pinIn').value.trim();
  localStorage.setItem('orbi_pin', pin);
  $('pinErr').style.display = 'none';
  poll();
}

function resetPin() {
  localStorage.removeItem('orbi_pin');
  pin = '';
  $('pinGate').style.display = 'flex';
}

function toggleSteps() {
  showSteps = !showSteps;
  $('steps').classList.toggle('show', showSteps);
}

async function poll() {
  if (!pin) { $('pinGate').style.display = 'flex'; return; }
  try {
    const r = await api('/api/state');
    if (r.status === 401) {
      $('pinGate').style.display = 'flex';
      $('pinErr').style.display = 'block';
      return;
    }
    $('pinGate').style.display = 'none';
    const d = await r.json();
    $('dot').className = 'dot' + (d.busy ? ' busy' : '');
    $('status').textContent = (d.busy ? 'Working' : 'Ready') + ' · ' + (d.model_label || '');
    $('stopBtn').style.display = d.busy ? 'inline-block' : 'none';
    $('sc').textContent = (d.steps || []).length;
    $('steps').innerHTML = (d.steps || []).map(s =>
      `<div class="step"><span>${s.status === 'done' ? '✓' : s.status === 'error' ? '✕' : '●'}</span><span>${esc(s.desc)}</span></div>`
    ).join('');
    if (d.messages && d.messages.length !== lastLen) {
      lastLen = d.messages.length;
      const box = $('chat');
      box.innerHTML = d.messages.map(m => {
        const cls = m.role === 'user' ? 'user' : m.role === 'warn' ? 'warn' : m.role === 'jarvis' ? 'jarvis' : 'note';
        const who = m.model ? `<div class="who">${esc(m.model)}</div>` : '';
        return `<div class="msg ${cls}">${who}${esc(m.text)}</div>`;
      }).join('');
      box.scrollTop = box.scrollHeight;
    }
  } catch (e) {
    $('status').textContent = 'Offline';
  }
}

function esc(s) {
  return String(s || '').replace(/[&<>]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;'}[c]));
}

async function send() {
  const txt = $('cmd').value.trim();
  if (!txt) return;
  $('cmd').value = '';
  await api('/api/send', { text: txt });
  poll();
}

function sendQuick(t) { api('/api/send', { text: t }).then(poll); }
function stopRun() { api('/api/stop', {}).then(poll); }
function newChat() { api('/api/new_chat', {}).then(poll); }

function dictate() {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
  if (!SR) { alert('Speech recognition not supported in this browser.'); return; }
  const rec = new SR();
  rec.lang = 'en-US';
  $('micBtn').textContent = '...';
  rec.onresult = e => { $('cmd').value = e.results[0][0].transcript; send(); };
  rec.onend = () => { $('micBtn').textContent = 'Mic'; };
  rec.start();
}

$('cmd').addEventListener('keydown', e => { if (e.key === 'Enter') send(); });
poll();
setInterval(poll, 1200);
</script>
</body>
</html>
"""


class RemoteServer:
    """Thread-safe LAN HTTP server for Orbi Remote (Beta)."""

    def __init__(self, get_state: Callable[[], dict], on_send: Callable[[str], None],
                 on_stop: Callable[[], None], on_new_chat: Callable[[], None],
                 pin_fn: Callable[[], str], port: int = DEFAULT_PORT):
        self.get_state = get_state
        self.on_send = on_send
        self.on_stop = on_stop
        self.on_new_chat = on_new_chat
        self.pin_fn = pin_fn
        self.port = int(port)
        self._httpd: ThreadingHTTPServer | None = None
        self._thread: threading.Thread | None = None

    @property
    def running(self) -> bool:
        return self._httpd is not None

    def url(self) -> str:
        actual = self._httpd.server_address[1] if self._httpd else self.port
        return f"http://{local_ip()}:{actual}"

    def start(self) -> str:
        if self._httpd is not None:
            return self.url()
        srv = self

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, fmt, *args):
                pass

            def _authed(self) -> bool:
                expected = srv.pin_fn()
                got = self.headers.get("X-Orbi-Pin", "")
                if not got:
                    qs = parse_qs(urlparse(self.path).query)
                    got = (qs.get("pin") or [""])[0]
                return bool(expected) and hmac.compare_digest(got, expected)

            def _send_json(self, code: int, data: dict):
                raw = json.dumps(data, ensure_ascii=False).encode("utf-8")
                self.send_response(code)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw)

            def do_GET(self):
                path = urlparse(self.path).path
                if path == "/":
                    raw = _HTML.encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "text/html; charset=utf-8")
                    self.send_header("Content-Length", str(len(raw)))
                    self.end_headers()
                    self.wfile.write(raw)
                    return
                if not self._authed():
                    self._send_json(401, {"error": "unauthorized"})
                    return
                if path == "/api/state":
                    try:
                        self._send_json(200, srv.get_state())
                    except Exception as e:
                        self._send_json(500, {"error": str(e)})
                    return
                self._send_json(404, {"error": "not_found"})

            def do_POST(self):
                if not self._authed():
                    self._send_json(401, {"error": "unauthorized"})
                    return
                path = urlparse(self.path).path
                length = int(self.headers.get("Content-Length") or 0)
                raw = self.rfile.read(min(length, 65536)) if length > 0 else b"{}"
                try:
                    body = json.loads(raw.decode("utf-8")) if raw else {}
                except Exception:
                    body = {}
                if path == "/api/send":
                    txt = str(body.get("text") or "").strip()
                    if not txt:
                        self._send_json(400, {"error": "empty"})
                        return
                    srv.on_send(txt)
                    self._send_json(200, {"ok": True})
                    return
                if path == "/api/stop":
                    srv.on_stop()
                    self._send_json(200, {"ok": True})
                    return
                if path == "/api/new_chat":
                    srv.on_new_chat()
                    self._send_json(200, {"ok": True})
                    return
                self._send_json(404, {"error": "not_found"})

        self._httpd = ThreadingHTTPServer(("0.0.0.0", self.port), Handler)
        self._thread = threading.Thread(target=self._httpd.serve_forever, daemon=True)
        self._thread.start()
        return self.url()

    def stop(self):
        if self._httpd is not None:
            try:
                self._httpd.shutdown()
                self._httpd.server_close()
            except Exception:
                pass
            self._httpd = None
            self._thread = None
