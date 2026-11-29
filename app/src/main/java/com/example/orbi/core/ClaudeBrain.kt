package com.example.orbi.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight OkHttp REST implementation of the Anthropic Messages API (/v1/messages)
 * with prompt caching, smart busy-wait retry on 429/529/500/503, thinking capture,
 * and multi-turn phone tool calling.
 */
class ClaudeBrain(
    private val apiKey: String,
    override val model: String,
    private val tools: ToolRunner,
    private val http: HttpPost = OkHttpPost,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) : Brain {
    override val provider: Provider = Provider.CLAUDE

    override fun respond(ask: Ask): Reply {
        val key = apiKey.trim()
        if (key.isEmpty()) {
            throw BrainError(
                ask.lang.t(
                    "No Claude API key yet. Add it in Settings (console.anthropic.com).",
                    "Claude API -avainta ei ole vielä. Lisää se Asetuksissa (console.anthropic.com).",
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
        )

        var usedModel = model
        val collectedThinking = mutableListOf<String>()

        repeat(Brain.MAX_ROUNDS) {
            val requestBody = JSONObject().apply {
                put("model", model)
                put("max_tokens", if (ask.spoken) 2048 else 4096)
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

            val json = postWithRetry(key, requestBody, ask)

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
                )
            }

            val toolResults = JSONArray()
            for (i in 0 until contentArray.length()) {
                val block = contentArray.optJSONObject(i) ?: continue
                if (block.optString("type") != "tool_use") continue
                val id = block.optString("id")
                val name = block.optString("name")
                val input = block.optJSONObject("input") ?: JSONObject()
                ask.onStep(PhoneTools.step(name, ask.lang))
                val result = runCatching { tools.run(name, input) }
                toolResults.put(
                    JSONObject().apply {
                        put("type", "tool_result")
                        put("tool_use_id", id)
                        put("content", result.getOrElse { "Error: ${it.message}" })
                        if (result.isFailure) put("is_error", true)
                    }
                )
            }

            messages.put(JSONObject().apply {
                put("role", "user")
                put("content", toolResults)
            })
        }

        throw BrainError(
            ask.lang.t("Stopped after too many tool steps.", "Pysähtyi: liian monta työvaihetta.")
        )
    }

    private fun postWithRetry(key: String, requestBody: String, ask: Ask): JSONObject {
        val lang = ask.lang
        val maxRetries = RETRY_WAITS_SEC.size
        var lastErr = ""

        for (attempt in 0..maxRetries) {
            val (code, rawBody) = try {
                http.post(
                    API,
                    mapOf(
                        "Content-Type" to "application/json",
                        "x-api-key" to key,
                        "anthropic-version" to ANTHROPIC_VERSION,
                    ),
                    requestBody,
                )
            } catch (e: Exception) {
                throw BrainError(
                    lang.t(
                        "Network error contacting Claude: ${e.message}",
                        "Verkkovirhe Claude-yhteydessä: ${e.message}",
                    )
                )
            }

            val json = runCatching { JSONObject(rawBody) }.getOrNull()
            if (code in 200..299 && json != null) return json

            val errMsg = json?.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
            lastErr = when (code) {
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

            if (code in RETRYABLE_CODES && attempt < maxRetries) {
                val waitSec = RETRY_WAITS_SEC[attempt]
                for (remaining in waitSec downTo 1) {
                    ask.onStep(
                        lang.t(
                            "Claude busy ($code) — retrying in ${remaining}s (${attempt + 1}/$maxRetries)…",
                            "Claude ruuhkainen ($code) — yritetään uudelleen ${remaining} s (${attempt + 1}/$maxRetries)…",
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
        val RETRYABLE_CODES = setOf(429, 500, 503, 529)
        const val API = "https://api.anthropic.com/v1/messages"
        const val ANTHROPIC_VERSION = "2023-06-01"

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
