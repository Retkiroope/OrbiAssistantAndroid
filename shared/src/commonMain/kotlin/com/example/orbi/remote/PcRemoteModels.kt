package com.example.orbi.remote

import com.example.orbi.ActiveTimer
import com.example.orbi.LiveStep
import com.example.orbi.OrbState
import com.example.orbi.QueuedPrompt
import com.example.orbi.core.Lang
import com.example.orbi.core.Turn
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import kotlin.math.roundToInt

enum class PcRemoteConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ERROR,
}

data class PcRemoteParsedTarget(
    val scheme: String,
    val host: String,
    val port: Int,
    val pin: String?,
) {
    val baseUrl: String
        get() = if ((scheme == "http" && port == 80) || (scheme == "https" && port == 443)) {
            "$scheme://$host"
        } else {
            "$scheme://$host:$port"
        }
}

object PcRemoteUrlParser {
    const val DEFAULT_PORT = 8765
    private val PIN_REGEX = Regex("(?:[#?&]pin=)([0-9]{4,8})", RegexOption.IGNORE_CASE)

    /**
     * Parses Windows Orbi QR payload (`http://<ip>:<port>/#pin=<6-digit-pin>`),
     * pasted URL, or manual `host:port` / `host` string.
     */
    fun parse(rawInput: String, fallbackPort: Int = DEFAULT_PORT): PcRemoteParsedTarget? {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return null

        val pin = PIN_REGEX.find(raw)?.groupValues?.getOrNull(1)
        val withoutFragment = raw.substringBefore('#').substringBefore('?').trim()
        val withScheme = if (
            withoutFragment.startsWith("http://", ignoreCase = true) ||
            withoutFragment.startsWith("https://", ignoreCase = true)
        ) {
            withoutFragment
        } else {
            "http://$withoutFragment"
        }

        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: "http"
        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return null

        val port = when {
            uri.port in 1..65535 -> uri.port
            scheme == "https" -> 443
            else -> fallbackPort.coerceIn(1, 65535)
        }
        return PcRemoteParsedTarget(
            scheme = scheme,
            host = host,
            port = port,
            pin = pin,
        )
    }

    fun buildBaseUrl(hostInput: String, portInput: String): String? {
        val cleanedHost = hostInput.trim()
        if (cleanedHost.isEmpty()) return null
        val parsedPort = portInput.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        return parse(cleanedHost, fallbackPort = parsedPort)?.let { parsed ->
            val explicitPortInHost = cleanedHost.substringAfter("://", cleanedHost)
                .substringBefore('/')
                .substringBefore('#')
                .contains(':')
            if (explicitPortInHost || portInput.isBlank()) {
                parsed.baseUrl
            } else {
                parsed.copy(port = parsedPort).baseUrl
            }
        }
    }
}

data class PcRemotePingInfo(
    val host: String,
    val version: String,
    val api: Int,
)

data class PcRemotePairResult(
    val token: String,
    val host: String,
    val version: String,
    val api: Int,
)

data class PcRemoteModelOption(
    val id: String,
    val label: String,
)

data class PcRemoteModeOption(
    val id: String,
    val label: String,
    val models: List<PcRemoteModelOption> = emptyList(),
)

data class PcRemoteStep(
    val id: String,
    val type: String,
    val name: String,
    val desc: String,
    val durationSec: Double? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
) {
    fun displayLabel(): String {
        val body = when {
            desc.isNotBlank() -> desc
            name.isNotBlank() -> name
            else -> type.replaceFirstChar { it.uppercase() }
        }
        val dur = durationSec?.takeIf { it > 0.05 }?.let { String.format(java.util.Locale.US, " (%.1fs)", it) }.orEmpty()
        return when (type.lowercase()) {
            "error", "fail", "failed" -> "⚠ $body"
            "done", "complete", "completed", "ok" -> "$body$dur"
            else -> body
        }
    }

    fun toLiveStep(): LiveStep = LiveStep(label = displayLabel(), startedAtMs = startedAtMs)
}

