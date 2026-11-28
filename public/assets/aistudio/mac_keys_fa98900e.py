"""macOS: is a key / mouse button held right now? (the shared Orbi on a Mac.)

Orbi stores keys as Windows virtual-key codes (cfg talk_key, e.g. 0xA5 = Right Alt). Here they are mapped to Mac
key codes and read with Quartz CGEventSourceKeyState (package pyobjc-framework-Quartz). Keys without a Mac key, or
a missing Quartz, simply read as "not held": the user can still hold the orb with the mouse or type.
"""
try:
    from Quartz import (CGEventSourceButtonState, CGEventSourceKeyState,   # type: ignore
                        kCGEventSourceStateHIDSystemState as _STATE)
except Exception:          # not a Mac / pyobjc missing
    CGEventSourceKeyState = CGEventSourceButtonState = None
    _STATE = 1

# Windows VK -> Mac virtual key code (Carbon kVK_*)
VK_TO_MAC = {
    0x08: 0x33, 0x09: 0x30, 0x0D: 0x24, 0x13: 0x71, 0x14: 0x39, 0x1B: 0x35, 0x20: 0x31,
    0x10: 0x38, 0x11: 0x3B, 0x12: 0x3A,                         # Shift, Control, Option (left)
    0xA0: 0x38, 0xA1: 0x3C, 0xA2: 0x3B, 0xA3: 0x3E, 0xA4: 0x3A, 0xA5: 0x3D,
    0x5B: 0x37, 0x5C: 0x36,                                       # Windows keys -> Command (left / right)
    0x21: 0x74, 0x22: 0x79, 0x23: 0x77, 0x24: 0x73, 0x2E: 0x75,
}
VK_TO_MAC.update(zip(range(0x41, 0x5B), (0x00, 0x0B, 0x08, 0x02, 0x0E, 0x03, 0x05, 0x04, 0x22, 0x26, 0x28, 0x25,
                                          0x2E, 0x2D, 0x1F, 0x23, 0x0C, 0x0F, 0x01, 0x11, 0x20, 0x09, 0x0D, 0x07,
                                          0x10, 0x06)))                                   # A..Z
VK_TO_MAC.update(zip(range(0x30, 0x3A), (0x1D, 0x12, 0x13, 0x14, 0x15, 0x17, 0x16, 0x1A, 0x1C, 0x19)))   # 0..9
VK_TO_MAC.update(zip(range(0x70, 0x7C), (0x7A, 0x78, 0x63, 0x76, 0x60, 0x61, 0x62, 0x64, 0x65, 0x6D, 0x67, 0x6F)))  # F1..F12
MOUSE = {0x01: 0, 0x02: 1, 0x04: 2, 0x05: 3, 0x06: 4}

NAMES = {0x12: "Option", 0xA4: "Left Option", 0xA5: "Right Option", 0x11: "Control", 0xA2: "Left Control",
         0xA3: "Right Control", 0x5B: "Command", 0x5C: "Right Command", 0x08: "Delete", 0x0D: "Return"}


def down(vk: int) -> bool:
    try:
        if vk in MOUSE:
            return bool(CGEventSourceButtonState and CGEventSourceButtonState(_STATE, MOUSE[vk]))
        code = VK_TO_MAC.get(vk)
        return bool(code is not None and CGEventSourceKeyState and CGEventSourceKeyState(_STATE, code))
    except Exception:
        return False
