"""File tools for the Gemini brain: list, read, search, edit and write files in the PROJECT FOLDERS only
(⚙ Settings > Project folders). Claude Pro uses Claude Code's own tools instead.

Safety: every path must be inside a project folder; .env files, key files and skipped folders (cfg
"file_tools_skip", default Hack, .git, __pycache__) are never read or written; edit/write only work after
claim_app for that app (one worker per app); nothing can be deleted or run.
"""
import fnmatch
import os
from pathlib import Path

SKIP_DEFAULT = ["Hack", ".git", "__pycache__", "node_modules", "backups"]
SECRET_NAMES = {".env", "credentials.json", "secrets.json"}
TEXT_EXT = {".py", ".pyw", ".md", ".txt", ".json", ".bat", ".ps1", ".cs", ".ahk", ".ini", ".cfg", ".toml", ".yaml",
            ".yml", ".csv", ".html", ".css", ".js", ".ts", ".svg", ".xml", ".log", ""}
MAX_READ_LINES = 400
MAX_FILE_BYTES = 600_000
MAX_LIST = 300


class Files:
    def __init__(self, roots, skip=None):
        self.roots = [Path(r).resolve() for r in roots]
        self.skip = set(skip if skip is not None else SKIP_DEFAULT)
        self.claimed = []          # (root, app) claimed in this answer, set by the brain
        self.changed = []          # files written/edited in this answer

    # ------------------------------------------------------------ path checks
    def _resolve(self, path: str) -> Path:
        p = Path(path)
        if not p.is_absolute():
            if len(self.roots) != 1:
                raise ValueError("give the full path (there are several project folders)")
            p = self.roots[0] / p
        p = p.resolve()
        root = self.root_of(p)
        if root is None:
            raise ValueError(f"{path} is not inside a project folder: " + ", ".join(map(str, self.roots)))
        rel = p.relative_to(root).parts
        if any(part in self.skip for part in rel):
            raise ValueError(f"{path} is in a folder Orbi may not touch")
        if p.name.lower() in SECRET_NAMES or p.name.lower().endswith((".key", ".pem")):
            raise ValueError("key / password files are off limits")
        return p

    def root_of(self, p: Path):
        for r in sorted(self.roots, key=lambda r: -len(str(r))):
            try:
                p.relative_to(r)
                return r
            except ValueError:
                continue
        return None

    def _app_ok(self, p: Path) -> bool:
        root = self.root_of(p)
        rel = p.relative_to(root).as_posix()
        for r, app in self.claimed:
            if r != root:
                continue
            a = app.strip("/").replace("\\", "/")
            if a in ("", ".") or rel == a or rel.startswith(a + "/"):
                return True
        return False

    # ------------------------------------------------------------ tools
    def list_files(self, folder: str = "", pattern: str = "*") -> str:
        base = self._resolve(folder) if folder else None
        bases = [base] if base else self.roots
        out = []
        for b in bases:
            for dirpath, dirs, files in os.walk(b):
                dirs[:] = sorted(d for d in dirs if d not in self.skip)
                for f in sorted(files):
                    if fnmatch.fnmatch(f.lower(), pattern.lower()) and f.lower() not in SECRET_NAMES:
                        out.append(str(Path(dirpath, f)))
                        if len(out) >= MAX_LIST:
                            return "\n".join(out) + f"\n... (first {MAX_LIST} only; narrow it with folder/pattern)"
        return "\n".join(out) or "No files found."

    def read_file(self, path: str, start_line: int = 1, max_lines: int = MAX_READ_LINES) -> str:
        p = self._resolve(path)
        if not p.is_file():
            return f"No such file: {p}"
        if p.stat().st_size > MAX_FILE_BYTES:
            return "File too big to read."
        lines = p.read_text(encoding="utf-8", errors="replace").splitlines()
        start = max(1, int(start_line))
        count = max(1, min(int(max_lines), MAX_READ_LINES))
        part = lines[start - 1:start - 1 + count]
        body = "\n".join(f"{i:5}| {line}" for i, line in enumerate(part, start))
        more = start - 1 + count < len(lines)
        return f"{p} (lines {start}-{start - 1 + len(part)} of {len(lines)})\n{body}" + \
            (f"\n... more: read again with start_line={start + count}" if more else "")

    def search_files(self, text: str, folder: str = "", pattern: str = "*") -> str:
        base = self._resolve(folder) if folder else None
        hits = []
        for b in ([base] if base else self.roots):
            for dirpath, dirs, files in os.walk(b):
                dirs[:] = [d for d in dirs if d not in self.skip]
                for f in files:
                    fp = Path(dirpath, f)
                    if f.lower() in SECRET_NAMES or fp.suffix.lower() not in TEXT_EXT \
                            or not fnmatch.fnmatch(f.lower(), pattern.lower()):
                        continue
                    try:
                        if fp.stat().st_size > MAX_FILE_BYTES:
                            continue
                        for n, line in enumerate(fp.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
                            if text.lower() in line.lower():
                                hits.append(f"{fp}:{n}: {line.strip()[:200]}")
                                if len(hits) >= 100:
                                    return "\n".join(hits) + "\n... (first 100 only)"
                    except OSError:
                        continue
        return "\n".join(hits) or "No matches."

    def _check_write(self, p: Path):
        if p.suffix.lower() not in TEXT_EXT:
            raise ValueError("only text/code files can be changed")
        if not self._app_ok(p):
            raise ValueError("call claim_app for this app first (one worker per app)")

    def edit_file(self, path: str, old_text: str, new_text: str) -> str:
        p = self._resolve(path)
        self._check_write(p)
        if not p.is_file():
            return f"No such file: {p}. Use write_file to create it."
        text = p.read_text(encoding="utf-8")
        n = text.count(old_text) if old_text else 0
        if n != 1:
            return (f"old_text was found {n} times; it must match exactly once (copy it from read_file, "
                    "without the line numbers, and add more surrounding lines).")
        p.write_text(text.replace(old_text, new_text, 1), encoding="utf-8")
        self.changed.append(str(p))
        return f"Edited {p}."

    def write_file(self, path: str, content: str) -> str:
        p = self._resolve(path)
        self._check_write(p)
        if not p.parent.is_dir():
            p.parent.mkdir(parents=True, exist_ok=True)
        existed = p.exists()
        p.write_text(content, encoding="utf-8")
        self.changed.append(str(p))
        return f"{'Replaced' if existed else 'Created'} {p}."


def _s(props, required):
    return {"type": "object", "properties": props, "required": required}


SCHEMAS = {
    "list_files": ("List files in a project folder (skips Hack, .git, backups...). folder: a path inside a project "
                   "folder (empty = all project folders). pattern: e.g. *.py or HANDOFF.md.",
                   _s({"folder": {"type": "string"}, "pattern": {"type": "string"}}, [])),
    "read_file": ("Read a text file in a project folder, with line numbers (max 400 lines per call; use start_line "
                  "for more).", _s({"path": {"type": "string"}, "start_line": {"type": "integer"},
                                    "max_lines": {"type": "integer"}}, ["path"])),
    "search_files": ("Find text in the project's files (case-insensitive). Returns file:line: text.",
                     _s({"text": {"type": "string"}, "folder": {"type": "string"}, "pattern": {"type": "string"}},
                        ["text"])),
    "edit_file": ("Replace one exact piece of a file: old_text must appear exactly once (copy it from read_file "
                  "WITHOUT the line-number prefix). Needs claim_app first.",
                  _s({"path": {"type": "string"}, "old_text": {"type": "string"}, "new_text": {"type": "string"}},
                     ["path", "old_text", "new_text"])),
    "write_file": ("Create a new file or replace a whole file. Prefer edit_file for changes. Needs claim_app first.",
                   _s({"path": {"type": "string"}, "content": {"type": "string"}}, ["path", "content"])),
}
