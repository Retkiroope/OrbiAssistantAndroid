package com.example.orbi.core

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
    private val http: HttpPost = OkHttpPost,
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
        var usedModel = model
        val collectedThinking = mutableListOf<String>()

        val modelShort = Models.shortLabel(model)
        val streamTracker = StreamProgressTracker(ask, modelShort)

        repeat(Brain.MAX_ROUNDS) { round ->
            ask.onStep(
                if (round == 0) {
                    ask.lang.t("Connecting to $modelShort…", "Yhdistetään: $modelShort…")
                } else {
                    ask.lang.t("Processing tool results…", "Käsitellään työkalujen tuloksia…")
                }
            )
            val json = if (http === OkHttpPost) {
                postStreamWithRetry(headers, messages, includeTools, ask, streamTracker) { retryWithoutTools ->
                    includeTools = !retryWithoutTools
                }
            } else {
                postWithRetry(headers, messages, includeTools, ask) { retryWithoutTools ->
                    includeTools = !retryWithoutTools
                }
            }

            json.optString("model").takeIf { it.isNotBlank() }?.let { usedModel = it }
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

            val reasoning = msg.optString("reasoning").ifBlank { msg.optString("reasoning_content") }.trim()
            if (reasoning.isNotEmpty()) collectedThinking.add(reasoning)

            val toolCalls = msg.optJSONArray("tool_calls")
            if (toolCalls == null || toolCalls.length() == 0) {
                val content = msg.optString("content").trim()
                return Reply(
                    text = content,
                    model = usedModel,
                    thinking = collectedThinking.joinToString("\n\n").ifBlank { null },
                )
            }

            // Record assistant tool-call turn
            messages.put(msg)

            for (i in 0 until toolCalls.length()) {
                val call = toolCalls.optJSONObject(i) ?: continue
                val callId = call.optString("id")
                val fn = call.optJSONObject("function") ?: continue
                val name = fn.optString("name")
                val argsRaw = fn.optString("arguments", "{}")
                val argsJson = runCatching { JSONObject(argsRaw) }.getOrElse { JSONObject() }

                ask.onStep(PhoneTools.step(name, ask.lang))
                val result = runCatching { tools.run(name, argsJson) }.getOrElse { "Error: ${it.message}" }
                messages.put(JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", callId)
                    put("name", name)
                    put("content", result)
                })
            }
        }

        throw BrainError(
            ask.lang.t("Stopped after too many tool steps.", "Pysähtyi: liian monta työvaihetta.")
        )
    }

    private fun postStreamWithRetry(
        headers: Map<String, String>,
        messages: JSONArray,
        initialIncludeTools: Boolean,
        ask: Ask,
        tracker: StreamProgressTracker,
        onToolsUnsupported: (Boolean) -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useTools = initialIncludeTools
        var lastErr = ""

        for (attempt in 0..maxRetries) {
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("stream", true)
                if (useTools) {
                    put("tools", toolDefinitions())
                    put("tool_choice", "auto")
                }
            }.toString()

            var respModel = model
            val contentBuf = StringBuilder()
            val reasonBuf = StringBuilder()
            val tcIds = mutableMapOf<Int, String>()
            val tcNames = mutableMapOf<Int, String>()
            val tcArgs = mutableMapOf<Int, StringBuilder>()
            var streamErr: String? = null

            val (code, errBody) = try {
                OkHttpPost.postStream(
                    endpoint,
                    headers + ("Accept" to "text/event-stream"),
                    payload,
                ) { rawLine ->
                    val line = rawLine.trim()
                    if (!line.startsWith("data:")) return@postStream
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") return@postStream
                    val evt = runCatching { JSONObject(data) }.getOrNull() ?: return@postStream
                    evt.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }?.let {
                        streamErr = it
                        return@postStream
                    }
                    evt.optString("model").takeIf { it.isNotBlank() }?.let { respModel = it }
                    val delta = evt.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                        ?: return@postStream
                    val rChunk = delta.optString("reasoning").ifEmpty { delta.optString("reasoning_content") }
                    if (rChunk.isNotEmpty() && rChunk != "null") {
                        reasonBuf.append(rChunk)
                        tracker.onThinkingDelta(rChunk)
                    }
                    val cChunk = if (delta.isNull("content")) "" else delta.optString("content")
                    if (cChunk.isNotEmpty()) {
                        contentBuf.append(cChunk)
                        tracker.onTextDelta(cChunk)
                    }
                    val tcArr = delta.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tc = tcArr.optJSONObject(i) ?: continue
                            val idx = tc.optInt("index", i)
                            tc.optString("id").takeIf { it.isNotBlank() }?.let { tcIds[idx] = it }
                            val fn = tc.optJSONObject("function")
                            fn?.optString("name")?.takeIf { it.isNotBlank() }?.let { fnName ->
                                if (tcNames[idx] == null) {
                                    ask.onStep(PhoneTools.step(fnName, lang))
                                }
                                tcNames[idx] = fnName
                            }
                            fn?.optString("arguments")?.takeIf { it.isNotEmpty() }?.let { argPart ->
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
            val errMsg = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: streamErr ?: "HTTP $code"
            if (useTools && (code == 400 || code == 404) &&
                (errMsg.contains("tool", ignoreCase = true) || errMsg.contains("function", ignoreCase = true))
            ) {
                useTools = false
                onToolsUnsupported(true)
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
        ask: Ask,
        onToolsUnsupported: (Boolean) -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useTools = initialIncludeTools
        var lastErr = ""

        for (attempt in 0..maxRetries) {
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                if (useTools) {
                    put("tools", toolDefinitions())
                    put("tool_choice", "auto")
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

            val errMsg = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"

            // If a specific free model rejects tools (400/404), retry seamlessly as plain chat
            if (useTools && (code == 400 || code == 404) &&
                (errMsg.contains("tool", ignoreCase = true) || errMsg.contains("function", ignoreCase = true))
            ) {
                useTools = false
                onToolsUnsupported(true)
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
                continue
            }
            break
        }
        throw BrainError(lastErr)
    }

    companion object {
        val RETRY_WAITS_SEC = listOf(2, 5, 10)
        val RETRYABLE_CODES = setOf(429, 500, 502, 503)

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
