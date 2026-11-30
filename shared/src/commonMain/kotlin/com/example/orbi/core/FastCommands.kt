package com.example.orbi.core

sealed class Fast {
    data class Tool(val name: String, val args: Map<String, Any>) : Fast()
    data class Chain(val steps: List<Tool>) : Fast()
    data class Delayed(val delaySeconds: Int, val inner: Tool, val label: String) : Fast()
    data object CancelTimers : Fast()
    data object NewChat : Fast()
}

/**
 * Instant zero-latency commands that run locally with no API key required.
 * Supports bilingual English + Finnish, phonetic speech-recognition repair,
 * chained multi-step commands ("volume 30 and pause music"), delayed actions
 * ("mute in 10 minutes"), offline math/unit conversions, flashlight, clipboard, and more.
 */
object FastCommands {
    private val POLITE = Regex(
        "^(?:hey\\s+orbi[\\s,]+|orbi[\\s,]+|please\\s+|can\\s+you\\s+|could\\s+you\\s+|would\\s+you\\s+|voisitko\\s+|voitko\\s+|voisitsä\\s+|pystytkö\\s+|ole\\s+hyvä\\s+ja\\s+)+",
        RegexOption.IGNORE_CASE,
    )
    private val TRAIL = Regex("[\\s,]+(?:please|thanks|thank you|kiitos|kiitti)[.!?]*$", RegexOption.IGNORE_CASE)
    private val DOMAIN = Regex(
        "^(?:https?://)?(?:www\\.)?[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9-]+)*\\.(?:com|org|net|io|dev|ai|app|gg|tv|fi|se|de|uk|eu|co|me|xyz|info)(?:/\\S*)?$",
        RegexOption.IGNORE_CASE,
    )
    private val CHAIN_SPLIT = Regex(
        "(?:,\\s*(?:and\\s+then|and\\s+also|after\\s+that|then|also|plus|and|ja\\s+sitten|ja\\s+myös|sen\\s+jälkeen|sitten|myös|sekä|ja)\\s+)" +
            "|(?:\\s+(?:and\\s+then|and\\s+also|after\\s+that|then|also|plus|and|ja\\s+sitten|ja\\s+myös|sen\\s+jälkeen|sitten|myös|sekä|ja)\\s+)" +
            "|(?:\\s*[;&]\\s*)" +
            "|(?:,\\s+)" +
            "|(?:(?<!\\d)\\.\\s+)" +
            "|(?:\\s*\\n+\\s*)",
        RegexOption.IGNORE_CASE,
    )

    val SITES: Map<String, String> = mapOf(
        "youtube" to "https://www.youtube.com",
        "google" to "https://www.google.com",
        "gmail" to "https://mail.google.com",
        "yle" to "https://yle.fi",
        "areena" to "https://areena.yle.fi",
        "ilmatieteen laitos" to "https://www.ilmatieteenlaitos.fi",
        "netflix" to "https://www.netflix.com",
        "facebook" to "https://www.facebook.com",
    )

    private val KNOWN_APPS: Set<String> = setOf(
        "spotify", "camera", "kamera", "youtube", "whatsapp", "instagram", "tiktok", "facebook",
        "twitter", "x", "calculator", "laskin", "clock", "kello", "gallery", "galleria", "photos",
        "kuvat", "settings", "asetukset", "chrome", "browser", "selain", "maps", "kartat", "mail",
        "gmail", "sähköposti", "telegram", "signal", "discord", "reddit", "netflix", "areena",
        "yle", "ruutu", "katsomo", "snapchat",
    )

