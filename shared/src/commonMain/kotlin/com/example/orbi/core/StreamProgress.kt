package com.example.orbi.core

/**
 * Tracks real-time streamed text & reasoning chunks across cloud and local models,
 * emitting concise bilingual live steps (reasoning, writing response, creating/writing
 * named files with live line counts) and throttled live text previews.
 */
class StreamProgressTracker(
    private val ask: Ask,
    private val modelDisplayName: String,
) {
    private val lang = ask.lang
    private val textBuf = StringBuilder()
    private val thinkBuf = StringBuilder()

    private var announcedThinking = false
    private var announcedWriting = false
    private var lastTextEmitMs = 0L
    private var lastThinkEmitMs = 0L
    private var lastFileStepEmitMs = 0L

    private var insideFence = false
    private var activeFenceFile: String? = null
    private var activeFenceStartIndex = 0
    private var lastScannedPos = 0

    fun onThinkingDelta(delta: String) {
        if (delta.isEmpty()) return
        thinkBuf.append(delta)
        if (!announcedThinking) {
            announcedThinking = true
            ask.onStep(lang.t("$modelDisplayName is reasoning…", "$modelDisplayName päättelee…"))
        }
        val now = System.currentTimeMillis()
        if (now - lastThinkEmitMs >= 100L) {
            lastThinkEmitMs = now
            ask.onStreamThinking(thinkBuf.toString())
        }
    }

    fun onTextDelta(delta: String) {
        if (delta.isEmpty()) return
        textBuf.append(delta)
        if (!announcedWriting) {
            announcedWriting = true
            ask.onStep(lang.t("Writing response…", "Kirjoitetaan vastausta…"))
        }
        scanForFileMilestones()
        val now = System.currentTimeMillis()
        if (now - lastTextEmitMs >= 80L) {
            lastTextEmitMs = now
            val preview = cleanPreview(textBuf.toString())
            if (preview.isNotEmpty()) {
                ask.onStreamText(preview)
            }
        }
    }

    fun flushFinalPreview() {
        if (thinkBuf.isNotEmpty()) {
            ask.onStreamThinking(thinkBuf.toString())
        }
        val preview = cleanPreview(textBuf.toString())
        if (preview.isNotEmpty()) {
            ask.onStreamText(preview)
        }
    }

    private fun scanForFileMilestones() {
        val full = textBuf.toString()
        while (true) {
            val nl = full.indexOf('\n', lastScannedPos)
            if (nl < 0) break
            val line = full.substring(lastScannedPos, nl).trim()
            val nextPos = nl + 1
            if (line.startsWith("```")) {
                if (!insideFence) {
                    insideFence = true
                    activeFenceStartIndex = nextPos
                    val header = line.removePrefix("```").trim()
                    activeFenceFile = extractFenceLabel(header)
                    lastFileStepEmitMs = System.currentTimeMillis()
                    ask.onStep(
                        lang.t(
                            "Writing ${activeFenceFile}…",
                            "Kirjoitetaan tiedostoa ${activeFenceFile}…",
                        )
                    )
                } else {
                    val fileLabel = activeFenceFile ?: lang.t("code", "koodia")
                    val body = full.substring(activeFenceStartIndex, lastScannedPos)
                    val lines = if (body.isBlank()) 0 else body.count { it == '\n' } + 1
                    insideFence = false
                    activeFenceFile = null
                    ask.onStep(
                        lang.t(
                            "Created $fileLabel ($lines lines)",
                            "Luotiin $fileLabel ($lines riviä)",
                        )
                    )
                }
            }
            lastScannedPos = nextPos
        }

        if (insideFence) {
            val now = System.currentTimeMillis()
            if (now - lastFileStepEmitMs >= 450L) {
                lastFileStepEmitMs = now
                val body = full.substring(activeFenceStartIndex.coerceAtMost(full.length))
                val lines = if (body.isBlank()) 0 else body.count { it == '\n' } + 1
                val fileLabel = activeFenceFile ?: lang.t("code", "koodia")
                if (lines >= 5) {
                    ask.onStep(
                        lang.t(
                            "Writing $fileLabel ($lines lines)…",
                            "Kirjoitetaan $fileLabel ($lines riviä)…",
                        )
                    )
                }
            }
        }
    }

    private fun cleanPreview(raw: String): String {
        val trimmed = raw.trimStart()
        if (trimmed.isEmpty()) return ""
        // Hide leading VOICE: summary line until newline arrives so users don't see raw VOICE: tag
        if (trimmed.startsWith("VOICE:", ignoreCase = true)) {
            val nl = trimmed.indexOf('\n')
            return if (nl < 0) "" else trimmed.substring(nl + 1).trimStart()
        }
        if (trimmed.length < 6 && "VOICE:".startsWith(trimmed, ignoreCase = true)) {
            return ""
        }
        // Hide inline <think>...</think> while streaming
        val withoutClosedThink = trimmed.replace(THINK_CLOSED_REGEX, "").trimStart()
        val openIdx = withoutClosedThink.indexOf("<think>", ignoreCase = true)
        return if (openIdx >= 0) withoutClosedThink.substring(0, openIdx).trimEnd() else withoutClosedThink
    }

    companion object {
        private val THINK_CLOSED_REGEX = Regex("(?is)<think>[\\s\\S]*?</think>")
        private val ATTR_NAME_REGEX = Regex(
            "(?:file(?:name)?|name|title)\\s*=\\s*[\"']?([A-Za-z0-9._-]+\\.[A-Za-z0-9]{1,8})[\"']?",
            RegexOption.IGNORE_CASE,
        )
        private val FILE_TOKEN_REGEX = Regex("^([A-Za-z0-9._-]+\\.[A-Za-z0-9]{1,8})$")

        private fun extractFenceLabel(header: String): String {
            if (header.isBlank()) return "code"
            ATTR_NAME_REGEX.find(header)?.let { return it.groupValues[1] }
            val colon = header.indexOf(':')
            if (colon > 0 && colon < header.lastIndex) {
                val right = header.substring(colon + 1).trim().trim('"', '\'')
                if (FILE_TOKEN_REGEX.matches(right)) return right
            }
            val parts = header.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.size >= 2 && FILE_TOKEN_REGEX.matches(parts[1].trim('"', '\''))) {
                return parts[1].trim('"', '\'')
            }
            if (parts.size == 1 && FILE_TOKEN_REGEX.matches(parts[0])) {
                return parts[0]
            }
            val lang = parts.firstOrNull().orEmpty().lowercase()
            return when (lang) {
                "html", "htm" -> "HTML file"
                "svg" -> "SVG file"
                "py", "python" -> "Python script"
                "js", "javascript" -> "JavaScript file"
                "ts", "typescript" -> "TypeScript file"
                "kt", "kotlin" -> "Kotlin code"
                "json" -> "JSON file"
                "csv" -> "CSV file"
                "css" -> "CSS file"
                else -> if (lang.isNotBlank()) "$lang code" else "code"
            }
        }
    }
}