data class PcRemoteTimer(
    val id: String,
    val label: String,
    val remainingSeconds: Int,
    val totalSeconds: Int,
    val isDelayedAction: Boolean = false,
    val cancelLabel: String = label,
) {
    fun toActiveTimer(): ActiveTimer = ActiveTimer(
        id = id,
        label = label,
        remainingSeconds = remainingSeconds.coerceAtLeast(0),
        totalSeconds = totalSeconds.coerceAtLeast(remainingSeconds.coerceAtLeast(1)),
        isDelayedAction = isDelayedAction,
        cancelLabel = cancelLabel,
    )
}

data class PcRemoteQuickItem(
    val label: String,
    val prompt: String,
)

data class PcRemoteQueueItem(
    val index: Int,
    val text: String,
) {
    fun toQueuedPrompt(): QueuedPrompt = QueuedPrompt(
        id = "pc_q_$index",
        text = text,
        spoken = false,
    )
}

data class PcRemoteConfirm(
    val id: String,
    val title: String,
    val message: String,
    val tool: String = "",
    val detail: String = "",
)

data class PcRemoteSavedChat(
    val id: String,
    val title: String,
    val updatedLabel: String = "",
    val messageCount: Int = 0,
)

data class PcRemoteUiState(
    val isActive: Boolean = false,
    val status: PcRemoteConnectionStatus = PcRemoteConnectionStatus.DISCONNECTED,
    val baseUrl: String = "",
    val host: String = "",
    val version: String = "",
    val api: Int = 2,
    val pcState: String = "idle",
    val pcStatusText: String = "",
    val busy: Boolean = false,
    val mode: String = "",
    val modes: List<PcRemoteModeOption> = emptyList(),
    val model: String = "",
    val modelLabel: String = "",
    val lang: Lang = Lang.EN,
    val muted: Boolean = false,
    val messages: List<Turn> = emptyList(),
    val steps: List<PcRemoteStep> = emptyList(),
    val timers: List<PcRemoteTimer> = emptyList(),
    val quick: List<PcRemoteQuickItem> = emptyList(),
    val queue: List<PcRemoteQueueItem> = emptyList(),
    val confirm: PcRemoteConfirm? = null,
    val clients: Int = 0,
    val savedChats: List<PcRemoteSavedChat> = emptyList(),
    val savedChatsLoading: Boolean = false,
    val pairingBusy: Boolean = false,
    val pingBusy: Boolean = false,
    val pingResultText: String? = null,
    val pingOk: Boolean? = null,
    val errorMessage: String? = null,
    val lastSavedBaseUrl: String? = null,
    val lastSavedHost: String? = null,
    val hasSavedToken: Boolean = false,
) {
    val isConnected: Boolean
        get() = status == PcRemoteConnectionStatus.CONNECTED

    val effectiveOrb: OrbState
        get() = when {
            pcState.equals("thinking", ignoreCase = true) || busy -> OrbState.THINKING
            pcState.equals("speaking", ignoreCase = true) -> OrbState.SPEAKING
            pcState.equals("listening", ignoreCase = true) -> OrbState.LISTENING
            else -> OrbState.READY
        }

    val effectiveModelBadge: String
        get() = when {
            modelLabel.isNotBlank() -> modelLabel
            model.isNotBlank() -> model
            mode.isNotBlank() -> mode.replaceFirstChar { it.uppercase() }
            else -> "PC Orbi"
        }

    val effectiveLiveStatus: String
        get() = when {
            pcStatusText.isNotBlank() -> pcStatusText
            steps.isNotEmpty() && busy -> steps.last().displayLabel()
            busy -> lang.t("PC is thinking…", "PC miettii…")
            else -> ""
        }
}

