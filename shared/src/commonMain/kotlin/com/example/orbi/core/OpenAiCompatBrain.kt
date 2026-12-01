package com.example.orbi.core

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI-compatible Chat Completions REST brain powering OpenRouter (free :free models).
 * Supports PhoneTools function calling, smart busy-wait retry countdown on 429/500/502/503,
 * reasoning/thinking extraction, and graceful tool-free retry if a specific free endpoint
 * does not support tools.
 */
class OpenAiCompatBrain(
    override val provider: Provider,
    private val apiKey: String,
    override val model: String,
    private val tools: ToolRunner,
    private val endpoint: String = defaultEndpoint(provider),
    private val thinkingLevel: ThinkingLevel = ThinkingLevel.AUTO,
    private val http: HttpPost = OkHttpPost,
    private val streamHttp: ((url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit) -> Pair<Int, String>)? = null,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Brain {

    override fun respond(ask: Ask): Reply {
        val key = apiKey.trim().replace(Regex("\\s+"), "")
        if (key.isEmpty()) {
            throw BrainError(
                ask.lang.t(
                    "No ${provider.displayName} API key yet. Add your free key from openrouter.ai in Settings.",
                    "${provider.displayName} API -avainta ei ole vielä. Lisää ilmainen avain (openrouter.ai) Asetuksissa.",
                )
            )
        }

        val systemText = SystemPrompt.build(
            modelId = model,
            maker = provider.maker,
            lang = ask.lang,
            notes = ask.notes,
            accessibilityEnabled = ask.accessibilityEnabled,
            summaryVoice = ask.summaryVoice,
            customTemplate = ask.customCloudPrompt,
        )

        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemText)
            })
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
                put(JSONObject().apply {
                    put("role", if (t.role == "assistant") "assistant" else "user")
                    put("content", histText)
                })
            }
            val promptBody = ask.text.ifBlank {
                ask.lang.t(
                    "Please inspect and help with the attached item(s).",
                    "Tutki liitteet ja auta niiden kanssa.",
                )
            }
            val taggedPrompt = SystemPrompt.tag(promptBody, ask.spoken)
            if (ask.attachments.isEmpty()) {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", taggedPrompt)
                })
            } else {
                val contentParts = JSONArray()
                for (att in ask.attachments) {
                    when {
                        !att.textContent.isNullOrEmpty() -> {
                            contentParts.put(
                                JSONObject().apply {
                                    put("type", "text")
                                    put("text", "[Attached file: ${att.name}]\n```\n${att.textContent}\n```")
                                }
                            )
                        }
                        att.isImage && !att.base64Data.isNullOrEmpty() -> {
                            contentParts.put(
                                JSONObject().apply {
                                    put("type", "image_url")
                                    put(
                                        "image_url",
                                        JSONObject().put("url", "data:${att.mimeType};base64,${att.base64Data}")
                                    )
                                }
                            )
                        }
                        att.isPdf && !att.base64Data.isNullOrEmpty() -> {
                            contentParts.put(
                                JSONObject().apply {
                                    put("type", "file")
                                    put(
                                        "file",
                                        JSONObject().apply {
                                            put("filename", att.name)
                                            put("file_data", "data:application/pdf;base64,${att.base64Data}")
                                        }
                                    )
                                }
                            )
                        }
                        else -> {
                            contentParts.put(
                                JSONObject().apply {
                                    put("type", "text")
                                    put("text", "[Attached file: ${att.name} (${att.mimeType})]")
                                }
                            )
                        }
                    }
                }
                contentParts.put(
                    JSONObject().apply {
                        put("type", "text")
                        put("text", taggedPrompt)
                    }
                )
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", contentParts)
                })
            }
        }

        val headers = buildMap {
            put("Content-Type", "application/json")
            put("Authorization", "Bearer $key")
            if (provider == Provider.OPENROUTER) {
                put("HTTP-Referer", "https://orbi.local")
                put("X-Title", "Orbi Android")
            }
        }

        var includeTools = true
        val effectiveThinking = Models.effectiveThinkingLevel(provider, model, thinkingLevel.id)
        var includeReasoning = effectiveThinking != ThinkingLevel.AUTO
        var usedModel = model
        val collectedThinking = mutableListOf<String>()

        val modelShort = Models.shortLabel(model)
        val streamTracker = StreamProgressTracker(ask, modelShort)
        val activeStreamFn = streamHttp ?: if (http === OkHttpPost) OkHttpPost::postStream else null

        repeat(Brain.MAX_ROUNDS) { round ->
            if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                throw CancellationException("Stopped by user")
            }
            ask.onStep(
                if (round == 0) {
                    ask.lang.t("Connecting to $modelShort…", "Yhdistetään: $modelShort…")
                } else {
                    ask.lang.t("Processing tool results…", "Käsitellään työkalujen tuloksia…")
                }
            )
            val json = if (activeStreamFn != null) {
                postStreamWithRetry(
                    headers = headers,
                    messages = messages,
                    initialIncludeTools = includeTools,
                    initialIncludeReasoning = includeReasoning,
                    effectiveThinking = effectiveThinking,
                    ask = ask,
                    tracker = streamTracker,
                    streamFn = activeStreamFn,
                    onToolsUnsupported = { retryWithoutTools -> includeTools = !retryWithoutTools },
                    onReasoningUnsupported = { includeReasoning = false },
                )
            } else {
                postWithRetry(
                    headers = headers,
                    messages = messages,
                    initialIncludeTools = includeTools,
                    initialIncludeReasoning = includeReasoning,
                    effectiveThinking = effectiveThinking,
                    ask = ask,
                    onToolsUnsupported = { retryWithoutTools -> includeTools = !retryWithoutTools },
                    onReasoningUnsupported = { includeReasoning = false },
                )
            }

            json.cleanOptString("model").takeIf { it.isNotBlank() }?.let { usedModel = it }
            val choices = json.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                throw BrainError(
                    ask.lang.t(
                        "${provider.displayName} returned an empty response.",
                        "${provider.displayName} palautti tyhjän vastauksen.",
                    )
                )
            }
            val msg = choices.getJSONObject(0).optJSONObject("message") ?: JSONObject()

            val reasoning = extractReasoningText(msg).trim()
            if (reasoning.isNotEmpty()) collectedThinking.add(reasoning)

            val rawContent = msg.cleanOptString("content")
            val (inlineThink, cleanedContent) = extractInlineThinkBlocks(rawContent)
            if (inlineThink.isNotEmpty()) collectedThinking.add(inlineThink)

            val toolCalls = msg.optJSONArray("tool_calls")
            if (toolCalls == null || toolCalls.length() == 0) {
                return Reply(
                    text = cleanedContent.trim(),
                    model = usedModel,
                    thinking = collectedThinking.joinToString("\n\n").ifBlank { null },
                )
            }

            // Record assistant tool-call turn
            messages.put(msg)

            for (i in 0 until toolCalls.length()) {
                if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                    throw CancellationException("Stopped by user")
                }
                val call = toolCalls.optJSONObject(i) ?: continue
                val callId = call.optString("id")
                val fn = call.optJSONObject("function") ?: continue
                val name = fn.optString("name")
                val argsRaw = fn.optString("arguments", "{}")
                val argsJson = runCatching { JSONObject(argsRaw) }.getOrElse { JSONObject() }

                ask.onStep(PhoneTools.step(name, ask.lang))
                val result = try {
                    tools.run(name, argsJson)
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
                messages.put(JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", callId)
                    put("name", name)
                    put("content", cleanResult)
                })
                if (imgMatch != null) {
                    messages.put(JSONObject().apply {
                        put("role", "user")
                        put(
                            "content",
                            JSONArray().apply {
                                put(JSONObject().put("type", "text").put("text", "Attached live screen screenshot from capture_screen_vision:"))
                                put(
                                    JSONObject()
                                        .put("type", "image_url")
                                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,${imgMatch.groupValues[1]}"))
                                )
                            }
                        )
                    })
                }
            }
        }

        throw BrainError(
            ask.lang.t(
                "Paused after ${Brain.MAX_ROUNDS} tool steps — say \"continue\" to keep going.",
                "Keskeytettiin ${Brain.MAX_ROUNDS} työvaiheen jälkeen — sano \"jatka\" jatkaaksesi.",
            )
        )
    }

    private fun buildReasoningPayload(level: ThinkingLevel): JSONObject? = when (level) {
        ThinkingLevel.AUTO -> null
        ThinkingLevel.OFF -> JSONObject().put("enabled", false)
        ThinkingLevel.MINIMAL, ThinkingLevel.LOW -> JSONObject().put("effort", "low")
        ThinkingLevel.MEDIUM -> JSONObject().put("effort", "medium")
        ThinkingLevel.HIGH -> JSONObject().put("effort", "high")
    }

    private fun postStreamWithRetry(
        headers: Map<String, String>,
        messages: JSONArray,
        initialIncludeTools: Boolean,
        initialIncludeReasoning: Boolean,
        effectiveThinking: ThinkingLevel,
        ask: Ask,
        tracker: StreamProgressTracker,
        streamFn: (url: String, headers: Map<String, String>, body: String, onLine: (String) -> Unit) -> Pair<Int, String>,
        onToolsUnsupported: (Boolean) -> Unit,
        onReasoningUnsupported: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useTools = initialIncludeTools
        var useReasoning = initialIncludeReasoning
        var lastErr = ""
        var attempt = 0

        while (attempt <= maxRetries) {
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("stream", true)
                if (useTools) {
                    put("tools", toolDefinitions())
                    put("tool_choice", "auto")
                }
                if (useReasoning) {
                    buildReasoningPayload(effectiveThinking)?.let { put("reasoning", it) }
                }
            }.toString()

            var respModel = model
            val contentBuf = StringBuilder()
            val reasonBuf = StringBuilder()
            val inlineSplitter = InlineThinkStreamSplitter(
                onThinking = { chunk ->
                    reasonBuf.append(chunk)
                    tracker.onThinkingDelta(chunk)
                },
                onText = { chunk ->
                    contentBuf.append(chunk)
                    tracker.onTextDelta(chunk)
                },
            )
            val tcIds = mutableMapOf<Int, String>()
            val tcNames = mutableMapOf<Int, String>()
            val tcArgs = mutableMapOf<Int, StringBuilder>()
            var streamErr: String? = null

            val (code, errBody) = try {
                streamFn(
                    endpoint,
                    headers + ("Accept" to "text/event-stream"),
                    payload,
                ) { rawLine ->
                    val line = rawLine.trim()
                    if (!line.startsWith("data:")) return@streamFn
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") return@streamFn
                    val evt = runCatching { JSONObject(data) }.getOrNull() ?: return@streamFn
                    evt.optJSONObject("error")?.cleanOptString("message")?.takeIf { it.isNotBlank() }?.let {
                        streamErr = it
                        return@streamFn
                    }
                    evt.cleanOptString("model").takeIf { it.isNotBlank() }?.let { respModel = it }
                    val delta = evt.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                        ?: return@streamFn
                    val rChunk = extractReasoningText(delta, isStreamingDelta = true)
                    if (rChunk.isNotEmpty()) {
                        reasonBuf.append(rChunk)
                        tracker.onThinkingDelta(rChunk)
                    }
                    val cChunk = delta.cleanOptString("content")
                    if (cChunk.isNotEmpty()) {
                        inlineSplitter.feed(cChunk)
                    }
                    val tcArr = delta.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tc = tcArr.optJSONObject(i) ?: continue
                            val idx = tc.optInt("index", i)
                            tc.cleanOptString("id").takeIf { it.isNotBlank() }?.let { tcIds[idx] = it }
                            val fn = tc.optJSONObject("function")
                            fn?.cleanOptString("name")?.takeIf { it.isNotBlank() }?.let { fnName ->
                                if (tcNames[idx] == null) {
                                    ask.onStep(PhoneTools.step(fnName, lang))
                                }
                                tcNames[idx] = fnName
                            }
                            fn?.cleanOptString("arguments")?.takeIf { it.isNotEmpty() }?.let { argPart ->
                                tcArgs.getOrPut(idx) { StringBuilder() }.append(argPart)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                throw BrainError(
                    lang.t(
                        "Network error contacting ${provider.displayName}: ${e.message}",
                        "Verkkovirhe ${provider.displayName}-yhteydessä: ${e.message}",
                    )
                )
            }

            if (code in 200..299 && streamErr == null) {
                inlineSplitter.finish()
                tracker.flushFinalPreview()
                val msgObj = JSONObject().apply {
                    put("role", "assistant")
                    put("content", contentBuf.toString())
                    if (reasonBuf.isNotEmpty()) put("reasoning", reasonBuf.toString())
                    if (tcNames.isNotEmpty()) {
                        put(
                            "tool_calls",
                            JSONArray().apply {
                                for (idx in tcNames.keys.sorted()) {
                                    put(JSONObject().apply {
                                        put("id", tcIds[idx] ?: "call_$idx")
                                        put("type", "function")
                                        put(
                                            "function",
                                            JSONObject().apply {
                                                put("name", tcNames[idx].orEmpty())
                                                put("arguments", tcArgs[idx]?.toString().orEmpty().ifBlank { "{}" })
                                            }
                                        )
                                    })
                                }
                            }
                        )
                    }
                }
                return JSONObject().apply {
                    put("model", respModel)
                    put("choices", JSONArray().put(JSONObject().put("message", msgObj)))
                }
            }

            val rawBody = streamErr ?: errBody
            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            val errMsg = json?.optJSONObject("error")?.cleanOptString("message")?.takeIf { it.isNotBlank() } ?: streamErr ?: "HTTP $code"
            if (useTools && (code == 400 || code == 404) &&
                (errMsg.contains("tool", ignoreCase = true) || errMsg.contains("function", ignoreCase = true))
            ) {
                useTools = false
                onToolsUnsupported(true)
                continue
            }
            if (useReasoning && code == 400) {
                useReasoning = false
                onReasoningUnsupported()
                continue
            }

            lastErr = when (code) {
                401, 403 -> lang.t(
                    "${provider.displayName} API key was rejected ($code). Check it in Settings.",
                    "${provider.displayName} API -avain hylättiin ($code). Tarkista se Asetuksissa.",
                )
                402 -> lang.t(
                    "${provider.displayName}: \"$model\" requires paid credits. Pick OpenRouter Auto Free or tap Refresh in Model Picker for currently free models.",
                    "${provider.displayName}: \"$model\" vaatii maksullisia krediittejä. Valitse OpenRouter Auto Free tai hae ilmaiset mallit mallivalikosta.",
                )
                404 -> lang.t(
                    "${provider.displayName} 404: \"$model\" is unavailable on your plan. Open Model Picker → ${provider.displayName} → Refresh to load live free models.",
                    "${provider.displayName} 404: \"$model\" ei ole käytettävissä tililläsi. Avaa mallivalikko → ${provider.displayName} → Hae nähdäksesi toimivat mallit.",
                )
                429 -> lang.t(
                    "${provider.displayName} rate limit reached (429): $errMsg",
                    "${provider.displayName} -raja täynnä (429): $errMsg",
                )
                else -> "${provider.displayName} $code ($model): $errMsg"
            }

            if (code in RETRYABLE_CODES && attempt < maxRetries) {
                val waitSec = RETRY_WAITS_SEC[attempt]
                for (remaining in waitSec downTo 1) {
                    ask.onStep(
                        lang.t(
                            "${provider.displayName} busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                            "${provider.displayName} ruuhkainen ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
                        )
                    )
                    sleep(1000L)
                }
                attempt++
                continue
            }
            break
        }
        throw BrainError(lastErr)
    }

    private fun postWithRetry(
        headers: Map<String, String>,
        messages: JSONArray,
        initialIncludeTools: Boolean,
        initialIncludeReasoning: Boolean,
        effectiveThinking: ThinkingLevel,
        ask: Ask,
        onToolsUnsupported: (Boolean) -> Unit,
        onReasoningUnsupported: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useTools = initialIncludeTools
        var useReasoning = initialIncludeReasoning
        var lastErr = ""
        var attempt = 0

        while (attempt <= maxRetries) {
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                if (useTools) {
                    put("tools", toolDefinitions())
                    put("tool_choice", "auto")
                }
                if (useReasoning) {
                    buildReasoningPayload(effectiveThinking)?.let { put("reasoning", it) }
                }
            }.toString()

            val (code, rawBody) = try {
                http.post(endpoint, headers, payload)
            } catch (e: Exception) {
                throw BrainError(
                    lang.t(
                        "Network error contacting ${provider.displayName}: ${e.message}",
                        "Verkkovirhe ${provider.displayName}-yhteydessä: ${e.message}",
                    )
                )
            }

            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (code in 200..299 && json != null) return json

            val errMsg = json?.optJSONObject("error")?.cleanOptString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"

            // If a specific free model rejects tools (400/404), retry seamlessly as plain chat
            if (useTools && (code == 400 || code == 404) &&
                (errMsg.contains("tool", ignoreCase = true) || errMsg.contains("function", ignoreCase = true))
            ) {
                useTools = false
                onToolsUnsupported(true)
                continue
            }
            if (useReasoning && code == 400) {
                useReasoning = false
                onReasoningUnsupported()
                continue
            }

            lastErr = when (code) {
                401, 403 -> lang.t(
                    "${provider.displayName} API key was rejected ($code). Check it in Settings.",
                    "${provider.displayName} API -avain hylättiin ($code). Tarkista se Asetuksissa.",
                )
                402 -> lang.t(
                    "${provider.displayName}: \"$model\" requires paid credits. Pick OpenRouter Auto Free or tap Refresh in Model Picker for currently free models.",
                    "${provider.displayName}: \"$model\" vaatii maksullisia krediittejä. Valitse OpenRouter Auto Free tai hae ilmaiset mallit mallivalikosta.",
                )
                404 -> lang.t(
                    "${provider.displayName} 404: \"$model\" is unavailable on your plan. Open Model Picker → ${provider.displayName} → Refresh to load live free models.",
                    "${provider.displayName} 404: \"$model\" ei ole käytettävissä tililläsi. Avaa mallivalikko → ${provider.displayName} → Hae nähdäksesi toimivat mallit.",
                )
                429 -> lang.t(
                    "${provider.displayName} rate limit reached (429): $errMsg",
                    "${provider.displayName} -raja täynnä (429): $errMsg",
                )
                else -> "${provider.displayName} $code ($model): $errMsg"
            }

            if (code in RETRYABLE_CODES && attempt < maxRetries) {
                val waitSec = RETRY_WAITS_SEC[attempt]
                for (remaining in waitSec downTo 1) {
                    ask.onStep(
                        lang.t(
                            "${provider.displayName} busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                            "${provider.displayName} ruuhkainen ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
                        )
                    )
                    sleep(1000L)
                }
                attempt++
                continue
            }
            break
        }
        throw BrainError(lastErr)
    }

    companion object {
        val RETRY_WAITS_SEC = listOf(2, 5, 10)
        val RETRYABLE_CODES = setOf(429, 500, 502, 503)

        private val INLINE_THINK_REGEX = Regex("<think>(.*?)</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        internal fun JSONObject.cleanOptString(key: String): String {
            if (!has(key) || isNull(key)) return ""
            val v = optString(key, "")
            return if (v == "null") "" else v
        }

        internal fun extractReasoningText(obj: JSONObject, isStreamingDelta: Boolean = false): String {
            val direct = obj.cleanOptString("reasoning")
                .ifEmpty { obj.cleanOptString("reasoning_content") }
                .ifEmpty { obj.cleanOptString("thought") }
            if (direct.isNotEmpty()) return direct

            val details = obj.optJSONArray("reasoning_details") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until details.length()) {
                val item = details.optJSONObject(i) ?: continue
                val piece = item.cleanOptString("text")
                    .ifEmpty { item.cleanOptString("summary") }
                    .ifEmpty { item.cleanOptString("reasoning") }
                if (piece.isNotEmpty()) {
                    if (!isStreamingDelta && sb.isNotEmpty() && !sb.last().isWhitespace() && !piece.first().isWhitespace()) {
                        sb.append('\n')
                    }
                    sb.append(piece)
                }
            }
            return sb.toString()
        }

        internal fun extractInlineThinkBlocks(raw: String): Pair<String, String> {
            if (!raw.contains("<think>", ignoreCase = true)) return "" to raw
            val thoughts = mutableListOf<String>()
            val cleaned = INLINE_THINK_REGEX.replace(raw) { m ->
                val body = m.groupValues[1].trim()
                if (body.isNotEmpty()) thoughts.add(body)
                ""
            }
            // Handle an unclosed trailing <think> block if stream ended early
            val openIdx = cleaned.indexOf("<think>", ignoreCase = true)
            return if (openIdx >= 0) {
                val tailThought = cleaned.substring(openIdx + 7).trim()
                if (tailThought.isNotEmpty()) thoughts.add(tailThought)
                thoughts.joinToString("\n\n") to cleaned.substring(0, openIdx)
            } else {
                thoughts.joinToString("\n\n") to cleaned
            }
        }

        fun defaultEndpoint(provider: Provider): String = "https://openrouter.ai/api/v1/chat/completions"

        private const val OPENROUTER_MODELS_URL = "https://openrouter.ai/api/v1/models"
        private val NON_CHAT_TOKENS = listOf(
            "whisper", "tts", "orpheus", "playai", "guard", "embed", "moderation", "audio", "speech", "image",
        )

        fun fetchLiveFreeModels(
            provider: Provider,
            apiKey: String,
            lang: Lang,
        ): GeminiBrain.Companion.KeyTestResult {
            val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
            val headers = buildMap {
                if (cleanKey.isNotEmpty()) put("Authorization", "Bearer $cleanKey")
                put("Accept", "application/json")
            }
            return try {
                val (code, body) = OkHttpPost.get(OPENROUTER_MODELS_URL, headers)
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (code !in 200..299 || json == null) {
                    val err = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                    return GeminiBrain.Companion.KeyTestResult(
                        ok = false,
                        message = "${provider.displayName} ($code): $err",
                    )
                }
                val data = json.optJSONArray("data") ?: JSONArray()
                val ids = buildList {
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val id = item.optString("id").trim()
                        if (id.isEmpty() || id == "openrouter/free") continue
                        val low = id.lowercase()
                        if (NON_CHAT_TOKENS.any { low.contains(it) }) continue

                        val pricing = item.optJSONObject("pricing")
                        val promptCost = pricing?.optString("prompt")?.trim()?.toDoubleOrNull()
                        val completionCost = pricing?.optString("completion")?.trim()?.toDoubleOrNull()
                        val strictlyZero = promptCost != null && completionCost != null &&
                            promptCost == 0.0 && completionCost == 0.0
                        if (id.endsWith(":free") && (pricing == null || strictlyZero)) {
                            add(id)
                        }
                    }
                }.distinct().sortedWith(
                    compareBy<String> { id ->
                        val l = id.lowercase()
                        when {
                            l.contains("gemma") -> 0
                            l.contains("qwen") -> 1
                            l.contains("nemotron") -> 2
                            l.contains("llama") -> 3
                            l.contains("deepseek") -> 4
                            l.contains("mistral") -> 5
                            else -> 6
                        }
                    }.thenBy { it }
                ).take(24)

                if (ids.isEmpty()) {
                    GeminiBrain.Companion.KeyTestResult(
                        ok = true,
                        message = lang.t(
                            "Connected to OpenRouter, but no extra free chat models were returned right now.",
                            "Yhteys OpenRouteriin toimii, mutta ylimääräisiä ilmaisia chat-malleja ei löytynyt juuri nyt.",
                        ),
                        modelIds = emptyList(),
                    )
                } else {
                    GeminiBrain.Companion.KeyTestResult(
                        ok = true,
                        message = lang.t(
                            "Found ${ids.size} live $0 free OpenRouter models.",
                            "Löydettiin ${ids.size} toimivaa 0 € OpenRouter-mallia.",
                        ),
                        modelIds = ids,
                    )
                }
            } catch (e: Exception) {
                GeminiBrain.Companion.KeyTestResult(
                    ok = false,
                    message = lang.t(
                        "Network error loading OpenRouter models: ${e.message}",
                        "Verkkovirhe ladattaessa OpenRouter-malleja: ${e.message}",
                    ),
                )
            }
        }

        fun toolDefinitions(): JSONArray = JSONArray().apply {
            for (t in PhoneTools.ALL) {
                put(
                    JSONObject().apply {
                        put("type", "function")
                        put(
                            "function",
                            JSONObject().apply {
                                put("name", t.name)
                                put("description", t.description)
                                put(
                                    "parameters",
                                    JSONObject().apply {
                                        put("type", "object")
                                        put("properties", t.propertiesJson())
                                        put("required", t.requiredJson())
                                    }
                                )
                            }
                        )
                    }
                )
            }
        }
    }
}

