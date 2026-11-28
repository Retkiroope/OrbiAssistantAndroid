"""Windows UI Automation (UIA) for Orbi: read a window's control tree and act on controls
(invoke, click, set value, type, focus, ...) without guessing pixel coordinates.
Windows only; uses comtypes, which is already an Orbi dependency."""
from __future__ import annotations

import ctypes
import sys
import time

from lang import t

MAC = sys.platform == "darwin"

CLSID_CUIAUTOMATION = "{FF48DBA4-60EF-4201-AA87-54103EEF594E}"

# Documented UIA pattern ids (no typelib needed for the table itself)
P_INVOKE = 10000
P_VALUE = 10002
P_EXPAND_COLLAPSE = 10005
P_SELECTION_ITEM = 10010
P_TEXT = 10014
P_TOGGLE = 10015
P_SCROLL_ITEM = 10017

CONTROL_TYPES = {
    50000: "Button", 50001: "Calendar", 50002: "CheckBox", 50003: "ComboBox",
    50004: "Edit", 50005: "Hyperlink", 50006: "Image", 50007: "ListItem",
    50008: "List", 50009: "Menu", 50010: "MenuBar", 50011: "MenuItem",
    50012: "ProgressBar", 50013: "RadioButton", 50014: "ScrollBar",
    50015: "Slider", 50016: "Spinner", 50017: "StatusBar", 50018: "Tab",
    50019: "TabItem", 50020: "Text", 50021: "ToolBar", 50022: "ToolTip",
    50023: "Tree", 50024: "TreeItem", 50025: "Custom", 50026: "Group",
    50027: "Thumb", 50028: "DataGrid", 50029: "DataItem", 50030: "Document",
    50031: "SplitButton", 50032: "Window", 50033: "Pane", 50034: "Header",
    50035: "HeaderItem", 50036: "Table", 50037: "TitleBar", 50038: "Separator",
    50039: "SemanticZoom", 50040: "AppBar",
}

EXPAND_STATES = {0: "collapsed", 1: "expanded", 2: "partially expanded", 3: "leaf node"}
TOGGLE_STATES = {0: "off", 1: "on", 2: "indeterminate"}

ACTIONS = ("invoke", "click", "set_value", "type", "focus", "get_text", "get_value",
           "expand", "collapse", "toggle", "select", "scroll_into_view")

_uia_mod = None


def _uia():
    """Return (IUIAutomation, generated UIAutomationClient module), or None if unavailable."""
    global _uia_mod
    if MAC:
        return None
    try:
        import comtypes
        import comtypes.client
        comtypes.CoInitialize()
        if _uia_mod is None:
            comtypes.client.GetModule("UIAutomationCore.dll")
            from comtypes.gen import UIAutomationClient as mod
            _uia_mod = mod
        uia = comtypes.client.CreateObject(CLSID_CUIAUTOMATION, interface=_uia_mod.IUIAutomation)
        return uia, _uia_mod
    except Exception:
        return None


def _window_title(hwnd: int) -> str:
    u32 = ctypes.windll.user32
    n = u32.GetWindowTextLengthW(hwnd)
    if n <= 0:
        return ""
    buf = ctypes.create_unicode_buffer(n + 1)
    u32.GetWindowTextW(hwnd, buf, n + 1)
    return buf.value.strip()


def _window_handle(window: str) -> tuple[int, str]:
    """Find a window by title substring; empty title = the active window."""
    import gui_control
    if window and window.strip():
        match = gui_control._find_window(window)
        return match if match else (0, "")
    hwnd = int(ctypes.windll.user32.GetForegroundWindow())
    return hwnd, _window_title(hwnd)


def _val(el, attr, default=None):
    try:
        v = getattr(el, attr)
        return default if v is None else v
    except Exception:
        return default


def _pattern(el, pid: int, iface):
    try:
        return el.GetCurrentPattern(pid).QueryInterface(iface)
    except Exception:
        return None


