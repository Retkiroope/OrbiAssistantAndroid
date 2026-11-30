package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class QuickCommand(
    val key: String,
    val label: String,
    val prompt: String,
    val useCount: Int = 0,
    val isCustom: Boolean = false,
)

data class CommandSignature(
    val key: String,
    val labelEn: String,
    val labelFi: String,
    val promptEn: String,
    val promptFi: String,
)

private data class UsageRecord(
    val key: String,
    val labelEn: String,
    val labelFi: String,
    val promptEn: String,
    val promptFi: String,
    val count: Int,
    val lastUsed: Long,
)

object CommandUsage {
    val DEFAULT_STARTERS: List<CommandSignature> = listOf(
        CommandSignature("tool:get_datetime", "What time is it?", "Paljonko kello on?", "What time is it?", "Paljonko kello on?"),
        CommandSignature("tool:system_status", "Battery & storage", "Akun tila", "Battery & storage", "Akun tila"),
        CommandSignature("tool:set_timer:300", "Timer 5 minutes", "Ajastin 5 minuuttia", "Timer 5 minutes", "Ajastin 5 minuuttia"),
        CommandSignature("tool:set_volume:50", "Volume 50%", "Äänenvoimakkuus 50%", "Volume 50%", "Äänenvoimakkuus 50"),
        CommandSignature("tool:recall", "Show notes", "Näytä muistiinpanot", "Show notes", "Näytä muistiinpanot"),
        CommandSignature("tool:open_app:spotify", "Open Spotify", "Avaa Spotify", "Open Spotify", "Avaa Spotify"),
    )

    private val APP_DISPLAY_NAMES = mapOf(
        "spotify" to "Spotify",
        "youtube" to "YouTube",
        "whatsapp" to "WhatsApp",
        "instagram" to "Instagram",
        "tiktok" to "TikTok",
        "snapchat" to "Snapchat",
        "telegram" to "Telegram",
        "discord" to "Discord",
        "chrome" to "Chrome",
        "maps" to "Maps",
        "gmail" to "Gmail",
        "camera" to "Camera",
        "netflix" to "Netflix",
        "calendar" to "Calendar",
        "settings" to "Settings",
        "clock" to "Clock",
    )

    fun customKey(id: String): String = "custom:$id"

    fun classifyFast(rawText: String, fast: Fast): CommandSignature? {
        return when (fast) {
            is Fast.Tool -> classifyTool(fast)
            is Fast.CancelTimers -> CommandSignature(
                key = "tool:cancel_timers",
                labelEn = "Cancel timers",
                labelFi = "Peru ajastimet",
                promptEn = "Cancel timers",
                promptFi = "Peru ajastimet",
            )
            is Fast.Chain -> {
                val clean = rawText.trim().replace(Regex("\\s+"), " ")
                if (clean.length !in 2..36) return null
                val label = clean.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                CommandSignature(
                    key = "chain:${clean.lowercase(Locale.ROOT)}",
                    labelEn = label,
                    labelFi = label,
                    promptEn = clean,
                    promptFi = clean,
                )
            }
            is Fast.Delayed, is Fast.NewChat -> null
        }
    }