    private val PHONETIC_FIXES: Map<String, String> = mapOf(
        "spotifai" to "spotify", "spoti fai" to "spotify", "spotifee" to "spotify", "spot high" to "spotify", "spotifi" to "spotify",
        "yutuup" to "youtube", "you tube" to "youtube", "yutuubi" to "youtube", "juutuubi" to "youtube", "youtub" to "youtube",
        "wat sapp" to "whatsapp", "whats app" to "whatsapp", "vatsappi" to "whatsapp", "vat sap" to "whatsapp", "whatapp" to "whatsapp",
        "tik tok" to "tiktok", "tik toki" to "tiktok", "tick tock" to "tiktok",
        "insta gram" to "instagram", "in sta" to "instagram", "insta" to "instagram",
        "g mail" to "gmail", "gmaiil" to "gmail", "gee mail" to "gmail",
        "face book" to "facebook", "feisbuuk" to "facebook",
        "snap chat" to "snapchat", "snäppi" to "snapchat",
        "net flix" to "netflix", "netfliksi" to "netflix",
        "dis cord" to "discord", "tiskord" to "discord",
        "opwn" to "open", "opem" to "open", "openn" to "open",
        "avaas" to "avaa", "avaatko" to "avaa",
        "taymer" to "timer", "tiimeri" to "timer", "tiimer" to "timer",
        "alaarmi" to "alarm", "alaarm" to "alarm", "hälytys" to "alarm",
        "fleshlight" to "flashlight", "fläshlight" to "flashlight",
    )

    private fun levenshtein(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[s1.length][s2.length]
    }

    fun normalizeSpeech(low: String): String {
        var text = low
        for ((wrong, right) in PHONETIC_FIXES) {
            text = text.replace(wrong, right)
        }
        return text
    }

    fun fuzzyApp(word: String): String {
        val clean = word.lowercase().trim()
        val direct = PHONETIC_FIXES[clean] ?: KNOWN_APPS.find { it == clean }
        if (direct != null) return direct
        return KNOWN_APPS.minByOrNull { levenshtein(clean, it) }
            ?.takeIf { levenshtein(clean, it) <= 2 && clean.length >= 4 }
            ?: clean
    }

    fun parse(input: String): Fast? {
        var raw = input.trim().trimEnd('.', '!', '?')
        raw = POLITE.replace(raw, "").let { TRAIL.replace(it, "") }.trim()
        if (raw.isEmpty()) return null

        // 1. Check delayed action first (e.g. "mute in 10 minutes", "in 30 seconds pause music", "mykistä 5 minuutin päästä")
        parseDelayed(raw)?.let { return it }

        // 2. Single command match (checked before chaining so commands like "remember milk and bread" stay intact)
        parseSingle(raw)?.let { return it }

        // 3. Chained multi-step command ("set volume to 30 and pause music", "avaa spotify ja jatka")
        val segments = raw.split(CHAIN_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size in 2..8) {
            val tools = mutableListOf<Fast.Tool>()
            for (seg in segments) {
                val parsed = parseSingle(seg)
                if (parsed is Fast.Tool) {
                    tools.add(parsed)
                } else {
                    return null
                }
            }
            if (tools.size >= 2) return Fast.Chain(tools)
        }

        return null
    }

