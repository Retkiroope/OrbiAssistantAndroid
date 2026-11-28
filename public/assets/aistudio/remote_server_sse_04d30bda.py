"""remote_server_sse.py — Drop-in SSE event broadcaster & new Android companion endpoints.
Replaces 1.2s polling in remote_server.py with instant push events.
"""
from __future__ import annotations

import json
import queue
import threading
from typing import Any


class RemoteEventBus:
    """Thread-safe Server-Sent Events hub for connected Android / LAN clients."""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._clients: list[queue.Queue[str]] = []

    def subscribe(self) -> queue.Queue[str]:
        q: queue.Queue[str] = queue.Queue(maxsize=64)
        with self._lock:
            self._clients.append(q)
        return q

    def unsubscribe(self, q: queue.Queue[str]) -> None:
        with self._lock:
            if q in self._clients:
                self._clients.remove(q)

    def publish(self, event_type: str, payload: dict[str, Any]) -> None:
        frame = f"event: {event_type}\ndata: {json.dumps(payload, ensure_ascii=False)}\n\n"
        with self._lock:
            for q in list(self._clients):
                try:
                    q.put_nowait(frame)
                except queue.Full:
                    pass


def stream_sse_handler(handler, bus: RemoteEventBus) -> None:
    """Call inside BaseHTTPRequestHandler.do_GET when path == '/api/events'."""
    handler.send_response(200)
    handler.send_header("Content-Type", "text/event-stream; charset=utf-8")
    handler.send_header("Cache-Control", "no-cache")
    handler.send_header("Connection", "keep-alive")
    handler.end_headers()

    q = bus.subscribe()
    try:
        handler.wfile.write(b": connected\n\n")
        handler.wfile.flush()
        while True:
            try:
                frame = q.get(timeout=15.0)
                handler.wfile.write(frame.encode("utf-8"))
                handler.wfile.flush()
            except queue.Empty:
                handler.wfile.write(b": heartbeat\n\n")
                handler.wfile.flush()
    except (BrokenPipeError, ConnectionResetError, OSError):
        pass
    finally:
        bus.unsubscribe(q)
