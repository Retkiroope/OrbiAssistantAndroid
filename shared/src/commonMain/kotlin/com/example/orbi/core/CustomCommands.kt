package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class CustomCommand(
    val id: String = UUID.randomUUID().toString(),
    val trigger: String,
    val sentence: String,
)

enum class CommandParamKind {
    NONE,
    APP,
    VOLUME_PERCENT,
    TIMER_DURATION,
    ALARM_TIME,
    SETTINGS_PAGE,
    YOUTUBE_QUERY,
    WEB_QUERY,
    NOTE_TEXT,
    WAIT_SECONDS,
}

data class CommandBlock(
    val labelEn: String,
    val labelFi: String,
    val snippetEn: String,
    val snippetFi: String,
    val paramKind: CommandParamKind = CommandParamKind.NONE,
) {
    fun label(lang: Lang): String = if (lang == Lang.FI) labelFi else labelEn
    fun snippet(lang: Lang): String = if (lang == Lang.FI) snippetFi else snippetEn
}

object CustomCommands {
    /** Parameterized click-to-customize command blocks (app, volume %, timer, alarm, settings, search, note). */
    val PARAM_BLOCKS: List<CommandBlock> = listOf(
        CommandBlock("Open <app>", "Avaa <sovellus>", "open spotify", "avaa spotify", CommandParamKind.APP),
        CommandBlock("Volume <%>", "Ääni <%>", "set volume to 50", "äänenvoimakkuus 50", CommandParamKind.VOLUME_PERCENT),
        CommandBlock("Timer <time>", "Ajastin <aika>", "timer 5 minutes", "ajastin 5 minuuttia", CommandParamKind.TIMER_DURATION),
        CommandBlock("Alarm <time>", "Herätys <aika>", "alarm 07:00", "herätys 07:00", CommandParamKind.ALARM_TIME),
        CommandBlock("Settings <page>", "Asetukset <sivu>", "open wifi settings", "avaa wifi asetukset", CommandParamKind.SETTINGS_PAGE),
        CommandBlock("YouTube <search>", "YouTube <haku>", "youtube lofi", "etsi youtubesta lofi", CommandParamKind.YOUTUBE_QUERY),
        CommandBlock("Google <search>", "Google <haku>", "google weather", "googlaa sää", CommandParamKind.WEB_QUERY),
        CommandBlock("Remember <note>", "Muista <asia>", "remember buy milk", "muista osta maitoa", CommandParamKind.NOTE_TEXT),
        CommandBlock("Wait <sec>", "Odota <s/min>", "wait 3 seconds", "odota 3 sekuntia", CommandParamKind.WAIT_SECONDS),
    )

    /** One-tap zero-parameter instant command blocks. */
    val INSTANT_BLOCKS: List<CommandBlock> = listOf(
        CommandBlock("Mute", "Mykistä", "mute", "mykistä"),
        CommandBlock("Vol +", "Ääni +", "volume up", "ääntä kovemmalle"),
        CommandBlock("Vol -", "Ääni -", "volume down", "ääntä hiljemmalle"),
        CommandBlock("Pause music", "Pysäytä musiikki", "pause music", "pysäytä musiikki"),
        CommandBlock("Play music", "Jatka musiikkia", "play music", "jatka musiikkia"),
        CommandBlock("Next song", "Seuraava biisi", "next song", "seuraava kappale"),
        CommandBlock("Flashlight on", "Taskulamppu päälle", "flashlight on", "taskulamppu päälle"),
        CommandBlock("Flashlight off", "Taskulamppu pois", "flashlight off", "taskulamppu pois"),
        CommandBlock("Time", "Kello", "what time is it", "paljonko kello on"),
        CommandBlock("Battery", "Akku", "battery", "akku"),
        CommandBlock("Clipboard", "Leikepöytä", "clipboard", "leikepöytä"),
        CommandBlock("Flip coin", "Heitä kolikko", "flip a coin", "heitä kolikko"),
        CommandBlock("Roll dice", "Heitä noppa", "roll dice", "heitä noppaa"),
    )

    /** All blocks combined (default snippets parse offline). */
    val BLOCKS: List<CommandBlock> = PARAM_BLOCKS + INSTANT_BLOCKS

    val APP_PRESETS: List<String> = listOf(
        "Spotify", "YouTube", "WhatsApp", "Maps", "Camera",
        "Chrome", "Instagram", "Discord", "Netflix", "Telegram",
    )

    val SETTINGS_PAGES: List<Triple<String, String, String>> = listOf(
        Triple("Wi-Fi", "Wi-Fi", "wifi"),
        Triple("Bluetooth", "Bluetooth", "bluetooth"),
        Triple("Display", "Näyttö", "display"),
        Triple("Sound", "Äänet", "sound"),
        Triple("Battery", "Akku", "battery"),
        Triple("Apps", "Sovellukset", "apps"),
    )

