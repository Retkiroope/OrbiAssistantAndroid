package com.example.orbi.desktop

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

data class DesktopBridgeHandshake(
    val port: Int,
    val token: String,
    val pid: Long,
    val host: String,
    val version: String,
) {
    val baseUrl: String get() = "http://127.0.0.1:$port"
}

sealed interface DesktopSseExit {
    data object Cancelled : DesktopSseExit
    data object Closed : DesktopSseExit
    data class Error(val message: String) : DesktopSseExit
}

/**
 * Spawns and communicates with `orbi\engine\desktop_host.py` over loopback HTTP + SSE.
 * Security & IPC rules:
 * - Keeps child process `stdin` open; closes `stdin` on exit so Python terminates cleanly if JVM dies.
 * - Parses `ORBI_DESKTOP_READY {...}` handshake from stdout (never logs token).
 * - Sends `Authorization: Bearer <token>` on every HTTP/SSE call and NEVER sends an `Origin` header.
 */
class DesktopPythonBridge(
    private val explicitOrbiDir: String? = null,
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val sseClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    @Volatile
    var handshake: DesktopBridgeHandshake? = null
        private set

    private var process: Process? = null
    private var stdinKeepAlive: OutputStream? = null
    private val activeSseCall = AtomicReference<Call?>(null)
    private val shuttingDown = AtomicBoolean(false)

    fun locateOrbiDir(): File? {
        val candidates = buildList {
            explicitOrbiDir?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
            System.getenv("ORBI_DIR")?.takeIf { it.isNotBlank() }?.let { add(File(it)) }
            val cwd = File(System.getProperty("user.dir") ?: ".")
            add(File(cwd, "orbi"))
            add(File(cwd, "../orbi"))
            add(File(cwd, "../../orbi"))
            add(File("C:\\Users\\timih\\OneDrive\\Desktop\\AHK\\orbi"))
        }
        return candidates
            .mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
            .firstOrNull { dir ->
                File(dir, "engine/desktop_host.py").isFile || File(dir, "engine/orbi_engine.py").isFile
            }
    }

    private fun resolvePythonCommand(orbiDir: File): List<String> {
        System.getenv("ORBI_PYTHON")?.takeIf { it.isNotBlank() }?.let { return listOf(it) }
        val isWin = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)
        if (isWin) {
            val candidates = buildList {
                add(File(orbiDir, ".venv/Scripts/pythonw.exe"))
                add(File(orbiDir, "venv/Scripts/pythonw.exe"))
                System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { local ->
                    add(File(local, "Programs/Python/Python311/pythonw.exe"))
                    add(File(local, "Programs/Python/Python312/pythonw.exe"))
                }
                add(File(orbiDir, ".venv/Scripts/python.exe"))
                add(File(orbiDir, "venv/Scripts/python.exe"))
            }
            candidates.firstOrNull { it.isFile }?.let { return listOf(it.absolutePath) }
            return listOf("pythonw")
        }
        return listOf("python3")
    }

    /**
     * Spawns `python -u <orbi_dir>\engine\desktop_host.py` and awaits `ORBI_DESKTOP_READY <json>`.
     */
    fun startHost(timeoutSeconds: Long = 20L): DesktopBridgeHandshake? {
        shuttingDown.set(false)
        if (process != null) {
            runCatching { activeSseCall.getAndSet(null)?.cancel() }
            runCatching { stdinKeepAlive?.close() }
            stdinKeepAlive = null
            runCatching { if (process?.isAlive == true) process?.destroy() }
            process = null
            handshake = null
        }
        val orbiDir = locateOrbiDir() ?: return null
        val hostScript = File(orbiDir, "engine/desktop_host.py")
        if (!hostScript.isFile) return null

        val cmd = resolvePythonCommand(orbiDir) + listOf("-u", hostScript.absolutePath)
        val pb = ProcessBuilder(cmd)
            .directory(orbiDir)
            .redirectErrorStream(false)
        pb.environment()["PYTHONIOENCODING"] = "utf-8"
        pb.environment()["PYTHONUTF8"] = "1"

        val proc = runCatching { pb.start() }.getOrNull() ?: return null
        process = proc
        stdinKeepAlive = proc.outputStream

        val readyFuture = CompletableFuture<DesktopBridgeHandshake?>()

        // Read stdout continuously so pipe buffer never blocks; capture ORBI_DESKTOP_READY line
        Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("ORBI_DESKTOP_READY ")) {
                            val jsonPart = trimmed.removePrefix("ORBI_DESKTOP_READY ").trim()
                            val parsed = runCatching {
                                val obj = JSONObject(jsonPart)
                                val port = obj.optInt("port", 0)
                                val token = obj.optString("token", "").trim()
                                if (port in 1..65535 && token.isNotEmpty()) {
                                    DesktopBridgeHandshake(
                                        port = port,
                                        token = token,
                                        pid = obj.optLong("pid", proc.pid()),
                                        host = obj.optString("host", ""),
                                        version = obj.optString("version", ""),
                                    )
                                } else null
                            }.getOrNull()
                            if (parsed != null && !readyFuture.isDone) {
                                readyFuture.complete(parsed)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                if (!readyFuture.isDone) readyFuture.complete(null)
            }
        }, "orbi-py-stdout").apply { isDaemon = true }.start()

        // Drain stderr quietly
        Thread({
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).useLines { lines ->
                    lines.forEach { _ -> }
                }
            }
        }, "orbi-py-stderr").apply { isDaemon = true }.start()

        val hs = runCatching { readyFuture.get(timeoutSeconds, TimeUnit.SECONDS) }.getOrNull()
        if (hs == null) {
            shutdown()
            return null
        }
        handshake = hs
        return hs
    }

    val isRunning: Boolean
        get() = handshake != null && process?.isAlive == true && !shuttingDown.get()

    fun streamEvents(
        onConnected: () -> Unit,
        onEvent: (eventType: String, payload: JSONObject) -> Unit,
    ): DesktopSseExit {
        val hs = handshake ?: return DesktopSseExit.Closed
        val req = Request.Builder()
            .url("${hs.baseUrl}/api/events")
            .header("Authorization", "Bearer ${hs.token}")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .get()
            .build()

        val call = sseClient.newCall(req)
        activeSseCall.getAndSet(call)?.cancel()

        return try {
            call.execute().use { resp ->
                if (resp.code !in 200..299) {
                    return DesktopSseExit.Error("SSE HTTP ${resp.code}")
                }
                val body = resp.body ?: return DesktopSseExit.Closed
                onConnected()

                val source = body.source()
                var currentEvent = "message"
                val dataBuf = StringBuilder()

                fun flushEvent() {
                    if (dataBuf.isNotEmpty()) {
                        val raw = dataBuf.toString()
                        val evName = currentEvent
                        dataBuf.setLength(0)
                        currentEvent = "message"
                        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
                        val resolvedType = evName.takeIf { it.isNotBlank() && it != "message" }
                            ?: obj.optString("type", "message").ifBlank { "message" }
                        onEvent(resolvedType, obj)
                    } else {
                        currentEvent = "message"
                    }
                }

                while (!call.isCanceled() && !Thread.currentThread().isInterrupted && !shuttingDown.get()) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> flushEvent()
                        line.startsWith(":") -> Unit
                        line.startsWith("event:") -> currentEvent = line.substring(6).trim()
                        line.startsWith("data:") -> {
                            val chunk = line.substring(5).let { if (it.startsWith(" ")) it.substring(1) else it }
                            if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                            dataBuf.append(chunk)
                        }
                    }
                }
                flushEvent()
                if (call.isCanceled() || shuttingDown.get()) DesktopSseExit.Cancelled else DesktopSseExit.Closed
            }
        } catch (e: IOException) {
            if (call.isCanceled() || shuttingDown.get()) DesktopSseExit.Cancelled
            else DesktopSseExit.Error(e.message ?: "SSE disconnected")
        } finally {
            activeSseCall.compareAndSet(call, null)
        }
    }

    // ---- /api/* Cockpit Routes ----

    fun fetchState(): JSONObject = get("/api/state")

    fun send(text: String, spoken: Boolean = false, ephemeral: Boolean = false): JSONObject =
        post(
            "/api/send",
            JSONObject()
                .put("text", text)
                .put("spoken", spoken)
                .put("ephemeral", ephemeral),
        )

    fun stop(): JSONObject = post("/api/stop", JSONObject())
    fun newChat(): JSONObject = post("/api/new_chat", JSONObject())
    fun setMode(mode: String): JSONObject = post("/api/mode", JSONObject().put("mode", mode))
    fun setModel(mode: String, model: String): JSONObject =
        post("/api/model", JSONObject().put("mode", mode).put("model", model))

    fun setLanguage(lang: String): JSONObject = post("/api/language", JSONObject().put("lang", lang))
    fun setMuted(muted: Boolean): JSONObject = post("/api/mute", JSONObject().put("muted", muted))
    fun speak(text: String): JSONObject = post("/api/speak", JSONObject().put("text", text))

    fun fetchChats(): JSONArray = get("/api/chats").optJSONArray("chats") ?: JSONArray()
    fun openChat(id: String): JSONObject = post("/api/chats/open", JSONObject().put("id", id))
    fun deleteChat(id: String): JSONObject = post("/api/chats/delete", JSONObject().put("id", id))
    fun removeQueueItem(index: Int): JSONObject = post("/api/queue/remove", JSONObject().put("index", index))
    fun cancelTimer(label: String): JSONObject = post("/api/timers/cancel", JSONObject().put("label", label))
    fun respondConfirm(id: String, ok: Boolean, addTrusted: Boolean = false): JSONObject =
        post(
            "/api/confirm",
            JSONObject()
                .put("id", id)
                .put("ok", ok)
                .put("addTrusted", addTrusted),
        )

    // ---- /desktop/* Host Routes ----

    fun fetchDesktopSettings(): JSONObject = get("/desktop/settings")

    fun setDesktopSetting(key: String, value: Any): JSONObject =
        post("/desktop/setting", JSONObject().put("key", key).put("value", value))

    fun setDesktopKey(mode: String, value: String): JSONObject =
        post("/desktop/key", JSONObject().put("mode", mode).put("value", value))

    fun checkDesktopKey(mode: String): JSONObject =
        post("/desktop/check_key", JSONObject().put("mode", mode))

    fun talkStart(): JSONObject = post("/desktop/talk_start", JSONObject())
    fun talkStop(): JSONObject = post("/desktop/talk_stop", JSONObject())
    fun dropDraft(): JSONObject = post("/desktop/drop_draft", JSONObject())
    fun captureTalkKey(): JSONObject = post("/desktop/capture_key", JSONObject())
    fun testVoice(): JSONObject = post("/desktop/test_voice", JSONObject())
    fun fetchUsage(): JSONObject = get("/desktop/usage")

    fun fetchRemoteStatus(): JSONObject = get("/desktop/remote_status")
    fun startRemote(port: Int? = null): JSONObject =
        post("/desktop/remote_start", JSONObject().apply { if (port != null) put("port", port) })

    fun stopRemote(): JSONObject = post("/desktop/remote_stop", JSONObject())
    fun regenerateRemotePin(): JSONObject = post("/desktop/remote_new_pin", JSONObject())
    fun disconnectAllRemote(): JSONObject = post("/desktop/remote_disconnect_all", JSONObject())

    fun savePopupChat(): JSONObject = post("/desktop/popup_save", JSONObject())
    fun discardPopupChat(): JSONObject = post("/desktop/popup_discard", JSONObject())

    fun fetchQuickItems(): JSONArray = get("/desktop/quick_items").optJSONArray("items") ?: JSONArray()
    fun saveQuickItems(items: JSONArray): JSONArray =
        post("/desktop/quick_items", JSONObject().put("items", items)).optJSONArray("items") ?: items

    fun fetchLocalAiStatus(fresh: Boolean = true): JSONObject =
        get("/desktop/local_ai_status?fresh=${if (fresh) "1" else "0"}")

    fun installLocalAi(model: String): JSONObject =
        post("/desktop/local_ai_install", JSONObject().put("model", model))

    fun cancelLocalAi(): JSONObject = post("/desktop/local_ai_cancel", JSONObject())

    fun deleteLocalAi(model: String): JSONObject =
        post("/desktop/local_ai_delete", JSONObject().put("model", model))

    fun fetchHomeLights(): JSONObject = get("/desktop/home_lights")

    fun controlHome(action: String, target: String = "all", brightness: Int? = null): JSONObject =
        post(
            "/desktop/home_control",
            JSONObject()
                .put("action", action)
                .put("target", target)
                .apply { if (brightness != null) put("brightness", brightness) },
        )

    fun discoverHome(): JSONObject = post("/desktop/home_discover", JSONObject())

    fun pairHome(ip: String, code: String): JSONObject =
        post("/desktop/home_pair", JSONObject().put("ip", ip).put("code", code))

    fun openExternalUrl(url: String): JSONObject =
        post("/desktop/open_url", JSONObject().put("url", url))

    fun fetchCustomModels(): JSONObject = get("/desktop/custom_models")

    fun searchModels(
        provider: String,
        query: String = "",
        freeOnly: Boolean = false,
        refresh: Boolean = false,
    ): JSONObject = post(
        "/desktop/models_search",
        JSONObject()
            .put("provider", provider)
            .put("query", query)
            .put("freeOnly", freeOnly)
            .put("refresh", refresh),
    )

    fun addCustomModel(mode: String, id: String, name: String = "", desc: String = ""): JSONObject = post(
        "/desktop/models_add",
        JSONObject()
            .put("mode", mode)
            .put("id", id)
            .put("name", name)
            .put("desc", desc),
    )

    fun removeCustomModel(mode: String, id: String): JSONObject = post(
        "/desktop/models_remove",
        JSONObject()
            .put("mode", mode)
            .put("id", id),
    )

    fun shutdown() {
        if (!shuttingDown.compareAndSet(false, true)) return
        activeSseCall.getAndSet(null)?.cancel()
        val hs = handshake
        if (hs != null) {
            runCatching {
                val fastClient = httpClient.newBuilder()
                    .callTimeout(1500, TimeUnit.MILLISECONDS)
                    .build()
                val req = Request.Builder()
                    .url("${hs.baseUrl}/desktop/shutdown")
                    .header("Authorization", "Bearer ${hs.token}")
                    .post("{}".toRequestBody(jsonMediaType))
                    .build()
                fastClient.newCall(req).execute().close()
            }
        }
        runCatching { stdinKeepAlive?.close() }
        stdinKeepAlive = null
        process?.let { proc ->
            runCatching {
                if (!proc.waitFor(2, TimeUnit.SECONDS)) {
                    proc.destroy()
                }
            }
        }
        process = null
        handshake = null
    }

    private fun get(path: String): JSONObject {
        val hs = handshake ?: return JSONObject()
        val req = Request.Builder()
            .url("${hs.baseUrl}$path")
            .header("Authorization", "Bearer ${hs.token}")
            .header("Accept", "application/json")
            .get()
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                runCatching { if (raw.isBlank()) JSONObject() else JSONObject(raw) }.getOrDefault(JSONObject())
            }
        } catch (e: IOException) {
            if (process?.isAlive != true) handshake = null
            throw e
        }
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val hs = handshake ?: return JSONObject()
        val req = Request.Builder()
            .url("${hs.baseUrl}$path")
            .header("Authorization", "Bearer ${hs.token}")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        return try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                runCatching { if (raw.isBlank()) JSONObject() else JSONObject(raw) }.getOrDefault(JSONObject())
            }
        } catch (e: IOException) {
            if (process?.isAlive != true) handshake = null
            throw e
        }
    }
}