internal class InlineThinkStreamSplitter(
    private val onThinking: (String) -> Unit,
    private val onText: (String) -> Unit,
) {
    private var inThink = false
    private val pending = StringBuilder()

    fun feed(chunk: String) {
        if (chunk.isEmpty()) return
        pending.append(chunk)
        drain(finalFlush = false)
    }

    fun finish() {
        drain(finalFlush = true)
    }

    private fun drain(finalFlush: Boolean) {
        while (pending.isNotEmpty()) {
            val buf = pending.toString()
            if (!inThink) {
                val idx = buf.indexOf(OPEN_TAG, ignoreCase = true)
                if (idx >= 0) {
                    if (idx > 0) onText(buf.substring(0, idx))
                    pending.delete(0, idx + OPEN_TAG.length)
                    if (pending.startsWith("\r\n")) pending.delete(0, 2)
                    else if (pending.startsWith("\n")) pending.delete(0, 1)
                    inThink = true
                    continue
                }
                if (finalFlush) {
                    onText(buf)
                    pending.setLength(0)
                    return
                }
                val hold = partialSuffixLength(buf, OPEN_TAG)
                val emitLen = buf.length - hold
                if (emitLen > 0) {
                    onText(buf.substring(0, emitLen))
                    pending.delete(0, emitLen)
                }
                return
            } else {
                val idx = buf.indexOf(CLOSE_TAG, ignoreCase = true)
                if (idx >= 0) {
                    if (idx > 0) onThinking(buf.substring(0, idx))
                    pending.delete(0, idx + CLOSE_TAG.length)
                    if (pending.startsWith("\r\n")) pending.delete(0, 2)
                    else if (pending.startsWith("\n")) pending.delete(0, 1)
                    inThink = false
                    continue
                }
                if (finalFlush) {
                    onThinking(buf)
                    pending.setLength(0)
                    return
                }
                val hold = partialSuffixLength(buf, CLOSE_TAG)
                val emitLen = buf.length - hold
                if (emitLen > 0) {
                    onThinking(buf.substring(0, emitLen))
                    pending.delete(0, emitLen)
                }
                return
            }
        }
    }

    private fun partialSuffixLength(text: String, tag: String): Int {
        val maxCheck = minOf(text.length, tag.length - 1)
        for (len in maxCheck downTo 1) {
            if (text.regionMatches(text.length - len, tag, 0, len, ignoreCase = true)) {
                return len
            }
        }
        return 0
    }

    private companion object {
        const val OPEN_TAG = "<think>"
        const val CLOSE_TAG = "</think>"
    }
}
