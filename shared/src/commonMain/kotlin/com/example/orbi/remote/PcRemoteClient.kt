package com.example.orbi.remote

import com.example.orbi.core.ResilientDns
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class PcRemoteApiException(
    val code: Int,
    val errorCode: String,
    override val message: String,
) : Exception(message)

sealed interface PcRemoteStreamExit {
    data object Cancelled : PcRemoteStreamExit
    data object Unauthorized : PcRemoteStreamExit
    data class Disconnected(val reason: String) : PcRemoteStreamExit
}

class PcRemoteClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val apiClient = OkHttpClient.Builder()
        .dns(ResilientDns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val sseClient = OkHttpClient.Builder()
        .dns(ResilientDns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val activeSseCall = AtomicReference<Call?>(null)

    fun cancelActiveStream() {
        activeSseCall.getAndSet(null)?.cancel()
    }

    fun ping(baseUrl: String): PcRemotePingInfo {
        val (code, body) = getJson(normalize(baseUrl) + "/api/ping", token = null)
        val obj = parseObj(body)
        if (code !in 200..299 || !obj.optBoolean("ok", true)) {
            throw apiError(code, obj, "Ping failed ($code)")
        }
        val app = obj.optString("app", "")
        if (app.isNotBlank() && !app.equals("orbi", ignoreCase = true)) {
            throw PcRemoteApiException(code, "wrong_app", "Server is not Orbi ($app)")
        }
        return PcRemotePingInfo(
            host = obj.optString("host", "").ifBlank { baseUrl.substringAfter("://").substringBefore(':') },
            version = obj.optString("version", ""),
            api = obj.optInt("api", 2),
        )
    }

    fun pair(baseUrl: String, pin: String, deviceName: String = "Orbi Android"): PcRemotePairResult {
        val payload = JSONObject()
            .put("pin", pin.trim())
            .put("device", deviceName)
        val (code, body) = postJson(normalize(baseUrl) + "/api/pair", token = null, body = payload)
        val obj = parseObj(body)
        if (code !in 200..299 || !obj.optBoolean("ok", false)) {
            val err = obj.optString("error", "")
            val msg = when {
                code == 401 || err == "invalid_pin" -> "Invalid PIN"
                code == 429 || err == "rate_limited" -> "Too many attempts — wait a moment and retry"
                else -> err.ifBlank { "Pairing failed (HTTP $code)" }
            }
            throw PcRemoteApiException(code, err.ifBlank { "http_$code" }, msg)
        }
        val token = obj.optString("token", "").trim()
        if (token.isEmpty()) {
            throw PcRemoteApiException(code, "missing_token", "Server did not return a session token")
        }
        return PcRemotePairResult(
            token = token,
            host = obj.optString("host", "").ifBlank { baseUrl.substringAfter("://").substringBefore(':') },
            version = obj.optString("version", ""),
            api = obj.optInt("api", 2),
        )
    }

    fun disconnect(baseUrl: String, token: String) {
        runCatching {
            postJson(normalize(baseUrl) + "/api/disconnect", token = token, body = JSONObject())
        }
    }

    fun fetchState(baseUrl: String, token: String): JSONObject {
        val (code, body) = getJson(normalize(baseUrl) + "/api/state", token = token)
        val obj = parseObj(body)
        if (code !in 200..299) {
            throw apiError(code, obj, "State sync failed (HTTP $code)")
        }
        return obj
    }

    fun requestSseTicket(baseUrl: String, token: String): String? {
        val (code, body) = postJson(normalize(baseUrl) + "/api/sse-ticket", token = token, body = JSONObject())
        if (code !in 200..299) return null
        val obj = parseObj(body)
        return obj.optString("ticket", "").takeIf { it.isNotBlank() }
    }

    /**
     * Opens a long-lived SSE connection to `GET /api/events` (Bearer auth, falling back to `?ticket=`
     * via `POST /api/sse-ticket` if needed) and invokes [onEvent] for each framed SSE event.
     */
    fun streamEvents(
        baseUrl: String,
        token: String,
        onConnected: () -> Unit,
        onEvent: (eventType: String, dataJson: String) -> Unit,
    ): PcRemoteStreamExit {
        val cleanBase = normalize(baseUrl)
        val firstTry = openAndReadSse(
            url = "$cleanBase/api/events",
            token = token,
            onConnected = onConnected,
            onEvent = onEvent,
        )
        if (firstTry is PcRemoteStreamExit.Unauthorized) {
            // Try ticket fallback once in case server prefers query ticket for SSE
            val ticket = runCatching { requestSseTicket(cleanBase, token) }.getOrNull()
            if (!ticket.isNullOrBlank()) {
                val encoded = URLEncoder.encode(ticket, "UTF-8")
                return openAndReadSse(
                    url = "$cleanBase/api/events?ticket=$encoded",
                    token = null,
                    onConnected = onConnected,
                    onEvent = onEvent,
                )
            }
        }
        return firstTry
    }

    private fun openAndReadSse(
        url: String,
        token: String?,
        onConnected: () -> Unit,
        onEvent: (eventType: String, dataJson: String) -> Unit,
    ): PcRemoteStreamExit {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .get()
        if (!token.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $token")
        }
        val call = sseClient.newCall(reqBuilder.build())
        activeSseCall.getAndSet(call)?.cancel()

        return try {
            call.execute().use { resp ->
                val code = resp.code
                if (code == 401 || code == 403) {
                    return PcRemoteStreamExit.Unauthorized
                }
                if (code !in 200..299) {
                    return PcRemoteStreamExit.Disconnected("HTTP $code")
                }
                val body = resp.body ?: return PcRemoteStreamExit.Disconnected("Empty SSE stream")
                onConnected()

                val source = body.source()
                var currentEvent = "message"
                val dataLines = StringBuilder()

                fun dispatchIfReady() {
                    if (dataLines.isNotEmpty()) {
                        val payload = dataLines.toString()
                        val ev = currentEvent.ifBlank { "message" }
                        dataLines.setLength(0)
                        currentEvent = "message"
                        onEvent(ev, payload)
                    } else {
                        currentEvent = "message"
                    }
                }

                while (!call.isCanceled() && !Thread.currentThread().isInterrupted) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> dispatchIfReady()
                        line.startsWith(":") -> Unit // keepalive comment
                        line.startsWith("event:") -> {
                            currentEvent = line.substring(6).trim()
                        }
                        line.startsWith("data:") -> {
                            val chunk = line.substring(5).let { if (it.startsWith(" ")) it.substring(1) else it }
                            if (dataLines.isNotEmpty()) dataLines.append('\n')
                            dataLines.append(chunk)
                        }
                    }
                }
                if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                    PcRemoteStreamExit.Cancelled
                } else {
                    dispatchIfReady()
                    PcRemoteStreamExit.Disconnected("Stream closed")
                }
            }
        } catch (e: IOException) {
            if (call.isCanceled() || Thread.currentThread().isInterrupted) {
                PcRemoteStreamExit.Cancelled
            } else {
                PcRemoteStreamExit.Disconnected(e.message ?: "Connection lost")
            }
        } finally {
            activeSseCall.compareAndSet(call, null)
        }
    }

    // ---- Cockpit Actions ----

    fun sendMessage(baseUrl: String, token: String, text: String): JSONObject =
        postAuthed(baseUrl, token, "/api/send", JSONObject().put("text", text))

    fun stop(baseUrl: String, token: String): JSONObject =
        postAuthed(baseUrl, token, "/api/stop", JSONObject())

    fun newChat(baseUrl: String, token: String): JSONObject =
        postAuthed(baseUrl, token, "/api/new_chat", JSONObject())

    fun setMode(baseUrl: String, token: String, mode: String): JSONObject =
        postAuthed(baseUrl, token, "/api/mode", JSONObject().put("mode", mode))

    fun setModel(baseUrl: String, token: String, mode: String, model: String): JSONObject =
        postAuthed(baseUrl, token, "/api/model", JSONObject().put("mode", mode).put("model", model))

    fun setLanguage(baseUrl: String, token: String, langCode: String): JSONObject =
        postAuthed(baseUrl, token, "/api/language", JSONObject().put("lang", langCode))

    fun setMuted(baseUrl: String, token: String, muted: Boolean): JSONObject =
        postAuthed(baseUrl, token, "/api/mute", JSONObject().put("muted", muted))

    fun speak(baseUrl: String, token: String, text: String): JSONObject =
        postAuthed(baseUrl, token, "/api/speak", JSONObject().put("text", text))

    fun fetchChats(baseUrl: String, token: String): List<PcRemoteSavedChat> {
        val (code, body) = getJson(normalize(baseUrl) + "/api/chats", token = token)
        val obj = parseObj(body)
        if (code !in 200..299) {
            throw apiError(code, obj, "Failed to load PC chats (HTTP $code)")
        }
        return PcRemoteJsonParser.parseSavedChats(obj.optJSONArray("chats"))
    }

    fun openChat(baseUrl: String, token: String, id: String): JSONObject =
        postAuthed(baseUrl, token, "/api/chats/open", JSONObject().put("id", id))

    fun deleteChat(baseUrl: String, token: String, id: String): JSONObject =
        postAuthed(baseUrl, token, "/api/chats/delete", JSONObject().put("id", id))

    fun removeQueueItem(baseUrl: String, token: String, index: Int): JSONObject =
        postAuthed(baseUrl, token, "/api/queue/remove", JSONObject().put("index", index))

    fun cancelTimer(baseUrl: String, token: String, label: String): JSONObject =
        postAuthed(baseUrl, token, "/api/timers/cancel", JSONObject().put("label", label))

    fun respondConfirm(baseUrl: String, token: String, id: String, ok: Boolean): JSONObject =
        postAuthed(baseUrl, token, "/api/confirm", JSONObject().put("id", id).put("ok", ok))

    // ---- Low-level HTTP helpers ----

    private fun postAuthed(baseUrl: String, token: String, path: String, payload: JSONObject): JSONObject {
        val (code, body) = postJson(normalize(baseUrl) + path, token = token, body = payload)
        val obj = parseObj(body)
        if (code !in 200..299) {
            throw apiError(code, obj, "Request failed (HTTP $code)")
        }
        return obj
    }

    private fun getJson(url: String, token: String?): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }
            .get()
            .build()
        apiClient.newCall(req).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun postJson(url: String, token: String?, body: JSONObject): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        apiClient.newCall(req).execute().use { resp ->
            return resp.code to resp.body?.string().orEmpty()
        }
    }

    private fun normalize(baseUrl: String): String = baseUrl.trim().trimEnd('/')

    private fun parseObj(raw: String): JSONObject =
        runCatching { if (raw.isBlank()) JSONObject() else JSONObject(raw) }.getOrDefault(JSONObject())

    private fun apiError(code: Int, obj: JSONObject, fallback: String): PcRemoteApiException {
        val err = obj.optString("error", "").ifBlank { "http_$code" }
        val msg = obj.optString("message", obj.optString("error", "")).ifBlank { fallback }
        return PcRemoteApiException(code, err, msg)
    }
}