object PcRemoteJsonParser {
    fun applySnapshot(current: PcRemoteUiState, obj: JSONObject): PcRemoteUiState {
        val stateStr = obj.optString("state", current.pcState).ifBlank { "idle" }
        val statusStr = obj.optString("status", "")
        val busy = if (obj.has("busy")) {
            obj.optBoolean("busy", false)
        } else {
            stateStr.equals("thinking", ignoreCase = true) || stateStr.equals("listening", ignoreCase = true)
        }
        val mode = obj.optString("mode", current.mode)
        val modes = if (obj.has("modes")) parseModes(obj.opt("modes")) else current.modes
        val model = obj.optString("model", current.model)
        val modelLabel = obj.optString("modelLabel", obj.optString("model_label", current.modelLabel))
        val langStr = obj.optString("lang", current.lang.code)
        val muted = if (obj.has("muted")) obj.optBoolean("muted", current.muted) else current.muted
        val messages = if (obj.has("messages")) parseMessages(obj.optJSONArray("messages")) else current.messages
        val steps = if (obj.has("steps")) parseSteps(obj.optJSONArray("steps")) else current.steps
        val timers = if (obj.has("timers")) parseTimers(obj.optJSONArray("timers")) else current.timers
        val quick = if (obj.has("quick")) parseQuick(obj.optJSONArray("quick")) else current.quick
        val queue = if (obj.has("queue")) parseQueue(obj.optJSONArray("queue")) else current.queue
        val confirm = if (obj.has("confirm")) parseConfirm(obj.opt("confirm")) else current.confirm
        val clients = obj.optInt("clients", current.clients)
        val host = obj.optString("host", current.host).ifBlank { current.host }
        val version = obj.optString("version", current.version).ifBlank { current.version }
        val api = obj.optInt("api", current.api)

        return current.copy(
            pcState = stateStr,
            pcStatusText = statusStr,
            busy = busy,
            mode = mode,
            modes = modes,
            model = model,
            modelLabel = modelLabel,
            lang = Lang.of(langStr),
            muted = muted,
            messages = messages,
            steps = steps,
            timers = timers,
            quick = quick,
            queue = queue,
            confirm = confirm,
            clients = clients,
            host = host,
            version = version,
            api = api,
            errorMessage = null,
        )
    }

    fun applyInfoPatch(current: PcRemoteUiState, obj: JSONObject): PcRemoteUiState {
        var next = current
        if (obj.has("state")) {
            val st = obj.optString("state", next.pcState)
            val isBusy = if (obj.has("busy")) obj.optBoolean("busy", next.busy)
            else st.equals("thinking", ignoreCase = true) || st.equals("listening", ignoreCase = true)
            next = next.copy(pcState = st, busy = isBusy)
        } else if (obj.has("busy")) {
            next = next.copy(busy = obj.optBoolean("busy", next.busy))
        }
        if (obj.has("status")) next = next.copy(pcStatusText = obj.optString("status", ""))
        if (obj.has("mode")) next = next.copy(mode = obj.optString("mode", next.mode))
        if (obj.has("modes")) next = next.copy(modes = parseModes(obj.opt("modes")))
        if (obj.has("model")) next = next.copy(model = obj.optString("model", next.model))
        if (obj.has("modelLabel") || obj.has("model_label")) {
            next = next.copy(
                modelLabel = obj.optString("modelLabel", obj.optString("model_label", next.modelLabel))
            )
        }
        if (obj.has("lang")) next = next.copy(lang = Lang.of(obj.optString("lang", next.lang.code)))
        if (obj.has("muted")) next = next.copy(muted = obj.optBoolean("muted", next.muted))
        if (obj.has("clients")) next = next.copy(clients = obj.optInt("clients", next.clients))
        if (obj.has("host")) next = next.copy(host = obj.optString("host", next.host))
        if (obj.has("version")) next = next.copy(version = obj.optString("version", next.version))
        if (obj.has("quick")) next = next.copy(quick = parseQuick(obj.optJSONArray("quick")))
        if (obj.has("timers")) next = next.copy(timers = parseTimers(obj.optJSONArray("timers")))
        if (obj.has("queue")) next = next.copy(queue = parseQueue(obj.optJSONArray("queue")))
        if (obj.has("confirm")) next = next.copy(confirm = parseConfirm(obj.opt("confirm")))
        return next
    }

