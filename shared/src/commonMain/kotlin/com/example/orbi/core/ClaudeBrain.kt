package com.example.orbi.core

import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

data class VertexConfig(
    val serviceAccountJson: String,
    val region: String = "global",
)

/**
 * Lightweight OkHttp REST implementation of the Anthropic Messages API (/v1/messages)
 * and Google Cloud Vertex AI Anthropic rawPredict endpoint, with prompt caching,
 * smart busy-wait retry on 429/529/500/503, thinking capture, exact token usage
 * accounting, and multi-turn phone tool calling.
 */
class ClaudeBrain(
    private val apiKey: String,
    override val model: String,
    private val tools: ToolRunner,
    private val vertex: VertexConfig? = null,
    private val thinkingLevel: ThinkingLevel = ThinkingLevel.AUTO,
    private val http: HttpPost = OkHttpPost,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Brain {
    override val provider: Provider = Provider.CLAUDE

    override fun respond(ask: Ask): Reply {
        val useVertex = vertex != null && vertex.serviceAccountJson.isNotBlank()
        val key = apiKey.trim()
        if (!useVertex && key.isEmpty()) {
            throw BrainError(
                ask.lang.t(
                    "No Claude API key yet. Add one in Settings → Keys.",
                    "Claude API -avainta ei ole vielä. Lisää Asetukset → Avaimet.",
                )
            )
        }

        val messages = JSONArray()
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
            val role = if (t.role == "assistant") "assistant" else "user"
            messages.put(JSONObject().apply {
                put("role", role)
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
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", taggedPrompt)
            })
        } else {
            val contentBlocks = JSONArray()
            for (att in ask.attachments) {
                when {
                    !att.textContent.isNullOrEmpty() -> {
                        contentBlocks.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", "[Attached file: ${att.name}]\n```\n${att.textContent}\n```")
                            }
                        )
                    }
                    att.isImage && !att.base64Data.isNullOrEmpty() -> {
                        val mediaType = when (att.mimeType.lowercase()) {
                            "image/png", "image/webp", "image/gif", "image/jpeg" -> att.mimeType.lowercase()
                            else -> "image/jpeg"
                        }
                        contentBlocks.put(
                            JSONObject().apply {
                                put("type", "image")
                                put(
                                    "source",
                                    JSONObject().apply {
                                        put("type", "base64")
                                        put("media_type", mediaType)
                                        put("data", att.base64Data)
                                    }
                                )
                            }
                        )
                    }
                    att.isPdf && !att.base64Data.isNullOrEmpty() -> {
                        contentBlocks.put(
                            JSONObject().apply {
                                put("type", "document")
                                put(
                                    "source",
                                    JSONObject().apply {
                                        put("type", "base64")
                                        put("media_type", "application/pdf")
                                        put("data", att.base64Data)
                                    }
                                )
                            }
                        )
                    }
                    else -> {
                        contentBlocks.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", "[Attached file: ${att.name} (${att.mimeType}) — binary format not directly supported by Claude API]")
                            }
                        )
                    }
                }
            }
            contentBlocks.put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", taggedPrompt)
                }
            )
            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", contentBlocks)
            })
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

        var usedModel = model
        val collectedThinking = mutableListOf<String>()
        var totalInputTokens = 0
        var totalOutputTokens = 0
        var totalCacheReadTokens = 0
        var totalCacheWriteTokens = 0

        val modelShort = Models.shortLabel(model)
        val targetTag = if (useVertex) "$modelShort · Vertex" else modelShort
        val streamTracker = StreamProgressTracker(ask, modelShort)
        val effectiveThinking = Models.effectiveThinkingLevel(Provider.CLAUDE, model, thinkingLevel.id)
        var allowThinking = thinkingBudgetFor(effectiveThinking) != null

        repeat(Brain.MAX_ROUNDS) { round ->
            if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                throw CancellationException("Stopped by user")
            }
            ask.onStep(
                if (round == 0) {
                    ask.lang.t("Connecting to $targetTag…", "Yhdistetään: $targetTag…")
                } else {
                    ask.lang.t("Processing tool results…", "Käsitellään työkalujen tuloksia…")
                }
            )
            val useStream = http === OkHttpPost

            val json = if (useStream) {
                postStreamWithRetry(
                    key = key,
                    useVertex = useVertex,
                    systemText = systemText,
                    messages = messages,
                    initialIncludeThinking = allowThinking,
                    effectiveThinking = effectiveThinking,
                    ask = ask,
                    tracker = streamTracker,
                    onThinkingRejected = { allowThinking = false },
                )
            } else {
                postWithRetry(
                    key = key,
                    useVertex = useVertex,
                    systemText = systemText,
                    messages = messages,
                    initialIncludeThinking = allowThinking,
                    effectiveThinking = effectiveThinking,
                    ask = ask,
                    onThinkingRejected = { allowThinking = false },
                )
            }

            json.optJSONObject("usage")?.let { u ->
                totalInputTokens += u.optInt("input_tokens", 0)
                totalOutputTokens += u.optInt("output_tokens", 0)
                totalCacheReadTokens += u.optInt("cache_read_input_tokens", 0)
                totalCacheWriteTokens += u.optInt("cache_creation_input_tokens", 0)
            }

            json.optString("model").takeIf { it.isNotBlank() }?.let { usedModel = it }
            val stopReason = json.optString("stop_reason")
            val contentArray = json.optJSONArray("content") ?: JSONArray()

            messages.put(JSONObject().apply {
                put("role", "assistant")
                put("content", contentArray)
            })

            for (i in 0 until contentArray.length()) {
                val block = contentArray.optJSONObject(i) ?: continue
                if (block.optString("type") == "thinking") {
                    val th = block.optString("thinking").trim()
                    if (th.isNotEmpty()) collectedThinking.add(th)
                }
            }

            if (stopReason != "tool_use") {
                val texts = buildList {
                    for (i in 0 until contentArray.length()) {
                        val block = contentArray.optJSONObject(i) ?: continue
                        if (block.optString("type") == "text") {
                            val t = block.optString("text").trim()
                            if (t.isNotEmpty()) add(t)
                        }
                    }
                }
                return Reply(
                    text = texts.joinToString("\n"),
                    model = usedModel,
                    thinking = collectedThinking.joinToString("\n\n").ifBlank { null },
                    usage = TokenUsage(
                        inputTokens = totalInputTokens,
                        outputTokens = totalOutputTokens,
                        cachedInputTokens = totalCacheReadTokens,
                        cacheWriteTokens = totalCacheWriteTokens,
                    ),
                )
            }

            val toolResults = JSONArray()
            for (i in 0 until contentArray.length()) {
                if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                    throw CancellationException("Stopped by user")
                }
                val block = contentArray.optJSONObject(i) ?: continue
                if (block.optString("type") != "tool_use") continue
                val id = block.optString("id")
                val name = block.optString("name")
                val input = block.optJSONObject("input") ?: JSONObject()
                ask.onStep(PhoneTools.step(name, ask.lang))
                var failed = false
                val output = try {
                    tools.run(name, input)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    failed = true
                    "Error: ${e.message}"
                }
                if (ask.isCancelled() || Thread.currentThread().isInterrupted) {
                    throw CancellationException("Stopped by user")
                }
                val imgMatch = Regex("^\\[\\[SCREEN_IMAGE_JPEG_BASE64:([A-Za-z0-9+/=]+)\\]\\]\\n?").find(output)
                val cleanOutput = if (imgMatch != null) output.removeRange(imgMatch.range) else output
                toolResults.put(
                    JSONObject().apply {
                        put("type", "tool_result")
                        put("tool_use_id", id)
                        if (imgMatch != null) {
                            put(
                                "content",
                                JSONArray().apply {
                                    put(JSONObject().put("type", "text").put("text", cleanOutput))
                                    put(
                                        JSONObject()
                                            .put("type", "image")
                                            .put(
                                                "source",
                                                JSONObject()
                                                    .put("type", "base64")
                                                    .put("media_type", "image/jpeg")
                                                    .put("data", imgMatch.groupValues[1])
                                            )
                                    )
                                }
                            )
                        } else {
                            put("content", cleanOutput)
                        }
                        if (failed) put("is_error", true)
                    }
                )
            }

            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", toolResults)
            })
        }

        throw BrainError(
            ask.lang.t(
                "Paused after ${Brain.MAX_ROUNDS} tool steps — say \"continue\" to keep going.",
                "Keskeytettiin ${Brain.MAX_ROUNDS} työvaiheen jälkeen — sano \"jatka\" jatkaaksesi.",
            )
        )
    }

    private fun thinkingBudgetFor(level: ThinkingLevel): Int? = when (level) {
        ThinkingLevel.MINIMAL, ThinkingLevel.LOW -> 2048
        ThinkingLevel.MEDIUM -> 6144
        ThinkingLevel.HIGH -> 16384
        ThinkingLevel.AUTO, ThinkingLevel.OFF -> null
    }

    private fun buildRequestBody(
        useVertex: Boolean,
        useStream: Boolean,
        systemText: String,
        messages: JSONArray,
        includeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
    ): String {
        val budget = if (includeThinking) thinkingBudgetFor(effectiveThinking) else null
        return JSONObject().apply {
            if (useVertex) {
                put("anthropic_version", VERTEX_ANTHROPIC_VERSION)
            } else {
                put("model", model)
            }
            put("max_tokens", if (budget != null) budget + 8192 else 8192)
            if (budget != null) {
                put(
                    "thinking",
                    JSONObject().apply {
                        put("type", "enabled")
                        put("budget_tokens", budget)
                    }
                )
            }
            if (useStream) {
                put("stream", true)
            }
            put(
                "system",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "text")
                        put("text", systemText)
                        put("cache_control", JSONObject().put("type", "ephemeral"))
                    }
                )
            )
            put("tools", toolDefinitions())
            put("messages", messages)
        }.toString()
    }

    private fun postStreamWithRetry(
        key: String,
        useVertex: Boolean,
        systemText: String,
        messages: JSONArray,
        initialIncludeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
        ask: Ask,
        tracker: StreamProgressTracker,
        onThinkingRejected: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useThinking = initialIncludeThinking
        var lastErr = ""
        var attempt = 0

        while (attempt <= maxRetries) {
            val requestBody = buildRequestBody(
                useVertex = useVertex,
                useStream = true,
                systemText = systemText,
                messages = messages,
                includeThinking = useThinking,
                effectiveThinking = effectiveThinking,
            )
            val (url, headers) = if (useVertex) {
                val cfg = vertex!!
                val access = VertexAuth.getAccessToken(cfg.serviceAccountJson, lang)
                val endpoint = try {
                    VertexAuth.claudeStreamRawPredictUrl(access.projectId, cfg.region, model)
                } catch (e: IllegalArgumentException) {
                    throw BrainError(e.message ?: lang.t("Invalid Vertex AI model or project.", "Virheellinen Vertex AI -malli tai projekti."))
                }
                endpoint to mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "text/event-stream",
                    "Authorization" to "Bearer ${access.token}",
                )
            } else {
                API to mapOf(
                    "Content-Type" to "application/json",
                    "Accept" to "text/event-stream",
                    "x-api-key" to key,
                    "anthropic-version" to ANTHROPIC_VERSION,
                )
            }

            var respModel = model
            var stopReason = ""
            var inTokens = 0
            var outTokens = 0
            var cacheRead = 0
            var cacheWrite = 0
            var streamErr: String? = null
            val blockTypes = mutableMapOf<Int, String>()
            val textBuffers = mutableMapOf<Int, StringBuilder>()
            val thinkBuffers = mutableMapOf<Int, StringBuilder>()
            val thinkSignatures = mutableMapOf<Int, StringBuilder>()
            val toolIds = mutableMapOf<Int, String>()
            val toolNames = mutableMapOf<Int, String>()
            val toolJsonBuffers = mutableMapOf<Int, StringBuilder>()

            val (code, errBody) = try {
                OkHttpPost.postStream(url, headers, requestBody) { rawLine ->
                    val line = rawLine.trim()
                    if (!line.startsWith("data:")) return@postStream
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") return@postStream
                    val evt = runCatching { JSONObject(payload) }.getOrNull() ?: return@postStream
                    when (evt.optString("type")) {
                        "message_start" -> {
                            val msg = evt.optJSONObject("message")
                            msg?.optString("model")?.takeIf { it.isNotBlank() }?.let { respModel = it }
                            msg?.optJSONObject("usage")?.let { u ->
                                inTokens += u.optInt("input_tokens", 0)
                                cacheRead += u.optInt("cache_read_input_tokens", 0)
                                cacheWrite += u.optInt("cache_creation_input_tokens", 0)
                            }
                        }
                        "content_block_start" -> {
                            val idx = evt.optInt("index", blockTypes.size)
                            val cb = evt.optJSONObject("content_block") ?: return@postStream
                            val bType = cb.optString("type")
                            blockTypes[idx] = bType
                            when (bType) {
                                "text" -> {
                                    val initial = cb.optString("text")
                                    textBuffers[idx] = StringBuilder(initial)
                                    if (initial.isNotEmpty()) tracker.onTextDelta(initial)
                                }
                                "thinking" -> {
                                    val initial = cb.optString("thinking")
                                    thinkBuffers[idx] = StringBuilder(initial)
                                    if (initial.isNotEmpty()) tracker.onThinkingDelta(initial)
                                }
                                "tool_use" -> {
                                    val tName = cb.optString("name")
                                    toolIds[idx] = cb.optString("id")
                                    toolNames[idx] = tName
                                    toolJsonBuffers[idx] = StringBuilder()
                                    if (tName.isNotBlank()) {
                                        ask.onStep(PhoneTools.step(tName, lang))
                                    }
                                }
                            }
                        }
                        "content_block_delta" -> {
                            val idx = evt.optInt("index", 0)
                            val delta = evt.optJSONObject("delta") ?: return@postStream
                            when (delta.optString("type")) {
                                "text_delta" -> {
                                    val chunk = delta.optString("text")
                                    textBuffers.getOrPut(idx) { StringBuilder() }.append(chunk)
                                    tracker.onTextDelta(chunk)
                                }
                                "thinking_delta" -> {
                                    val chunk = delta.optString("thinking")
                                    thinkBuffers.getOrPut(idx) { StringBuilder() }.append(chunk)
                                    tracker.onThinkingDelta(chunk)
                                }
                                "signature_delta" -> {
                                    val sig = delta.optString("signature")
                                    thinkSignatures.getOrPut(idx) { StringBuilder() }.append(sig)
                                }
                                "input_json_delta" -> {
                                    val partial = delta.optString("partial_json")
                                    toolJsonBuffers.getOrPut(idx) { StringBuilder() }.append(partial)
                                }
                            }
                        }
                        "message_delta" -> {
                            evt.optJSONObject("delta")?.optString("stop_reason")
                                ?.takeIf { it.isNotBlank() }?.let { stopReason = it }
                            evt.optJSONObject("usage")?.let { u ->
                                val o = u.optInt("output_tokens", 0)
                                if (o > 0) outTokens = o
                            }
                        }
                        "error" -> {
                            streamErr = evt.optJSONObject("error")?.optString("message")
                                ?.takeIf { it.isNotBlank() } ?: "Claude stream error"
                        }
                    }
                }
            } catch (e: Exception) {
                val targetName = if (useVertex) "Vertex AI Claude" else "Claude"
                throw BrainError(
                    lang.t(
                        "Network error contacting $targetName: ${e.message}",
                        "Verkkovirhe ($targetName): ${e.message}",
                    )
                )
            }

            if (code in 200..299 && streamErr == null) {
                tracker.flushFinalPreview()
                val contentArr = JSONArray()
                for (idx in blockTypes.keys.sorted()) {
                    when (blockTypes[idx]) {
                        "thinking" -> {
                            contentArr.put(JSONObject().apply {
                                put("type", "thinking")
                                put("thinking", thinkBuffers[idx]?.toString().orEmpty())
                                thinkSignatures[idx]?.toString()?.takeIf { it.isNotEmpty() }?.let { put("signature", it) }
                            })
                        }
                        "text" -> {
                            contentArr.put(JSONObject().apply {
                                put("type", "text")
                                put("text", textBuffers[idx]?.toString().orEmpty())
                            })
                        }
                        "tool_use" -> {
                            val rawInput = toolJsonBuffers[idx]?.toString()?.trim().orEmpty()
                            val parsedInput = runCatching {
                                if (rawInput.isEmpty()) JSONObject() else JSONObject(rawInput)
                            }.getOrElse { JSONObject() }
                            contentArr.put(JSONObject().apply {
                                put("type", "tool_use")
                                put("id", toolIds[idx].orEmpty())
                                put("name", toolNames[idx].orEmpty())
                                put("input", parsedInput)
                            })
                        }
                    }
                }
                return JSONObject().apply {
                    put("model", respModel)
                    put("stop_reason", stopReason)
                    put("content", contentArr)
                    put(
                        "usage",
                        JSONObject().apply {
                            put("input_tokens", inTokens)
                            put("output_tokens", outTokens)
                            put("cache_read_input_tokens", cacheRead)
                            put("cache_creation_input_tokens", cacheWrite)
                        }
                    )
                }
            }

            val rawBody = streamErr ?: errBody
            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            val errObj = json?.optJSONObject("error")
                ?: runCatching { JSONArray(rawBody).optJSONObject(0)?.optJSONObject("error") }.getOrNull()
            val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() } ?: streamErr ?: "HTTP $code"
            if (useVertex && code == 401 && attempt == 0) {
                VertexAuth.clearTokenCache()
                attempt++
                continue
            }
            if (code == 400 && useThinking) {
                useThinking = false
                onThinkingRejected()
                continue
            }
            lastErr = formatHttpError(code, errMsg, useVertex, lang)
            if (code in RETRYABLE_CODES && attempt < maxRetries) {
                val waitSec = RETRY_WAITS_SEC[attempt]
                val label = if (useVertex) "Vertex Claude" else "Claude"
                for (remaining in waitSec downTo 1) {
                    ask.onStep(
                        lang.t(
                            "$label busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                            "$label ruuhkainen ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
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

    private fun formatHttpError(code: Int, errMsg: String, useVertex: Boolean, lang: Lang): String =
        if (useVertex) {
            when (code) {
                401, 403 -> lang.t(
                    "Vertex AI denied access ($code): $errMsg. Ensure the Service Account has the Vertex AI User role and Claude is enabled in Model Garden.",
                    "Vertex AI esti pääsyn ($code): $errMsg. Varmista Vertex AI User -rooli ja että Claude on otettu käyttöön Model Gardenissa.",
                )
                404 -> lang.t(
                    "Model \"$model\" not found in Vertex region \"${vertex?.region ?: "global"}\" (404). Try region \"global\" or check Model Garden model ID.",
                    "Mallia \"$model\" ei löytynyt Vertex-alueelta \"${vertex?.region ?: "global"}\" (404). Kokeile aluetta \"global\" tai tarkista mallitunnus.",
                )
                429 -> lang.t(
                    "Vertex AI quota limit (429): $errMsg. Try switching Vertex region (global / us-east5 / europe-west1) or check IAM → Quotas for aiplatform.googleapis.com.",
                    "Vertex AI -kiintiöraja (429): $errMsg. Kokeile vaihtaa Vertex-aluetta (global / us-east5 / europe-west1) tai tarkista IAM → Quotas (aiplatform.googleapis.com).",
                )
                else -> "Vertex AI Claude $code: $errMsg"
            }
        } else {
            when (code) {
                401 -> lang.t(
                    "Claude API key was not accepted. Check it in Settings.",
                    "Claude API -avainta ei hyväksytty. Tarkista se Asetuksissa.",
                )
                429 -> lang.t(
                    "Claude API rate limit reached. Try again shortly.",
                    "Claude API -raja täynnä. Yritä hetken päästä.",
                )
                529 -> lang.t(
                    "Claude servers are overloaded (529). Try again shortly.",
                    "Clauden palvelimet ovat ruuhkaisia (529). Yritä hetken päästä.",
                )
                else -> "Claude API $code: $errMsg"
            }
        }

    private fun postWithRetry(
        key: String,
        useVertex: Boolean,
        systemText: String,
        messages: JSONArray,
        initialIncludeThinking: Boolean,
        effectiveThinking: ThinkingLevel,
        ask: Ask,
        onThinkingRejected: () -> Unit,
    ): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var useThinking = initialIncludeThinking
        var lastErr = ""
        var attempt = 0

        while (attempt <= maxRetries) {
            val requestBody = buildRequestBody(
                useVertex = useVertex,
                useStream = false,
                systemText = systemText,
                messages = messages,
                includeThinking = useThinking,
                effectiveThinking = effectiveThinking,
            )
            val (url, headers) = if (useVertex) {
                val cfg = vertex!!
                val access = VertexAuth.getAccessToken(cfg.serviceAccountJson, lang)
                val endpoint = try {
                    VertexAuth.claudeRawPredictUrl(access.projectId, cfg.region, model)
                } catch (e: IllegalArgumentException) {
                    throw BrainError(e.message ?: lang.t("Invalid Vertex AI model or project.", "Virheellinen Vertex AI -malli tai projekti."))
                }
                endpoint to mapOf(
                    "Content-Type" to "application/json",
                    "Authorization" to "Bearer ${access.token}",
                )
            } else {
                API to mapOf(
                    "Content-Type" to "application/json",
                    "x-api-key" to key,
                    "anthropic-version" to ANTHROPIC_VERSION,
                )
            }

            val (code, rawBody) = try {
                http.post(url, headers, requestBody)
            } catch (e: Exception) {
                val targetName = if (useVertex) "Vertex AI Claude" else "Claude"
                throw BrainError(
                    lang.t(
                        "Network error contacting $targetName: ${e.message}",
                        "Verkkovirhe ($targetName): ${e.message}",
                    )
                )
            }

            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (code in 200..299 && json != null) return json

            val errObj = json?.optJSONObject("error")
                ?: runCatching { JSONArray(rawBody).optJSONObject(0)?.optJSONObject("error") }.getOrNull()
            val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
            if (useVertex && code == 401 && attempt == 0) {
                VertexAuth.clearTokenCache()
                attempt++
                continue
            }
            if (code == 400 && useThinking) {
                useThinking = false
                onThinkingRejected()
                continue
            }
            lastErr = if (useVertex) {
                when (code) {
                    401, 403 -> lang.t(
                        "Vertex AI denied access ($code): $errMsg. Ensure the Service Account has the Vertex AI User role and Claude is enabled in Model Garden.",
                        "Vertex AI esti pääsyn ($code): $errMsg. Varmista Vertex AI User -rooli ja että Claude on otettu käyttöön Model Gardenissa.",
                    )
                    404 -> lang.t(
                        "Model \"$model\" not found in Vertex region \"${vertex?.region ?: "global"}\" (404). Try region \"global\" or check Model Garden model ID.",
                        "Mallia \"$model\" ei löytynyt Vertex-alueelta \"${vertex?.region ?: "global"}\" (404). Kokeile aluetta \"global\" tai tarkista mallitunnus.",
                    )
                    429 -> lang.t(
                        "Vertex AI quota limit (429): $errMsg. Try switching Vertex region (global / us-east5 / europe-west1) or check IAM → Quotas for aiplatform.googleapis.com.",
                        "Vertex AI -kiintiöraja (429): $errMsg. Kokeile vaihtaa Vertex-aluetta (global / us-east5 / europe-west1) tai tarkista IAM → Quotas (aiplatform.googleapis.com).",
                    )
                    else -> "Vertex AI Claude $code: $errMsg"
                }
            } else {
                when (code) {
                    401 -> lang.t(
                        "Claude API key was not accepted. Check it in Settings.",
                        "Claude API -avainta ei hyväksytty. Tarkista se Asetuksissa.",
                    )
                    429 -> lang.t(
                        "Claude API rate limit reached. Try again shortly.",
                        "Claude API -raja täynnä. Yritä hetken päästä.",
                    )
                    529 -> lang.t(
                        "Claude servers are overloaded (529). Try again shortly.",
                        "Clauden palvelimet ovat ruuhkaisia (529). Yritä hetken päästä.",
                    )
                    else -> "Claude API $code: $errMsg"
                }
            }

            if (code in RETRYABLE_CODES && attempt < maxRetries) {
                val waitSec = RETRY_WAITS_SEC[attempt]
                val label = if (useVertex) "Vertex Claude" else "Claude"
                for (remaining in waitSec downTo 1) {
                    ask.onStep(
                        lang.t(
                            "$label busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                            "$label ruuhkainen ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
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
        val RETRYABLE_CODES = setOf(429, 500, 503, 529)
        const val API = "https://api.anthropic.com/v1/messages"
        const val MODELS_API = "https://api.anthropic.com/v1/models?limit=100"
        const val ANTHROPIC_VERSION = "2023-06-01"
        const val VERTEX_ANTHROPIC_VERSION = "vertex-2023-10-16"

        fun fetchLiveModels(
            apiKey: String,
            lang: Lang,
        ): GeminiBrain.Companion.KeyTestResult {
            val cleanKey = apiKey.trim().replace(Regex("\\s+"), "")
            if (cleanKey.isEmpty()) {
                return GeminiBrain.Companion.KeyTestResult(
                    ok = false,
                    message = lang.t("No Claude API key saved yet.", "Claude API -avainta ei ole vielä tallennettu."),
                )
            }
            val headers = mapOf(
                "x-api-key" to cleanKey,
                "anthropic-version" to ANTHROPIC_VERSION,
                "Accept" to "application/json",
            )
            return try {
                val (code, body) = OkHttpPost.get(MODELS_API, headers)
                val json = runCatching { JSONObject(body) }.getOrNull()
                if (code !in 200..299 || json == null) {
                    val err = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                    return GeminiBrain.Companion.KeyTestResult(
                        ok = false,
                        message = "Claude ($code): $err",
                    )
                }
                val data = json.optJSONArray("data") ?: JSONArray()
                val ids = buildList {
                    for (i in 0 until data.length()) {
                        val item = data.optJSONObject(i) ?: continue
                        val id = item.optString("id").trim()
                        if (id.isNotEmpty()) add(id)
                    }
                }.distinct()
                GeminiBrain.Companion.KeyTestResult(
                    ok = true,
                    message = lang.t(
                        "Found ${ids.size} live Claude models on your key.",
                        "Löytyi ${ids.size} toimivaa Claude-mallia avaimellasi.",
                    ),
                    modelIds = ids,
                )
            } catch (e: Exception) {
                GeminiBrain.Companion.KeyTestResult(
                    ok = false,
                    message = "Claude: ${e.message ?: "Network error"}",
                )
            }
        }

        fun toolDefinitions(): JSONArray = JSONArray().apply {
            for (t in PhoneTools.ALL) {
                put(
                    JSONObject().apply {
                        put("name", t.name)
                        put("description", t.description)
                        put(
                            "input_schema",
                            JSONObject().apply {
                                put("type", "object")
                                put("properties", t.propertiesJson())
                                put("required", t.requiredJson())
                            }
                        )
                    }
                )
            }
        }
    }
}
