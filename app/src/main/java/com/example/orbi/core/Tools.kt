package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject

data class Param(
    val name: String,
    val type: String,
    val description: String,
    val required: Boolean = true,
    val enumValues: List<String>? = null,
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
        ToolSpec("read_screen", "Read visible text and input boxes ([TextBox: ...]) from the active app on screen (requires Accessibility Service)."),
        ToolSpec(
            name = "tap_screen",
            description = "Tap or click text, a button, or a label visible on screen (requires Accessibility Service).",
            params = listOf(Param("target", "string", "Text or button label to tap")),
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
        "tap_screen" -> lang.t("Tapping screen…", "Painetaan ruudulta…")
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