def _rows(uia, root, max_depth: int, max_elements: int, include_offscreen: bool = False) -> list:
    """Depth-first list of controls: depth, type, name, automation id, class, rectangle, element."""
    rows: list = []
    walker = uia.RawViewWalker

    def visit(el, depth: int) -> None:
        if len(rows) >= max_elements:
            return
        off = bool(_val(el, "CurrentIsOffscreen", False))
        if off and not include_offscreen:
            return
        r = _val(el, "CurrentBoundingRectangle")
        if r is not None:
            try:
                rect = (int(r.left), int(r.top), int(r.right), int(r.bottom))
            except Exception:
                rect = (0, 0, 0, 0)
        else:
            rect = (0, 0, 0, 0)
        ctype = int(_val(el, "CurrentControlType", 0) or 0)
        rows.append({
            "el": el,
            "depth": depth,
            "type_id": ctype,
            "type": CONTROL_TYPES.get(ctype) or ("Unknown" if ctype == 0 else f"Type{ctype}"),
            "name": str(_val(el, "CurrentName", "") or ""),
            "aid": str(_val(el, "CurrentAutomationId", "") or ""),
            "cls": str(_val(el, "CurrentClassName", "") or ""),
            "rect": rect,
            "offscreen": off,
        })
        if depth >= max_depth or len(rows) >= max_elements:
            return
        try:
            child = walker.GetFirstChildElement(el)
        except Exception:
            return
        while child is not None and len(rows) < max_elements:
            visit(child, depth + 1)
            try:
                child = walker.GetNextSiblingElement(child)
            except Exception:
                break

    visit(root, 0)
    return rows


def _matches(row: dict, name: str = "", aid: str = "", ctype: str = "") -> bool:
    if name and name.strip().lower() not in row["name"].lower():
        return False
    if aid and aid.strip().lower() != row["aid"].lower():
        return False
    if ctype:
        c = ctype.strip().lower()
        if c != row["type"].lower() and c != str(row["type_id"]):
            return False
    return True


def _pick(rows: list, name: str = "", aid: str = "", ctype: str = "", index: int = -1) -> dict | None:
    """Pick a control: index alone = the number from uia_tree; with filters = the nth match."""
    filtered = any((x or "").strip() for x in (name, aid, ctype))
    cand = [r for r in rows if _matches(r, name, aid, ctype)] if filtered else rows
    if not cand:
        return None
    if index is None or index < 0:
        return cand[0]
    return cand[index] if index < len(cand) else None


def _short(text: str, limit: int = 80) -> str:
    text = " ".join(str(text).split())
    return text if len(text) <= limit else text[: limit - 1] + "…"


def _fmt_row(row: dict) -> str:
    l, top, r, b = row["rect"]
    parts = [f"[{row['type']}]"]
    if row["name"]:
        parts.append(f'"{_short(row["name"])}"')
    if row["aid"]:
        parts.append(f"id={row['aid']}")
    if row["cls"]:
        parts.append(f"cls={row['cls']}")
    parts.append(f"({l},{top},{r - l}x{b - top})")
    if row["offscreen"]:
        parts.append("(offscreen)")
    return " ".join(parts)


def _text_of(el, mod) -> str:
    tp = _pattern(el, P_TEXT, mod.IUIAutomationTextPattern)
    if tp is not None:
        try:
            txt = tp.DocumentRange.GetText(-1)
            if txt and txt.strip():
                return txt.strip()
        except Exception:
            pass
    vp = _pattern(el, P_VALUE, mod.IUIAutomationValuePattern)
    if vp is not None:
        try:
            if vp.CurrentValue:
                return str(vp.CurrentValue)
        except Exception:
            pass
    return str(_val(el, "CurrentName", "") or "")


