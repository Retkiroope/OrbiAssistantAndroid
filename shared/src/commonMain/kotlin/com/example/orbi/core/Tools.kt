package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject

data class Param(
    val name: String,
    val type: String,
    val description: String,
    val required: Boolean = true,
    val enumValues: List<String>? = null,
    val itemsType: String? = null,
)

data class ToolSpec(
    val name: String,
    val description: String,
    val params: List<Param> = emptyList(),
) {
    fun propertiesJson(): JSONObject = JSONObject().apply {
        for (p in params) {
            put(p.name, JSONObject().apply {
                put("type", p.type)
                put("description", p.description)
                p.enumValues?.let { values ->
                    put("enum", JSONArray().apply { values.forEach { put(it) } })
                }
                p.itemsType?.let { itemType ->
                    put("items", JSONObject().apply { put("type", itemType) })
                }
            })
        }
    }

    fun requiredJson(): JSONArray = JSONArray().apply {
        params.filter { it.required }.forEach { put(it.name) }
    }
}

fun interface ToolRunner {
    fun run(name: String, args: JSONObject): String
}

object PhoneTools {
    val ALL: List<ToolSpec> = listOf(
        ToolSpec(
            name = "open_app",
            description = "Open an app installed on the phone by its name, e.g. Spotify, Camera, YouTube.",
            params = listOf(Param("name", "string", "The app name as the user said it")),
        ),
        ToolSpec(
            name = "open_website",
            description = "Open a website or URL in the browser.",
            params = listOf(Param("url", "string", "Full URL or domain like yle.fi")),
        ),
        ToolSpec(
            name = "web_search_in_browser",
            description = "Open a Google search for the query in the browser.",
            params = listOf(Param("query", "string", "Search query")),
        ),
        ToolSpec(
            name = "play_on_youtube",
            description = "Search YouTube for a song or video and open the results.",
            params = listOf(Param("query", "string", "Song, artist, or video")),
        ),
        ToolSpec(
            name = "play_on_spotify",
            description = "Search and play a specific song, artist, album, or playlist on Spotify.",
            params = listOf(Param("query", "string", "Song, artist, album, or playlist name")),
        ),
        ToolSpec(
            name = "set_volume",
            description = "Set the phone media volume in percent (0-100).",
            params = listOf(Param("percent", "integer", "Volume percentage 0 to 100")),
        ),
        ToolSpec(
            name = "volume_adjust",
            description = "Raise or lower the phone media volume by one step or a percentage delta.",
            params = listOf(
                Param("direction", "string", "Direction to change volume", enumValues = listOf("up", "down")),
                Param("step_percent", "integer", "Optional percentage delta (default 15)", required = false),
            ),
        ),
        ToolSpec(
            name = "media_control",
            description = "Control active media playback (music, podcasts, video).",
            params = listOf(
                Param("action", "string", "Playback command", enumValues = listOf("play", "pause", "play_pause", "next", "previous", "stop"))
            ),
        ),
        ToolSpec(
            name = "toggle_flashlight",
            description = "Turn the phone rear flashlight (torch) on, off, or toggle it.",
            params = listOf(
                Param("mode", "string", "Torch mode", enumValues = listOf("on", "off", "toggle"))
            ),
        ),
        ToolSpec(
            name = "set_timer",
            description = "Start a countdown timer in the phone clock app and Orbi floating timer chip.",
            params = listOf(
                Param("seconds", "integer", "Length in seconds"),
                Param("label", "string", "Optional label for the timer", required = false),
            ),
        ),
        ToolSpec(
            name = "set_alarm",
            description = "Set an alarm in the phone clock app.",
            params = listOf(
                Param("hour", "integer", "Hour 0-23"),
                Param("minute", "integer", "Minute 0-59"),
                Param("label", "string", "Optional label for the alarm", required = false),
            ),
        ),
        ToolSpec(
            name = "calculate",
            description = "Evaluate math expressions, percentages, or unit conversions offline (km/mi, C/F, kg/lb, etc.).",
            params = listOf(Param("expression", "string", "Expression or unit conversion like '20% of 85' or '100 km to miles'")),
        ),
        ToolSpec("clipboard_read", "Read the current text stored on the phone clipboard."),
        ToolSpec(
            name = "clipboard_write",
            description = "Copy text onto the phone clipboard so it can be pasted anywhere.",
            params = listOf(Param("text", "string", "The text to copy to the clipboard")),
        ),
        ToolSpec(
            name = "open_settings",
            description = "Open a specific Android system settings screen.",
            params = listOf(
                Param("page", "string", "Settings section", enumValues = listOf("wifi", "bluetooth", "display", "sound", "battery", "apps", "main"))
            ),
        ),
        ToolSpec("get_datetime", "Get the current date, time, and weekday on the phone."),
        ToolSpec("system_status", "Get battery level, charging state, and free storage on the phone."),
        ToolSpec(
            name = "remember",
            description = "Save a short note about the user to remember in later chats.",
            params = listOf(Param("fact", "string", "The note to save")),
        ),
        ToolSpec("recall", "List all saved notes about the user."),
        ToolSpec("flip_coin", "Flip a fair coin (Heads or Tails)."),
        ToolSpec(
            name = "roll_dice",
            description = "Roll a die with the given number of sides (default 6).",
            params = listOf(Param("sides", "integer", "Number of sides (e.g. 6, 20, 100)", required = false)),
        ),
        ToolSpec(
            name = "read_screen",
            description = "Read visible text, buttons, and input boxes ([TextBox: ...]) from the active app on screen (requires Accessibility Service). Set include_coordinates=true for browser/drag-and-drop games (like Infinite Craft), canvases, or when duplicate items appear in a list and on a workspace.",
            params = listOf(
                Param(
                    "include_coordinates",
                    "boolean",
                    "If true, include screen resolution [Screen: WxH] and @(x, y) pixel center coordinates for every visible element (default false)",
                    required = false,
                ),
            ),
        ),
        ToolSpec(
            name = "capture_screen_vision",
            description = "Capture a live visual screenshot of the current phone screen (Android 11+ Accessibility Service) and attach it as an image so you can see graphics, icons, game canvases, charts, and non-text UI. Use when read_screen text is not enough.",
        ),
        ToolSpec(
            name = "tap_screen",
            description = "Tap or click text, a button, a label, or exact (x, y) pixel coordinates on screen (requires Accessibility Service).",
            params = listOf(
                Param("target", "string", "Text or button label to tap (omit when tapping by x and y)", required = false),
                Param("x", "integer", "Optional X pixel coordinate to tap", required = false),
                Param("y", "integer", "Optional Y pixel coordinate to tap", required = false),
            ),
        ),
        ToolSpec(
            name = "drag_screen",
            description = "Press, hold, and drag an element or coordinate across the screen and drop it onto another element, 'workspace'/'board'/'center', or (to_x, to_y) pixel coordinates (requires Accessibility Service). Use this to place and combine elements in browser drag-and-drop games like Infinite Craft, move sliders, or reorder items.",
            params = listOf(
                Param("from", "string", "Source item text/label to drag (e.g. 'Water', 'Fire'). Omit if using from_x and from_y.", required = false),
                Param("to", "string", "Destination item text/label to drop onto (e.g. 'Water'), or 'workspace'/'board'/'center' to drop onto the open canvas area. Omit if using to_x and to_y.", required = false),
                Param("from_x", "integer", "Optional start X pixel coordinate", required = false),
                Param("from_y", "integer", "Optional start Y pixel coordinate", required = false),
                Param("to_x", "integer", "Optional drop X pixel coordinate", required = false),
                Param("to_y", "integer", "Optional drop Y pixel coordinate", required = false),
                Param("duration_ms", "integer", "Optional drag duration in ms (250-1500, default 480)", required = false),
            ),
        ),
        ToolSpec(
            name = "run_screen_steps",
            description = "Execute a multi-step sequence of UI actions (drag, tap, long_press, type, scroll, wait, back) in a single batch without waiting for a model round-trip between steps (requires Accessibility Service). Ideal for multi-step flows, recipes, forms, or repeated drags.",
            params = listOf(
                Param(
                    name = "steps",
                    type = "array",
                    description = "Ordered list of action strings. Supported formats: 'drag <from> -> <to>' (use 'workspace' to drop onto open canvas), 'tap <target>', 'long_press <target>', 'type <text>' or 'type <text> in <field>', 'scroll down|up', 'wait <ms>', 'back'.",
                    required = true,
                    itemsType = "string",
                ),
                Param("delay_ms", "integer", "Pause in ms between steps (50-3000, default 350)", required = false),
                Param("continue_on_error", "boolean", "If true, keep running remaining steps if one fails (default false)", required = false),
            ),
        ),
        ToolSpec(
            name = "wait",
            description = "Pause briefly (1-10 seconds) to let a webpage, game animation, or app finish loading before reading or interacting.",
            params = listOf(
                Param("seconds", "integer", "Seconds to wait (1 to 10, default 2)", required = false),
            ),
        ),
        ToolSpec(
            name = "long_press_screen",
            description = "Long-press (press and hold) text, a message, or an item visible on screen to open context menus (requires Accessibility Service).",
            params = listOf(Param("target", "string", "Text or label to long-press")),
        ),
        ToolSpec(
            name = "type_text",
            description = "Type or enter text into a text box / input field on screen via Accessibility Service. Can optionally target a specific field by hint/label, append to existing text, or press Send/Enter.",
            params = listOf(
                Param("text", "string", "Text to type into the text box"),
                Param("field", "string", "Optional hint, label, or placeholder of the text box (e.g. 'Search', 'Message')", required = false),
                Param("append", "boolean", "If true, append to existing text instead of replacing it (default false)", required = false),
                Param("submit", "boolean", "If true, press Enter/Search/Send after typing (default false)", required = false),
            ),
        ),
        ToolSpec(
            name = "paste_text",
            description = "Paste the current clipboard text into the focused or targeted text box on screen (requires Accessibility Service).",
            params = listOf(
                Param("field", "string", "Optional hint or label of the target text box", required = false),
                Param("submit", "boolean", "If true, press Enter/Search/Send after pasting (default false)", required = false),
            ),
        ),
        ToolSpec(
            name = "clear_text_field",
            description = "Clear all text inside the focused or targeted text box on screen (requires Accessibility Service).",
            params = listOf(
                Param("field", "string", "Optional hint or label of the target text box", required = false),
            ),
        ),
        ToolSpec(
            name = "scroll_screen",
            description = "Scroll the active app up or down on screen (requires Accessibility Service).",
            params = listOf(Param("direction", "string", "Scroll direction", enumValues = listOf("down", "up"))),
        ),
        ToolSpec(
            name = "swipe_screen",
            description = "Swipe left, right, up, or down across the screen (requires Accessibility Service).",
            params = listOf(Param("direction", "string", "Swipe direction", enumValues = listOf("left", "right", "up", "down"))),
        ),
        ToolSpec("press_home", "Press the phone Home button (requires Accessibility Service)."),
        ToolSpec("press_back", "Press the phone Back button (requires Accessibility Service)."),
        ToolSpec("open_recents", "Open the phone recent apps view (requires Accessibility Service)."),
        ToolSpec("open_notifications", "Pull down the phone notification shade (requires Accessibility Service)."),
        ToolSpec("open_quick_settings", "Open the phone quick settings panel (requires Accessibility Service)."),
        ToolSpec("lock_screen", "Lock the phone screen immediately (requires Accessibility Service, Android 9+)."),
        ToolSpec("take_screenshot", "Take a screenshot of the phone screen (requires Accessibility Service, Android 9+)."),
    )