    private fun classifyTool(tool: Fast.Tool): CommandSignature? {
        return when (tool.name) {
            "get_datetime" -> CommandSignature("tool:get_datetime", "What time is it?", "Paljonko kello on?", "What time is it?", "Paljonko kello on?")
            "system_status" -> CommandSignature("tool:system_status", "Battery & storage", "Akun tila", "Battery & storage", "Akun tila")
            "recall" -> CommandSignature("tool:recall", "Show notes", "Näytä muistiinpanot", "Show notes", "Näytä muistiinpanot")
            "clipboard_read" -> CommandSignature("tool:clipboard_read", "Clipboard", "Leikepöytä", "Clipboard", "Leikepöytä")
            "flip_coin" -> CommandSignature("tool:flip_coin", "Flip a coin", "Heitä kolikko", "Flip a coin", "Heitä kolikko")
            "roll_dice" -> {
                val sides = (tool.args["sides"] as? Number)?.toInt() ?: 6
                val en = if (sides == 6) "Roll dice" else "Roll d$sides"
                val fi = if (sides == 6) "Heitä noppaa" else "Heitä d$sides"
                CommandSignature("tool:roll_dice:$sides", en, fi, en, fi)
            }
            "open_app" -> {
                val rawName = (tool.args["name"] as? String)?.trim().orEmpty()
                if (rawName.isEmpty()) return null
                val norm = rawName.lowercase(Locale.ROOT)
                val display = APP_DISPLAY_NAMES[norm]
                    ?: rawName.split(" ").joinToString(" ") { w ->
                        w.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
                    }
                CommandSignature(
                    key = "tool:open_app:$norm",
                    labelEn = "Open $display",
                    labelFi = "Avaa $display",
                    promptEn = "Open $display",
                    promptFi = "Avaa $display",
                )
            }
            "set_volume" -> {
                val pct = ((tool.args["percent"] as? Number)?.toInt() ?: 50).coerceIn(0, 100)
                if (pct == 0) {
                    CommandSignature("tool:set_volume:0", "Mute", "Mykistä", "Mute", "Mykistä")
                } else {
                    CommandSignature("tool:set_volume:$pct", "Volume $pct%", "Äänenvoimakkuus $pct%", "Volume $pct%", "Äänenvoimakkuus $pct")
                }
            }
            "volume_adjust" -> {
                val dir = (tool.args["direction"] as? String) ?: "up"
                if (dir == "down") {
                    CommandSignature("tool:volume_adjust:down", "Volume down", "Ääni -", "Volume down", "Ääntä hiljemmalle")
                } else {
                    CommandSignature("tool:volume_adjust:up", "Volume up", "Ääni +", "Volume up", "Ääntä kovemmalle")
                }
            }
            "media_control" -> {
                when ((tool.args["action"] as? String) ?: "play") {
                    "pause" -> CommandSignature("tool:media_control:pause", "Pause music", "Pysäytä musiikki", "Pause music", "Pysäytä musiikki")
                    "next" -> CommandSignature("tool:media_control:next", "Next song", "Seuraava biisi", "Next song", "Seuraava biisi")
                    "previous" -> CommandSignature("tool:media_control:previous", "Previous song", "Edellinen biisi", "Previous song", "Edellinen biisi")
                    "stop" -> CommandSignature("tool:media_control:stop", "Stop music", "Lopeta musiikki", "Stop music", "Lopeta musiikki")
                    else -> CommandSignature("tool:media_control:play", "Play music", "Jatka musiikkia", "Play music", "Jatka musiikkia")
                }
            }
            "toggle_flashlight" -> {
                when ((tool.args["mode"] as? String) ?: "toggle") {
                    "on" -> CommandSignature("tool:flashlight:on", "Flashlight on", "Taskulamppu päälle", "Flashlight on", "Taskulamppu päälle")
                    "off" -> CommandSignature("tool:flashlight:off", "Flashlight off", "Taskulamppu pois", "Flashlight off", "Taskulamppu pois")
                    else -> CommandSignature("tool:flashlight:toggle", "Flashlight", "Taskulamppu", "Flashlight", "Taskulamppu")
                }
            }
            "set_timer" -> {
                val secs = (tool.args["seconds"] as? Number)?.toInt() ?: 0
                if (secs <= 0) return null
                val (durEn, durFi) = formatTimerUnits(secs)
                CommandSignature(
                    key = "tool:set_timer:$secs",
                    labelEn = "Timer $durEn",
                    labelFi = "Ajastin $durFi",
                    promptEn = "Timer $durEn",
                    promptFi = "Ajastin $durFi",
                )
            }
            "set_alarm" -> {
                val h = ((tool.args["hour"] as? Number)?.toInt() ?: return null).coerceIn(0, 23)
                val m = ((tool.args["minute"] as? Number)?.toInt() ?: 0).coerceIn(0, 59)
                val hhmm = String.format(Locale.US, "%02d:%02d", h, m)
                CommandSignature("tool:set_alarm:$hhmm", "Alarm $hhmm", "Herätys $hhmm", "Alarm $hhmm", "Herätys $hhmm")
            }
            "open_settings" -> {
                val page = (tool.args["page"] as? String)?.lowercase(Locale.ROOT) ?: "wifi"
                val (en, fi) = when (page) {
                    "bluetooth" -> "Bluetooth settings" to "Bluetooth-asetukset"
                    "display" -> "Display settings" to "Näyttöasetukset"
                    "sound" -> "Sound settings" to "Ääniasetukset"
                    "battery" -> "Battery settings" to "Akkuasetukset"
                    "apps" -> "Apps settings" to "Sovellusasetukset"
                    else -> "Wi-Fi settings" to "Wi-Fi-asetukset"
                }
                CommandSignature("tool:open_settings:$page", en, fi, "Open $page settings", "Avaa $page asetukset")
            }
            "take_screenshot" -> CommandSignature("tool:take_screenshot", "Screenshot", "Kuvakaappaus", "Screenshot", "Kuvakaappaus")
            "read_screen" -> CommandSignature("tool:read_screen", "Read screen", "Lue näyttö", "Read screen", "Lue näyttö")
            "press_home" -> CommandSignature("tool:press_home", "Home", "Koti", "Home", "Koti")
            // Skip one-off inputs like notes, math calculations, web searches, and screen taps
            else -> null
        }
    }