def uia_tree(window: str = "", depth: int = 5, control_type: str = "",
             max_elements: int = 250, include_offscreen: bool = False) -> str:
    """Print a window's UI Automation tree: control type, name, automation id, class and box."""
    if MAC:
        return t("Windows UI Automation is Windows-only.", "Windows UI Automation toimii vain Windowsissa.")
    pair = _uia()
    if pair is None:
        return t("Windows UI Automation is unavailable (comtypes missing?).",
                 "Windows UI Automation ei ole käytettävissä (puuttuuko comtypes?).")
    uia, mod = pair
    hwnd, title = _window_handle(window)
    if not hwnd:
        return t(f"No window matching '{window}' found.", f"Ikkunaa '{window}' ei löytynyt.")
    try:
        root = uia.ElementFromHandle(hwnd)
    except Exception as e:
        return t(f"Could not read the window: {e}", f"Ikkunan lukeminen epäonnistui: {e}")

    depth = max(1, min(12, int(depth or 5)))
    max_elements = max(1, min(1000, int(max_elements or 250)))
    rows = _rows(uia, root, depth, max_elements, bool(include_offscreen))
    shown = [r for r in rows if _matches(r, "", "", control_type)]
    head = t(f"Window '{title}' - {len(shown)} of {len(rows)} controls (depth {depth})",
             f"Ikkuna '{title}' - {len(shown)}/{len(rows)} kohdetta (syvyys {depth})")
    if control_type:
        head += f" | control_type={control_type}"
    lines = [head]
    for i, row in enumerate(rows):
        if not _matches(row, "", "", control_type):
            continue
        lines.append("  " * row["depth"] + f"{i} " + _fmt_row(row))
    if len(lines) == 1:
        lines.append(t("(no controls matched)", "(ei osumia)"))
    if len(rows) >= max_elements:
        lines.append(t(f"(stopped at {max_elements} controls; lower depth or raise max_elements)",
                       f"(pysäytetty {max_elements} kohteeseen; laske depth tai nosta max_elements)"))
    if len(rows) > 1:
        lines.append(t("Act on a control with uia_action: index=N, or name/automation_id/control_type.",
                       "Toimi kohteella uia_action-työkalulla: index=N tai name/automation_id/control_type."))
    return "\n".join(lines)