    private fun parseDelayed(raw: String): Fast.Delayed? {
        val low = normalizeSpeech(raw.lowercase().replace('\u2019', '\''))
        if (Regex("\\b(timer|ajastin)\\b").containsMatchIn(low)) return null

        val durUnit = "(?:hours?|hrs?|h|tuntia|tunti|tunnin|minutes?|mins?|m|minuuttia|minuutti|minuutin|seconds?|secs?|s|sekuntia|sekunti|sekunnin)"
        val durPattern = "((?:\\d+(?:[.,]\\d+)?[\\s-]*$durUnit\\b(?:\\s+(?:and|ja)\\s+)?)+)"

        // English: "<action> in <duration>" or "<action> after <duration>"
        Regex("^(.+?)\\s+(?:in|after)\\s+$durPattern$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val cmdPart = m.groupValues[1].trim()
            val secs = durationSeconds(m.groupValues[2].lowercase())
            val inner = parseSingle(cmdPart)
            if (secs > 0 && inner is Fast.Tool) {
                return Fast.Delayed(secs, inner, cmdPart)
            }
        }
        // English: "in <duration> <action>"
        Regex("^(?:in|after)\\s+$durPattern[,\\s]+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val secs = durationSeconds(m.groupValues[1].lowercase())
            val cmdPart = m.groupValues[2].trim()
            val inner = parseSingle(cmdPart)
            if (secs > 0 && inner is Fast.Tool) {
                return Fast.Delayed(secs, inner, cmdPart)
            }
        }
        // Finnish: "<action> <duration> päästä" / "<action> <duration> kuluttua"
        Regex("^(.+?)\\s+$durPattern\\s+(?:päästä|kuluttua)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val cmdPart = m.groupValues[1].trim()
            val secs = durationSeconds(m.groupValues[2].lowercase())
            val inner = parseSingle(cmdPart)
            if (secs > 0 && inner is Fast.Tool) {
                return Fast.Delayed(secs, inner, cmdPart)
            }
        }
        // Finnish: "<duration> päästä <action>"
        Regex("^$durPattern\\s+(?:päästä|kuluttua)[,\\s]+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val secs = durationSeconds(m.groupValues[1].lowercase())
            val cmdPart = m.groupValues[2].trim()
            val inner = parseSingle(cmdPart)
            if (secs > 0 && inner is Fast.Tool) {
                return Fast.Delayed(secs, inner, cmdPart)
            }
        }
        return null
    }