    private fun formatTimerUnits(secs: Int): Pair<String, String> = when {
        secs % 3600 == 0 -> {
            val h = secs / 3600
            (if (h == 1) "1 hour" else "$h hours") to (if (h == 1) "1 tunti" else "$h tuntia")
        }
        secs % 60 == 0 -> {
            val m = secs / 60
            (if (m == 1) "1 minute" else "$m minutes") to (if (m == 1) "1 minuutti" else "$m minuuttia")
        }
        else -> {
            (if (secs == 1) "1 second" else "$secs seconds") to (if (secs == 1) "1 sekunti" else "$secs sekuntia")
        }
    }
}

/**
 * Tracks how frequently each instant command (custom or built-in) is executed
 * so New Chat and the Home-button popup always surface the user's most-used commands first.
 */
class CommandUsageStore(private val file: File) {

    fun recordCustom(cmd: CustomCommand, nowMs: Long = System.currentTimeMillis()) {
        val key = CommandUsage.customKey(cmd.id)
        val records = loadAll().toMutableMap()
        val prev = records[key]
        records[key] = UsageRecord(
            key = key,
            labelEn = cmd.trigger,
            labelFi = cmd.trigger,
            promptEn = cmd.trigger,
            promptFi = cmd.trigger,
            count = (prev?.count ?: 0) + 1,
            lastUsed = nowMs,
        )
        persist(records.values)
    }

    fun recordFast(rawText: String, fast: Fast, nowMs: Long = System.currentTimeMillis()) {
        val sig = CommandUsage.classifyFast(rawText, fast) ?: return
        val records = loadAll().toMutableMap()
        val prev = records[sig.key]
        records[sig.key] = UsageRecord(
            key = sig.key,
            labelEn = sig.labelEn,
            labelFi = sig.labelFi,
            promptEn = sig.promptEn,
            promptFi = sig.promptFi,
            count = (prev?.count ?: 0) + 1,
            lastUsed = nowMs,
        )
        persist(records.values)
    }

    fun removeKey(key: String) {
        val records = loadAll().toMutableMap()
        if (records.remove(key) != null) {
            persist(records.values)
        }
    }