def _perform(el, row: dict, act: str, value, mod) -> str:
    if act in ("invoke", "press"):
        p = _pattern(el, P_INVOKE, mod.IUIAutomationInvokePattern)
        if p is None:
            return t("This control has no InvokePattern; try action 'click' or 'select'.",
                     "Tällä kohteella ei ole InvokePattern-toimintoa; kokeile 'click' tai 'select'.")
        p.Invoke()
        return t("Invoked", "Kutsuttu")

    if act == "click":
        p = _pattern(el, P_INVOKE, mod.IUIAutomationInvokePattern)
        if p is not None:
            p.Invoke()
            return t("Invoked (no mouse movement)", "Kutsuttu (hiiri ei liikkunut)")
        l, top, r, b = row["rect"]
        if r <= l or b <= top:
            return t("No InvokePattern and no clickable area; try action 'select' or keyboard_action.",
                     "Ei InvokePattern-toimintoa eikä klikkausaluetta; kokeile 'select' tai keyboard_action.")
        import gui_control
        return gui_control.mouse_action("click", x=(l + r) // 2, y=(top + b) // 2)

    if act == "set_value":
        if value is None:
            return t("set_value needs a value.", "set_value tarvitsee arvon.")
        p = _pattern(el, P_VALUE, mod.IUIAutomationValuePattern)
        if p is None:
            return t("This control has no ValuePattern; try action 'type'.",
                     "Tällä kohteella ei ole ValuePattern-toimintoa; kokeile 'type'.")
        try:
            if p.CurrentIsReadOnly:
                return t("This control is read-only.", "Tämä kohde on vain luku -tilassa.")
        except Exception:
            pass
        p.SetValue(str(value))
        return t(f"Set value ({len(str(value))} chars)", f"Asetettu arvo ({len(str(value))} merkkiä)")

    if act in ("type", "write"):
        if value is None:
            return t("type needs a value.", "type tarvitsee arvon.")
        try:
            el.SetFocus()
        except Exception:
            return t("Could not focus the control; try action 'set_value'.",
                     "Kohteen aktivointi epäonnistui; kokeile 'set_value'.")
        time.sleep(0.05)
        import gui_control
        return gui_control.keyboard_action("type", text=str(value))

    if act == "focus":
        el.SetFocus()
        return t("Focused", "Aktivoitu")

    if act in ("get_text", "read"):
        txt = _text_of(el, mod)
        return t(f"Text: {txt!r}", f"Teksti: {txt!r}") if txt else t("(no text)", "(ei tekstiä)")

    if act in ("get_value", "read_value"):
        p = _pattern(el, P_VALUE, mod.IUIAutomationValuePattern)
        if p is None:
            return t("This control has no ValuePattern.", "Tällä kohteella ei ole ValuePattern-toimintoa.")
        return f"Value: {p.CurrentValue!r}"

    if act in ("expand", "collapse"):
        p = _pattern(el, P_EXPAND_COLLAPSE, mod.IUIAutomationExpandCollapsePattern)
        if p is None:
            return t("This control has no ExpandCollapsePattern.", "Tällä kohteella ei ole ExpandCollapse-toimintoa.")
        if act == "expand":
            p.Expand()
        else:
            p.Collapse()
        time.sleep(0.05)
        state = EXPAND_STATES.get(int(_val(p, "CurrentExpandCollapseState", -1)), "?")
        done = "Expanded" if act == "expand" else "Collapsed"
        return t(f"{done} ({state})", f"{'Laajennettu' if act == 'expand' else 'Supistettu'} ({state})")

    if act == "toggle":
        p = _pattern(el, P_TOGGLE, mod.IUIAutomationTogglePattern)
        if p is None:
            return t("This control has no TogglePattern.", "Tällä kohteella ei ole Toggle-toimintoa.")
        p.Toggle()
        time.sleep(0.05)
        return t(f"Toggled (now {TOGGLE_STATES.get(int(_val(p, 'CurrentToggleState', -1)), '?')})",
                 f"Vaihdettu (nyt {TOGGLE_STATES.get(int(_val(p, 'CurrentToggleState', -1)), '?')})")

    if act == "select":
        p = _pattern(el, P_SELECTION_ITEM, mod.IUIAutomationSelectionItemPattern)
        if p is None:
            return t("This control has no SelectionItemPattern.", "Tällä kohteella ei ole SelectionItem-toimintoa.")
        p.Select()
        return t("Selected", "Valittu")

    if act in ("scroll_into_view", "scroll"):
        p = _pattern(el, P_SCROLL_ITEM, mod.IUIAutomationScrollItemPattern)
        if p is None:
            return t("This control has no ScrollItemPattern.", "Tällä kohteella ei ole ScrollItem-toimintoa.")
        p.ScrollIntoView()
        return t("Scrolled into view", "Vieritetty näkyviin")

    return t(f"Unknown action '{act}'. Use one of: {', '.join(ACTIONS)}.",
             f"Tuntematon toiminto '{act}'. Käytä jotain näistä: {', '.join(ACTIONS)}.")


def uia_action(action: str, window: str = "", name: str = "", automation_id: str = "",
               control_type: str = "", index: int = -1, value: str | None = None) -> str:
    """Act on a window's control through UI Automation (no pixel guessing, no mouse when possible)."""
    act = (action or "").strip().lower()
    if act in ("", "tree", "list"):
        return uia_tree(window=window, control_type=control_type)
    if MAC:
        return t("Windows UI Automation is Windows-only.", "Windows UI Automation toimii vain Windowsissa.")
    pair = _uia()
    if pair is None:
        return t("Windows UI Automation is unavailable (comtypes missing?).",
                 "Windows UI Automation ei ole käytettävissä (puuttuuko comtypes?).")
    uia, mod = pair
    hwnd, title = _window_handle(window)
    if not hwnd:
        return t(f"No window matching '{window}' found.", f"Ikkunaa '{window}' ei löytynyt.")
    try:
        root = uia.ElementFromHandle(hwnd)
    except Exception as e:
        return t(f"Could not read the window: {e}", f"Ikkunan lukeminen epäonnistui: {e}")

    rows = _rows(uia, root, 10, 600, False)
    row = _pick(rows, name, automation_id, control_type, int(index) if index is not None else -1)
    if row is None:
        return t(f"No control matched in '{title}' (name='{name}', id='{automation_id}', "
                 f"type='{control_type}', index={index}). Use uia_tree to see the controls.",
                 f"Ei osumaa ikkunassa '{title}' (name='{name}', id='{automation_id}', "
                 f"type='{control_type}', index={index}). Käytä uia_tree-työkalua.")
    label = _fmt_row(row)
    try:
        result = _perform(row["el"], row, act, value, mod)
    except Exception as e:
        return t(f"{act} failed on {label}: {e}", f"{act} epäonnistui kohteella {label}: {e}")
    return f"{result} | {label}"
