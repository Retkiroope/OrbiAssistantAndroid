"""fix_utf8_mojibake.py — Safely repairs UTF-8 double-encoding glitches across Orbi .py files.

Usage:
    python fix_utf8_mojibake.py --dry-run   # Inspect every match first
    python fix_utf8_mojibake.py             # Backup originals & repair in place
"""
from __future__ import annotations

import argparse
import shutil
from datetime import datetime
from pathlib import Path

REPLACEMENTS = {
    "Ã¤": "ä",
    "Ã¶": "ö",
    "Ã¥": "å",
    "Ã„": "Ä",
    "Ã–": "Ö",
    "Ã…": "Å",
    "â€”": "—",
    "â€“": "–",
    "âœ•": "✕",
    "âœ“": "✓",
    "â— ": "● ",
    "âš™": "⚙",
    "â–´": "▲",
    "â–¾": "▼",
    "â†—": "↗",
    "â ±": "⏱",
    "Â·": "·",
    "Â§": "§",
    "â€¦": "…",
    "â€™": "’",
}


def scan_and_fix(root: Path, dry_run: bool = False) -> None:
    stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    backup_dir = root / ".orbi_backup" / f"utf8_{stamp}"
    touched = 0

    for py_file in sorted(root.glob("*.py")):
        if py_file.name == Path(__file__).name:
            continue
        raw = py_file.read_text(encoding="utf-8", errors="strict")
        fixed = raw
        hits = 0
        for bad, good in REPLACEMENTS.items():
            if bad in fixed:
                hits += fixed.count(bad)
                fixed = fixed.replace(bad, good)
        if hits:
            touched += 1
            print(f"  {py_file.name}: {hits} fix(es)")
            if not dry_run:
                backup_dir.mkdir(parents=True, exist_ok=True)
                shutil.copy2(py_file, backup_dir / py_file.name)
                py_file.write_text(fixed, encoding="utf-8")

    if touched == 0:
        print("All .py files are already clean UTF-8!")
    elif dry_run:
        print(f"\n[DRY RUN] Would clean {touched} file(s). Run without --dry-run to apply.")
    else:
        print(f"\nCleaned {touched} file(s). Originals backed up to: {backup_dir}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("--dry-run", action="store_true")
    args = p.parse_args()
    scan_and_fix(Path.cwd(), dry_run=args.dry_run)
