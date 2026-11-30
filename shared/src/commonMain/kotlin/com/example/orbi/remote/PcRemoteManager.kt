package com.example.orbi.remote

import com.example.orbi.core.Lang
import com.example.orbi.data.RemoteSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class PcRemoteManager(
    private val scope: CoroutineScope,
    private val sessionStore: RemoteSessionStore,
    private val client: PcRemoteClient = PcRemoteClient(),
    private val deviceName: String = "Orbi Android",
) {
    private val _state = MutableStateFlow(
        PcRemoteUiState(
            lastSavedBaseUrl = sessionStore.pcRemoteBaseUrl,
            lastSavedHost = sessionStore.pcRemoteHost,
            hasSavedToken = !sessionStore.pcRemoteBaseUrl.isNullOrBlank() && sessionStore.hasPcRemoteToken(),
        )
    )
    val state: StateFlow<PcRemoteUiState> = _state.asStateFlow()

    private var activeToken: String = ""
    private var sseJob: Job? = null
    private var timerTickJob: Job? = null

    fun clearPairingFeedback() {
        _state.update { it.copy(pingResultText = null, pingOk = null, errorMessage = null) }
    }

    fun ping(baseUrl: String, uiLang: Lang) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isEmpty()) {
            _state.update {
                it.copy(
                    pingBusy = false,
                    pingOk = false,
                    pingResultText = uiLang.t("Enter a host or pairing URL first.", "Syötä osoite tai parituslinkki ensin."),
                )
            }
            return
        }
        _state.update { it.copy(pingBusy = true, pingResultText = null, pingOk = null, errorMessage = null) }
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { client.ping(clean) }
                val verPart = info.version.takeIf { it.isNotBlank() }?.let { " v$it" }.orEmpty()
                _state.update {
                    it.copy(
                        pingBusy = false,
                        pingOk = true,
                        pingResultText = uiLang.t(
                            "Found ${info.host}$verPart (API v${info.api})",
                            "Löytyi ${info.host}$verPart (API v${info.api})",
                        ),
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        pingBusy = false,
                        pingOk = false,
                        pingResultText = friendlyNetworkError(e, uiLang),
                    )
                }
            }
        }
    }

    fun pairAndConnect(
        baseUrl: String,
        pin: String,
        uiLang: Lang,
        onConnected: () -> Unit = {},
    ) {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPin = pin.trim()
        if (cleanBase.isEmpty() || cleanPin.isEmpty()) {
            _state.update {
                it.copy(
                    errorMessage = uiLang.t(
                        "Enter both the PC address and the pairing PIN.",
                        "Syötä sekä tietokoneen osoite että paritus-PIN.",
                    )
                )
            }
            return
        }

        stopLiveLoops()
        _state.update {
            it.copy(
                pairingBusy = true,
                status = PcRemoteConnectionStatus.CONNECTING,
                errorMessage = null,
            )
        }

        scope.launch {
            try {
                val pairResult = withContext(Dispatchers.IO) {
                    client.pair(cleanBase, cleanPin, deviceName = deviceName)
                }
                sessionStore.pcRemoteBaseUrl = cleanBase
                sessionStore.pcRemoteHost = pairResult.host
                sessionStore.setPcRemoteToken(pairResult.token)
                activeToken = pairResult.token

                val snapshot = withContext(Dispatchers.IO) {
                    client.fetchState(cleanBase, pairResult.token)
                }
                _state.update { prev ->
                    PcRemoteJsonParser.applySnapshot(
                        prev.copy(
                            isActive = true,
                            status = PcRemoteConnectionStatus.CONNECTED,
                            baseUrl = cleanBase,
                            host = pairResult.host,
                            version = pairResult.version,
                            api = pairResult.api,
                            pairingBusy = false,
                            errorMessage = null,
                            lastSavedBaseUrl = cleanBase,
                            lastSavedHost = pairResult.host,
                            hasSavedToken = true,
                        ),
                        snapshot,
                    )
                }
                startSseLoop(cleanBase, pairResult.token, uiLang)
                startTimerTicker()
                onConnected()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        pairingBusy = false,
                        status = PcRemoteConnectionStatus.ERROR,
                        errorMessage = friendlyNetworkError(e, uiLang),
                    )
                }
            }
        }
    }

    fun reconnectSaved(uiLang: Lang, onConnected: () -> Unit = {}) {
        val savedUrl = sessionStore.pcRemoteBaseUrl?.trim()?.trimEnd('/').orEmpty()
        val savedToken = sessionStore.getPcRemoteToken()
        if (savedUrl.isEmpty() || savedToken.isEmpty()) {
            _state.update {
                it.copy(
                    hasSavedToken = false,
                    errorMessage = uiLang.t("No saved PC session. Pair with PIN.", "Ei tallennettua PC-istuntoa. Parita PIN-koodilla."),
                )
            }
            return
        }

        stopLiveLoops()
        activeToken = savedToken
        _state.update {
            it.copy(
                pairingBusy = true,
                status = PcRemoteConnectionStatus.CONNECTING,
                errorMessage = null,
            )
        }

        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    client.fetchState(savedUrl, savedToken)
                }
                _state.update { prev ->
                    PcRemoteJsonParser.applySnapshot(
                        prev.copy(
                            isActive = true,
                            status = PcRemoteConnectionStatus.CONNECTED,
                            baseUrl = savedUrl,
                            host = sessionStore.pcRemoteHost ?: savedUrl.substringAfter("://").substringBefore(':'),
                            pairingBusy = false,
                            errorMessage = null,
                        ),
                        snapshot,
                    )
                }
                startSseLoop(savedUrl, savedToken, uiLang)
                startTimerTicker()
                onConnected()
            } catch (e: PcRemoteApiException) {
                if (e.code == 401 || e.code == 403) {
                    sessionStore.setPcRemoteToken("")
                    activeToken = ""
                    _state.update {
                        it.copy(
                            pairingBusy = false,
                            isActive = false,
                            status = PcRemoteConnectionStatus.DISCONNECTED,
                            hasSavedToken = false,
                            errorMessage = uiLang.t(
                                "PC session expired. Enter the current PIN from Orbi on Windows.",
                                "PC-istunto vanheni. Syötä nykyinen PIN-koodi Windowsin Orbista.",
                            ),
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            pairingBusy = false,
                            status = PcRemoteConnectionStatus.ERROR,
                            errorMessage = friendlyNetworkError(e, uiLang),
                        )
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        pairingBusy = false,
                        status = PcRemoteConnectionStatus.ERROR,
                        errorMessage = friendlyNetworkError(e, uiLang),
                    )
                }
            }
        }
    }

    fun disconnect() {
        val url = _state.value.baseUrl
        val token = activeToken.ifBlank { sessionStore.getPcRemoteToken() }
        stopLiveLoops()
        activeToken = ""
        sessionStore.setPcRemoteToken("")

        _state.update { prev ->
            PcRemoteUiState(
                isActive = false,
                status = PcRemoteConnectionStatus.DISCONNECTED,
                lastSavedBaseUrl = prev.lastSavedBaseUrl,
                lastSavedHost = prev.lastSavedHost,
                hasSavedToken = false,
            )
        }

        if (url.isNotBlank() && token.isNotBlank()) {
            scope.launch(Dispatchers.IO) {
                client.disconnect(url, token)
            }
        }
    }

    // ---- Live SSE & Reconnect Loop ----

    private fun startSseLoop(baseUrl: String, token: String, uiLang: Lang) {
        sseJob?.cancel()
        sseJob = scope.launch(Dispatchers.IO) {
            var retryDelayMs = 1500L
            while (isActive && _state.value.isActive && activeToken == token) {
                val exit = client.streamEvents(
                    baseUrl = baseUrl,
                    token = token,
                    onConnected = {
                        retryDelayMs = 1500L
                        _state.update {
                            if (!it.isActive) it
                            else it.copy(
                                status = PcRemoteConnectionStatus.CONNECTED,
                                errorMessage = null,
                            )
                        }
                    },
                    onEvent = { eventType, dataJson ->
                        handleSseEvent(eventType, dataJson, baseUrl, token)
                    },
                )

                when (exit) {
                    PcRemoteStreamExit.Cancelled -> break
                    PcRemoteStreamExit.Unauthorized -> {
                        sessionStore.setPcRemoteToken("")
                        activeToken = ""
                        _state.update {
                            it.copy(
                                status = PcRemoteConnectionStatus.ERROR,
                                hasSavedToken = false,
                                errorMessage = uiLang.t(
                                    "Disconnected: PC session expired. Re-pair with PIN.",
                                    "Yhteys katkesi: PC-istunto vanheni. Parita uudelleen PIN-koodilla.",
                                ),
                            )
                        }
                        break
                    }
                    is PcRemoteStreamExit.Disconnected -> {
                        if (!_state.value.isActive || activeToken != token) break
                        _state.update {
                            it.copy(
                                status = PcRemoteConnectionStatus.RECONNECTING,
                                errorMessage = uiLang.t("Reconnecting to PC…", "Yhdistetään uudelleen PC:lle…"),
                            )
                        }
                        delay(retryDelayMs)
                        retryDelayMs = (retryDelayMs * 2).coerceAtMost(6000L)
                        if (!_state.value.isActive || activeToken != token) break

                        // Resync full state before reopening SSE stream
                        try {
                            val snap = client.fetchState(baseUrl, token)
                            _state.update { prev ->
                                if (!prev.isActive) prev
                                else PcRemoteJsonParser.applySnapshot(prev, snap)
                            }
                        } catch (e: PcRemoteApiException) {
                            if (e.code == 401 || e.code == 403) {
                                sessionStore.setPcRemoteToken("")
                                activeToken = ""
                                _state.update {
                                    it.copy(
                                        status = PcRemoteConnectionStatus.ERROR,
                                        hasSavedToken = false,
                                        errorMessage = uiLang.t(
                                            "PC session ended. Pair again with PIN.",
                                            "PC-istunto päättyi. Parita uudelleen PIN-koodilla.",
                                        ),
                                    )
                                }
                                break
                            }
                        } catch (_: Exception) {
                            // Keep retrying while active
                        }
                    }
                }
            }
        }
    }

    private fun handleSseEvent(eventType: String, rawData: String, baseUrl: String, token: String) {
        val obj = runCatching { JSONObject(rawData) }.getOrNull() ?: return
        when (eventType.lowercase()) {
            "snapshot" -> {
                _state.update { prev -> PcRemoteJsonParser.applySnapshot(prev, obj) }
            }

            "state" -> {
                val st = obj.optString("state", "idle")
                val statusText = obj.optString("status", "")
                val isBusy = if (obj.has("busy")) {
                    obj.optBoolean("busy", false)
                } else {
                    st.equals("thinking", ignoreCase = true) || st.equals("listening", ignoreCase = true)
                }
                _state.update { prev ->
                    prev.copy(
                        pcState = st,
                        pcStatusText = statusText,
                        busy = isBusy,
                        steps = if (!isBusy && (st.equals("idle", ignoreCase = true) || st.equals("ready", ignoreCase = true))) {
                            emptyList()
                        } else {
                            prev.steps
                        },
                    )
                }
            }

            "message" -> {
                val msgObj = obj.optJSONObject("message") ?: obj
                _state.update { prev ->
                    val parsed = PcRemoteJsonParser.parseMessage(msgObj, fallbackIndex = prev.messages.size)
                        ?: return@update prev
                    val existingIdx = prev.messages.indexOfLast { it.id == parsed.id }
                    val nextMsgs = if (existingIdx >= 0) {
                        prev.messages.toMutableList().apply { set(existingIdx, parsed) }
                    } else {
                        prev.messages + parsed
                    }
                    prev.copy(messages = nextMsgs)
                }
            }

            "step" -> {
                _state.update { prev ->
                    val step = PcRemoteJsonParser.parseStepEvent(obj, indexHint = prev.steps.size)
                        ?: return@update prev
                    val nextSteps = prev.steps.toMutableList()
                    val isFinish = step.type.lowercase() in setOf("done", "complete", "completed", "ok", "error", "fail", "failed")
                    val isGenericDone = isFinish && step.name.isBlank() && step.desc.equals("Completed", ignoreCase = true)
                    val matchIdx = when {
                        isGenericDone -> nextSteps.indexOfLast { it.type.equals("start", ignoreCase = true) }
                        isFinish && step.name.isNotBlank() -> nextSteps.indexOfLast {
                            it.name.equals(step.name, ignoreCase = true) && it.type.equals("start", ignoreCase = true)
                        }
                        else -> -1
                    }
                    if (matchIdx >= 0) {
                        val existing = nextSteps[matchIdx]
                        nextSteps[matchIdx] = if (isGenericDone) {
                            existing.copy(
                                type = step.type,
                                durationSec = step.durationSec?.takeIf { it > 0.05 } ?: existing.durationSec,
                            )
                        } else {
                            step.copy(startedAtMs = existing.startedAtMs)
                        }
                    } else if (!isGenericDone) {
                        if (nextSteps.lastOrNull()?.displayLabel() == step.displayLabel()) {
                            nextSteps[nextSteps.lastIndex] = step
                        } else {
                            nextSteps.add(step)
                        }
                    }
                    prev.copy(
                        steps = nextSteps.takeLast(12),
                        pcStatusText = if (isGenericDone && nextSteps.isNotEmpty()) nextSteps.last().displayLabel() else step.displayLabel(),
                    )
                }
            }

            "info" -> {
                _state.update { prev -> PcRemoteJsonParser.applyInfoPatch(prev, obj) }
            }

            "timer" -> {
                val timers = PcRemoteJsonParser.parseTimers(obj.optJSONArray("timers"))
                _state.update { it.copy(timers = timers) }
            }

            "queue" -> {
                val items = PcRemoteJsonParser.parseQueue(obj.optJSONArray("items"))
                _state.update { it.copy(queue = items) }
            }

            "confirm" -> {
                val confirmObj = obj.optJSONObject("confirm") ?: obj
                val confirm = PcRemoteJsonParser.parseConfirm(confirmObj)
                _state.update { it.copy(confirm = confirm) }
            }

            "confirm_done" -> {
                val doneId = obj.optString("id", "")
                _state.update { prev ->
                    if (doneId.isBlank() || prev.confirm?.id == doneId) prev.copy(confirm = null) else prev
                }
            }

            "chat_reset" -> {
                scope.launch(Dispatchers.IO) {
                    runCatching { client.fetchState(baseUrl, token) }.getOrNull()?.let { snap ->
                        _state.update { prev ->
                            if (!prev.isActive) prev
                            else PcRemoteJsonParser.applySnapshot(prev, snap)
                        }
                    }
                }
            }
        }
    }

    private fun startTimerTicker() {
        timerTickJob?.cancel()
        timerTickJob = scope.launch {
            while (isActive && _state.value.isActive) {
                delay(1000L)
                _state.update { prev ->
                    if (prev.timers.isEmpty()) prev
                    else prev.copy(
                        timers = prev.timers.map { t ->
                            t.copy(remainingSeconds = (t.remainingSeconds - 1).coerceAtLeast(0))
                        }
                    )
                }
            }
        }
    }

    private fun stopLiveLoops() {
        sseJob?.cancel()
        sseJob = null
        timerTickJob?.cancel()
        timerTickJob = null
        client.cancelActiveStream()
    }

    // ---- Cockpit Actions ----

    fun sendMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        runAction { base, token -> client.sendMessage(base, token, clean) }
    }

    fun stop() {
        runAction { base, token -> client.stop(base, token) }
    }

    fun newChat() {
        runAction { base, token -> client.newChat(base, token) }
    }

    fun setMode(mode: String) {
        runAction { base, token ->
            client.setMode(base, token, mode)
            val snap = client.fetchState(base, token)
            _state.update { prev -> PcRemoteJsonParser.applySnapshot(prev, snap) }
        }
    }

    fun setModel(mode: String, model: String) {
        runAction { base, token ->
            client.setModel(base, token, mode, model)
            val snap = client.fetchState(base, token)
            _state.update { prev -> PcRemoteJsonParser.applySnapshot(prev, snap) }
        }
    }

    fun toggleLanguage() {
        val nextLang = if (_state.value.lang == Lang.EN) "fi" else "en"
        runAction { base, token ->
            val res = client.setLanguage(base, token, nextLang)
            val confirmed = res.optString("lang", nextLang)
            _state.update { it.copy(lang = Lang.of(confirmed)) }
        }
    }

    fun toggleMute() {
        val nextMuted = !_state.value.muted
        runAction { base, token ->
            val res = client.setMuted(base, token, nextMuted)
            _state.update { it.copy(muted = res.optBoolean("muted", nextMuted)) }
        }
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        runAction { base, token -> client.speak(base, token, clean) }
    }

    fun refreshSavedChats() {
        val snap = _state.value
        val token = activeToken
        if (!snap.isActive || snap.baseUrl.isBlank() || token.isBlank()) return
        _state.update { it.copy(savedChatsLoading = true) }
        scope.launch {
            try {
                val chats = withContext(Dispatchers.IO) { client.fetchChats(snap.baseUrl, token) }
                _state.update { it.copy(savedChats = chats, savedChatsLoading = false) }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        savedChatsLoading = false,
                        errorMessage = friendlyNetworkError(e, it.lang),
                    )
                }
            }
        }
    }

    fun openSavedChat(id: String) {
        runAction { base, token ->
            val res = client.openChat(base, token, id)
            val msgsArr = res.optJSONArray("messages")
            if (msgsArr != null) {
                val parsed = PcRemoteJsonParser.parseMessages(msgsArr)
                _state.update { it.copy(messages = parsed) }
            } else {
                val full = client.fetchState(base, token)
                _state.update { prev -> PcRemoteJsonParser.applySnapshot(prev, full) }
            }
        }
    }

    fun deleteSavedChat(id: String) {
        runAction { base, token ->
            val res = client.deleteChat(base, token, id)
            if (res.optBoolean("ok", true)) {
                _state.update { prev ->
                    prev.copy(savedChats = prev.savedChats.filterNot { it.id == id })
                }
            }
        }
    }

    fun removeQueueItem(index: Int) {
        runAction { base, token ->
            val res = client.removeQueueItem(base, token, index)
            res.optJSONArray("items")?.let { arr ->
                _state.update { it.copy(queue = PcRemoteJsonParser.parseQueue(arr)) }
            }
        }
    }

    fun cancelTimer(label: String) {
        runAction { base, token ->
            val res = client.cancelTimer(base, token, label)
            res.optJSONArray("timers")?.let { arr ->
                _state.update { it.copy(timers = PcRemoteJsonParser.parseTimers(arr)) }
            }
        }
    }

    fun respondConfirm(id: String, allow: Boolean) {
        _state.update { prev ->
            if (prev.confirm?.id == id) prev.copy(confirm = null) else prev
        }
        runAction { base, token -> client.respondConfirm(base, token, id, allow) }
    }

    private fun runAction(block: suspend (baseUrl: String, token: String) -> Unit) {
        val snap = _state.value
        val token = activeToken
        if (!snap.isActive || snap.baseUrl.isBlank() || token.isBlank()) return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { block(snap.baseUrl, token) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PcRemoteApiException) {
                if (e.code == 401 || e.code == 403) {
                    sessionStore.setPcRemoteToken("")
                    activeToken = ""
                    _state.update {
                        it.copy(
                            status = PcRemoteConnectionStatus.ERROR,
                            hasSavedToken = false,
                            errorMessage = it.lang.t(
                                "PC session expired. Re-pair with PIN.",
                                "PC-istunto vanheni. Parita uudelleen PIN-koodilla.",
                            ),
                        )
                    }
                } else {
                    _state.update { it.copy(errorMessage = friendlyNetworkError(e, it.lang)) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(errorMessage = friendlyNetworkError(e, it.lang)) }
            }
        }
    }

    private fun friendlyNetworkError(e: Exception, lang: Lang): String {
        if (e is PcRemoteApiException) {
            return when {
                e.code == 401 || e.errorCode == "invalid_pin" ->
                    lang.t("Invalid PIN. Check the code on Windows Orbi.", "Virheellinen PIN. Tarkista koodi Windowsin Orbista.")
                e.code == 429 || e.errorCode == "rate_limited" ->
                    lang.t("Too many attempts. Wait a moment and try again.", "Liian monta yritystä. Odota hetki ja yritä uudelleen.")
                else -> e.message
            }
        }
        val msg = e.message.orEmpty()
        return when {
            msg.contains("CLEARTEXT", ignoreCase = true) ->
                lang.t("HTTP blocked by system network policy.", "Järjestelmä esti suojaamattoman HTTP-yhteyden.")
            msg.contains("Failed to connect", ignoreCase = true) || msg.contains("ECONNREFUSED", ignoreCase = true) ->
                lang.t("Could not reach PC. Ensure Remote Server is running on the same Wi-Fi/Tailscale.", "PC:hen ei saatu yhteyttä. Varmista että Remote Server on päällä samassa Wi-Fi- tai Tailscale-verkossa.")
            msg.contains("timeout", ignoreCase = true) ->
                lang.t("Connection timed out. Check the PC IP/port and Windows Firewall.", "Yhteys aikakatkaistiin. Tarkista PC:n IP/portti ja Windowsin palomuuri.")
            else -> msg.ifBlank { lang.t("Connection error.", "Yhteysvirhe.") }
        }
    }
}