    fun step(name: String, lang: Lang): String = when (name) {
        "open_app" -> lang.t("Opening app…", "Avataan sovellusta…")
        "open_website" -> lang.t("Opening website…", "Avataan sivua…")
        "web_search_in_browser" -> lang.t("Searching Google…", "Avataan Google-haku…")
        "play_on_youtube" -> lang.t("Searching YouTube…", "Haetaan YouTubesta…")
        "play_on_spotify" -> lang.t("Playing on Spotify…", "Soitetaan Spotifyssa…")
        "set_volume" -> lang.t("Setting volume…", "Asetetaan äänenvoimakkuus…")
        "volume_adjust" -> lang.t("Adjusting volume…", "Säädetään äänenvoimakkuutta…")
        "media_control" -> lang.t("Controlling media…", "Ohjataan toistoa…")
        "toggle_flashlight" -> lang.t("Switching flashlight…", "Ohjataan taskulamppua…")
        "set_timer" -> lang.t("Starting timer…", "Käynnistetään ajastin…")
        "set_alarm" -> lang.t("Setting alarm…", "Asetetaan herätys…")
        "wait" -> lang.t("Waiting…", "Odotetaan…")
        "calculate" -> lang.t("Calculating…", "Lasketaan…")
        "clipboard_read" -> lang.t("Reading clipboard…", "Luetaan leikepöytää…")
        "clipboard_write" -> lang.t("Copying to clipboard…", "Kopioidaan leikepöydälle…")
        "open_settings" -> lang.t("Opening device settings…", "Avataan puhelimen asetukset…")
        "get_datetime" -> lang.t("Checking time…", "Tarkistetaan kellonaika…")
        "system_status" -> lang.t("Checking device status…", "Tarkistetaan puhelimen tila…")
        "remember" -> lang.t("Saving note…", "Tallennetaan muistiinpano…")
        "recall" -> lang.t("Reading notes…", "Haetaan muistiinpanot…")
        "flip_coin" -> lang.t("Flipping coin…", "Heitetään kolikkoa…")
        "roll_dice" -> lang.t("Rolling dice…", "Heitetään noppaa…")
        "read_screen" -> lang.t("Reading screen…", "Luetaan ruudun sisältöä…")
        "capture_screen_vision" -> lang.t("Viewing screen…", "Katsotaan ruutua…")
        "tap_screen" -> lang.t("Tapping screen…", "Painetaan ruudulta…")
        "drag_screen" -> lang.t("Dragging on screen…", "Vedetään ruudulla…")
        "run_screen_steps" -> lang.t("Running screen steps…", "Suoritetaan näytön vaiheita…")
        "long_press_screen" -> lang.t("Long-pressing screen…", "Painetaan pitkään…")
        "type_text" -> lang.t("Typing into text box…", "Kirjoitetaan tekstikenttään…")
        "paste_text" -> lang.t("Pasting into text box…", "Liitetään tekstikenttään…")
        "clear_text_field" -> lang.t("Clearing text box…", "Tyhjennetään tekstikenttä…")
        "scroll_screen" -> lang.t("Scrolling screen…", "Vieritetään ruutua…")
        "swipe_screen" -> lang.t("Swiping screen…", "Pyyhkäistään ruutua…")
        "press_home" -> lang.t("Going Home…", "Mennään kotivalikkoon…")
        "press_back" -> lang.t("Going Back…", "Mennään takaisin…")
        "open_recents" -> lang.t("Opening Recents…", "Avataan viimeisimmät…")
        "open_notifications" -> lang.t("Opening notifications…", "Avataan ilmoitukset…")
        "open_quick_settings" -> lang.t("Opening quick settings…", "Avataan pika-asetukset…")
        "lock_screen" -> lang.t("Locking screen…", "Lukitaan näyttö…")
        "take_screenshot" -> lang.t("Taking screenshot…", "Otetaan kuvakaappaus…")
        else -> lang.t("Working: $name…", "Työskennellään: $name…")
    }
}
