# Orbi Desktop Visual & Motion Upgrade Bundle

## 100% Undoable — Safe Apply & Instant Rollback

1. Unzip this folder next to your Orbi files (or inside a subfolder like `orbi_upgrade/`).
2. Preview what will change without modifying anything:
   ```bash
   python apply_upgrade.py --target "C:\path\to\your\Orbi" --dry-run
   ```
3. Apply the upgrade (automatically backs up every touched file into `.orbi_backup/<timestamp>/`):
   ```bash
   python apply_upgrade.py --target "C:\path\to\your\Orbi"
   ```
4. Fix UTF-8 encoding glitches across your existing files (optional, also creates a backup):
   ```bash
   python fix_utf8_mojibake.py --dry-run
   python fix_utf8_mojibake.py
   ```
5. **Need to go back?** Restore your exact original code in under 1 second:
   ```bash
   python apply_upgrade.py --target "C:\path\to\your\Orbi" --undo
   ```

## Tuned Motion Profile Included in This Export
- Orb Spin Inertia: 0.14s
- Spring Stiffness: 240
- Press Scale: 0.93x
- Glow Intensity: 1.00x
- Drawer Slide Duration: 240ms (OutExpo)
- Smooth Scroll Duration: 200ms
- Learned "Hey Orbi" Voice Profile Default: True
