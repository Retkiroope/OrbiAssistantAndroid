package com.example.orbi.core

object VoiceText {
    data class Split(
        val shown: String,
        val voice: String?,
        val inlineThinking: String? = null,
    )

    private val THINK_BLOCK = Regex("(?is)<think>([\\s\\S]*?)</think>")

    fun split(reply: String): Split {
        var working = reply.trim()
        val thinkParts = mutableListOf<String>()
        working = THINK_BLOCK.replace(working) { match ->
            val t = match.groupValues[1].trim()
            if (t.isNotEmpty()) thinkParts.add(t)
            ""
        }.trim()
        val inlineThinking = thinkParts.joinToString("\n\n").ifBlank { null }

        if (!working.startsWith("VOICE:", ignoreCase = true)) {
            return Split(working, null, inlineThinking)
        }
        val nl = working.indexOf('\n')
        val voice = (if (nl < 0) working.substring(6) else working.substring(6, nl)).trim()
        val shown = if (nl < 0) voice else working.substring(nl + 1).trim()
        return Split(shown.ifEmpty { voice }, voice.ifEmpty { null }, inlineThinking)
    }

    fun speakable(
        reply: String,
        spoken: Boolean,
        readTyped: Boolean,
        summaryOnly: Boolean = true,
    ): String? {
        val s = split(reply)
        if (!spoken && !readTyped) return null
        return if (summaryOnly) {
            s.voice ?: plain(s.shown).ifBlank { null }
        } else {
            plain(s.shown).ifBlank { s.voice }
        }
    }

    fun plain(text: String): String = text
        .replace(THINK_BLOCK, " ")
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("https?://\\S+"), " ")
        .replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[-*+]\\s+"), "")
        .replace(Regex("(?m)^\\s*\\|.*\\|\\s*$"), " ")
        .replace(Regex("[*_~>#|]"), "")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{2,}"), "\n")
        .trim()

    /**
     * Splits text into natural speech chunks so Android TTS starts speaking the first sentence
     * immediately while queuing remaining sentences seamlessly.
     */
    fun sentences(text: String): List<String> {
        val raw = text.split(Regex("(?<=[.!?])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        for (chunk in raw) {
            if (chunk.length <= 180) {
                out.add(chunk)
            } else {
                chunk.split(Regex("(?<=[,;:])\\s+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { out.add(it) }
            }
        }
        return out
    }
}
