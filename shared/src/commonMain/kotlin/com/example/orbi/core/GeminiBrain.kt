package com.example.orbi.core

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Gemini & Gemma REST API brain with primary + secondary key rotation, smart busy-wait retry
 * countdown on transient 429/500/503 responses (strictly keeping the user's chosen model without
 * silent fallback), reasoning/thought extraction, Gemma compatibility, and phone tool calling.
 */
class GeminiBrain(
    private val apiKey: String,
    override val model: String,
    private val tools: ToolRunner,
    private val secondaryApiKey: String = "",
    private val keyLabel: String = "",
    private val thinkingLevel: ThinkingLevel = ThinkingLevel.AUTO,
    private val http: HttpPost = OkHttpPost,
    private val streamHttp: ((url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit) -> Pair<Int, String>)? = null,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Brain {
    override val provider: Provider = Provider.GEMINI

    override fun respond(ask: Ask): Reply {
        val activeKeys = listOf(apiKey, secondaryApiKey)
            .map { it.trim().replace(Regex("\\s+"), "") }
            .filter { it.isNotBlank() }
        if (activeKeys.isEmpty()) {
            throw BrainError(
                ask.lang.t(
                    "No Gemini API key yet. Add your free key from aistudio.google.com in Settings.",
                    "Gemini API -avainta ei ole vielä. Lisää ilmainen avain (aistudio.google.com) Asetuksissa.",
                )
            )
        }

        val system = SystemPrompt.build(
            modelId = model,
            maker = provider.maker,
            lang = ask.lang,
            notes = ask.notes,
            accessibilityEnabled = ask.accessibilityEnabled,
            summaryVoice = ask.summaryVoice,
            customTemplate = ask.customCloudPrompt,
        )

        val isGemma = model.lowercase().startsWith("gemma-")
        val contents = JSONArray()
        for (t in ask.history) {
            if (t.role == "note") continue
            val histText = buildString {
                if (t.attachments.isNotEmpty()) {
                    append("[Attached: ")
                    append(t.attachments.joinToString(", ") { it.name })
                    append("]")
                    if (t.text.isNotBlank()) append('\n')
                }
                append(t.text)
            }.trim()
            if (histText.isBlank()) continue
            contents.put(textContent(if (t.role == "assistant") "model" else "user", histText))
        }
        val promptBody = ask.text.ifBlank {
            ask.lang.t(
                "Please inspect and help with the attached item(s).",
                "Tutki liitteet ja auta niiden kanssa.",
            )
        }
        val finalUserText = if (isGemma) {
            "Instructions:\n$system\n\nUser message:\n${SystemPrompt.tag(promptBody, ask.spoken)}"
        } else {
            SystemPrompt.tag(promptBody, ask.spoken)
        }
        if (ask.attachments.isEmpty()) {
            contents.put(textContent("user", finalUserText))
        } else {
            val parts = JSONArray()
            for (att in ask.attachments) {
                when {
                    !att.textContent.isNullOrEmpty() -> {
                        parts.put(
                            JSONObject().put(
                                "text",
                                "[Attached file: ${att.name}]\n```\n${att.textContent}\n```"
                            )
                        )
                    }
                    !att.base64Data.isNullOrEmpty() -> {
                        parts.put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject().apply {
                                    put("mimeType", att.mimeType)
                                    put("data", att.base64Data)
                                }
                            )
                        )
                    }
                    else -> {
                        parts.put(JSONObject().put("text", "[Attached: ${att.name}]"))
                    }
                }
            }
            parts.put(JSONObject().put("text", finalUserText))
            contents.put(JSONObject().apply {
                put("role", "user")
                put("parts", parts)
            })
        }

        var usedModel = model
        val collectedThoughts = mutableListOf<String>()
        var totalInputTokens = 0
        var totalOutputTokens = 0
        var totalCachedTokens = 0

        val modelShort = Models.shortLabel(model)
        val connectTarget = if (keyLabel.isNotBlank()) "$modelShort ($keyLabel)" else modelShort
        val streamTracker = StreamProgressTracker(ask, modelShort)
        val effectiveThinking = Models.effectiveThinkingLevel(Provider.GEMINI, model, thinkingLevel.id)
        var allowThinking = !isGemma && effectiveThinking != ThinkingLevel.AUTO
        val activeStreamFn = streamHttp ?: if (http === OkHttpPost) OkHttpPost::postStream else null

        repeat(Brain.MAX_ROUNDS) { round ->
            if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                throw CancellationException("Stopped by user")
            }
            ask.onStep(
                if (round == 0) {
                    ask.lang.t("Connecting to $connectTarget…", "Yhdistetään: $connectTarget…")
                } else {
                    ask.lang.t("Processing tool results…", "Käsitellään työkalujen tuloksia…")
                }
            )
            val data = if (activeStreamFn != null) {
                postStream(
                    system = system,
                    contents = contents,
                    targetModel = model,
                    keys = activeKeys,
                    ask = ask,
                    tracker = streamTracker,
                    streamFn = activeStreamFn,
                    initialIncludeThinking = allowThinking,
                    effectiveThinking = effectiveThinking,
                    onThinkingRejected = { allowThinking = false },
                )
            } else {
                post(
                    system = system,
                    contents = contents,
                    targetModel = model,
                    keys = activeKeys,
                    ask = ask,
                    initialIncludeThinking = allowThinking,
                    effectiveThinking = effectiveThinking,
                    onThinkingRejected = { allowThinking = false },
                )
            }

            data.optJSONObject("usageMetadata")?.let { u ->
                totalInputTokens += u.optInt("promptTokenCount", 0)
                totalOutputTokens += u.optInt("candidatesTokenCount", 0) + u.optInt("thoughtsTokenCount", 0)
                totalCachedTokens += u.optInt("cachedContentTokenCount", 0)
            }

            data.optString("modelVersion").takeIf { it.isNotBlank() }?.let { usedModel = it }

            val candidates = data.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                val why = data.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotBlank() }
                throw BrainError(
                    ask.lang.t(
                        "Gemini returned no answer (${why ?: "empty response"}).",
                        "Gemini ei palauttanut vastausta (${why ?: "tyhjä vastaus"}).",
                    )
                )
            }

            val cand = candidates.getJSONObject(0)
            val content = cand.optJSONObject("content") ?: JSONObject().apply {
                put("role", "model")
                put("parts", JSONArray())
            }
            if (!content.has("role")) content.put("role", "model")
            contents.put(content)

            val parts = content.optJSONArray("parts") ?: JSONArray()
            val functionCalls = mutableListOf<JSONObject>()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) {
                    val t = p.optString("text").trim()
                    if (t.isNotEmpty()) collectedThoughts.add(t)
                    continue
                }
                p.optJSONObject("functionCall")?.let { functionCalls.add(it) }
            }

            if (functionCalls.isEmpty()) {
                val texts = buildList {
                    for (i in 0 until parts.length()) {
                        val p = parts.optJSONObject(i) ?: continue
                        if (p.optBoolean("thought", false)) continue
                        val txt = p.optString("text").trim()
                        if (txt.isNotEmpty()) add(txt)
                    }
                }
                return Reply(
                    text = texts.joinToString("\n"),
                    model = usedModel,
                    thinking = collectedThoughts.joinToString("\n\n").ifBlank { null },
                    usage = TokenUsage(
                        inputTokens = totalInputTokens,
                        outputTokens = totalOutputTokens,
                        cachedInputTokens = totalCachedTokens,
                    ),
                )
            }

            val resultParts = JSONArray()
            for (call in functionCalls) {
                if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                    throw CancellationException("Stopped by user")
                }
                val name = call.optString("name")
                val args = call.optJSONObject("args") ?: JSONObject()
                ask.onStep(PhoneTools.step(name, ask.lang))
                val result = try {
                    tools.run(name, args)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    "Error: ${e.message}"
                }
                if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                    throw CancellationException("Stopped by user")
                }
                val imgMatch = Regex("^\\[\\[SCREEN_IMAGE_JPEG_BASE64:([A-Za-z0-9+/=]+)\\]\\]\\n?").find(result)
                val cleanResult = if (imgMatch != null) result.removeRange(imgMatch.range) else result
                resultParts.put(
                    JSONObject().apply {
                        put(
                            "functionResponse",
                            JSONObject().apply {
                                put("name", name)
                                put("response", JSONObject().apply { put("result", cleanResult) })
                            }
                        )
                    }
                )
                if (imgMatch != null) {
                    resultParts.put(
                        JSONObject().apply {
                            put(
                                "inlineData",
                                JSONObject().apply {
                                    put("mimeType", "image/jpeg")
                                    put("data", imgMatch.groupValues[1])
                                }
                            )
                        }
                    )
                }
            }
            contents.put(JSONObject().apply {
                put("role", "user")
                put("parts", resultParts)
            })
        }

        throw BrainError(
            ask.lang.t(
                "Paused after ${Brain.MAX_ROUNDS} tool steps — say \"continue\" to keep going.",
                "Keskeytettiin ${Brain.MAX_ROUNDS} työvaiheen jälkeen — sano \"jatka\" jatkaaksesi.",
            )
        )
    }

    private fun buildRequestBody(
        system: String,
        contents: JSONArray,
        isGemma: Boolean,
        includeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
    ): String = JSONObject().apply {
        if (!isGemma) {
            put(
                "systemInstruction",
                JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", system)))
                }
            )
            put("tools", declarations())
            if (includeThinking && effectiveThinking != ThinkingLevel.AUTO) {
                val thinkingCfg = when (effectiveThinking) {
                    ThinkingLevel.OFF -> JSONObject().put("thinkingBudget", 0)
                    else -> JSONObject()
                        .put("thinkingLevel", effectiveThinking.name)
                        .put("includeThoughts", true)
                }
                put("generationConfig", JSONObject().put("thinkingConfig", thinkingCfg))
            }
        }
        put("contents", contents)
    }.toString()

    private fun postStream(
        system: String,
        contents: JSONArray,
        targetModel: String,
        keys: List<String>,
        ask: Ask,
        tracker: StreamProgressTracker,
        streamFn: (url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit) -> Pair<Int, String>,
        initialIncludeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
        onThinkingRejected: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        var lastErr = ""
        val isGemma = targetModel.lowercase().startsWith("gemma-")
        var useThinking = initialIncludeThinking

        for ((keyIndex, k) in keys.withIndex()) {
            var code = 0
            val maxRetries = RETRY_WAITS_SEC.size
            var attempt = 0

            while (attempt <= maxRetries) {
                val body = buildRequestBody(system, contents, isGemma, useThinking, effectiveThinking)
                val textBuf = StringBuilder()
                val thoughtBuf = StringBuilder()
                val functionCallParts = mutableListOf<JSONObject>()
                var latestUsage: JSONObject? = null
                var latestModelVersion: String? = null
                var latestPromptFeedback: JSONObject? = null
                var streamApiErr: String? = null

                val (respCode, errText) = try {
                    streamFn(
                        STREAM_API.format(targetModel),
                        mapOf(
                            "Content-Type" to "application/json",
                            "Accept" to "text/event-stream",
                            "x-goog-api-key" to k,
                        ),
                        body,
                    ) { rawLine ->
                        val line = rawLine.trim()
                        if (!line.startsWith("data:")) return@streamFn
                        val payload = line.removePrefix("data:").trim()
                        if (payload.isEmpty() || payload == "[DONE]") return@streamFn
                        val chunk = runCatching { JSONObject(payload) }.getOrNull() ?: return@streamFn
                        if (chunk.has("error")) {
                            streamApiErr = extractApiError(payload, 500)
                            return@streamFn
                        }
                        chunk.optJSONObject("usageMetadata")?.let { latestUsage = it }
                        chunk.optString("modelVersion").takeIf { it.isNotBlank() }?.let { latestModelVersion = it }
                        chunk.optJSONObject("promptFeedback")?.let { latestPromptFeedback = it }
                        val cand = chunk.optJSONArray("candidates")?.optJSONObject(0) ?: return@streamFn
                        val parts = cand.optJSONObject("content")?.optJSONArray("parts") ?: return@streamFn
                        for (i in 0 until parts.length()) {
                            val p = parts.optJSONObject(i) ?: continue
                            when {
                                p.optBoolean("thought", false) -> {
                                    val t = p.optString("text")
                                    if (t.isNotEmpty()) {
                                        thoughtBuf.append(t)
                                        tracker.onThinkingDelta(t)
                                    }
                                }
                                p.has("functionCall") -> {
                                    functionCallParts.add(p)
                                    val fnName = p.optJSONObject("functionCall")?.optString("name").orEmpty()
                                    if (fnName.isNotBlank()) {
                                        ask.onStep(PhoneTools.step(fnName, lang))
                                    }
                                }
                                p.has("text") -> {
                                    val t = p.optString("text")
                                    if (t.isNotEmpty()) {
                                        textBuf.append(t)
                                        tracker.onTextDelta(t)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    throw BrainError(
                        lang.t(
                            "Network error contacting Google API ($targetModel): ${e.message}",
                            "Verkkovirhe Google API -yhteydessä ($targetModel): ${e.message}",
                        )
                    )
                }
                code = respCode

                if (code in 200..299 && (streamApiErr == null || textBuf.isNotEmpty() || functionCallParts.isNotEmpty())) {
                    tracker.flushFinalPreview()
                    val mergedParts = JSONArray()
                    if (thoughtBuf.isNotEmpty()) {
                        mergedParts.put(JSONObject().apply {
                            put("thought", true)
                            put("text", thoughtBuf.toString())
                        })
                    }
                    if (textBuf.isNotEmpty()) {
                        mergedParts.put(JSONObject().put("text", textBuf.toString()))
                    }
                    functionCallParts.forEach { mergedParts.put(it) }
                    return JSONObject().apply {
                        latestUsage?.let { put("usageMetadata", it) }
                        latestModelVersion?.let { put("modelVersion", it) }
                        latestPromptFeedback?.let { put("promptFeedback", it) }
                        if (mergedParts.length() > 0) {
                            put(
                                "candidates",
                                JSONArray().put(
                                    JSONObject().put(
                                        "content",
                                        JSONObject().apply {
                                            put("role", "model")
                                            put("parts", mergedParts)
                                        }
                                    )
                                )
                            )
                        }
                    }
                }

                if (code in 200..299 && streamApiErr != null) {
                    code = 500
                }

                // Automatic HTTP 400 retry without thinkingConfig if an endpoint rejects it
                val initialErrMsg = streamApiErr ?: extractApiError(errText, code)
                if (code == 400 && useThinking && !initialErrMsg.contains("API key", ignoreCase = true)) {
                    useThinking = false
                    onThinkingRejected()
                    continue
                }

                // Automatic fallback to non-streaming :generateContent on HTTP 500 or 503 before retrying
                var effectiveErrRaw = errText
                if (code in BUSY_CODES) {
                    ask.onStep(
                        lang.t(
                            "Stream busy ($code) — falling back to non-streaming $targetModel…",
                            "Striimi ruuhkainen ($code) — kokeillaan suoraa pyyntöä ($targetModel)…",
                        )
                    )
                    val fallbackResp = try {
                        http.post(
                            API.format(targetModel),
                            mapOf("Content-Type" to "application/json", "x-goog-api-key" to k),
                            body,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        null
                    }

                    if (fallbackResp != null) {
                        val (fbCode, fbText) = fallbackResp
                        val fbJson = runCatching { JSONObject(fbText) }.getOrNull()
                        if (fbCode in 200..299 && fbJson != null) {
                            return fbJson
                        }
                        if (fbCode == 400 && useThinking && !extractApiError(fbText, fbCode).contains("API key", ignoreCase = true)) {
                            useThinking = false
                            onThinkingRejected()
                            continue
                        }
                        code = fbCode
                        if (fbText.isNotBlank()) effectiveErrRaw = fbText
                    }
                }

                val errMsg = streamApiErr?.takeIf { effectiveErrRaw == errText } ?: extractApiError(effectiveErrRaw, code)
                lastErr = formatError(code, targetModel, errMsg, lang)

                if (code == 429 && keyIndex < keys.lastIndex) {
                    ask.onStep(
                        lang.t(
                            "Key 1 quota busy (429) — switching to Key 2…",
                            "Avain 1 ruuhkainen (429) — vaihdetaan avaimeen 2…",
                        )
                    )
                    break
                }
                if (code in RETRYABLE_CODES && attempt < maxRetries) {
                    val hintedSec = parseRetryDelaySeconds(effectiveErrRaw)
                    val waitSec = (hintedSec ?: RETRY_WAITS_SEC[attempt]).coerceIn(1, 20)
                    for (remaining in waitSec downTo 1) {
                        ask.onStep(
                            lang.t(
                                "Busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                                "Ruuhkaa ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
                            )
                        )
                        sleep(1000L)
                    }
                    attempt++
                    continue
                }
                break
            }
            if (code == 400 || code == 404) break
        }
        throw BrainError(lastErr)
    }

    private fun post(
        system: String,
        contents: JSONArray,
        targetModel: String,
        keys: List<String>,
        ask: Ask,
        initialIncludeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
        onThinkingRejected: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        var lastErr = ""
        val isGemma = targetModel.lowercase().startsWith("gemma-")
        var useThinking = initialIncludeThinking

        // Try each configured key with smart busy-wait retry countdown on 429/500/503
        for ((keyIndex, k) in keys.withIndex()) {
            var code = 0
            var text = ""
            val maxRetries = RETRY_WAITS_SEC.size
            var attempt = 0

            while (attempt <= maxRetries) {
                val body = buildRequestBody(system, contents, isGemma, useThinking, effectiveThinking)
                val response = try {
                    http.post(
                        API.format(targetModel),
                        mapOf("Content-Type" to "application/json", "x-goog-api-key" to k),
                        body,
                    )
                } catch (e: Exception) {
                    throw BrainError(
                        lang.t(
                            "Network error contacting Google API ($targetModel): ${e.message}",
                            "Verkkovirhe Google API -yhteydessä ($targetModel): ${e.message}",
                        )
                    )
                }
                code = response.first
                text = response.second

                val json = runCatching { JSONObject(text) }.getOrNull()
                if (code in 200..299 && json != null) return json

                val errMsg = extractApiError(text, code)
                if (code == 400 && useThinking && !errMsg.contains("API key", ignoreCase = true)) {
                    useThinking = false
                    onThinkingRejected()
                    continue
                }
                lastErr = formatError(code, targetModel, errMsg, lang)

                // Immediately rotate to backup key on 429 if available before waiting
                if (code == 429 && keyIndex < keys.lastIndex) {
                    ask.onStep(
                        lang.t(
                            "Key 1 quota busy (429) — switching to Key 2…",
                            "Avain 1 ruuhkainen (429) — vaihdetaan avaimeen 2…",
                        )
                    )
                    break
                }

                // Smart busy-wait retry on 429 / 500 / 503 with live countdown
                if (code in RETRYABLE_CODES && attempt < maxRetries) {
                    val hintedSec = parseRetryDelaySeconds(text)
                    val waitSec = (hintedSec ?: RETRY_WAITS_SEC[attempt]).coerceIn(1, 20)
                    for (remaining in waitSec downTo 1) {
                        ask.onStep(
                            lang.t(
                                "Busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                                "Ruuhkaa ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
                            )
                        )
                        sleep(1000L)
                    }
                    attempt++
                    continue
                }
                break
            }
            if (code == 400 || code == 404) break
        }
        throw BrainError(lastErr)
    }

    private fun parseRetryDelaySeconds(body: String): Int? {
        val m = Regex("\"retryDelay\"\\s*:\\s*\"(\\d+)(?:\\.\\d+)?s\"").find(body)
            ?: Regex("retry in\\s+(\\d+)(?:\\.\\d+)?\\s*s", RegexOption.IGNORE_CASE).find(body)
        return m?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun formatError(code: Int, targetModel: String, errMsg: String, lang: Lang): String {
        val keySuffix = if (keyLabel.isNotBlank()) " [$keyLabel]" else ""
        return when {
            code in BUSY_CODES -> lang.t(
                "Google servers busy ($code) on $targetModel$keySuffix: $errMsg",
                "Googlen palvelimet ruuhkaisia ($code) mallilla $targetModel$keySuffix: $errMsg",
            )
            code == 429 -> lang.t(
                "Quota reached (429) for $targetModel$keySuffix: $errMsg",
                "Kiintiö täynnä (429) mallille $targetModel$keySuffix: $errMsg",
            )
            code == 400 && errMsg.contains("API key", ignoreCase = true) -> lang.t(
                "API key rejected (400) on $targetModel$keySuffix: $errMsg. Use Test Key in Settings to check.",
                "API-avain hylättiin (400) mallilla $targetModel$keySuffix: $errMsg. Tarkista avain Asetuksissa Testaa-napilla.",
            )
            code == 401 || code == 403 -> lang.t(
                "API key was rejected ($code) on $targetModel$keySuffix: $errMsg",
                "API-avain hylättiin ($code) mallilla $targetModel$keySuffix: $errMsg",
            )
            else -> "Gemini $code ($targetModel$keySuffix): $errMsg"
        }
    }

    companion object {
        val RETRY_WAITS_SEC = listOf(2, 5, 10)
        val BUSY_CODES = setOf(500, 503)
        val RETRYABLE_CODES = setOf(429, 500, 503)

        internal fun extractApiError(raw: String, code: Int): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "HTTP $code"
            if (trimmed.startsWith("{")) {
                val err = runCatching { JSONObject(trimmed).optJSONObject("error") }.getOrNull()
                if (err != null) {
                    val msg = err.optString("message", "").trim()
                    val status = err.optString("status", "").trim()
                    if (msg.isNotEmpty()) {
                        return if (status.isNotEmpty() && !msg.contains(status, ignoreCase = true)) {
                            "$status: $msg"
                        } else {
                            msg
                        }
                    }
                }
            }
            if (trimmed.startsWith("[")) {
                val arr = runCatching { JSONArray(trimmed) }.getOrNull()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val err = arr.optJSONObject(i)?.optJSONObject("error") ?: continue
                        val msg = err.optString("message", "").trim()
                        val status = err.optString("status", "").trim()
                        if (msg.isNotEmpty()) {
                            return if (status.isNotEmpty() && !msg.contains(status, ignoreCase = true)) {
                                "$status: $msg"
                            } else {
                                msg
                            }
                        }
                    }
                }
            }
            for (line in trimmed.lineSequence()) {
                val l = line.trim()
                if (l.startsWith("data:")) {
                    val payload = l.removePrefix("data:").trim()
                    if (payload.startsWith("{") || payload.startsWith("[")) {
                        val nested = extractApiError(payload, code)
                        if (nested != "HTTP $code") return nested
                    }
                }
            }
            return trimmed.take(240).ifBlank { "HTTP $code" }
        }
        const val API = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent"
        const val STREAM_API = "https://generativelanguage.googleapis.com/v1beta/models/%s:streamGenerateContent?alt=sse"
        const val LIST_MODELS_API = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=100"

        data class KeyTestResult(
            val ok: Boolean,
            val message: String,
            val modelIds: List<String> = emptyList(),
        )

        fun testKeyAndListModels(apiKey: String, lang: Lang): KeyTestResult {
            val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
            if (cleanKey.isEmpty()) {
                return KeyTestResult(false, lang.t("Key is empty.", "Avain on tyhjä."))
            }
            return try {
                val (code, body) = OkHttpPost.get(LIST_MODELS_API, mapOf("x-goog-api-key" to cleanKey))
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (code in 200..299 && json != null) {
                    val modelsArr = json.optJSONArray("models") ?: JSONArray()
                    val ids = buildList {
                        for (i in 0 until modelsArr.length()) {
                            val m = modelsArr.optJSONObject(i) ?: continue
                            val methods = m.optJSONArray("supportedGenerationMethods")
                            var supportsGenerate = false
                            if (methods != null) {
                                for (j in 0 until methods.length()) {
                                    if (methods.optString(j) == "generateContent") {
                                        supportsGenerate = true
                                        break
                                    }
                                }
                            }
                            if (supportsGenerate) {
                                val id = m.optString("name").substringAfter("models/")
                                if (id.startsWith("gemini-") && !id.startsWith("gemini-2.") && !id.startsWith("gemini-1.")) {
                                    add(id)
                                }
                            }
                        }
                    }
                    KeyTestResult(
                        ok = true,
                        message = lang.t(
                            "Key valid ✓ Found ${ids.size} available models.",
                            "Avain toimii ✓ Löytyi ${ids.size} saatavilla olevaa mallia.",
                        ),
                        modelIds = ids,
                    )
                } else {
                    val err = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                    KeyTestResult(false, "HTTP $code: $err")
                }
            } catch (e: Exception) {
                KeyTestResult(false, lang.t("Network error: ${e.message}", "Verkkovirhe: ${e.message}"))
            }
        }

        fun textContent(role: String, text: String): JSONObject = JSONObject().apply {
            put("role", role)
            put("parts", JSONArray().put(JSONObject().put("text", text)))
        }

        fun declarations(): JSONArray = JSONArray().put(
            JSONObject().apply {
                val fnDecls = JSONArray()
                for (t in PhoneTools.ALL) {
                    fnDecls.put(
                        JSONObject().apply {
                            put("name", t.name)
                            put("description", t.description)
                            if (t.params.isNotEmpty()) {
                                put(
                                    "parameters",
                                    JSONObject().apply {
                                        put("type", "object")
                                        put("properties", t.propertiesJson())
                                        put("required", t.requiredJson())
                                    }
                                )
                            }
                        }
                    )
                }
                put("functionDeclarations", fnDecls)
            }
        )
    }
}
