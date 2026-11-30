package com.example.orbi.core

import org.json.JSONObject
import java.io.File

/**
 * Single word token in a speech review draft:
 * - [alternatives] non-empty => uncertain word (underlined blue/cyan for one-tap swap).
 * - [learnedFrom] non-null => auto-corrected by SpeechLearner (underlined green for one-tap undo & forget).
 */
data class WordToken(
    val index: Int,
    val text: String,
    val alternatives: List<String> = emptyList(),
    val learnedFrom: String? = null,
) {
    val isUncertain: Boolean get() = alternatives.isNotEmpty()
    val isAutoFixed: Boolean get() = !learnedFrom.isNullOrBlank()
}

data class SpeechDraftAnalysis(
    val rawPrimary: String,
    val correctedText: String,
    val tokens: List<WordToken>,
)

/**
 * Learns personal speech-to-text corrections whenever the user edits a spoken transcript
 * before sending it (e.g. "avaa spottari" -> "avaa spotify" learns "spottari" -> "spotify"),
 * and aligns multi-candidate Android speech results for Tap-a-Word quick correction.
 */
class SpeechLearner(private val file: File) {

    fun all(): Map<String, String> = runCatching {
        if (!file.isFile) return emptyMap()
        val obj = JSONObject(file.readText(Charsets.UTF_8))
        buildMap {
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next().trim().lowercase()
                val v = obj.optString(k).trim()
                if (k.isNotEmpty() && v.isNotEmpty() && k != v.lowercase()) {
                    put(k, v)
                }
            }
        }
    }.getOrElse { emptyMap() }

    /** Applies all learned corrections (longest keys first) with word-boundary safety. */
    fun apply(transcript: String): String {
        val rules = all()
        if (rules.isEmpty() || transcript.isBlank()) return transcript
        var result = transcript
        val sorted = rules.entries.sortedByDescending { it.key.length }
        for ((wrong, right) in sorted) {
            val pattern = Regex("(?i)(?<!\\p{L})${Regex.escape(wrong)}(?!\\p{L})")
            result = pattern.replace(result, right)
        }
        return result
    }

    /**
     * Analyzes Android's top speech candidates [candidates] (primary first) together with learned rules.
     * - Words replaced by a learned rule are flagged [WordToken.learnedFrom] (shown in green).
     * - Words that differ across speech recognition candidates get [WordToken.alternatives] (shown in blue).
     */
    fun analyzeCandidates(candidates: List<String>): SpeechDraftAnalysis {
        val cleanCandidates = candidates.map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }
        val rawPrimary = cleanCandidates.firstOrNull().orEmpty()
        if (rawPrimary.isEmpty()) {
            return SpeechDraftAnalysis("", "", emptyList())
        }

        val rules = all()
        val primaryWords = rawPrimary.split(" ")
        val altSentences = cleanCandidates.drop(1).map { it.split(" ") }

        // Build per-word alternatives from secondary recognition hypotheses
        val altPerIndex = MutableList(primaryWords.size) { LinkedHashSet<String>() }
        for (altWords in altSentences) {
            if (altWords.size == primaryWords.size) {
                for (i in primaryWords.indices) {
                    val p = stripPunct(primaryWords[i])
                    val a = stripPunct(altWords[i])
                    if (a.isNotEmpty() && !a.equals(p, ignoreCase = true)) {
                        altPerIndex[i].add(altWords[i])
                    }
                }
            } else {
                // Prefix/suffix alignment when candidate lengths differ slightly
                var start = 0
                while (start < primaryWords.size && start < altWords.size &&
                    stripPunct(primaryWords[start]).equals(stripPunct(altWords[start]), ignoreCase = true)
                ) {
                    start++
                }
                var pEnd = primaryWords.lastIndex
                var aEnd = altWords.lastIndex
                while (pEnd >= start && aEnd >= start &&
                    stripPunct(primaryWords[pEnd]).equals(stripPunct(altWords[aEnd]), ignoreCase = true)
                ) {
                    pEnd--
                    aEnd--
                }
                if (start == pEnd && start <= aEnd && (aEnd - start) <= 1) {
                    val span = altWords.subList(start, aEnd + 1).joinToString(" ")
                    if (span.isNotBlank() && !span.equals(primaryWords[start], ignoreCase = true)) {
                        altPerIndex[start].add(span)
                    }
                }
            }
        }

        // Apply multi-word and single-word learned rules while tracking which tokens were auto-fixed
        val sortedRules = rules.entries.sortedByDescending { it.key.length }
        val resultTokens = mutableListOf<WordToken>()
        var idx = 0
        while (idx < primaryWords.size) {
            var matchedRule: Map.Entry<String, String>? = null
            var matchedLen = 0
            for (rule in sortedRules) {
                val ruleWords = rule.key.split(" ")
                if (idx + ruleWords.size <= primaryWords.size) {
                    val slice = (0 until ruleWords.size).all { offset ->
                        stripPunct(primaryWords[idx + offset]).equals(ruleWords[offset], ignoreCase = true)
                    }
                    if (slice) {
                        matchedRule = rule
                        matchedLen = ruleWords.size
                        break
                    }
                }
            }

            if (matchedRule != null) {
                val origSpan = primaryWords.subList(idx, idx + matchedLen).joinToString(" ")
                resultTokens.add(
                    WordToken(
                        index = resultTokens.size,
                        text = matchedRule.value,
                        alternatives = emptyList(),
                        learnedFrom = origSpan,
                    )
                )
                idx += matchedLen
            } else {
                val word = primaryWords[idx]
                val alts = altPerIndex[idx]
                    .map { apply(it) }
                    .filter { !it.equals(word, ignoreCase = true) }
                    .distinct()
                    .take(4)
                resultTokens.add(
                    WordToken(
                        index = resultTokens.size,
                        text = word,
                        alternatives = alts,
                        learnedFrom = null,
                    )
                )
                idx++
            }
        }

        val correctedText = resultTokens.joinToString(" ") { it.text }
        return SpeechDraftAnalysis(
            rawPrimary = rawPrimary,
            correctedText = correctedText,
            tokens = resultTokens,
        )
    }

    /**
     * Compares original spoken text and user-edited text, learning changed word/phrase pairs.
     * Returns the list of newly learned (wrong -> right) pairs.
     */
    fun learnFromEdit(rawSpoken: String, edited: String): List<Pair<String, String>> {
        val rawClean = rawSpoken.trim().replace(Regex("\\s+"), " ")
        val editClean = edited.trim().replace(Regex("\\s+"), " ")
        if (rawClean.isEmpty() || editClean.isEmpty() || rawClean.equals(editClean, ignoreCase = true)) {
            return emptyList()
        }

        val rawWords = rawClean.split(" ")
        val editWords = editClean.split(" ")

        // Strip common prefix and suffix words to isolate the exact edited span
        var start = 0
        while (start < rawWords.size && start < editWords.size &&
            rawWords[start].equals(editWords[start], ignoreCase = true)
        ) {
            start++
        }
        var rawEnd = rawWords.lastIndex
        var editEnd = editWords.lastIndex
        while (rawEnd >= start && editEnd >= start &&
            rawWords[rawEnd].equals(editWords[editEnd], ignoreCase = true)
        ) {
            rawEnd--
            editEnd--
        }

        val wrongSpan = if (start <= rawEnd) {
            rawWords.subList(start, rawEnd + 1).joinToString(" ").trim('.', ',', '!', '?', ';', ':')
        } else ""
        val rightSpan = if (start <= editEnd) {
            editWords.subList(start, editEnd + 1).joinToString(" ").trim('.', ',', '!', '?', ';', ':')
        } else ""

        // Only learn focused corrections (1-3 words, at least 2 chars) so whole-sentence rewrites don't pollute rules
        if (wrongSpan.length < 2 || rightSpan.isEmpty()) return emptyList()
        if (wrongSpan.split(" ").size > 3 || rightSpan.split(" ").size > 3) return emptyList()
        if (wrongSpan.equals(rightSpan, ignoreCase = true)) return emptyList()

        val key = wrongSpan.lowercase()
        val updated = all().toMutableMap()
        updated[key] = rightSpan
        persist(updated)
        return listOf(key to rightSpan)
    }

    fun addRule(heard: String, replacement: String): Boolean {
        val k = stripPunct(heard).trim().lowercase()
        val v = replacement.trim()
        if (k.length < 2 || v.isEmpty() || k == v.lowercase()) return false
        val updated = all().toMutableMap()
        updated[k] = v
        persist(updated)
        return true
    }

    fun removeRule(heard: String) {
        val updated = all().toMutableMap()
        if (updated.remove(stripPunct(heard).trim().lowercase()) != null) {
            persist(updated)
        }
    }

    private fun stripPunct(s: String): String = s.trim('.', ',', '!', '?', ';', ':', '"', '\'')

    private fun persist(rules: Map<String, String>) {
        file.parentFile?.mkdirs()
        val obj = JSONObject()
        rules.forEach { (k, v) -> obj.put(k, v) }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(obj.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
