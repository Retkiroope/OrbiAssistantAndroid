"""Safe Orbi Visual Upgrade installer with automatic backup and instant rollback.

Usage:
    python apply_upgrade.py            # Backs up originals -> installs upgraded modules
    python apply_upgrade.py --dry-run  # Preview changes without modifying anything
    python apply_upgrade.py --undo     # Instantly restore your exact original files
"""
from __future__ import annotations

import argparse
import json
import shutil
import sys
from datetime import datetime
from pathlib import Path

BACKUP_ROOT = ".orbi_backup"
MANIFEST_NAME = "manifest.json"

# Files included in this upgrade bundle -> target filename in your Orbi folder
BUNDLE_MAP = {
    "orbi_motion.py": "orbi_motion.py",
    "ui_orb.py": "ui_orb.py",
    "ui_side_panel.py": "ui_side_panel.py",
    "ui_quick_bar.py": "ui_quick_bar.py",
    "ui_chat_upgrade.py": "ui_chat_upgrade.py",
    "ui_usage_upgrade.py": "ui_usage_upgrade.py",
    "ui_settings_tabs.py": "ui_settings_tabs.py",
    "theme_modern_patch.py": "theme_modern_patch.py",
    "remote_server_sse.py": "remote_server_sse.py",
    "fix_utf8_mojibake.py": "fix_utf8_mojibake.py",
}


def apply_bundle(bundle_dir: Path, target_dir: Path, dry_run: bool = False) -> None:
    stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    backup_dir = target_dir / BACKUP_ROOT / stamp
    backed_up: list[str] = []
    created_new: list[str] = []

    print(f"Target Orbi folder: {target_dir}")
    if dry_run:
        print("[DRY RUN] No files will be modified.\n")

    for src_name, dst_name in BUNDLE_MAP.items():
        src = bundle_dir / src_name
        if not src.exists():
            continue
        dst = target_dir / dst_name
        if dst.exists():
            backed_up.append(dst_name)
            print(f"  [BACKUP + UPDATE] {dst_name}")
            if not dry_run:
                backup_dir.mkdir(parents=True, exist_ok=True)
                shutil.copy2(dst, backup_dir / dst_name)
                shutil.copy2(src, dst)
        else:
            created_new.append(dst_name)
            print(f"  [ADD NEW]         {dst_name}")
            if not dry_run:
                shutil.copy2(src, dst)

    if not dry_run:
        backup_dir.mkdir(parents=True, exist_ok=True)
        manifest = {
            "timestamp": stamp,
            "backed_up": backed_up,
            "created_new": created_new,
        }
        (backup_dir / MANIFEST_NAME).write_text(
            json.dumps(manifest, indent=2), encoding="utf-8"
        )
        print(f"\nDone! Backup saved to: {backup_dir}")
        print("To undo at any time, run:  python apply_upgrade.py --undo")


def undo_latest(target_dir: Path) -> None:
    root = target_dir / BACKUP_ROOT
    if not root.exists():
        print("No .orbi_backup folder found — nothing to undo.")
        return

    snapshots = sorted([p for p in root.iterdir() if p.is_dir()], reverse=True)
    if not snapshots:
        print("No backup snapshots found.")
        return

    latest = snapshots[0]
    manifest_file = latest / MANIFEST_NAME
    if not manifest_file.exists():
        print(f"Backup manifest missing in {latest}")
        return

    manifest = json.loads(manifest_file.read_text(encoding="utf-8"))
    print(f"Restoring Orbi backup from {latest.name}...")

    for fname in manifest.get("backed_up", []):
        src = latest / fname
        if src.exists():
            shutil.copy2(src, target_dir / fname)
            print(f"  [RESTORED] {fname}")

    for fname in manifest.get("created_new", []):
        p = target_dir / fname
        if p.exists():
            p.unlink()
            print(f"  [REMOVED]  {fname}")

    print("\nRollback complete! Your Orbi folder is back to its exact previous state.")


def main() -> None:
    parser = argparse.ArgumentParser(description="Safe Orbi upgrade installer with rollback.")
    parser.add_argument("--target", type=Path, default=Path.cwd(), help="Your Orbi project folder")
    parser.add_argument("--dry-run", action="store_true", help="Preview without modifying files")
    parser.add_argument("--undo", action="store_true", help="Restore the latest backup snapshot")
    args = parser.parse_args()

    bundle_dir = Path(__file__).resolve().parent
    if args.undo:
        undo_latest(args.target.resolve())
    else:
        apply_bundle(bundle_dir, args.target.resolve(), dry_run=args.dry_run)


if __name__ == "__main__":
    main()
