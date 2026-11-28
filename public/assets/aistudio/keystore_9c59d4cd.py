"""API key storage in Windows Credential Manager (not in a plain-text file).

The key is saved as a generic credential "Jarvis/ANTHROPIC_API_KEY" for your Windows account: Windows encrypts it
with your login, it stays on this PC (not synced by OneDrive like the Orbi folder) and you can see or delete it in
Control Panel > Credential Manager > Windows Credentials. It is never put in Orbi's environment, so apps that Orbi
opens don't inherit it. (Like any saved password it can still be read by programs running as you.)
An old key found in .env is moved here on start and its line is removed from .env.
"""
import ctypes
import os
from pathlib import Path

import edition                     # noqa: E402
# Jarvis Plus keeps its own keys ("Jarvis.Plus/..."): testing Plus on the same PC never reads, replaces or
# removes the full Jarvis's keys (user, 24 Nov). The full Jarvis keeps "Jarvis/".
PREFIX = edition.TAG + "/" if edition.SIMPLE else "Orbi/"
CRED_TYPE_GENERIC = 1
CRED_PERSIST_LOCAL_MACHINE = 2

if os.name == "nt":                 # Credential Manager is Windows only (the shared Orbi on a Mac needs no keys)
    from ctypes import wintypes as wt

    class _CREDENTIAL(ctypes.Structure):
        _fields_ = [("Flags", wt.DWORD), ("Type", wt.DWORD), ("TargetName", wt.LPWSTR), ("Comment", wt.LPWSTR),
                    ("LastWritten", wt.FILETIME), ("CredentialBlobSize", wt.DWORD),
                    ("CredentialBlob", ctypes.POINTER(ctypes.c_ubyte)), ("Persist", wt.DWORD),
                    ("AttributeCount", wt.DWORD), ("Attributes", ctypes.c_void_p), ("TargetAlias", wt.LPWSTR),
                    ("UserName", wt.LPWSTR)]


def _api():
    a = ctypes.WinDLL("advapi32", use_last_error=True)
    a.CredReadW.argtypes = [wt.LPCWSTR, wt.DWORD, wt.DWORD, ctypes.POINTER(ctypes.POINTER(_CREDENTIAL))]
    a.CredReadW.restype = wt.BOOL
    a.CredWriteW.argtypes = [ctypes.POINTER(_CREDENTIAL), wt.DWORD]
    a.CredWriteW.restype = wt.BOOL
    a.CredDeleteW.argtypes = [wt.LPCWSTR, wt.DWORD, wt.DWORD]
    a.CredDeleteW.restype = wt.BOOL
    a.CredFree.argtypes = [ctypes.c_void_p]
    return a


def available() -> bool:
    return os.name == "nt"


def load(name: str) -> str:
    """The saved key, or "" if none."""
    if not available():
        return ""
    a = _api()
    p = ctypes.POINTER(_CREDENTIAL)()
    if not a.CredReadW(PREFIX + name, CRED_TYPE_GENERIC, 0, ctypes.byref(p)):
        return ""
    try:
        c = p.contents
        return ctypes.string_at(c.CredentialBlob, c.CredentialBlobSize).decode("utf-8")
    finally:
        a.CredFree(p)


def save(name: str, value: str) -> None:
    if not available():
        raise OSError("Windows Credential Manager is only on Windows")
    blob = value.strip().encode("utf-8")
    buf = (ctypes.c_ubyte * len(blob)).from_buffer_copy(blob)
    c = _CREDENTIAL(Type=CRED_TYPE_GENERIC, TargetName=PREFIX + name, Comment="Orbi API key",
                    CredentialBlobSize=len(blob), CredentialBlob=ctypes.cast(buf, ctypes.POINTER(ctypes.c_ubyte)),
                    Persist=CRED_PERSIST_LOCAL_MACHINE, UserName="Orbi")
    if not _api().CredWriteW(ctypes.byref(c), 0):
        raise ctypes.WinError(ctypes.get_last_error())


def delete(name: str) -> None:
    if available():
        _api().CredDeleteW(PREFIX + name, CRED_TYPE_GENERIC, 0)


def masked(value: str) -> str:
    return f"{value[:7]}…{value[-4:]}" if len(value) > 14 else "•••"


def migrate_env(env_file: Path, names) -> list:
    """Move keys from .env into Credential Manager and drop their lines from .env. Returns the moved names."""
    if not available() or not env_file.exists():
        return []
    lines = env_file.read_text(encoding="utf-8").splitlines()
    keep, moved = [], []
    for line in lines:
        k, _, v = line.partition("=")
        k, v = k.strip(), v.strip().strip('"')
        if k in names and not line.strip().startswith("#"):
            if v and "paste-your" not in v:
                save(k, v)
                if load(k) != v:            # never drop it from .env unless the copy really works
                    keep.append(line)
                    continue
                moved.append(k)
            continue
        keep.append(line)
    if moved or len(keep) != len(lines):
        if moved:
            keep.append("# API keys are kept in Windows Credential Manager now (Orbi > ⋮ > Claude API key).")
        env_file.write_text("\n".join(keep).strip() + "\n", encoding="utf-8")
    return moved