    private fun parseSingle(rawInput: String): Fast? {
        var raw = rawInput.trim().trimEnd('.', '!', '?')
        raw = POLITE.replace(raw, "").let { TRAIL.replace(it, "") }.trim()
        if (raw.isEmpty()) return null
        val low = normalizeSpeech(raw.lowercase().replace('\u2019', '\''))

        if (low.matches(Regex("new (?:chat|conversation)|uusi keskustelu|uusi"))) return Fast.NewChat

        if (low.matches(Regex("cancel (?:all )?timers?|stop (?:all )?timers?|peru(?:uta)? ajastim(?:et|en)|pysäytä ajastin"))) {
            return Fast.CancelTimers
        }

        // Time & date
        if (low.matches(Regex("(?:what(?:'s| is) the )?time(?: is it)?|what time is it|paljonko kello on|mitä kello on|mikä kello on|kello|pvm|päivämäärä|mikä päivä tänään on|what day is it"))) {
            return Fast.Tool("get_datetime", emptyMap())
        }

        // Explicit wait/delay step inside chained commands ("wait 3 seconds", "odota 3 sekuntia")
        Regex("^(?:wait|delay|odota)\\s+(.+)$", RegexOption.IGNORE_CASE).find(low)?.let { m ->
            val secs = durationSeconds(m.groupValues[1])
            if (secs in 1..60) {
                return Fast.Tool("wait", mapOf("seconds" to secs))
            }
        }

        // Battery & storage status
        if (low.matches(Regex("(?:paljonko\\s+)?akku(?:a)?(?:\\s+on)?(?:\\s+jäljellä)?|akun\\s+(?:varaus|tila)|battery(?:\\s+(?:status|&\\s*storage))?|how\\s+much\\s+battery|järjestelmän\\s+tila|system\\s+status"))) {
            return Fast.Tool("system_status", emptyMap())
        }

        // Flashlight / Torch
        if (low.matches(Regex("(?:turn\\s+)?(?:on\\s+)?(?:the\\s+)?(?:flashlight|torch)(?:\\s+on)?|taskulamppu(?:\\s+päälle)?|valo\\s+päälle"))) {
            val mode = when {
                low.contains("off") || low.contains("pois") -> "off"
                low.contains("on") || low.contains("päälle") -> "on"
                else -> "toggle"
            }
            return Fast.Tool("toggle_flashlight", mapOf("mode" to mode))
        }
        if (low.matches(Regex("(?:turn\\s+)?(?:off\\s+)?(?:the\\s+)?(?:flashlight|torch)\\s+off|turn\\s+off\\s+(?:the\\s+)?(?:flashlight|torch)|taskulamppu\\s+pois|sammuta\\s+taskulamppu|valo\\s+pois"))) {
            return Fast.Tool("toggle_flashlight", mapOf("mode" to "off"))
        }

        // Clipboard read
        if (low.matches(Regex("(?:(?:read|show|what(?:'s| is) on)(?: my| the)?\\s+)?clipboard|lue leikepöytä|mitä leikepöydällä on|leikepöytä"))) {
            return Fast.Tool("clipboard_read", emptyMap())
        }

        // Quick device settings pages
        Regex("^(?:open|avaa)\\s+(wifi|wi-fi|bluetooth|display|näyttö|sound|ääni|äänet|battery|akku|apps|sovellukset)\\s+(?:settings|asetukset)$", RegexOption.IGNORE_CASE)
            .find(low)?.let { m ->
                val page = when (m.groupValues[1]) {
                    "wifi", "wi-fi" -> "wifi"
                    "bluetooth" -> "bluetooth"
                    "display", "näyttö" -> "display"
                    "sound", "ääni", "äänet" -> "sound"
                    "battery", "akku" -> "battery"
                    "apps", "sovellukset" -> "apps"
                    else -> "main"
                }
                return Fast.Tool("open_settings", mapOf("page" to page))
            }

        // Coin flip & Dice roll
        if (low.matches(Regex("flip (?:a )?coin|toss (?:a )?coin|heitä kolikko(?:a)?|kruuna vai klaava"))) {
            return Fast.Tool("flip_coin", emptyMap())
        }
        Regex("^(?:roll (?:a )?(?:d(\\d+)|die|dice)|heitä (?:d(\\d+)|noppaa|noppa))$", RegexOption.IGNORE_CASE).find(low)?.let { m ->
            val sides = (m.groupValues[1].ifBlank { m.groupValues[2] }.toIntOrNull() ?: 6).coerceIn(2, 1000)
            return Fast.Tool("roll_dice", mapOf("sides" to sides))
        }

        // Global navigation, system panels & screenshots
        if (low.matches(Regex("koti|kotisivu|kotivalikko|mene kotiin|palaa kotiin|home|go home|home screen"))) {
            return Fast.Tool("press_home", emptyMap())
        }
        if (low.matches(Regex("takaisin|palaa|go back|back"))) {
            return Fast.Tool("press_back", emptyMap())
        }
        if (low.matches(Regex("viimeisimmät(?: sovellukset)?|recents|recent apps"))) {
            return Fast.Tool("open_recents", emptyMap())
        }
        if (low.matches(Regex("(?:open |show )?notifications|ilmoitukset|avaa ilmoitukset|näytä ilmoitukset"))) {
            return Fast.Tool("open_notifications", emptyMap())
        }
        if (low.matches(Regex("(?:open |show )?quick settings|pika-asetukset|avaa pika-asetukset"))) {
            return Fast.Tool("open_quick_settings", emptyMap())
        }
        if (low.matches(Regex("lock (?:the )?(?:screen|phone)|lukitse (?:näyttö|puhelin|ruutu)"))) {
            return Fast.Tool("lock_screen", emptyMap())
        }
        if (low.matches(Regex("ota (?:kuva|kuvakaappaus|ruudunkaappaus)|kuvakaappaus|ruudunkaappaus|screenshot|take screenshot"))) {
            return Fast.Tool("take_screenshot", emptyMap())
        }

        // Clipboard write, paste, clear & type text into screen text boxes
        Regex("^(?:copy to clipboard|copy|kopioi leikepöydälle|kopioi)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let {
            val payload = it.groupValues[1].trim()
            if (payload.isNotEmpty()) {
                return Fast.Tool("clipboard_write", mapOf("text" to payload))
            }
        }
        if (low.matches(Regex("paste(?: (?:here|clipboard|text|it))?(?: into (?:the )?(?:box|field|text box))?|liitä(?: leikepöydältä| tähän| teksti)?"))) {
            return Fast.Tool("paste_text", emptyMap())
        }
        if (low.matches(Regex("clear (?:the )?(?:text|text box|box|field|input)|tyhjennä (?:kenttä|tekstikenttä|teksti)"))) {
            return Fast.Tool("clear_text_field", emptyMap())
        }
        Regex("^(?:type|syötä|kirjoita\\s+(?:kenttään|tekstikenttään|ruudulle))\\s+(.+?)\\s+(?:and\\s+(?:send|submit|search|enter)|ja\\s+(?:lähetä|hae))$", RegexOption.IGNORE_CASE)
            .find(raw)?.let { m ->
                val payload = m.groupValues[1].trim()
                if (payload.isNotEmpty()) {
                    return Fast.Tool("type_text", mapOf("text" to payload, "submit" to true))
                }
            }
        Regex("^(?:type|syötä|kirjoita\\s+(?:kenttään|tekstikenttään|ruudulle))\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let { m ->
            val payload = m.groupValues[1].trim()
            if (payload.isNotEmpty()) {
                return Fast.Tool("type_text", mapOf("text" to payload))
            }
        }

        // Accessibility screen interaction
        if (low.matches(
                Regex(
                    "lue (?:mun |minun |tämä )?(?:näyttö|ruutu|teksti|näytön sisältö|ruudun sisältö|ruudun teksti)|" +
                        "mitä (?:mun |minun |tässä )?(?:näytöllä|ruudulla|näytössä|ruudussa) (?:lukee|on|näkyy)(?: nyt)?|" +
                        "katso (?:näyttöä|ruutua|mitä näytöllä on|mitä ruudulla on)|" +
                        "read (?:the |my |this )?screen(?: text)?|read (?:the )?text(?: on (?:the |my |this )?screen)?|" +
                        "(?:(?:tell me |show me |show )?(?:what's|whats|what is)|describe|check|look at|see|read) (?:on )?(?:the |my |this )?screen(?: right now)?|" +
                        "what do you see(?: on (?:the |my |this )?screen)?"
                )
            )
        ) {
            return Fast.Tool("read_screen", emptyMap())
        }
        Regex("^(?:long press|long-press|hold|paina pitkään|pidä pohjassa)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let {
            val target = it.groupValues[1].trim()
            if (target.isNotEmpty() && !CHAIN_SPLIT.containsMatchIn(target)) {
                return Fast.Tool("long_press_screen", mapOf("target" to target))
            }
        }
        Regex("^(?:paina|napauta|klikkaa|tap|click)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let {
            val target = it.groupValues[1].trim()
            if (target.isNotEmpty() && !CHAIN_SPLIT.containsMatchIn(target)) {
                return Fast.Tool("tap_screen", mapOf("target" to target))
            }
        }
        if (low.matches(Regex("swipe left|pyyhkäise vasemmalle"))) {
            return Fast.Tool("swipe_screen", mapOf("direction" to "left"))
        }
        if (low.matches(Regex("swipe right|pyyhkäise oikealle"))) {
            return Fast.Tool("swipe_screen", mapOf("direction" to "right"))
        }
        if (low.matches(Regex("vieritä|skrollaa|scroll|scroll this reel|vieritä alaspäin|skrollaa alaspäin|scroll down|swipe up|pyyhkäise ylös"))) {
            return Fast.Tool("scroll_screen", mapOf("direction" to "down"))
        }
        if (low.matches(Regex("vieritä ylöspäin|skrollaa ylöspäin|scroll up|swipe down|pyyhkäise alas"))) {
            return Fast.Tool("scroll_screen", mapOf("direction" to "up"))
        }

        // Notes / Memory
        Regex("^(?:muista että|muista|tallenna muistiinpano|remember that|remember)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw)?.let {
            return Fast.Tool("remember", mapOf("fact" to it.groupValues[1].trim()))
        }
        if (low.matches(Regex("mitä muistat|näytä muistiinpanot|muistiinpanot|recall|saved notes|show notes|what do you remember"))) {
            return Fast.Tool("recall", emptyMap())
        }

        // Volume (exact percentage including "volume up 90%", "turn volume down to 20%" + mute + relative up/down)
        Regex("(?:(?:set|change|put|turn|raise|lower|aseta|säädä|nosta|laske)\\s+)?(?:the\\s+)?(?:volume|sound|äänenvoimakkuus|volyymi|äänet|ääni)(?:\\s+(?:up|down|ylös|alas))?(?:\\s+(?:to|at|tasolle))?\\s+(\\d{1,3})\\s*(?:%|percent|prosenttia)?")
            .matchEntire(low)?.let {
                return Fast.Tool("set_volume", mapOf("percent" to it.groupValues[1].toInt().coerceIn(0, 100)))
            }
        if (low.matches(Regex("mute(?: the)?(?: sound| volume| phone)?|mykistä|äänet pois|hiljennä"))) {
            return Fast.Tool("set_volume", mapOf("percent" to 0))
        }
        if (low.matches(Regex("(?:turn )?(?:the )?(?:volume|sound) up|louder|kovemmalle|ääntä kovemmalle|lisää ääntä"))) {
            return Fast.Tool("volume_adjust", mapOf("direction" to "up", "step_percent" to 15))
        }
        if (low.matches(Regex("(?:turn )?(?:the )?(?:volume|sound) down|quieter|softer|hiljemmalle|ääntä hiljemmalle|vähennä ääntä"))) {
            return Fast.Tool("volume_adjust", mapOf("direction" to "down", "step_percent" to 15))
        }

        // Media transport (explicit play vs pause so retries never accidentally pause playback)
        if (low.matches(Regex("(?:play|resume|start)(?: the)?(?: music| song| video| podcast| spotify| playback)?|jatka(?: musiikkia| toistoa)?|soita(?: musiikkia)?"))) {
            return Fast.Tool("media_control", mapOf("action" to "play"))
        }
        if (low.matches(Regex("pause(?: the)?(?: music| song| video| podcast| spotify| playback)?|tauko|pysäytä(?: musiikki| toisto)?"))) {
            return Fast.Tool("media_control", mapOf("action" to "pause"))
        }
        if (low.matches(Regex("(?:next|skip)(?: the)?(?: song| track| video)?|seuraava(?: kappale| biisi)?"))) {
            return Fast.Tool("media_control", mapOf("action" to "next"))
        }
        if (low.matches(Regex("(?:previous|prev|last)(?: song| track| video)?|edellinen(?: kappale| biisi)?"))) {
            return Fast.Tool("media_control", mapOf("action" to "previous"))
        }
        if (low.matches(Regex("stop(?: the)? (?:music|playback|song)|lopeta (?:musiikki|toisto)"))) {
            return Fast.Tool("media_control", mapOf("action" to "stop"))
        }

        // Timer
        if (Regex("\\b(timer|ajastin)\\b").containsMatchIn(low)) {
            val secs = durationSeconds(low)
            if (secs > 0) {
                val label = Regex("\\b(?:for|called|named|nimellä)\\s+([a-zäöå][a-zäöå '\\-]{1,40})$").find(low)?.groupValues?.get(1)
                    ?.takeIf { durationSeconds(it) == 0 }
                return Fast.Tool("set_timer", buildMap {
                    put("seconds", secs)
                    label?.let { put("label", it) }
                })
            }
        }

        // Alarm
        Regex("^(?:(?:set\\s+)?alarm(?:\\s+for)?|herätys(?:\\s+klo)?|hälytys(?:\\s+klo)?)\\s+(\\d{1,2})[:. ](\\d{2})$").find(low)?.let {
            val h = it.groupValues[1].toInt().coerceIn(0, 23)
            val m = it.groupValues[2].toInt().coerceIn(0, 59)
            return Fast.Tool("set_alarm", mapOf("hour" to h, "minute" to m))
        }

        // Offline Math, Percentages & Unit Conversions
        if (OfflineMath.evaluate(raw) != null) {
            return Fast.Tool("calculate", mapOf("expression" to raw))
        }

        // Web, YouTube & Spotify search/play
        Regex("^(?:google|search google for|search (?:the )?web for|googlaa|hae googlesta)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(raw)?.let { return Fast.Tool("web_search_in_browser", mapOf("query" to it.groupValues[1].trim())) }
        (Regex("^(?:play|search|soita|etsi)\\s+(.+?)\\s+(?:on youtube|in youtube|youtubessa|youtubesta)$", RegexOption.IGNORE_CASE).find(raw)
            ?: Regex("^(?:youtube|search youtube for|etsi youtubesta)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw))
            ?.let { return Fast.Tool("play_on_youtube", mapOf("query" to it.groupValues[1].trim())) }
        (Regex("^(?:play|search|soita|etsi)\\s+(.+?)\\s+(?:on spotify|in spotify|spotifyssa|spotifysta)$", RegexOption.IGNORE_CASE).find(raw)
            ?: Regex("^(?:open|launch|start|avaa|käynnistä)\\s+spotify\\s+(?:and|then|ja|sitten)\\s+(?:play|soita)\\s+(.+)$", RegexOption.IGNORE_CASE).find(raw))
            ?.let { m ->
                val q = m.groupValues[1].trim()
                val genericMedia = q.lowercase().matches(Regex("(?:the\\s+)?(?:music|song|songs|podcast|playback|musiikkia|musiikki|toistoa|jotain)"))
                if (q.isNotEmpty() && !genericMedia) {
                    return Fast.Tool("play_on_spotify", mapOf("query" to q))
                }
            }

        // Explicit website
        Regex("^(?:go to|mene sivulle)\\s+(.+)$", RegexOption.IGNORE_CASE).find(low)?.let {
            val target = it.groupValues[1].trim()
            if (DOMAIN.matches(target)) return Fast.Tool("open_website", mapOf("url" to target))
        }

        // Open app / site (never swallow chained clauses like "open spotify and play ..." or full sentences)
        Regex("^(?:open|launch|start|go to|avaa|käynnistä|mene)\\s+(?:my\\s+|the\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(low)?.let {
            val target = it.groupValues[1].trim().removeSuffix(" app").removeSuffix(" sovellus").trim()
            if (target.isEmpty() || target.split(" ").size > 3) return null
            if (CHAIN_SPLIT.containsMatchIn(target)) return null
            if (Regex("\\b(?:and|then|to|for|with|about|ja|sitten|että|kun|play|soita|search|hae|send|lähetä|tell|kerro|find|etsi)\\b", RegexOption.IGNORE_CASE).containsMatchIn(target)) {
                return null
            }
            if (DOMAIN.matches(target)) return Fast.Tool("open_website", mapOf("url" to target))
            return Fast.Tool("open_app", mapOf("name" to fuzzyApp(target)))
        }

        // Single-word app launch
        val fixedSingle = fuzzyApp(low)
        if (KNOWN_APPS.contains(fixedSingle)) {
            return Fast.Tool("open_app", mapOf("name" to fixedSingle))
        }

        return null
    }

    fun durationSeconds(low: String): Int {
        var total = 0.0
        Regex("(\\d+(?:[.,]\\d+)?)[\\s-]*(hours?|hrs?|h|tuntia|tunti|tunnin|minutes?|mins?|m|minuuttia|minuutti|minuutin|seconds?|secs?|s|sekuntia|sekunti|sekunnin)\\b")
            .findAll(low).forEach { m ->
                val n = m.groupValues[1].replace(',', '.').toDouble()
                val u = m.groupValues[2]
                total += when {
                    u.startsWith("h") || u.startsWith("tun") -> n * 3600
                    u.startsWith("s") -> n
                    else -> n * 60
                }
            }
        return total.toInt()
    }
}