    /**
     * Returns instant commands ordered by:
     * 1. All used commands (both custom and built-in), sorted by usage count DESC, then recency DESC.
     * 2. Unused custom commands (in saved order).
     * 3. Remaining unused default starter commands.
     */
    fun rankedCommands(
        customCommands: List<CustomCommand>,
        lang: Lang,
        maxItems: Int = 12,
    ): List<QuickCommand> {
        val records = loadAll()

        data class RankedCandidate(
            val item: QuickCommand,
            val lastUsed: Long,
            val tier: Int, // 0 = used, 1 = unused custom, 2 = unused starter
            val originalOrder: Int,
        )

        val candidates = mutableListOf<RankedCandidate>()
        val seenKeys = mutableSetOf<String>()

        // 1. Custom commands (always reflect latest trigger name; skip deleted ones)
        customCommands.forEachIndexed { idx, cmd ->
            val key = CommandUsage.customKey(cmd.id)
            seenKeys.add(key)
            val rec = records[key]
            val count = rec?.count ?: 0
            candidates.add(
                RankedCandidate(
                    item = QuickCommand(
                        key = key,
                        label = cmd.trigger,
                        prompt = cmd.trigger,
                        useCount = count,
                        isCustom = true,
                    ),
                    lastUsed = rec?.lastUsed ?: 0L,
                    tier = if (count > 0) 0 else 1,
                    originalOrder = idx,
                )
            )
        }

        // 2. Recorded built-in commands with usage > 0
        records.values
            .filter { !it.key.startsWith("custom:") && it.count > 0 }
            .forEachIndexed { idx, rec ->
                if (seenKeys.add(rec.key)) {
                    candidates.add(
                        RankedCandidate(
                            item = QuickCommand(
                                key = rec.key,
                                label = if (lang == Lang.FI) rec.labelFi else rec.labelEn,
                                prompt = if (lang == Lang.FI) rec.promptFi else rec.promptEn,
                                useCount = rec.count,
                                isCustom = false,
                            ),
                            lastUsed = rec.lastUsed,
                            tier = 0,
                            originalOrder = idx,
                        )
                    )
                }
            }

        // 3. Remaining default starter commands not yet in the list
        CommandUsage.DEFAULT_STARTERS.forEachIndexed { idx, sig ->
            if (seenKeys.add(sig.key)) {
                candidates.add(
                    RankedCandidate(
                        item = QuickCommand(
                            key = sig.key,
                            label = if (lang == Lang.FI) sig.labelFi else sig.labelEn,
                            prompt = if (lang == Lang.FI) sig.promptFi else sig.promptEn,
                            useCount = 0,
                            isCustom = false,
                        ),
                        lastUsed = 0L,
                        tier = 2,
                        originalOrder = idx,
                    )
                )
            }
        }

        val sorted = candidates.sortedWith(
            compareBy<RankedCandidate> { it.tier }
                .thenByDescending { it.item.useCount }
                .thenByDescending { it.lastUsed }
                .thenByDescending { if (it.tier == 0) it.item.isCustom else false }
                .thenBy { it.originalOrder }
        )

        val minCap = maxOf(maxItems, customCommands.size)
        return sorted.take(minCap).map { it.item }
    }

    private fun loadAll(): Map<String, UsageRecord> = runCatching {
        if (!file.isFile) return emptyMap()
        val arr = JSONArray(file.readText(Charsets.UTF_8))
        buildMap {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("key").trim()
                val count = o.optInt("count", 0)
                if (key.isEmpty() || count <= 0) continue
                val labelEn = o.optString("labelEn").ifBlank { key }
                val labelFi = o.optString("labelFi").ifBlank { labelEn }
                val promptEn = o.optString("promptEn").ifBlank { labelEn }
                val promptFi = o.optString("promptFi").ifBlank { labelFi }
                put(
                    key,
                    UsageRecord(
                        key = key,
                        labelEn = labelEn,
                        labelFi = labelFi,
                        promptEn = promptEn,
                        promptFi = promptFi,
                        count = count,
                        lastUsed = o.optLong("lastUsed", 0L),
                    )
                )
            }
        }
    }.getOrElse { emptyMap() }

    private fun persist(records: Collection<UsageRecord>) {
        file.parentFile?.mkdirs()
        val trimmed = records.sortedWith(
            compareByDescending<UsageRecord> { it.count }.thenByDescending { it.lastUsed }
        ).take(MAX_STORED)
        val arr = JSONArray()
        for (r in trimmed) {
            arr.put(
                JSONObject()
                    .put("key", r.key)
                    .put("labelEn", r.labelEn)
                    .put("labelFi", r.labelFi)
                    .put("promptEn", r.promptEn)
                    .put("promptFi", r.promptFi)
                    .put("count", r.count)
                    .put("lastUsed", r.lastUsed)
            )
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private companion object {
        const val MAX_STORED = 80
    }
}