    fun parseMessages(arr: JSONArray?): List<Turn> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Turn>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseMessage(item, fallbackIndex = i)?.let(out::add)
        }
        return out
    }

    fun parseMessage(obj: JSONObject, fallbackIndex: Int = 0): Turn? {
        val rawRole = obj.optString("role", "").lowercase().ifBlank {
            if (obj.optBoolean("isUser", false)) "user" else "assistant"
        }
        val role = when (rawRole) {
            "user", "human" -> "user"
            "system", "note", "info", "notice", "error" -> "note"
            else -> "assistant"
        }
        val baseText = obj.optString("text", obj.optString("content", obj.optString("body", "")))
        val extraLinks = buildList {
            val singleUrl = obj.optString("download_url", obj.optString("url", "")).trim()
            if (singleUrl.isNotBlank() && !baseText.contains(singleUrl)) {
                val label = obj.optString("filename", obj.optString("file_name", "")).ifBlank {
                    singleUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Download" }
                }
                add("[$label]($singleUrl)")
            }
            for (arrKey in listOf("files", "links", "downloads", "artifacts")) {
                val arr = obj.optJSONArray(arrKey) ?: continue
                for (j in 0 until arr.length()) {
                    val el = arr.opt(j)
                    when (el) {
                        is String -> if (el.isNotBlank() && !baseText.contains(el)) add(el)
                        is JSONObject -> {
                            val u = el.optString("url", el.optString("download_url", el.optString("href", ""))).trim()
                            if (u.isNotBlank() && !baseText.contains(u)) {
                                val name = el.optString("name", el.optString("filename", el.optString("label", "")))
                                    .ifBlank { u.substringAfterLast('/').substringBefore('?').ifBlank { "Download" } }
                                add("[$name]($u)")
                            }
                        }
                    }
                }
            }
        }
        val text = if (extraLinks.isEmpty()) baseText else {
            listOf(baseText, extraLinks.joinToString("\n")).filter { it.isNotBlank() }.joinToString("\n\n")
        }
        if (text.isBlank()) return null

        val id = obj.optString("id", "").ifBlank {
            val ts = obj.optLong("ts", obj.optLong("timestamp", 0L))
            "pc_msg_${fallbackIndex}_${role}_${ts}_${text.hashCode()}"
        }
        val model = obj.optString("modelLabel", obj.optString("model", obj.optString("badge", "")))
            .takeIf { it.isNotBlank() }
        val thinking = obj.optString("thinking", obj.optString("reasoning", "")).takeIf { it.isNotBlank() }
        val stepsArr = obj.optJSONArray("steps")
        val steps = buildList {
            if (stepsArr != null) {
                for (j in 0 until stepsArr.length()) {
                    val el = stepsArr.opt(j)
                    when (el) {
                        is String -> if (el.isNotBlank()) add(el)
                        is JSONObject -> parseStepObject(el, j)?.displayLabel()?.let { add(it) }
                    }
                }
            }
        }
        val tsMs = obj.optLong("timestamp", obj.optLong("ts", System.currentTimeMillis())).let { rawTs ->
            if (rawTs in 1L..9_999_999_999L) rawTs * 1000L else rawTs
        }
        return Turn(
            id = id,
            role = role,
            text = text,
            model = model,
            thinking = thinking,
            steps = steps,
            timestamp = tsMs,
        )
    }

    fun parseSteps(arr: JSONArray?): List<PcRemoteStep> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteStep>()
        for (i in 0 until arr.length()) {
            val el = arr.opt(i)
            when (el) {
                is String -> if (el.isNotBlank()) {
                    out += PcRemoteStep(id = "step_$i", type = "info", name = "", desc = el)
                }
                is JSONObject -> parseStepObject(el, i)?.let(out::add)
            }
        }
        return out
    }

    fun parseStepEvent(payload: JSONObject, indexHint: Int): PcRemoteStep? {
        val inner = payload.optJSONObject("event") ?: payload
        return parseStepObject(inner, indexHint)
    }

    private fun parseStepObject(obj: JSONObject, indexHint: Int): PcRemoteStep? {
        val type = obj.optString("type", "info").ifBlank { "info" }
        val name = obj.optString("name", obj.optString("tool", ""))
        val desc = obj.optString("desc", obj.optString("label", obj.optString("text", obj.optString("message", ""))))
        if (name.isBlank() && desc.isBlank()) return null
        val duration = when {
            obj.has("duration") && !obj.isNull("duration") -> obj.optDouble("duration", -1.0).takeIf { it >= 0.0 }
            obj.has("duration_ms") && !obj.isNull("duration_ms") -> obj.optDouble("duration_ms", -1.0).takeIf { it >= 0.0 }?.div(1000.0)
            else -> null
        }
        val id = obj.optString("id", "").ifBlank {
            "${name.ifBlank { "step" }}_$indexHint"
        }
        return PcRemoteStep(
            id = id,
            type = type,
            name = name,
            desc = desc,
            durationSec = duration,
        )
    }

    fun parseTimers(arr: JSONArray?): List<PcRemoteTimer> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteTimer>()
        val nowSec = System.currentTimeMillis() / 1000.0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawLabel = obj.optString("label", obj.optString("name", "")).trim()
            val label = rawLabel.ifBlank { "Timer" }
            val remSec = when {
                obj.has("remaining") -> obj.optDouble("remaining", 0.0).roundToInt()
                obj.has("remaining_s") -> obj.optDouble("remaining_s", 0.0).roundToInt()
                obj.has("remainingSeconds") -> obj.optInt("remainingSeconds", 0)
                obj.has("seconds") -> obj.optDouble("seconds", 0.0).roundToInt()
                obj.has("ends_at") -> (obj.optDouble("ends_at", nowSec) - nowSec).roundToInt()
                obj.has("fire_at") -> (obj.optDouble("fire_at", nowSec) - nowSec).roundToInt()
                else -> 0
            }.coerceAtLeast(0)
            val totalSec = when {
                obj.has("total") -> obj.optDouble("total", remSec.toDouble()).roundToInt()
                obj.has("duration") -> obj.optDouble("duration", remSec.toDouble()).roundToInt()
                obj.has("totalSeconds") -> obj.optInt("totalSeconds", remSec)
                else -> remSec
            }.coerceAtLeast(remSec.coerceAtLeast(1))
            val isDelayed = obj.optBoolean(
                "is_action",
                obj.optBoolean(
                    "is_delayed",
                    obj.optBoolean("isDelayedAction", obj.optString("kind") == "delayed"),
                ),
            )
            val id = obj.optString("id", "").ifBlank { "${rawLabel.ifBlank { "timer" }}_$i" }
            out += PcRemoteTimer(
                id = id,
                label = label,
                remainingSeconds = remSec,
                totalSeconds = totalSec,
                isDelayedAction = isDelayed,
                cancelLabel = rawLabel,
            )
        }
        return out
    }

    fun parseQuick(arr: JSONArray?): List<PcRemoteQuickItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteQuickItem>()
        for (i in 0 until arr.length()) {
            val el = arr.opt(i)
            when (el) {
                is String -> if (el.isNotBlank()) out += PcRemoteQuickItem(el, el)
                is JSONObject -> {
                    val label = el.optString("label", el.optString("title", el.optString("name", "")))
                    val prompt = el.optString("prompt", el.optString("text", el.optString("cmd", label)))
                    val finalLabel = label.ifBlank { prompt }
                    if (finalLabel.isNotBlank() && prompt.isNotBlank()) {
                        out += PcRemoteQuickItem(finalLabel, prompt)
                    }
                }
            }
        }
        return out
    }

    fun parseQueue(arr: JSONArray?): List<PcRemoteQueueItem> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteQueueItem>()
        for (i in 0 until arr.length()) {
            val el = arr.opt(i)
            val text = when (el) {
                is String -> el
                is JSONObject -> el.optString("text", el.optString("prompt", ""))
                else -> ""
            }
            if (text.isNotBlank()) {
                out += PcRemoteQueueItem(index = i, text = text)
            }
        }
        return out
    }

    fun parseConfirm(raw: Any?): PcRemoteConfirm? {
        val obj = raw as? JSONObject ?: return null
        val id = obj.optString("id", "").ifBlank { return null }
        val tool = obj.optString("tool", obj.optString("action", obj.optString("name", "")))
        val title = obj.optString("title", "").ifBlank {
            if (tool.isNotBlank()) tool else "Confirmation required"
        }
        val message = obj.optString("message", obj.optString("text", obj.optString("desc", obj.optString("question", ""))))
        val detail = obj.optString("detail", obj.optString("command", obj.optString("args", "")))
        return PcRemoteConfirm(
            id = id,
            title = title,
            message = message.ifBlank { detail.ifBlank { title } },
            tool = tool,
            detail = if (detail != message) detail else "",
        )
    }

    fun parseModes(raw: Any?): List<PcRemoteModeOption> {
        val out = mutableListOf<PcRemoteModeOption>()
        when (raw) {
            is JSONArray -> {
                for (i in 0 until raw.length()) {
                    val el = raw.opt(i)
                    when (el) {
                        is String -> if (el.isNotBlank()) {
                            out += PcRemoteModeOption(
                                id = el,
                                label = el.replaceFirstChar { it.uppercase() },
                            )
                        }
                        is JSONObject -> {
                            val id = el.optString("id", el.optString("mode", el.optString("key", "")))
                            if (id.isBlank()) continue
                            val label = el.optString("label", el.optString("name", id.replaceFirstChar { it.uppercase() }))
                            val models = parseModelOptions(el.optJSONArray("models"))
                            out += PcRemoteModeOption(id = id, label = label, models = models)
                        }
                    }
                }
            }
            is JSONObject -> {
                val keys = raw.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val v = raw.opt(id)
                    when (v) {
                        is JSONArray -> out += PcRemoteModeOption(
                            id = id,
                            label = id.replaceFirstChar { it.uppercase() },
                            models = parseModelOptions(v),
                        )
                        is JSONObject -> out += PcRemoteModeOption(
                            id = id,
                            label = v.optString("label", v.optString("name", id.replaceFirstChar { it.uppercase() })),
                            models = parseModelOptions(v.optJSONArray("models")),
                        )
                        is String -> out += PcRemoteModeOption(id = id, label = v.ifBlank { id })
                    }
                }
            }
        }
        return out
    }

    private fun parseModelOptions(arr: JSONArray?): List<PcRemoteModelOption> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteModelOption>()
        for (i in 0 until arr.length()) {
            val el = arr.opt(i)
            when (el) {
                is String -> if (el.isNotBlank()) out += PcRemoteModelOption(el, el)
                is JSONObject -> {
                    val id = el.optString("id", el.optString("model", el.optString("value", "")))
                    if (id.isBlank()) continue
                    val label = el.optString("label", el.optString("name", id))
                    out += PcRemoteModelOption(id = id, label = label)
                }
            }
        }
        return out
    }

    fun parseSavedChats(arr: JSONArray?): List<PcRemoteSavedChat> {
        if (arr == null) return emptyList()
        val out = mutableListOf<PcRemoteSavedChat>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").ifBlank { continue }
            val title = obj.optString("title", obj.optString("name", obj.optString("preview", "Untitled")))
                .ifBlank { "Untitled" }
            val updated = obj.optString("updated_label", obj.optString("date", obj.optString("updated", "")))
            val count = obj.optInt("count", obj.optInt("messages_count", obj.optInt("turns", 0)))
            out += PcRemoteSavedChat(
                id = id,
                title = title,
                updatedLabel = updated,
                messageCount = count,
            )
        }
        return out
    }
}