    fun buildParamSnippet(kind: CommandParamKind, value: String, lang: Lang, unit: String = "min"): String {
        val clean = value.trim()
        return when (kind) {
            CommandParamKind.APP -> {
                val app = clean.ifEmpty { "Spotify" }
                if (lang == Lang.FI) "avaa $app" else "open $app"
            }
            CommandParamKind.VOLUME_PERCENT -> {
                val pct = (clean.toIntOrNull() ?: 50).coerceIn(0, 100)
                if (lang == Lang.FI) "äänenvoimakkuus $pct" else "set volume to $pct"
            }
            CommandParamKind.TIMER_DURATION -> {
                val amt = (clean.toIntOrNull() ?: 5).coerceIn(1, 999)
                val unitWord = when (unit) {
                    "sec" -> if (lang == Lang.FI) "sekuntia" else if (amt == 1) "second" else "seconds"
                    "hr" -> if (lang == Lang.FI) "tuntia" else if (amt == 1) "hour" else "hours"
                    else -> if (lang == Lang.FI) "minuuttia" else if (amt == 1) "minute" else "minutes"
                }
                if (lang == Lang.FI) "ajastin $amt $unitWord" else "timer $amt $unitWord"
            }
            CommandParamKind.ALARM_TIME -> {
                val t = clean.ifEmpty { "07:00" }
                if (lang == Lang.FI) "herätys $t" else "alarm $t"
            }
            CommandParamKind.SETTINGS_PAGE -> {
                val page = clean.ifEmpty { "wifi" }
                if (lang == Lang.FI) "avaa $page asetukset" else "open $page settings"
            }
            CommandParamKind.YOUTUBE_QUERY -> {
                val q = clean.ifEmpty { "lofi" }
                if (lang == Lang.FI) "etsi youtubesta $q" else "youtube $q"
            }
            CommandParamKind.WEB_QUERY -> {
                val q = clean.ifEmpty { "weather" }
                if (lang == Lang.FI) "googlaa $q" else "google $q"
            }
            CommandParamKind.NOTE_TEXT -> {
                val note = clean.ifEmpty { "buy milk" }
                if (lang == Lang.FI) "muista $note" else "remember $note"
            }
            CommandParamKind.WAIT_SECONDS -> {
                val secs = (clean.toIntOrNull() ?: 3).coerceIn(1, 60)
                if (lang == Lang.FI) "odota $secs sekuntia" else if (secs == 1) "wait 1 second" else "wait $secs seconds"
            }
            CommandParamKind.NONE -> clean
        }
    }

    private val POLITE_PREFIX = Regex(
        "^(?:hey\\s+orbi[\\s,]+|orbi[\\s,]+|please\\s+|can\\s+you\\s+|could\\s+you\\s+|voisitko\\s+|voitko\\s+|voisitsä\\s+|ole\\s+hyvä\\s+ja\\s+)+",
        RegexOption.IGNORE_CASE,
    )
    private val POLITE_TRAIL = Regex("[\\s,]+(?:please|thanks|thank you|kiitos|kiitti)[.!?]*$", RegexOption.IGNORE_CASE)

    fun normalizeTrigger(raw: String): String {
        val cleaned = raw.trim()
            .let { POLITE_PREFIX.replace(it, "") }
            .let { POLITE_TRAIL.replace(it, "") }
            .trim('.', ',', '!', '?', ';', ':', ' ')
            .replace(Regex("\\s+"), " ")
            .lowercase()
        return FastCommands.normalizeSpeech(cleaned)
    }

    /**
     * Appends a tapped command block onto an existing editable sentence,
     * joining cleanly with "and" / "ja" so the user can click-click and then readjust freely.
     */
    fun appendSnippet(current: String, snippet: String, lang: Lang): String {
        val cleanSnippet = snippet.trim()
        if (cleanSnippet.isEmpty()) return current
        val trimmed = current.trim()
            .replace(Regex("(?:\\s+(?:and|ja)|[;,])+$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (trimmed.isEmpty()) return cleanSnippet
        val joiner = if (lang == Lang.FI) " ja " else " and "
        return "$trimmed$joiner$cleanSnippet"
    }
}

/**
 * Local JSON persistence for user-created custom instant command macros.
 */
class CustomCommandStore(private val file: File) {

    fun all(): List<CustomCommand> = runCatching {
        if (!file.isFile) return emptyList()
        val arr = JSONArray(file.readText(Charsets.UTF_8))
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { UUID.randomUUID().toString() }
                val trigger = o.optString("trigger").trim()
                val sentence = o.optString("sentence").trim()
                if (trigger.isNotEmpty() && sentence.isNotEmpty()) {
                    add(CustomCommand(id = id, trigger = trigger, sentence = sentence))
                }
            }
        }
    }.getOrElse { emptyList() }

    fun save(trigger: String, sentence: String, existingId: String? = null): CustomCommand? {
        val cleanTrigger = trigger.trim().replace(Regex("\\s+"), " ")
        val cleanSentence = sentence.trim().replace(Regex("\\s+"), " ")
        if (cleanTrigger.length < 2 || cleanSentence.isEmpty()) return null

        val normTrigger = CustomCommands.normalizeTrigger(cleanTrigger)
        val current = all().toMutableList()
        val matchIdx = current.indexOfFirst { cmd ->
            (existingId != null && cmd.id == existingId) ||
                CustomCommands.normalizeTrigger(cmd.trigger) == normTrigger
        }
        val item = CustomCommand(
            id = if (matchIdx >= 0) current[matchIdx].id else (existingId ?: UUID.randomUUID().toString()),
            trigger = cleanTrigger,
            sentence = cleanSentence,
        )
        if (matchIdx >= 0) {
            current[matchIdx] = item
        } else {
            current.add(0, item)
        }
        persist(current)
        return item
    }

    fun remove(id: String) {
        val updated = all().filterNot { it.id == id }
        persist(updated)
    }

    fun match(input: String): CustomCommand? {
        val norm = CustomCommands.normalizeTrigger(input)
        if (norm.isEmpty()) return null
        return all().firstOrNull { CustomCommands.normalizeTrigger(it.trigger) == norm }
    }

    private fun persist(items: List<CustomCommand>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { cmd ->
            arr.put(
                JSONObject()
                    .put("id", cmd.id)
                    .put("trigger", cmd.trigger)
                    .put("sentence", cmd.sentence)
            )
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
