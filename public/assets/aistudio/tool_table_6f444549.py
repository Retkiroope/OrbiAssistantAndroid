"""The tool table the AIs see (name -> (function, description, input schema)). Split out of skills.py (25 Nov):
the tool functions stay in skills.py, which calls build(skills) at its end; skills.TOOLS is the result.
"""


def _s(props: dict, required: list[str]) -> dict:
    return {"type": "object", "properties": props, "required": required, "additionalProperties": False}


def build(_k) -> dict:
    """_k = the skills module (its functions and its CFG)."""
    TOOLS = {
        "open_app": (_k.open_app, "Open a program on the PC (e.g. chrome, spotify, discord, notepad, a game).",
                     _s({"name": {"type": "string"}}, ["name"])),
        "add_app": (_k.add_app_alias, "Save a custom app shortcut (name -> exe/lnk/pyw path) so open_app can launch it.",
                    _s({"name": {"type": "string"}, "path": {"type": "string"}}, ["name", "path"])),
        "remove_app": (_k.remove_app_alias, "Remove a custom app shortcut by name.",
                       _s({"name": {"type": "string"}}, ["name"])),
        "close_app": (_k.close_app, "Close a running program by name.",
                      _s({"name": {"type": "string"}}, ["name"])),
        "open_website": (_k.open_website, "Open a website in the browser. Accepts a site name like 'youtube' or a URL.",
                         _s({"site": {"type": "string"}}, ["site"])),
        "web_search_in_browser": (_k.web_search_in_browser, "Open a Google search in the browser for the user to look at.",
                                  _s({"query": {"type": "string"}}, ["query"])),
        "play_on_youtube": (_k.play_on_youtube, "Open YouTube search results for a song or video.",
                            _s({"query": {"type": "string"}}, ["query"])),
        "open_folder": (_k.open_folder, "Open a folder in File Explorer: downloads, documents, desktop, pictures, music, videos, or a full path.",
                        _s({"folder": {"type": "string"}}, ["folder"])),
        "set_volume": (_k.set_volume, "Control system volume. action is set/up/down/mute/unmute/get; level is 0-100 for set, or the step size for up/down.",
                       _s({"action": {"type": "string", "enum": ["set", "up", "down", "mute", "unmute", "get"]},
                           "level": {"type": "integer"}}, ["action"])),
        "media_control": (_k.media_control, "Control music/video playback.",
                          _s({"action": {"type": "string", "enum": ["play_pause", "next", "previous", "stop"]}}, ["action"])),
        "get_datetime": (_k.get_datetime, "Get the current local date and time.", _s({}, [])),
        "system_status": (_k.system_status, "Get CPU, RAM, disk and battery usage.", _s({}, [])),
        "take_screenshot": (_k.take_screenshot, "Take a screenshot and save it to Pictures (the user keeps the file).", _s({}, [])),
        "look_at_screen": (_k.look_at_screen,
                           "See what is on the user's screen right now. Use whenever the user asks about their screen, "
                           "a window, an error, a game, 'this' or 'what am I looking at'. Only when relevant to the request. "
                           "monitor: 'main' for the main monitor only, 'all' for every monitor. "
                           "Set grid=True to overlay a 0-1000 coordinate grid before clicking with mouse_action.",
                           _s({"monitor": {"type": "string", "enum": ["main", "all"]},
                               "grid": {"type": "boolean"}}, [])),
        "power": (_k.power, "Lock, sleep, restart or shut down the PC, or cancel a pending shutdown. Restart/shutdown/sleep ask the user to confirm.",
                  _s({"action": {"type": "string", "enum": ["lock", "sleep", "restart", "shutdown", "cancel_shutdown"]}}, ["action"])),
        "set_timer": (_k.set_timer, "Set a timer or reminder that speaks when it ends.",
                      _s({"seconds": {"type": "integer"}, "label": {"type": "string"}}, ["seconds"])),
        "get_timers": (_k.get_timers, "List active timers with remaining and elapsed time.", _s({}, [])),
        "cancel_timers": (_k.cancel_timers, "Cancel active timers (all or matching label).",
                          _s({"label": {"type": "string"}}, [])),
        "add_timer_checkpoint": (_k.add_timer_checkpoint, "Add a spoken checkpoint reminder when X seconds remain on an active timer.",
                                 _s({"seconds_left": {"type": "integer"}, "label": {"type": "string"}}, ["seconds_left"])),
        "schedule_action": (_k.schedule_action, "Schedule any Orbi command (e.g. 'set volume to 50', 'shut down PC', 'pause music') to run after a delay in seconds.",
                            _s({"seconds": {"type": "integer"}, "action_text": {"type": "string"}}, ["seconds", "action_text"])),
        "run_local_commands": (
            _k.run_local_commands,
            "Run several Orbi PC commands in ONE call (each like 'open chrome', 'set volume to 40', "
            "'pause music', 'open youtube.com'). Much faster than separate tool calls. Up to 8 short commands.",
            _s({"commands": {"type": "array", "items": {"type": "string"}}}, ["commands"]),
        ),
        "list_ahk_scripts": (_k.list_ahk_scripts, "List the user's AutoHotkey scripts.", _s({}, [])),
        "run_ahk_script": (_k.run_ahk_script, "Run one of the user's AutoHotkey scripts by name.",
                           _s({"name": {"type": "string"}}, ["name"])),
        "remember": (_k.remember, "Save a fact about the user for later.", _s({"fact": {"type": "string"}}, ["fact"])),
        "recall": (_k.recall, "List everything saved about the user.", _s({}, [])),
        "forget": (_k.forget, "Delete saved facts containing this text.", _s({"fact": {"type": "string"}}, ["fact"])),
        "ikea_lights": (
            _k.ikea_lights,
            "List or control the user's IKEA TRÅDFRI smart lamps/rooms. action: 'list', 'on', 'off', or 'toggle'. "
            "target: lamp name, room name, or 'all'. brightness: optional 0-100 percentage.",
            _s({"action": {"type": "string", "enum": ["list", "on", "off", "toggle"]},
                "target": {"type": "string"},
                "brightness": {"type": "integer"}}, ["action"]),
        ),
        "clipboard": (_k.clipboard, "Read, copy text to, or clear the system clipboard. action: 'get', 'set', or 'clear'.",
                      _s({"action": {"type": "string", "enum": ["get", "set", "clear"]}, "text": {"type": "string"}}, ["action"])),
        "show_desktop": (_k.show_desktop, "Minimize all windows and show the desktop.", _s({}, [])),
        "empty_recycle_bin": (_k.empty_recycle_bin, "Empty the Windows Recycle Bin (asks for user confirmation first).", _s({}, [])),
        "mouse_action": (
            _k.mouse_action,
            "Control the mouse cursor: move, click, double_click, right_click, middle_click, down, up, drag, scroll, or position. "
            "Set normalized=True to use 0-1000 coordinates matching look_at_screen(grid=True). Holding Escape aborts.",
            _s({
                "action": {"type": "string", "enum": ["move", "click", "double_click", "right_click", "middle_click", "down", "up", "drag", "scroll", "position"]},
                "x": {"type": "integer"},
                "y": {"type": "integer"},
                "to_x": {"type": "integer"},
                "to_y": {"type": "integer"},
                "scroll_amount": {"type": "integer"},
                "normalized": {"type": "boolean"},
            }, ["action"]),
        ),
        "keyboard_action": (
            _k.keyboard_action,
            "Type Unicode text (action='type', text='...') or press keys/hotkeys (action='press'|'hotkey'|'down'|'up', keys='ctrl+c'|'enter'|'alt+tab').",
            _s({
                "action": {"type": "string", "enum": ["type", "press", "hotkey", "down", "up"]},
                "text": {"type": "string"},
                "keys": {"type": "string"},
            }, ["action"]),
        ),
        "window_action": (
            _k.window_action,
            "Inspect or focus desktop windows: list visible windows, get active window, or focus/minimize/maximize/restore a window by title substring.",
            _s({
                "action": {"type": "string", "enum": ["list", "active", "focus", "minimize", "maximize", "restore"]},
                "title": {"type": "string"},
            }, ["action"]),
        ),
        "uia_tree": (
            _k.uia_tree,
            "Read the Windows UI Automation control tree of a window: buttons, edits, menus and tabs with their names, "
            "automation ids, control types and boxes. Use it before uia_action when you need the exact controls. "
            "window: title substring (default: active window); depth default 5; control_type filters like 'Button' or 'Edit'.",
            _s({
                "window": {"type": "string"},
                "depth": {"type": "integer"},
                "control_type": {"type": "string"},
                "max_elements": {"type": "integer"},
                "include_offscreen": {"type": "boolean"},
            }, []),
        ),
        "uia_action": (
            _k.uia_action,
            "Drive a window's controls through Windows UI Automation, mostly without moving the mouse. actions: "
            "invoke, click, set_value, type, focus, get_text, get_value, expand, collapse, toggle, select, scroll_into_view. "
            "Target a control by index from uia_tree, or by name / automation_id / control_type (index picks the nth match).",
            _s({
                "action": {"type": "string", "enum": [
                    "invoke", "click", "set_value", "type", "focus", "get_text", "get_value",
                    "expand", "collapse", "toggle", "select", "scroll_into_view"]},
                "window": {"type": "string"},
                "name": {"type": "string"},
                "automation_id": {"type": "string"},
                "control_type": {"type": "string"},
                "index": {"type": "integer"},
                "value": {"type": "string"},
            }, ["action"]),
        ),
    }
    import folder_access               # noqa: E402
    TOOLS["request_folder_access"] = (
        lambda path, reason="", write=False: folder_access.request(_k.CFG, path, reason, bool(write)),
        folder_access.DESC, folder_access.SCHEMA)
    import edition                      # noqa: E402
    if edition.SIMPLE:                  # Free / Plus: no AutoHotkey scripts, no home devices
        TOOLS.pop("list_ahk_scripts")
        TOOLS.pop("run_ahk_script")
        TOOLS.pop("ikea_lights", None)
    return TOOLS
