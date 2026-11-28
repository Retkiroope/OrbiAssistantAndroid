"""IKEA TRÅDFRI gateway control for Orbi (via pure-JS node-tradfri-client helper in orbi/tradfri/).
Stores the pre-shared key (PSK) in Windows Credential Manager (keystore.py); only IP + identity live in config.json.
"""
import json
import os
import shutil
import subprocess
from pathlib import Path

import keystore
from lang import t

HERE = Path(__file__).parent
CLI = HERE / "tradfri" / "tradfri_cli.js"
NO_WINDOW = 0x08000000 if os.name == "nt" else 0
PSK_KEY = "TRADFRI_PSK"


def _run_cli(args: list[str], timeout: int = 15) -> dict:
    node = shutil.which("node")
    if not node:
        return {"ok": False, "error": t("Node.js is not installed.", "Node.js ei ole asennettu.")}
    if not CLI.exists():
        return {"ok": False, "error": t("TRÅDFRI helper script is missing.", "TRÅDFRI-apuskripti puuttuu.")}
    try:
        p = subprocess.run(
            [node, str(CLI), *args],
            cwd=str(CLI.parent),
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="replace",
            creationflags=NO_WINDOW,
            timeout=timeout,
        )
    except subprocess.TimeoutExpired:
        return {"ok": False, "error": t("Timed out waiting for the IKEA TRÅDFRI gateway.",
                                       "Yhteys IKEA TRÅDFRI -reitittimeen aikakatkaistiin.")}
    except Exception as e:
        return {"ok": False, "error": str(e)}

    raw = (p.stdout or "").strip().splitlines()
    for line in reversed(raw):
        try:
            return json.loads(line)
        except ValueError:
            continue
    err = (p.stderr or "").strip()[:200]
    return {"ok": False, "error": err or f"TRÅDFRI helper exited with code {p.returncode}"}


def is_paired(cfg: dict | None = None) -> bool:
    cfg = cfg or {}
    if not cfg.get("tradfri_ip") or not cfg.get("tradfri_identity"):
        return False
    try:
        return bool(keystore.load(PSK_KEY))
    except Exception:
        return False


def discover() -> tuple[bool, str]:
    res = _run_cli(["discover"], timeout=10)
    if res.get("ok") and res.get("host"):
        return True, str(res["host"])
    return False, str(res.get("error") or t("No IKEA TRÅDFRI gateway found on this Wi-Fi.",
                                            "IKEA TRÅDFRI -keskusta ei löytynyt tästä verkosta."))


def pair(ip: str, security_code: str, cfg: dict) -> tuple[bool, str]:
    ip = ip.strip()
    code = security_code.strip()
    if not ip or not code:
        return False, t("Enter both the gateway IP and the security code from the bottom of the hub.",
                        "Syötä sekä keskuksen IP-osoite että pohjassa oleva turvakoodi.")
    res = _run_cli(["pair", ip, code], timeout=15)
    if not res.get("ok"):
        return False, str(res.get("error") or "Pairing failed.")
    cfg["tradfri_ip"] = ip
    cfg["tradfri_identity"] = res["identity"]
    keystore.save(PSK_KEY, res["psk"])
    return True, t(f"Connected to IKEA TRÅDFRI gateway ({ip})!", f"Yhdistetty IKEA TRÅDFRI -keskukseen ({ip})!")


def _creds(cfg: dict) -> tuple[str, str, str] | None:
    ip = (cfg or {}).get("tradfri_ip", "").strip()
    ident = (cfg or {}).get("tradfri_identity", "").strip()
    try:
        psk = keystore.load(PSK_KEY) or ""
    except Exception:
        psk = ""
    if not (ip and ident and psk):
        return None
    return ip, ident, psk


def list_raw(cfg: dict) -> dict:
    """Raw {ok, lights:[{id,name,type,on,brightness}], groups:[...]} for the Home panel."""
    creds = _creds(cfg)
    if not creds:
        return {"ok": False, "error": "not paired"}
    ip, ident, psk = creds
    return _run_cli(["list", ip, ident, psk], timeout=15)


def control(cfg: dict, action: str = "list", target: str = "all", brightness: int | None = None) -> str:
    """List or control IKEA TRÅDFRI lamps and rooms."""
    creds = _creds(cfg)
    if not creds:
        return t(
            "IKEA TRÅDFRI is not paired yet. Open ⚙ Settings > IKEA TRÅDFRI Lights, enter your gateway IP "
            "and the security code on the bottom of the hub, and click Connect.",
            "IKEA TRÅDFRI ei ole vielä yhdistetty. Avaa ⚙ Asetukset > IKEA TRÅDFRI -valot, syötä keskuksen IP "
            "ja pohjan turvakoodi ja klikkaa Yhdistä.",
        )
    ip, ident, psk = creds
    act = (action or "list").strip().lower()
    if act == "list":
        res = _run_cli(["list", ip, ident, psk], timeout=15)
        if not res.get("ok"):
            return f"IKEA TRÅDFRI error: {res.get('error')}"
        lines = []
        for l in res.get("lights") or []:
            st = "ON" if l.get("on") else "OFF"
            br = f" ({l['brightness']}%)" if l.get("brightness") is not None else ""
            lines.append(f"- {l['name']}: {st}{br}")
        for g in res.get("groups") or []:
            st = "ON" if g.get("on") else "OFF"
            lines.append(f"- Room '{g['name']}': {st}")
        return "\n".join(lines) if lines else "No IKEA lights or rooms found on the gateway."

    if act not in ("on", "off", "toggle"):
        return f"Unknown action '{action}'. Use list, on, off, or toggle."
    cli_args = ["set", ip, ident, psk, target or "all", act]
    if brightness is not None:
        cli_args.append(str(max(0, min(100, int(brightness)))))
    res = _run_cli(cli_args, timeout=15)
    if not res.get("ok"):
        return f"IKEA TRÅDFRI error: {res.get('error')}"
    changed = res.get("changed") or []
    parts = []
    for c in changed:
        st = "ON" if c.get("on") else "OFF"
        br = f" ({c['brightness']}%)" if c.get("brightness") is not None else ""
        parts.append(f"{c['name']} -> {st}{br}")
    return "Updated IKEA lights: " + ", ".join(parts)
