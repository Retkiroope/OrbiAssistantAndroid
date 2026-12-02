package com.example.orbi.desktop

import com.example.orbi.ActiveTimer
import com.example.orbi.DesktopHomeGroup
import com.example.orbi.DesktopHomeLight
import com.example.orbi.DesktopHomeState
import com.example.orbi.DesktopHostState
import com.example.orbi.DesktopKeyInfo
import com.example.orbi.DesktopLiveWatchAlert
import com.example.orbi.DesktopLiveWatchState
import com.example.orbi.DesktopLocalAiModelOption
import com.example.orbi.DesktopLocalAiState
import com.example.orbi.DesktopPendingConfirm
import com.example.orbi.DesktopPlanWindow
import com.example.orbi.DesktopProviderModelStat
import com.example.orbi.DesktopQuickItem
import com.example.orbi.DesktopRemoteHostStatus
import com.example.orbi.DesktopStepItem
import com.example.orbi.DesktopUsageDetail
import com.example.orbi.LiveStep
import com.example.orbi.OrbState
import com.example.orbi.OrbiController
import com.example.orbi.OrbiUiState
import com.example.orbi.QueuedPrompt
import com.example.orbi.core.Ask
import com.example.orbi.core.AttachmentUtils
import com.example.orbi.core.BrainError
import com.example.orbi.core.Chat
import com.example.orbi.core.ChatStore
import com.example.orbi.core.ClaudeBrain
import com.example.orbi.core.CommandUsageStore
import com.example.orbi.core.CreditMonitor
import com.example.orbi.core.CustomCommandStore
import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.GeminiBrain
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.NoteStore
import com.example.orbi.core.OfflineMath
import com.example.orbi.core.OpenAiCompatBrain
import com.example.orbi.core.Provider
import com.example.orbi.core.QuickCommand
import com.example.orbi.core.Reply
import com.example.orbi.core.SpeechLearner
import com.example.orbi.core.ToolRunner
import com.example.orbi.core.Turn
import com.example.orbi.core.UsageBucket
import com.example.orbi.core.VoiceText
import com.example.orbi.core.WordToken
import com.example.orbi.data.Settings
import com.example.orbi.remote.PcRemoteJsonParser
import com.example.orbi.remote.PcRemoteManager
import com.example.orbi.remote.PcRemoteModeOption
import com.example.orbi.remote.PcRemoteModelOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.random.Random

class DesktopOrbiController(
    explicitOrbiDir: String? = null,
    private val onRequestRestoreMain: () -> Unit = {},
    private val onRequestCompactPopup: () -> Unit = {},
    private val onRequestQuit: () -> Unit = {},
) : OrbiController {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val appDataDir: File = run {
        val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home", ".")
        File(base, "OrbiDesktop").apply { mkdirs() }
    }

    private val prefs = DesktopPrefsStore(appDataDir)
    private val chatStore = ChatStore(File(appDataDir, "chats.json"))
    private val noteStore = NoteStore(File(appDataDir, "memory.json"))
    private val speechLearner = SpeechLearner(File(appDataDir, "speech_learning.json"))
    private val customCommandStore = CustomCommandStore(File(appDataDir, "custom_commands.json"))
    private val commandUsageStore = CommandUsageStore(File(appDataDir, "command_usage.json"))
    private val creditMonitor = CreditMonitor(File(appDataDir, "credit_usage.json"))
    private val pcRemoteManager = PcRemoteManager(
        scope = scope,
        sessionStore = prefs,
        deviceName = "Orbi Desktop",
    )
    private val bridge = DesktopPythonBridge(explicitOrbiDir)

    @Volatile
    var isMainWindowMinimized: Boolean = false

    fun loadPopupBounds(): DesktopPrefsStore.PopupSavedBounds? = prefs.popupBounds

    fun savePopupBounds(bounds: DesktopPrefsStore.PopupSavedBounds) {
        prefs.popupBounds = bounds
    }

    private var chatId: String = UUID.randomUUID().toString()
    private var activeJob: Job? = null
    private var sseJob: Job? = null
    private var timerTickJob: Job? = null

    private val _uiState = MutableStateFlow(
        OrbiUiState(
            settings = prefs.loadSettings(),
            notes = noteStore.all(),
            learnedCorrections = speechLearner.all(),
            customCommands = customCommandStore.all(),
            rankedQuickCommands = commandUsageStore.rankedCommands(customCommandStore.all(), prefs.loadSettings().lang),
            hasGeminiKey1 = prefs.hasKey(Provider.GEMINI, 1),
            hasGeminiKey2 = prefs.hasKey(Provider.GEMINI, 2),
            hasOpenRouterKey = prefs.hasKey(Provider.OPENROUTER, 1),
            hasClaudeKey = prefs.hasKey(Provider.CLAUDE, 1),
            geminiKey1Preview = prefs.maskedPreview(Provider.GEMINI, 1),
            geminiKey2Preview = prefs.maskedPreview(Provider.GEMINI, 2),
            openRouterKeyPreview = prefs.maskedPreview(Provider.OPENROUTER, 1),
            claudeKeyPreview = prefs.maskedPreview(Provider.CLAUDE, 1),
            monthlyCredits = creditMonitor.load(),
            pcRemote = pcRemoteManager.state.value,
            desktop = DesktopHostState(
                isDesktopApp = true,
                alwaysOnTop = prefs.alwaysOnTop,
                bridgeStatus = "Starting engine…",
            ),
        )
    )
    override val uiState: StateFlow<OrbiUiState> = _uiState.asStateFlow()

    init {
        scope.launch {
            pcRemoteManager.state.collect { remote ->
                _uiState.update { it.copy(pcRemote = remote) }
            }
        }
        startTimerTicker()
        connectOrFallback()
    }

    private val bridgeReconnecting = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun connectOrFallback() {
        scope.launch {
            val ok = reconnectBridgeInternal(isInitial = true)
            if (!ok) {
                // Standalone fallback: reopen last local chat if enabled
                val s = _uiState.value.settings
                if (s.reopenLastChat) {
                    prefs.lastChatId?.let { id ->
                        chatStore.load().firstOrNull { it.id == id }
                    }?.let { openChat(it) }
                }
                _uiState.update {
                    it.copy(
                        savedChats = chatStore.load(),
                        desktop = it.desktop.copy(
                            bridgeConnected = false,
                            bridgeStatus = "Standalone cloud brains active",
                        ),
                    )
                }
            }
        }
    }

    override fun desktopReconnectBridge() {
        scope.launch {
            _uiState.update {
                it.copy(desktop = it.desktop.copy(bridgeStatus = "Reconnecting engine…"))
            }
            val ok = reconnectBridgeInternal(isInitial = false)
            if (!ok) {
                _uiState.update {
                    it.copy(
                        desktop = it.desktop.copy(
                            bridgeConnected = false,
                            bridgeStatus = "Engine offline · Click Reconnect",
                        )
                    )
                }
            }
        }
    }

    private suspend fun ensureBridgeAlive(): Boolean {
        if (bridge.isRunning) return true
        return reconnectBridgeInternal(isInitial = false)
    }

    private suspend fun reconnectBridgeInternal(isInitial: Boolean): Boolean {
        if (!bridgeReconnecting.compareAndSet(false, true)) {
            repeat(20) {
                delay(150L)
                if (!bridgeReconnecting.get()) return bridge.isRunning
            }
            return bridge.isRunning
        }
        return try {
            val hs = withContext(Dispatchers.IO) { bridge.startHost() }
            if (hs != null) {
                _uiState.update {
                    it.copy(
                        desktop = it.desktop.copy(
                            bridgeConnected = true,
                            bridgeStatus = "${hs.host.ifBlank { "127.0.0.1" }}:${hs.port}" +
                                hs.version.takeIf { v -> v.isNotBlank() }?.let { v -> " · v$v" }.orEmpty(),
                        )
                    )
                }
                syncInitialHostState()
                startHostSseLoop()
                true
            } else {
                false
            }
        } finally {
            bridgeReconnecting.set(false)
        }
    }

    private suspend fun syncInitialHostState() = withContext(Dispatchers.IO) {
        runCatching {
            val stateObj = bridge.fetchState()
            if (stateObj.length() > 0) applyBridgeSnapshot(stateObj)
        }
        runCatching {
            val settingsObj = bridge.fetchDesktopSettings()
            if (settingsObj.length() > 0) applyBridgeDesktopSettings(settingsObj)
        }
        runCatching {
            val remObj = bridge.fetchRemoteStatus()
            if (remObj.length() > 0) applyBridgeRemoteStatus(remObj)
        }
        runCatching {
            val chatsArr = bridge.fetchChats()
            applyBridgeSavedChats(chatsArr)
        }
        runCatching {
            val qArr = bridge.fetchQuickItems()
            if (qArr.length() > 0) applyBridgeQuickItems(qArr)
        }
        runCatching {
            val locObj = bridge.fetchLocalAiStatus(false)
            if (locObj.length() > 0) applyBridgeLocalAiStatus(locObj)
        }
    }

    private fun startHostSseLoop() {
        sseJob?.cancel()
        sseJob = scope.launch(Dispatchers.IO) {
            var respawnAttempts = 0
            while (isActive) {
                if (!bridge.isRunning) {
                    if (respawnAttempts >= 3) break
                    respawnAttempts++
                    _uiState.update {
                        it.copy(
                            desktop = it.desktop.copy(
                                bridgeConnected = false,
                                bridgeStatus = "Reconnecting engine ($respawnAttempts/3)…",
                            )
                        )
                    }
                    delay(1500L)
                    val hs = runCatching { bridge.startHost() }.getOrNull()
                    if (hs != null) {
                        respawnAttempts = 0
                        _uiState.update {
                            it.copy(
                                desktop = it.desktop.copy(
                                    bridgeConnected = true,
                                    bridgeStatus = "${hs.host.ifBlank { "127.0.0.1" }}:${hs.port}" +
                                        hs.version.takeIf { v -> v.isNotBlank() }?.let { v -> " · v$v" }.orEmpty(),
                                )
                            )
                        }
                        syncInitialHostState()
                    } else {
                        continue
                    }
                }
                val exit = bridge.streamEvents(
                    onConnected = {
                        respawnAttempts = 0
                        _uiState.update {
                            it.copy(desktop = it.desktop.copy(bridgeConnected = true))
                        }
                    },
                    onEvent = { evType, obj ->
                        handleBridgeEvent(evType, obj)
                    },
                )
                if (exit is DesktopSseExit.Cancelled) break
                delay(1500L)
            }
            if (!_uiState.value.desktop.bridgeConnected) return@launch
            _uiState.update {
                it.copy(
                    desktop = it.desktop.copy(
                        bridgeConnected = false,
                        bridgeStatus = "Engine disconnected · Click Reconnect",
                    )
                )
            }
        }
    }

    private fun handleBridgeEvent(eventType: String, obj: JSONObject) {
        when (eventType.lowercase()) {
            "snapshot" -> applyBridgeSnapshot(obj)

            "state" -> {
                val st = obj.optString("state", "idle")
                val statusText = obj.optString("status", "")
                val orb = mapOrbState(st, obj.optBoolean("busy", false))
                _uiState.update { prev ->
                    prev.copy(
                        orb = orb,
                        status = statusText,
                        liveSteps = if (orb == OrbState.READY) emptyList() else prev.liveSteps,
                    )
                }
            }

            "message" -> {
                val msgObj = obj.optJSONObject("message") ?: obj
                _uiState.update { prev ->
                    val parsed = parseBridgeMessage(msgObj, prev.turns.size) ?: return@update prev
                    val existingIdx = prev.turns.indexOfLast { it.id == parsed.id }
                    val pendingIdx = if (existingIdx < 0 && parsed.role == "user") {
                        prev.turns.indexOfFirst {
                            it.id.startsWith("pending_") &&
                                it.role == "user" &&
                                it.text.trim() == parsed.text.trim()
                        }
                    } else -1
                    val nextTurns = when {
                        existingIdx >= 0 -> prev.turns.toMutableList().apply { set(existingIdx, parsed) }
                        pendingIdx >= 0 -> prev.turns.toMutableList().apply { set(pendingIdx, parsed) }
                        else -> prev.turns + parsed
                    }
                    prev.copy(
                        turns = nextTurns,
                        streamingText = "",
                        streamingThinking = "",
                        currentAssistAnswer = if (parsed.role == "assistant") parsed.text else prev.currentAssistAnswer,
                        sessionRequests = if (parsed.role == "user" && pendingIdx < 0 && existingIdx < 0) prev.sessionRequests + 1 else prev.sessionRequests,
                        sessionTokens = prev.sessionTokens + if (pendingIdx < 0) (parsed.text.length / 4) else 0,
                    )
                }
            }

            "step" -> {
                val inner = obj.optJSONObject("event") ?: obj
                val step = PcRemoteJsonParser.parseStepEvent(obj, _uiState.value.liveSteps.size) ?: return
                val label = step.displayLabel()
                val rawType = step.type.lowercase()
                val isFinish = rawType in setOf("done", "complete", "completed", "ok", "error", "fail", "failed")
                val isErr = rawType in setOf("error", "fail", "failed")
                val isGenericDone = isFinish && step.name.isBlank() && step.desc.equals("Completed", ignoreCase = true)
                val cmdStr = inner.optString("cmd", "")
                val detailStr = inner.optString("detail", "")
                val resultStr = inner.optString("result", "")

                _uiState.update { prev ->
                    val list = prev.liveSteps.toMutableList()
                    if (isGenericDone) {
                        if (list.isNotEmpty() && (step.durationSec ?: 0.0) > 0.05) {
                            val durSuffix = String.format(java.util.Locale.US, " (%.1fs)", step.durationSec)
                            val prevLbl = list.last().label
                            if (!prevLbl.endsWith("s)")) {
                                list[list.lastIndex] = list.last().copy(label = prevLbl + durSuffix)
                            }
                        }
                    } else if (isFinish && list.isNotEmpty()) {
                        list[list.lastIndex] = list.last().copy(label = label)
                    } else if (list.lastOrNull()?.label != label) {
                        list.add(LiveStep(label = label, startedAtMs = step.startedAtMs))
                    }

                    val detList = prev.desktop.detailedSteps.toMutableList()
                    if (rawType == "start") {
                        for (i in detList.indices) {
                            if (detList[i].status == "running") {
                                detList[i] = detList[i].copy(status = "done")
                            }
                        }
                        detList.add(
                            DesktopStepItem(
                                id = "ds_${System.nanoTime()}_${detList.size}",
                                desc = inner.optString("desc", inner.optString("name", label)).ifBlank { label },
                                cmd = cmdStr,
                                detail = detailStr,
                                result = resultStr,
                                status = "running",
                            )
                        )
                    } else if (rawType == "skipped") {
                        detList.add(
                            DesktopStepItem(
                                id = "ds_${System.nanoTime()}_${detList.size}",
                                desc = inner.optString("desc", label).ifBlank { label },
                                cmd = cmdStr,
                                detail = detailStr,
                                result = resultStr,
                                status = "skipped",
                            )
                        )
                    } else if (detList.isNotEmpty()) {
                        val last = detList.last()
                        detList[detList.lastIndex] = last.copy(
                            status = if (isErr) "error" else "done",
                            detail = detailStr.ifBlank { last.detail },
                            result = resultStr.ifBlank { last.result },
                            durationSec = step.durationSec ?: last.durationSec,
                        )
                    }

                    val nextStatus = if (isGenericDone && list.isNotEmpty()) list.last().label else label
                    prev.copy(
                        liveSteps = list.takeLast(12),
                        status = nextStatus,
                        desktop = prev.desktop.copy(detailedSteps = detList.takeLast(50)),
                    )
                }
            }

            "info" -> applyBridgeInfo(obj)

            "timer" -> {
                val timers = PcRemoteJsonParser.parseTimers(obj.optJSONArray("timers"))
                    .map { it.toActiveTimer() }
                _uiState.update { it.copy(activeTimers = timers) }
            }

            "queue" -> {
                val q = PcRemoteJsonParser.parseQueue(obj.optJSONArray("items") ?: obj.optJSONArray("queue"))
                    .map { it.toQueuedPrompt() }
                _uiState.update { it.copy(queuedPrompts = q) }
            }

            "confirm" -> {
                val cObj = obj.optJSONObject("confirm") ?: obj
                val id = cObj.optString("id", "").ifBlank { return }
                val question = cObj.optString("question", cObj.optString("message", cObj.optString("title", "")))
                val folder = cObj.optString("folder", "")
                val canAlways = cObj.optBoolean("canAlways", folder.isNotBlank())
                _uiState.update { prev ->
                    prev.copy(
                        desktop = prev.desktop.copy(
                            pendingConfirm = DesktopPendingConfirm(
                                id = id,
                                question = question,
                                folder = folder,
                                canAlways = canAlways,
                            )
                        )
                    )
                }
            }

            "confirm_done" -> {
                val doneId = obj.optString("id", "")
                _uiState.update { prev ->
                    val cur = prev.desktop.pendingConfirm
                    if (cur != null && (doneId.isBlank() || cur.id == doneId)) {
                        prev.copy(desktop = prev.desktop.copy(pendingConfirm = null))
                    } else prev
                }
            }

            "chat_reset" -> {
                val msgsArr = obj.optJSONArray("messages")
                if (msgsArr != null) {
                    val parsed = parseBridgeMessagesArray(msgsArr)
                    _uiState.update {
                        it.copy(
                            turns = parsed,
                            liveSteps = emptyList(),
                            streamingText = "",
                            streamingThinking = "",
                            currentAssistAnswer = null,
                            draft = if (it.draftFromSpeech) "" else it.draft,
                            draftFromSpeech = false,
                            draftTokens = if (it.draftFromSpeech) emptyList() else it.draftTokens,
                            openChatNonce = it.openChatNonce + 1,
                        )
                    }
                } else {
                    scope.launch(Dispatchers.IO) {
                        runCatching { bridge.fetchState() }.getOrNull()?.let(::applyBridgeSnapshot)
                    }
                }
            }

            "draft" -> {
                val text = obj.optString("text", "")
                val tokens = buildWordTokensFromDraftEvent(
                    text = text,
                    altsObj = obj.optJSONObject("alternatives"),
                    autoArr = obj.optJSONArray("autoFixes"),
                )
                _uiState.update {
                    it.copy(
                        draft = text,
                        draftFromSpeech = text.isNotBlank(),
                        draftTokens = tokens,
                        orb = OrbState.READY,
                    )
                }
            }

            "submit_draft" -> {
                sendDraft()
            }

            "remote" -> {
                val st = obj.optJSONObject("status") ?: obj
                applyBridgeRemoteStatus(st)
            }

            "usage" -> {
                desktopRefreshUsage()
            }

            "local_ai" -> {
                val st = obj.optJSONObject("status") ?: obj
                applyBridgeLocalAiStatus(st)
            }

            "live_watch" -> {
                val st = obj.optJSONObject("watch") ?: obj
                applyBridgeLiveWatchStatus(st)
            }

            "live_watch_alert" -> {
                handleLiveWatchAlert(obj)
            }

            "popup", "ui_action" -> {
                val act = obj.optString("action", obj.optString("what", "")).trim().lowercase()
                when {
                    act == "new_chat" -> {
                        _uiState.update {
                            it.copy(
                                turns = emptyList(),
                                liveSteps = emptyList(),
                                streamingText = "",
                                streamingThinking = "",
                                currentAssistAnswer = null,
                                openChatNonce = it.openChatNonce + 1,
                                desktop = it.desktop.copy(detailedSteps = emptyList()),
                            )
                        }
                    }
                    act == "pin" -> {
                        prefs.alwaysOnTop = true
                        _uiState.update { it.copy(desktop = it.desktop.copy(alwaysOnTop = true)) }
                    }
                    act == "unpin" -> {
                        prefs.alwaysOnTop = false
                        _uiState.update { it.copy(desktop = it.desktop.copy(alwaysOnTop = false)) }
                    }
                    act == "popup" -> {
                        scope.launch(Dispatchers.Main) { onRequestCompactPopup() }
                    }
                    act in setOf(
                        "settings", "settings_ai", "settings_voice", "settings_quick",
                        "chats", "usage", "steps", "home", "remote", "watch", "close_panel",
                    ) -> {
                        if (act.startsWith("settings")) refreshPlatformStatus()
                        if (act == "chats") refreshChats()
                        if (act == "usage") desktopRefreshUsage()
                        if (act == "home") desktopRefreshHome()
                        if (act == "watch") desktopRefreshLiveWatch(probe = true)
                        _uiState.update {
                            it.copy(
                                desktop = it.desktop.copy(
                                    requestedDestination = act,
                                    requestedDestinationNonce = it.desktop.requestedDestinationNonce + 1,
                                )
                            )
                        }
                        scope.launch(Dispatchers.Main) { onRequestRestoreMain() }
                    }
                    act == "open_main" || act == "restore" || act == "chat" || act == "close_popup" -> {
                        _uiState.update {
                            it.copy(
                                desktop = it.desktop.copy(
                                    requestedDestination = "chat",
                                    requestedDestinationNonce = it.desktop.requestedDestinationNonce + 1,
                                )
                            )
                        }
                        scope.launch(Dispatchers.Main) { onRequestRestoreMain() }
                    }
                }
            }

            "quit" -> {
                scope.launch(Dispatchers.Main) { onRequestQuit() }
            }
        }
    }

    private fun applyBridgeSnapshot(obj: JSONObject) {
        applyBridgeInfo(obj)
        val msgs = if (obj.has("messages")) parseBridgeMessagesArray(obj.optJSONArray("messages")) else _uiState.value.turns
        val steps = if (obj.has("steps")) {
            PcRemoteJsonParser.parseSteps(obj.optJSONArray("steps")).map { it.toLiveStep() }
        } else _uiState.value.liveSteps
        val timers = if (obj.has("timers")) {
            PcRemoteJsonParser.parseTimers(obj.optJSONArray("timers")).map { it.toActiveTimer() }
        } else _uiState.value.activeTimers
        val queue = if (obj.has("queue")) {
            PcRemoteJsonParser.parseQueue(obj.optJSONArray("queue")).map { it.toQueuedPrompt() }
        } else _uiState.value.queuedPrompts
        val quickArr = obj.optJSONArray("quick")
        val quickCmds = if (quickArr != null) {
            applyBridgeQuickItems(quickArr)
            val parsedQuick = PcRemoteJsonParser.parseQuick(quickArr)
            parsedQuick.mapIndexed { idx, item ->
                QuickCommand(
                    key = "py_quick_$idx",
                    label = item.label,
                    prompt = item.prompt,
                    isCustom = true,
                    useCount = 0,
                )
            }
        } else _uiState.value.rankedQuickCommands

        obj.optJSONObject("remote")?.let(::applyBridgeRemoteStatus)
        obj.optJSONObject("liveWatch")?.let(::applyBridgeLiveWatchStatus)

        val snapConfirm = obj.optJSONObject("confirm")?.let { cObj ->
            val cid = cObj.optString("id", "")
            if (cid.isNotBlank()) {
                val folder = cObj.optString("folder", "")
                DesktopPendingConfirm(
                    id = cid,
                    question = cObj.optString("question", cObj.optString("message", "")),
                    folder = folder,
                    canAlways = cObj.optBoolean("canAlways", folder.isNotBlank()),
                )
            } else null
        }
        val snapDraftObj = obj.optJSONObject("draft")
        val snapDraftText = snapDraftObj?.optString("text", "").orEmpty()
        val snapDraftTokens = if (snapDraftText.isNotBlank()) {
            buildWordTokensFromDraftEvent(
                text = snapDraftText,
                altsObj = snapDraftObj?.optJSONObject("alternatives"),
                autoArr = snapDraftObj?.optJSONArray("autoFixes"),
            )
        } else emptyList()
        val clearStaleSpeechDraft = obj.has("draft") && snapDraftText.isBlank()

        _uiState.update { prev ->
            prev.copy(
                turns = msgs,
                liveSteps = steps,
                activeTimers = timers,
                queuedPrompts = queue,
                rankedQuickCommands = quickCmds.ifEmpty { prev.rankedQuickCommands },
                status = obj.optString("status", prev.status),
                orb = mapOrbState(obj.optString("state", "idle"), obj.optBoolean("busy", false)),
                draft = when {
                    snapDraftText.isNotBlank() -> snapDraftText
                    clearStaleSpeechDraft && prev.draftFromSpeech -> ""
                    else -> prev.draft
                },
                draftFromSpeech = when {
                    snapDraftText.isNotBlank() -> true
                    clearStaleSpeechDraft && prev.draftFromSpeech -> false
                    else -> prev.draftFromSpeech
                },
                draftTokens = when {
                    snapDraftText.isNotBlank() -> snapDraftTokens
                    clearStaleSpeechDraft && prev.draftFromSpeech -> emptyList()
                    else -> prev.draftTokens
                },
                desktop = prev.desktop.copy(
                    pendingConfirm = if (obj.has("confirm")) snapConfirm else prev.desktop.pendingConfirm,
                ),
            )
        }
    }

    private fun applyBridgeInfo(obj: JSONObject) {
        val mode = obj.optString("mode", _uiState.value.desktop.activeMode)
        val modes = if (obj.has("modes")) parseDesktopModes(obj.opt("modes")) else _uiState.value.desktop.modes
        val model = obj.optString("model", _uiState.value.desktop.activeModelId)
        val rawModelLabel = obj.optString("modelLabel", obj.optString("model_label", ""))
        val modeName = obj.optString("modeName", "")
        val modelLabel = rawModelLabel.ifBlank {
            modeName.ifBlank { _uiState.value.desktop.activeModelLabel }
        }
        val langCode = obj.optString("lang", _uiState.value.settings.lang.code)
        val muted = if (obj.has("muted")) obj.optBoolean("muted", false) else !_uiState.value.settings.voiceOn
        val talkKey = obj.optString("talkKey", _uiState.value.desktop.talkKey)
        val mic = obj.optString("mic", _uiState.value.desktop.micName)
        val voiceAvail = obj.optBoolean("voiceAvailable", _uiState.value.desktop.voiceAvailable)
        val isDevVal = if (obj.has("isDev")) obj.optBoolean("isDev", false) else _uiState.value.desktop.isDev
        val ver = obj.optString("version", _uiState.value.desktop.version)

        _uiState.update { prev ->
            prev.copy(
                settings = prev.settings.copy(
                    lang = Lang.of(langCode),
                    voiceOn = !muted,
                ),
                desktop = prev.desktop.copy(
                    isDev = isDevVal,
                    version = ver.ifBlank { prev.desktop.version },
                    activeMode = mode,
                    modes = modes,
                    activeModelId = model,
                    activeModelLabel = modelLabel,
                    talkKey = talkKey.ifBlank { prev.desktop.talkKey },
                    micName = mic,
                    voiceAvailable = voiceAvail,
                ),
            )
        }
    }

    private fun applyBridgeDesktopSettings(obj: JSONObject) {
        val speedPct = obj.optInt("speed", 0)
        val rate = (1.0f + (speedPct / 100f)).coerceIn(0.6f, 1.8f)
        val reviewSpeech = obj.optBoolean("review_speech", _uiState.value.settings.reviewSpeech)
        val readTyped = obj.optBoolean("read_typed_replies", _uiState.value.settings.readTypedReplies)
        val reopenLast = obj.optBoolean("reopen_last_chat", _uiState.value.settings.reopenLastChat)
        val freeOnly = obj.optBoolean("free_only", _uiState.value.settings.freeOnly)
        val startWin = obj.optBoolean("start_with_windows", false)
        val startMin = obj.optBoolean("start_minimized", false)
        val popupBg = obj.optBoolean("popup_on_background", true)
        val popupMin = obj.optBoolean("popup_when_minimized", false)
        val smartSuggest = obj.optBoolean("smart_model_suggest", true)
        val customInstructions = obj.optString("custom_instructions", _uiState.value.desktop.customInstructions)
        val googleSearchGrounding = obj.optBoolean("google_search_grounding", _uiState.value.desktop.googleSearchGrounding)
        val urlContext = obj.optBoolean("url_context", _uiState.value.desktop.urlContext)
        val mediaResolution = obj.optString("media_resolution", _uiState.value.desktop.mediaResolution).ifBlank { "default" }
        val safetyLevel = obj.optString("safety_level", _uiState.value.desktop.safetyLevel).ifBlank { "default" }
        val maxOutputTokens = obj.optInt("max_output_tokens", _uiState.value.desktop.maxOutputTokens).coerceAtLeast(0)
        val sharedEd = obj.optBoolean("shared_edition", false)
        val shellAcc = obj.optBoolean("shell_access", false)
        val permMode = obj.optString("permission_mode", "ask_once")
        val talkKey = obj.optString("talkKey", _uiState.value.desktop.talkKey)
        val mic = obj.optString("mic", _uiState.value.desktop.micName)
        val ver = obj.optString("version", _uiState.value.desktop.version)

        val alwaysAllow = buildList {
            val arr = obj.optJSONArray("always_allow")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }
        val appsMap = linkedMapOf<String, String>()
        obj.optJSONObject("apps")?.let { aObj ->
            val iter = aObj.keys()
            while (iter.hasNext()) {
                val k = iter.next()
                val v = aObj.optString(k, "").trim()
                if (k.isNotBlank() && v.isNotBlank()) appsMap[k] = v
            }
        }
        val folders = buildList {
            val arr = obj.optJSONArray("project_folders")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val f = arr.optString(i).trim()
                    if (f.isNotEmpty()) add(f)
                }
            }
        }
        val hasNotesField = obj.has("notes")
        val notes = buildList {
            val arr = obj.optJSONArray("notes")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val n = arr.optString(i).trim()
                    if (n.isNotEmpty()) add(n)
                }
            }
        }
        val keysMap = mutableMapOf<String, DesktopKeyInfo>()
        obj.optJSONObject("keys")?.let { kRoot ->
            val iter = kRoot.keys()
            while (iter.hasNext()) {
                val m = iter.next()
                val item = kRoot.optJSONObject(m) ?: continue
                keysMap[m] = DesktopKeyInfo(
                    mode = m,
                    name = item.optString("name", m),
                    has = item.optBoolean("has", false),
                    masked = item.optString("masked", ""),
                )
            }
        }

        obj.optJSONObject("local_ai")?.let(::applyBridgeLocalAiStatus)

        _uiState.update { prev ->
            prev.copy(
                notes = if (hasNotesField) notes else prev.notes,
                settings = prev.settings.copy(
                    speechRate = rate,
                    reviewSpeech = reviewSpeech,
                    readTypedReplies = readTyped,
                    reopenLastChat = reopenLast,
                    freeOnly = freeOnly,
                ),
                desktop = prev.desktop.copy(
                    isDev = !sharedEd,
                    sharedEdition = sharedEd,
                    version = ver.ifBlank { prev.desktop.version },
                    startWithWindows = startWin,
                    startMinimized = startMin,
                    popupOnBackground = popupBg,
                    popupWhenMinimized = popupMin,
                    smartModelSuggest = smartSuggest,
                    customInstructions = customInstructions,
                    googleSearchGrounding = googleSearchGrounding,
                    urlContext = urlContext,
                    mediaResolution = mediaResolution,
                    safetyLevel = safetyLevel,
                    maxOutputTokens = maxOutputTokens,
                    shellAccess = shellAcc,
                    alwaysAllowList = alwaysAllow,
                    customApps = appsMap,
                    permissionMode = permMode,
                    talkKey = talkKey.ifBlank { prev.desktop.talkKey },
                    micName = mic,
                    trustedFolders = folders,
                    windowsKeys = keysMap,
                ),
            )
        }
    }

    private fun applyBridgeQuickItems(arr: JSONArray) {
        val items = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label", "").trim()
                val cmd = o.optString("cmd", o.optString("prompt", "")).trim()
                if (label.isNotEmpty() && cmd.isNotEmpty()) {
                    add(
                        DesktopQuickItem(
                            id = o.optString("id", "q_$i"),
                            label = label,
                            cmd = cmd,
                            accent = o.optString("accent", "neutral"),
                        )
                    )
                }
            }
        }
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(quickItems = items))
        }
    }

    private fun applyBridgeLocalAiStatus(obj: JSONObject) {
        val installedList = buildList {
            val arr = obj.optJSONArray("installed_models")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val m = arr.optString(i).trim()
                    if (m.isNotEmpty()) add(m)
                }
            }
        }
        val recList = buildList {
            val arr = obj.optJSONArray("recommended")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val r = arr.optJSONObject(i) ?: continue
                    val id = r.optString("id", "").trim()
                    if (id.isNotEmpty()) {
                        add(
                            DesktopLocalAiModelOption(
                                id = id,
                                name = r.optString("name", id),
                                desc = r.optString("desc", ""),
                            )
                        )
                    }
                }
            }
        }
        val nextLoc = DesktopLocalAiState(
            installed = obj.optBoolean("installed", false),
            running = obj.optBoolean("running", false),
            modelReady = obj.optBoolean("model_ready", false),
            enabled = obj.optBoolean("enabled", _uiState.value.desktop.localAi.enabled),
            smartRouting = obj.optBoolean("smart_routing", _uiState.value.desktop.localAi.smartRouting),
            installing = obj.optBoolean("installing", false),
            progress = obj.optInt("progress", 0),
            stage = obj.optString("stage", ""),
            message = obj.optString("message", obj.optString("detail", "")),
            error = obj.optString("error", ""),
            model = obj.optString("model", _uiState.value.desktop.localAi.model).ifBlank { "qwen2.5:3b" },
            installedModels = installedList,
            recommended = recList,
        )
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(localAi = nextLoc))
        }
    }

    private fun applyBridgeHomeState(obj: JSONObject) {
        val ok = obj.optBoolean("ok", false)
        val paired = obj.optBoolean("paired", ok)
        val err = obj.optString("error", "")
        val groups = buildList {
            val arr = obj.optJSONArray("groups")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val g = arr.optJSONObject(i) ?: continue
                    add(
                        DesktopHomeGroup(
                            id = g.opt("id")?.toString() ?: "g_$i",
                            name = g.optString("name", "Room"),
                            on = g.optBoolean("on", false),
                        )
                    )
                }
            }
        }
        val lights = buildList {
            val arr = obj.optJSONArray("lights")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val l = arr.optJSONObject(i) ?: continue
                    val b = if (l.has("brightness") && !l.isNull("brightness")) l.optInt("brightness") else null
                    add(
                        DesktopHomeLight(
                            id = l.opt("id")?.toString() ?: "l_$i",
                            name = l.optString("name", "Light"),
                            on = l.optBoolean("on", false),
                            brightness = b,
                        )
                    )
                }
            }
        }
        _uiState.update { prev ->
            prev.copy(
                desktop = prev.desktop.copy(
                    home = prev.desktop.home.copy(
                        loaded = true,
                        ok = ok,
                        paired = paired,
                        error = err,
                        groups = groups,
                        lights = lights,
                    )
                )
            )
        }
    }

    private fun applyBridgeRemoteStatus(obj: JSONObject) {
        val clientsList = buildList {
            val arr = obj.optJSONArray("clients")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val el = arr.opt(i)
                    when (el) {
                        is String -> if (el.isNotBlank()) add(el)
                        is JSONObject -> add(el.optString("device", el.optString("ip", "Client")))
                    }
                }
            }
        }
        val status = DesktopRemoteHostStatus(
            running = obj.optBoolean("running", false),
            url = obj.optString("url", ""),
            pairUrl = obj.optString("pairUrl", ""),
            ip = obj.optString("ip", ""),
            port = obj.optInt("port", 8765),
            pin = obj.optString("pin", ""),
            autostart = obj.optBoolean("autostart", false),
            clientCount = obj.optInt("clientCount", clientsList.size),
            clients = clientsList,
            host = obj.optString("host", ""),
            version = obj.optString("version", ""),
        )
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(remoteHost = status))
        }
    }

    private fun applyBridgeSavedChats(arr: JSONArray) {
        val list = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").ifBlank { continue }
                val title = o.optString("title", "Untitled")
                val count = o.optInt("count", 0)
                val dummyTurns = List(count) { idx ->
                    Turn(id = "${id}_$idx", role = "user", text = "")
                }
                add(
                    Chat(
                        id = id,
                        title = title,
                        updated = System.currentTimeMillis() - (i * 60_000L),
                        turns = dummyTurns,
                    )
                )
            }
        }
        _uiState.update { it.copy(savedChats = list) }
    }

    private fun parseDesktopModes(raw: Any?): List<PcRemoteModeOption> {
        if (raw is JSONArray) {
            val out = mutableListOf<PcRemoteModeOption>()
            for (i in 0 until raw.length()) {
                val el = raw.optJSONObject(i) ?: continue
                val id = el.optString("id", "").ifBlank { continue }
                val label = el.optString("name", el.optString("label", id))
                val mArr = el.optJSONArray("models")
                val models = buildList {
                    if (mArr != null) {
                        for (j in 0 until mArr.length()) {
                            val mo = mArr.optJSONObject(j) ?: continue
                            val mid = mo.optString("id", "").ifBlank { continue }
                            val mLabel = mo.optString("name", mo.optString("label", mid))
                            add(PcRemoteModelOption(id = mid, label = mLabel))
                        }
                    }
                }
                out += PcRemoteModeOption(id = id, label = label, models = models)
            }
            if (out.isNotEmpty()) return out
        }
        return PcRemoteJsonParser.parseModes(raw)
    }

    private fun parseBridgeMessagesArray(arr: JSONArray?): List<Turn> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Turn>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            parseBridgeMessage(item, i)?.let(out::add)
        }
        return out
    }

    private fun parseBridgeMessage(obj: JSONObject, index: Int): Turn? {
        val rawRole = obj.optString("role", "assistant").lowercase()
        val role = when (rawRole) {
            "user", "human" -> "user"
            "note", "warn", "system", "info" -> "note"
            else -> "assistant" // includes "jarvis"
        }
        val text = obj.optString("text", obj.optString("content", ""))
        if (text.isBlank()) return null
        val modelLabel = obj.optString("modelLabel", obj.optString("model", "")).takeIf { it.isNotBlank() }
        val thinking = obj.optString("thinking", "").takeIf { it.isNotBlank() }
        val id = obj.optString("id", "").ifBlank {
            "py_${index}_${role}_${obj.optString("ts", "")}_${text.hashCode()}"
        }
        return Turn(
            id = id,
            role = role,
            text = text,
            model = modelLabel,
            thinking = thinking,
        )
    }

    private fun buildWordTokensFromDraftEvent(
        text: String,
        altsObj: JSONObject?,
        autoArr: JSONArray?,
    ): List<WordToken> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()

        val autoMap = mutableMapOf<String, String>()
        if (autoArr != null) {
            for (i in 0 until autoArr.length()) {
                val o = autoArr.optJSONObject(i) ?: continue
                val heard = o.optString("heard", "").trim()
                val right = o.optString("right", "").trim()
                if (heard.isNotEmpty() && right.isNotEmpty()) {
                    autoMap[right.lowercase()] = heard
                }
            }
        }

        val altsMap = mutableMapOf<String, List<String>>()
        if (altsObj != null) {
            val keys = altsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = altsObj.optJSONArray(k) ?: continue
                val list = buildList {
                    for (j in 0 until arr.length()) {
                        val s = arr.optString(j).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
                if (list.isNotEmpty()) altsMap[k.lowercase()] = list
            }
        }

        return words.mapIndexed { idx, w ->
            val clean = w.trim('.', ',', '?', '!', ':', ';').lowercase()
            val learnedFrom = autoMap[clean]
            val alts = altsMap[clean] ?: altsMap[idx.toString()].orEmpty()
            WordToken(
                index = idx,
                text = w,
                alternatives = alts,
                learnedFrom = learnedFrom,
            )
        }
    }

    private fun mapOrbState(stateStr: String, busy: Boolean): OrbState = when {
        stateStr.equals("listening", true) -> OrbState.LISTENING
        stateStr.equals("speaking", true) -> OrbState.SPEAKING
        stateStr.equals("thinking", true) || busy -> OrbState.THINKING
        else -> OrbState.READY
    }

    private fun startTimerTicker() {
        timerTickJob?.cancel()
        timerTickJob = scope.launch {
            while (isActive) {
                delay(1000L)
                _uiState.update { prev ->
                    if (prev.activeTimers.isEmpty()) prev
                    else prev.copy(
                        activeTimers = prev.activeTimers.mapNotNull { t ->
                            val next = t.remainingSeconds - 1
                            if (next <= 0 && !prev.desktop.bridgeConnected) null
                            else t.copy(remainingSeconds = next.coerceAtLeast(0))
                        }
                    )
                }
            }
        }
    }

    // ---- OrbiController Implementation ----

    override fun refreshPlatformStatus() {
        val customs = customCommandStore.all()
        val lang = _uiState.value.lang
        _uiState.update {
            it.copy(
                customCommands = customs,
                learnedCorrections = speechLearner.all(),
                rankedQuickCommands = if (it.desktop.bridgeConnected && it.rankedQuickCommands.isNotEmpty()) {
                    it.rankedQuickCommands
                } else {
                    commandUsageStore.rankedCommands(customs, lang)
                },
                monthlyCredits = creditMonitor.load(),
            )
        }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) {
                runCatching { bridge.fetchDesktopSettings() }.getOrNull()?.let(::applyBridgeDesktopSettings)
                runCatching { bridge.fetchRemoteStatus() }.getOrNull()?.let(::applyBridgeRemoteStatus)
            }
        }
    }

    override fun updateSettings(settings: Settings) {
        val prev = _uiState.value.settings
        prefs.saveSettings(settings)
        _uiState.update { it.copy(settings = settings) }

        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (settings.lang != prev.lang) bridge.setLanguage(settings.lang.code)
                    if (settings.voiceOn != prev.voiceOn) bridge.setMuted(!settings.voiceOn)
                    if (settings.reviewSpeech != prev.reviewSpeech) bridge.setDesktopSetting("review_speech", settings.reviewSpeech)
                    if (settings.readTypedReplies != prev.readTypedReplies) bridge.setDesktopSetting("read_typed_replies", settings.readTypedReplies)
                    if (settings.reopenLastChat != prev.reopenLastChat) bridge.setDesktopSetting("reopen_last_chat", settings.reopenLastChat)
                    if (settings.freeOnly != prev.freeOnly) bridge.setDesktopSetting("free_only", settings.freeOnly)
                    if (settings.speechRate != prev.speechRate) {
                        val speedPct = ((settings.speechRate - 1.0f) * 100f).roundToInt().coerceIn(-50, 50)
                        bridge.setDesktopSetting("speed", speedPct)
                    }
                }
            }
        }
    }

    override fun saveKey(provider: Provider, value: String, index: Int) {
        prefs.setKey(provider, value, index)
        refreshKeyFlags()
        if (bridge.isRunning && index == 1) {
            val mode = when (provider) {
                Provider.GEMINI -> "gemini"
                Provider.OPENROUTER -> "openrouter"
                Provider.CLAUDE -> "claude"
                else -> null
            }
            if (mode != null) desktopSaveWindowsKey(mode, value)
        }
    }

    private fun refreshKeyFlags() {
        _uiState.update {
            it.copy(
                hasGeminiKey1 = prefs.hasKey(Provider.GEMINI, 1),
                hasGeminiKey2 = prefs.hasKey(Provider.GEMINI, 2),
                hasOpenRouterKey = prefs.hasKey(Provider.OPENROUTER, 1),
                hasClaudeKey = prefs.hasKey(Provider.CLAUDE, 1),
                geminiKey1Preview = prefs.maskedPreview(Provider.GEMINI, 1),
                geminiKey2Preview = prefs.maskedPreview(Provider.GEMINI, 2),
                openRouterKeyPreview = prefs.maskedPreview(Provider.OPENROUTER, 1),
                claudeKeyPreview = prefs.maskedPreview(Provider.CLAUDE, 1),
            )
        }
    }

    override fun resetMonthlyCreditCounter() {
        creditMonitor.resetCurrentMonth()
        _uiState.update { it.copy(monthlyCredits = creditMonitor.load()) }
    }

    override fun testGeminiKeyAndFetchModels(index: Int) {
        val s = _uiState.value.settings
        val key = if (s.freeOnly) prefs.getKey(Provider.GEMINI, 1)
        else prefs.getKey(Provider.GEMINI, 2).ifBlank { prefs.getKey(Provider.GEMINI, 1) }
        if (key.isBlank()) return
        _uiState.update { it.copy(keyTestBusy = true, keyTestMessage = null, keyTestOk = null) }
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                GeminiBrain.testKeyAndListModels(key, s.lang)
            }
            _uiState.update {
                it.copy(
                    keyTestBusy = false,
                    keyTestOk = res.ok,
                    keyTestMessage = res.message,
                    discoveredGeminiModels = if (res.ok) res.modelIds else it.discoveredGeminiModels,
                )
            }
        }
    }

    override fun fetchLiveProviderModels(provider: Provider) {
        if (provider == Provider.GEMINI) {
            testGeminiKeyAndFetchModels()
            return
        }
        if (provider == Provider.OPENROUTER) {
            val lang = _uiState.value.lang
            _uiState.update { it.copy(providerModelsBusy = true, providerModelsMessage = null) }
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    OpenAiCompatBrain.fetchLiveFreeModels(
                        Provider.OPENROUTER,
                        prefs.getKey(Provider.OPENROUTER, 1),
                        lang,
                    )
                }
                _uiState.update {
                    it.copy(
                        providerModelsBusy = false,
                        providerModelsOk = res.ok,
                        providerModelsMessage = res.message,
                        discoveredOpenRouterFreeModels = if (res.ok) res.modelIds else it.discoveredOpenRouterFreeModels,
                    )
                }
            }
        }
    }

    override fun setFreeOnly(freeOnly: Boolean) {
        updateSettings(_uiState.value.settings.copy(freeOnly = freeOnly))
    }

    override fun setThinkingLevel(level: String) {
        val resolved = com.example.orbi.core.ThinkingLevel.of(level).id
        updateSettings(_uiState.value.settings.copy(thinkingLevel = resolved))
    }

    override fun pickModel(provider: Provider, modelId: String) {
        val s = _uiState.value.settings
        val next = when (provider) {
            Provider.ORBI_TOOLS -> s.copy(provider = provider, orbiToolsModel = modelId)
            Provider.LOCAL -> s.copy(provider = provider, localModel = modelId)
            Provider.GEMINI -> s.copy(provider = provider, geminiModel = modelId)
            Provider.OPENROUTER -> s.copy(provider = provider, openRouterModel = modelId)
            Provider.CLAUDE -> s.copy(provider = provider, claudeModel = modelId)
        }
        updateSettings(next)
    }

    override fun setLocalAiEnabled(enabled: Boolean) {
        updateSettings(_uiState.value.settings.copy(localAiEnabled = enabled))
        if (bridge.isRunning) desktopSetHostSetting("local_ai_enabled", enabled)
    }

    override fun downloadLocalModel(modelId: String) {}
    override fun cancelLocalDownload() {}
    override fun importLocalModelRef(ref: String) {}
    override fun deleteLocalModel(modelId: String) {}
    override fun unloadLocalModel() {}

    override fun toggleLang() {
        val cur = _uiState.value.settings
        val nextLang = if (cur.lang == Lang.EN) Lang.FI else Lang.EN
        updateSettings(cur.copy(lang = nextLang))
    }

    override fun toggleVoice() {
        val cur = _uiState.value.settings
        updateSettings(cur.copy(voiceOn = !cur.voiceOn))
    }

    override fun testVoice() {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.testVoice() } }
        }
    }

    override fun speakTurn(text: String) {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.speak(text) } }
        }
    }

    override fun addManualNote(fact: String) {
        val clean = fact.trim()
        if (clean.isEmpty()) return
        noteStore.add(clean)
        _uiState.update { it.copy(notes = noteStore.all()) }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) {
                runCatching { bridge.setDesktopSetting("add_note", clean) }
                    .getOrNull()?.let(::applyBridgeDesktopSettings)
            }
        }
    }

    override fun removeNote(index: Int) {
        noteStore.remove(index)
        _uiState.update { it.copy(notes = noteStore.all()) }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) {
                runCatching { bridge.setDesktopSetting("remove_note", index) }
                    .getOrNull()?.let(::applyBridgeDesktopSettings)
            }
        }
    }

    override fun addSpeechRule(heard: String, replacement: String): Boolean {
        val ok = speechLearner.addRule(heard, replacement)
        if (ok) _uiState.update { it.copy(learnedCorrections = speechLearner.all()) }
        return ok
    }

    override fun removeSpeechRule(heard: String) {
        speechLearner.removeRule(heard)
        _uiState.update { it.copy(learnedCorrections = speechLearner.all()) }
    }

    override fun saveCustomCommand(trigger: String, sentence: String, existingId: String?): Boolean {
        val saved = customCommandStore.save(trigger, sentence, existingId) != null
        if (saved) refreshPlatformStatus()
        return saved
    }

    override fun removeCustomCommand(id: String) {
        customCommandStore.remove(id)
        refreshPlatformStatus()
    }

    override fun clearLearnedBanner() {
        _uiState.update { it.copy(lastLearnedBanner = null) }
    }

    override fun updateDraft(text: String) {
        _uiState.update {
            it.copy(
                draft = text,
                draftFromSpeech = if (text.isEmpty()) false else it.draftFromSpeech,
                draftTokens = if (text.isEmpty()) emptyList() else it.draftTokens,
            )
        }
        if (text.isEmpty() && bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.dropDraft() } }
        }
    }

    override fun addAttachmentRefs(refs: List<String>) {
        scope.launch(Dispatchers.IO) {
            val attachDir = File(appDataDir, "attachments")
            val existing = _uiState.value.pendingAttachments
            val remainingSlots = (AttachmentUtils.MAX_ATTACHMENTS - existing.size).coerceAtLeast(0)
            val imported = refs.take(remainingSlots).mapNotNull { path ->
                AttachmentUtils.importLocalFile(File(path), attachDir)
            }
            if (imported.isNotEmpty()) {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(pendingAttachments = it.pendingAttachments + imported) }
                }
            }
        }
    }

    override fun removePendingAttachment(id: String) {
        _uiState.update { prev ->
            prev.copy(pendingAttachments = prev.pendingAttachments.filterNot { it.id == id })
        }
    }

    override fun replaceDraftWord(index: Int, replacement: String) {
        val snap = _uiState.value
        val tokens = snap.draftTokens.toMutableList()
        val idx = tokens.indexOfFirst { it.index == index }
        if (idx < 0) return
        val oldWord = tokens[idx].text
        tokens[idx] = tokens[idx].copy(text = replacement, alternatives = emptyList())
        val newText = tokens.joinToString(" ") { it.text }
        speechLearner.learnFromEdit(oldWord, replacement)
        _uiState.update {
            it.copy(
                draft = newText,
                draftTokens = tokens,
                learnedCorrections = speechLearner.all(),
            )
        }
    }

    override fun undoAutoFixedWord(index: Int) {
        val snap = _uiState.value
        val tokens = snap.draftTokens.toMutableList()
        val idx = tokens.indexOfFirst { it.index == index }
        if (idx < 0) return
        val original = tokens[idx].learnedFrom ?: return
        speechLearner.removeRule(original)
        tokens[idx] = tokens[idx].copy(text = original, learnedFrom = null)
        _uiState.update {
            it.copy(
                draft = tokens.joinToString(" ") { it.text },
                draftTokens = tokens,
                learnedCorrections = speechLearner.all(),
            )
        }
    }

    override fun cancelDraft() {
        _uiState.update { it.copy(draft = "", draftFromSpeech = false, draftTokens = emptyList()) }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.dropDraft() } }
        }
    }

    override fun stopConfirmListening() {}

    override fun cancelTimer(id: String) {
        val label = _uiState.value.activeTimers.firstOrNull { it.id == id }?.cancelLabel ?: id
        _uiState.update { prev -> prev.copy(activeTimers = prev.activeTimers.filterNot { it.id == id }) }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.cancelTimer(label) } }
        }
    }

    override fun removeQueuedPrompt(id: String) {
        if (bridge.isRunning) {
            val idx = _uiState.value.queuedPrompts.indexOfFirst { it.id == id }
            if (idx >= 0) {
                scope.launch(Dispatchers.IO) { runCatching { bridge.removeQueueItem(idx) } }
            }
        }
        _uiState.update { prev -> prev.copy(queuedPrompts = prev.queuedPrompts.filterNot { it.id == id }) }
    }

    override fun newChat() {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.newChat() } }
            return
        }
        chatId = UUID.randomUUID().toString()
        _uiState.update {
            it.copy(
                turns = emptyList(),
                liveSteps = emptyList(),
                streamingText = "",
                streamingThinking = "",
                status = "",
                orb = OrbState.READY,
            )
        }
    }

    override fun refreshChats() {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) {
                runCatching { bridge.fetchChats() }.getOrNull()?.let(::applyBridgeSavedChats)
            }
        } else {
            _uiState.update { it.copy(savedChats = chatStore.load()) }
        }
    }

    override fun openChat(chat: Chat) {
        if (bridge.isRunning || chat.turns.isEmpty()) {
            scope.launch(Dispatchers.IO) {
                if (!ensureBridgeAlive()) return@launch
                val res = runCatching { bridge.openChat(chat.id) }.getOrNull()
                val msgs = res?.optJSONArray("messages")
                if (msgs != null) {
                    val turns = parseBridgeMessagesArray(msgs)
                    _uiState.update {
                        it.copy(turns = turns, openChatNonce = it.openChatNonce + 1)
                    }
                }
            }
            return
        }
        chatId = chat.id
        prefs.lastChatId = chat.id
        _uiState.update {
            it.copy(
                turns = chat.turns,
                openChatNonce = it.openChatNonce + 1,
            )
        }
    }

    override fun deleteChat(chat: Chat) {
        if (bridge.isRunning || chat.turns.isEmpty()) {
            scope.launch(Dispatchers.IO) {
                if (!ensureBridgeAlive()) return@launch
                runCatching { bridge.deleteChat(chat.id) }
                runCatching { bridge.fetchChats() }.getOrNull()?.let(::applyBridgeSavedChats)
            }
            return
        }
        chatStore.delete(chat.id)
        _uiState.update { it.copy(savedChats = chatStore.load()) }
    }

    override fun sendDraft() {
        val snap = _uiState.value
        val text = snap.draft.trim()
        val attachments = snap.pendingAttachments
        if (text.isEmpty() && attachments.isEmpty()) return

        if (snap.pcRemote.isActive) {
            _uiState.update { it.copy(draft = "", draftFromSpeech = false, draftTokens = emptyList()) }
            if (text.isNotEmpty()) pcRemoteManager.sendMessage(text)
            return
        }

        val wasSpoken = snap.draftFromSpeech
        _uiState.update {
            it.copy(
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                pendingAttachments = emptyList(),
            )
        }

        if (bridge.isRunning) {
            val ephem = isMainWindowMinimized && _uiState.value.desktop.popupWhenMinimized
            val fullPrompt = if (attachments.isEmpty()) {
                text
            } else {
                val attachNotes = attachments.map { att ->
                    val hydrated = AttachmentUtils.hydrateForSend(att)
                    val snippet = hydrated.textContent?.take(12_000)
                    if (!snippet.isNullOrBlank()) {
                        "[Attached file: ${att.name}${att.localPath?.let { " ($it)" }.orEmpty()}]\n```\n$snippet\n```"
                    } else {
                        "[Attached file: ${att.name}${att.localPath?.let { " at $it" }.orEmpty()}]"
                    }
                }.joinToString("\n\n")
                listOf(text.ifBlank { "Please inspect the attached file(s)." }, attachNotes)
                    .filter { it.isNotBlank() }
                    .joinToString("\n\n")
            }
            val pendingId = "pending_${System.nanoTime()}"
            val wasBusy = snap.orb == OrbState.THINKING
            _uiState.update { prev ->
                prev.copy(
                    turns = if (wasBusy) prev.turns else prev.turns + Turn(
                        id = pendingId,
                        role = "user",
                        text = fullPrompt,
                        spoken = wasSpoken,
                        attachments = attachments,
                    ),
                    orb = OrbState.THINKING,
                    status = prev.lang.t("Thinking…", "Mietitään…"),
                    sessionRequests = prev.sessionRequests + 1,
                    desktop = if (ephem) {
                        prev.desktop.copy(ephemeralHasTurns = true, ephemeralPopupSaved = false)
                    } else prev.desktop,
                )
            }
            scope.launch(Dispatchers.IO) {
                val sendRes = runCatching {
                    bridge.send(text = fullPrompt, spoken = wasSpoken, ephemeral = ephem)
                }
                val errMsg = sendRes.exceptionOrNull()?.message
                    ?: sendRes.getOrNull()?.optString("error", "")?.takeIf { it.isNotBlank() }
                if (errMsg != null) {
                    _uiState.update { prev ->
                        prev.copy(
                            orb = OrbState.READY,
                            status = "",
                            turns = prev.turns + Turn(
                                role = "note",
                                text = "Send failed: $errMsg",
                            ),
                        )
                    }
                }
            }
        } else {
            runStandaloneSend(text, wasSpoken, attachments)
        }
    }

    override fun send(raw: String, spoken: Boolean) {
        val text = raw.trim()
        if (text.isEmpty()) return
        if (_uiState.value.pcRemote.isActive) {
            pcRemoteManager.sendMessage(text)
            return
        }
        if (bridge.isRunning) {
            val ephem = isMainWindowMinimized && _uiState.value.desktop.popupWhenMinimized
            val pendingId = "pending_${System.nanoTime()}"
            val wasBusy = _uiState.value.orb == OrbState.THINKING
            _uiState.update { prev ->
                prev.copy(
                    turns = if (wasBusy) prev.turns else prev.turns + Turn(
                        id = pendingId,
                        role = "user",
                        text = text,
                        spoken = spoken,
                    ),
                    orb = OrbState.THINKING,
                    status = prev.lang.t("Thinking…", "Mietitään…"),
                    sessionRequests = prev.sessionRequests + 1,
                )
            }
            scope.launch(Dispatchers.IO) {
                val sendRes = runCatching {
                    bridge.send(text = text, spoken = spoken, ephemeral = ephem)
                }
                val errMsg = sendRes.exceptionOrNull()?.message
                    ?: sendRes.getOrNull()?.optString("error", "")?.takeIf { it.isNotBlank() }
                if (errMsg != null) {
                    _uiState.update { prev ->
                        prev.copy(
                            orb = OrbState.READY,
                            status = "",
                            turns = prev.turns + Turn(
                                role = "note",
                                text = "Send failed: $errMsg",
                            ),
                        )
                    }
                }
            }
        } else {
            runStandaloneSend(text, spoken, emptyList())
        }
    }

    override fun askAiInstead(prompt: String) {
        if (bridge.isRunning) {
            send(prompt, spoken = false)
        } else {
            runStandaloneSend(prompt, spoken = false, attachments = emptyList(), bypassFastTools = true)
        }
    }

    override fun stop() {
        if (_uiState.value.pcRemote.isActive) {
            pcRemoteManager.stop()
            return
        }
        com.example.orbi.core.OkHttpPost.cancelAll()
        activeJob?.cancel()
        activeJob = null
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.stop() } }
        }
        _uiState.update {
            it.copy(
                orb = OrbState.READY,
                status = "",
                streamingText = "",
                streamingThinking = "",
            )
        }
    }

    override fun talkStart() {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.talkStart() } }
        }
    }

    override fun talkEnd() {
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.talkStop() } }
        }
    }

    // ---- Standalone Cloud / Offline Execution (Fallback when Python host isn't running) ----

    private fun runStandaloneSend(
        rawText: String,
        spoken: Boolean,
        attachments: List<com.example.orbi.core.PromptAttachment>,
        bypassFastTools: Boolean = false,
    ) {
        val snap = _uiState.value
        if (snap.orb == OrbState.THINKING) {
            val queued = QueuedPrompt(text = rawText, spoken = spoken, attachments = attachments)
            _uiState.update { it.copy(queuedPrompts = it.queuedPrompts + queued) }
            return
        }

        val userTurn = Turn(
            role = "user",
            text = rawText,
            spoken = spoken,
            attachments = attachments,
        )
        _uiState.update {
            it.copy(
                turns = it.turns + userTurn,
                orb = OrbState.THINKING,
                status = it.lang.t("Thinking…", "Mietitään…"),
                liveSteps = listOf(LiveStep(it.lang.t("Routing request…", "Reititetään pyyntö…"))),
                streamingText = "",
                streamingThinking = "",
                sessionRequests = it.sessionRequests + 1,
            )
        }

        activeJob = scope.launch {
            try {
                // 1. Check offline math / fast desktop commands first
                if (!bypassFastTools && attachments.isEmpty()) {
                    OfflineMath.evaluate(rawText)?.let { mathAnswer ->
                        finishStandaloneTurn(Reply(text = mathAnswer, model = "OrbiTools · Math"))
                        return@launch
                    }
                    val customMatch = customCommandStore.match(rawText)
                    val candidateText = customMatch?.sentence ?: rawText
                    FastCommands.parse(candidateText)?.let { fast ->
                        val out = executeDesktopFastCommand(fast, _uiState.value.lang)
                        if (out != null) {
                            finishStandaloneTurn(Reply(text = out, model = "OrbiTools · Instant"))
                            return@launch
                        }
                    }
                }

                // 2. Cloud brain call with live streaming
                val s = _uiState.value.settings
                val hydrated = withContext(Dispatchers.IO) {
                    attachments.map(AttachmentUtils::hydrateForSend)
                }
                val history = _uiState.value.turns.dropLast(1)
                val ask = Ask(
                    history = history,
                    text = rawText.ifBlank { "Describe this attachment." },
                    spoken = spoken,
                    lang = s.lang,
                    notes = noteStore.all(),
                    summaryVoice = s.voiceSummaryOnly,
                    attachments = hydrated,
                    onStep = { label ->
                        _uiState.update {
                            it.copy(status = label, liveSteps = (it.liveSteps + LiveStep(label)).takeLast(8))
                        }
                    },
                    onStreamText = { preview ->
                        _uiState.update { it.copy(streamingText = preview) }
                    },
                    onStreamThinking = { thinkPreview ->
                        _uiState.update { it.copy(streamingThinking = thinkPreview) }
                    },
                )
                val runner = ToolRunner { name, args -> runDesktopTool(name, args) }

                val reply = withContext(Dispatchers.IO) {
                    when (s.provider) {
                        Provider.GEMINI -> {
                            val key1 = prefs.getKey(Provider.GEMINI, 1)
                            val key2 = if (s.freeOnly) "" else prefs.getKey(Provider.GEMINI, 2)
                            val usingKey2 = key2.isNotBlank()
                            val primary = if (usingKey2) key2 else key1
                            if (primary.isBlank()) throw BrainError(
                                s.lang.t("Add a Gemini API key in Settings → Keys.", "Lisää Gemini-avain Asetukset → Avaimet.")
                            )
                            GeminiBrain(
                                apiKey = primary,
                                model = s.geminiModel,
                                tools = runner,
                                secondaryApiKey = "",
                                keyLabel = Models.geminiKeyLabel(primary, isKey2Paid = usingKey2, lang = s.lang),
                                thinkingLevel = Models.effectiveThinkingLevel(Provider.GEMINI, s.geminiModel, s.thinkingLevel),
                            ).respond(ask)
                        }
                        Provider.OPENROUTER -> {
                            val key = prefs.getKey(Provider.OPENROUTER, 1)
                            if (key.isBlank()) throw BrainError(
                                s.lang.t("Add an OpenRouter key in Settings → Keys.", "Lisää OpenRouter-avain Asetukset → Avaimet.")
                            )
                            OpenAiCompatBrain(
                                provider = Provider.OPENROUTER,
                                apiKey = key,
                                model = s.openRouterModel,
                                tools = runner,
                                thinkingLevel = Models.effectiveThinkingLevel(Provider.OPENROUTER, s.openRouterModel, s.thinkingLevel),
                            ).respond(ask)
                        }
                        Provider.CLAUDE -> {
                            val key = prefs.getKey(Provider.CLAUDE, 1)
                            if (key.isBlank()) throw BrainError(
                                s.lang.t("Add a Claude API key in Settings → Keys.", "Lisää Claude API -avain Asetuksissa.")
                            )
                            ClaudeBrain(
                                apiKey = key,
                                model = s.claudeModel,
                                tools = runner,
                                thinkingLevel = Models.effectiveThinkingLevel(Provider.CLAUDE, s.claudeModel, s.thinkingLevel),
                            ).respond(ask)
                        }
                        else -> throw BrainError(
                            s.lang.t(
                                "Select Gemini, OpenRouter, or Claude in Model Picker, or run with Windows Python host.",
                                "Valitse Gemini, OpenRouter tai Claude mallivalikosta tai käynnistä Python-moottori.",
                            )
                        )
                    }
                }

                // Record credit telemetry
                val bucket = when (s.provider) {
                    Provider.CLAUDE -> UsageBucket.ANTHROPIC_DIRECT
                    Provider.GEMINI -> if (s.freeOnly) UsageBucket.FREE_TIER else UsageBucket.GEMINI_PAID
                    else -> UsageBucket.FREE_TIER
                }
                creditMonitor.record(bucket, s.model, reply.usage)

                finishStandaloneTurn(reply)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val errTurn = Turn(role = "note", text = "⚠ ${e.message ?: "Request failed"}")
                _uiState.update {
                    it.copy(
                        turns = it.turns + errTurn,
                        orb = OrbState.READY,
                        status = "",
                        streamingText = "",
                        streamingThinking = "",
                    )
                }
            }
        }
    }

    private fun finishStandaloneTurn(reply: Reply) {
        val split = VoiceText.split(reply.text)
        val combinedThinking = listOfNotNull(reply.thinking, split.inlineThinking)
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }
        val assistantTurn = Turn(
            role = "assistant",
            text = split.shown,
            model = Models.shortLabel(reply.model),
            thinking = combinedThinking,
            steps = _uiState.value.liveSteps.map { it.label },
        )
        _uiState.update { prev ->
            val updatedTurns = prev.turns + assistantTurn
            val firstUser = updatedTurns.firstOrNull { it.role == "user" }?.text ?: "New chat"
            val chat = Chat(
                id = chatId,
                title = ChatStore.title(firstUser),
                updated = System.currentTimeMillis(),
                turns = updatedTurns,
                providerId = prev.settings.provider.id,
                modelId = prev.settings.model,
            )
            chatStore.save(chat)
            prefs.lastChatId = chatId

            prev.copy(
                turns = updatedTurns,
                savedChats = chatStore.load(),
                orb = OrbState.READY,
                status = "",
                liveSteps = emptyList(),
                streamingText = "",
                streamingThinking = "",
                currentAssistAnswer = split.shown,
                monthlyCredits = creditMonitor.load(),
                sessionTokens = prev.sessionTokens + reply.usage.totalTokens.let { if (it > 0) it else (split.shown.length / 4) },
            )
        }

        // Process next queued item if any
        val nextQueued = _uiState.value.queuedPrompts.firstOrNull()
        if (nextQueued != null) {
            _uiState.update { it.copy(queuedPrompts = it.queuedPrompts.drop(1)) }
            runStandaloneSend(nextQueued.text, nextQueued.spoken, nextQueued.attachments)
        }
    }

    private fun executeDesktopFastCommand(fast: Fast, lang: Lang): String? = when (fast) {
        is Fast.NewChat -> {
            newChat()
            lang.t("Started a new chat.", "Uusi keskustelu aloitettu.")
        }
        is Fast.CancelTimers -> {
            _uiState.update { it.copy(activeTimers = emptyList()) }
            lang.t("Cancelled active timers.", "Ajastimet peruutettu.")
        }
        is Fast.Tool -> runDesktopTool(fast.name, JSONObject(fast.args))
        is Fast.Chain -> fast.steps.mapNotNull { executeDesktopFastCommand(it, lang) }.joinToString("\n")
        else -> null
    }

    private fun runDesktopTool(name: String, args: JSONObject): String = when (name) {
        "calculate" -> OfflineMath.evaluate(args.optString("expression")) ?: "Could not evaluate."
        "get_datetime" -> SimpleDateFormat("EEEE, yyyy-MM-dd HH:mm").format(Date())
        "remember" -> noteStore.add(args.optString("fact")).also {
            _uiState.update { s -> s.copy(notes = noteStore.all()) }
        }
        "recall" -> noteStore.all().joinToString("\n").ifBlank { "No saved notes." }
        "flip_coin" -> if (Random.nextBoolean()) "Heads" else "Tails"
        "roll_dice" -> {
            val sides = args.optInt("sides", 6).coerceAtLeast(2)
            "Rolled d$sides: ${Random.nextInt(1, sides + 1)}"
        }
        "set_timer" -> {
            val secs = args.optInt("seconds", 60).coerceAtLeast(1)
            val label = args.optString("label", "Timer").ifBlank { "Timer" }
            val timer = ActiveTimer(label = label, totalSeconds = secs, remainingSeconds = secs)
            _uiState.update { it.copy(activeTimers = it.activeTimers + timer) }
            "Timer started: $label (${secs}s)"
        }
        "clipboard_read" -> runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor)?.toString().orEmpty()
        }.getOrDefault("")
        "clipboard_write" -> {
            val txt = args.optString("text", "")
            runCatching {
                val sel = StringSelection(txt)
                Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, sel)
            }
            "Copied to clipboard."
        }
        "open_website", "web_search_in_browser", "play_on_youtube" -> {
            val url = when (name) {
                "open_website" -> args.optString("url").let { if (it.startsWith("http")) it else "https://$it" }
                "play_on_youtube" -> "https://www.youtube.com/results?search_query=" +
                    java.net.URLEncoder.encode(args.optString("query"), "UTF-8")
                else -> "https://www.google.com/search?q=" +
                    java.net.URLEncoder.encode(args.optString("query"), "UTF-8")
            }
            runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url)) }
            "Opened $url"
        }
        else -> "Unsupported desktop tool: $name"
    }

    // ---- PC Remote Client (api: 2) ----

    override fun pcClearFeedback() = pcRemoteManager.clearPairingFeedback()
    override fun pcPing(baseUrl: String) = pcRemoteManager.ping(baseUrl, _uiState.value.lang)
    override fun pcPairAndConnect(baseUrl: String, pin: String, onConnected: () -> Unit) =
        pcRemoteManager.pairAndConnect(baseUrl, pin, _uiState.value.lang, onConnected)
    override fun pcReconnectSaved(onConnected: () -> Unit) =
        pcRemoteManager.reconnectSaved(_uiState.value.lang, onConnected)
    override fun pcDisconnect() = pcRemoteManager.disconnect()
    override fun pcSendMessage(text: String) = pcRemoteManager.sendMessage(text)
    override fun pcStop() = pcRemoteManager.stop()
    override fun pcNewChat() = pcRemoteManager.newChat()
    override fun pcSetMode(mode: String) = pcRemoteManager.setMode(mode)
    override fun pcSetModel(mode: String, model: String) = pcRemoteManager.setModel(mode, model)
    override fun pcToggleLanguage() = pcRemoteManager.toggleLanguage()
    override fun pcToggleMute() = pcRemoteManager.toggleMute()
    override fun pcSpeak(text: String) = pcRemoteManager.speak(text)
    override fun pcRefreshSavedChats() = pcRemoteManager.refreshSavedChats()
    override fun pcOpenSavedChat(id: String) = pcRemoteManager.openSavedChat(id)
    override fun pcDeleteSavedChat(id: String) = pcRemoteManager.deleteSavedChat(id)
    override fun pcRemoveQueueItem(index: Int) = pcRemoteManager.removeQueueItem(index)
    override fun pcCancelTimer(label: String) = pcRemoteManager.cancelTimer(label)
    override fun pcRespondConfirm(id: String, allow: Boolean) = pcRemoteManager.respondConfirm(id, allow)

    // ---- Windows Desktop Host & Phone Remote Server Extensions ----

    override fun desktopToggleAlwaysOnTop() {
        val next = !_uiState.value.desktop.alwaysOnTop
        prefs.alwaysOnTop = next
        _uiState.update { it.copy(desktop = it.desktop.copy(alwaysOnTop = next)) }
    }

    override fun desktopSelectHostMode(mode: String) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.setMode(mode) }
            runCatching { bridge.fetchState() }.getOrNull()?.let(::applyBridgeSnapshot)
        }
    }

    override fun desktopSelectHostModel(mode: String, modelId: String) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.setModel(mode, modelId) }
            runCatching { bridge.fetchState() }.getOrNull()?.let(::applyBridgeSnapshot)
        }
    }

    override fun desktopRespondConfirm(id: String, allow: Boolean, addTrusted: Boolean) {
        _uiState.update { it.copy(desktop = it.desktop.copy(pendingConfirm = null)) }
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.respondConfirm(id, allow, addTrusted) }
            if (addTrusted) {
                runCatching { bridge.fetchDesktopSettings() }.getOrNull()?.let(::applyBridgeDesktopSettings)
            }
        }
    }

    override fun desktopSetHostSetting(key: String, value: Any) {
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            val updated = runCatching { bridge.setDesktopSetting(key, value) }.getOrNull()
            if (updated != null && updated.length() > 0) applyBridgeDesktopSettings(updated)
            if (key == "remote_autostart") {
                runCatching { bridge.fetchRemoteStatus() }.getOrNull()?.let(::applyBridgeRemoteStatus)
            }
        }
    }

    override fun desktopSaveWindowsKey(mode: String, value: String) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.setDesktopKey(mode, value) }
            runCatching { bridge.fetchDesktopSettings() }.getOrNull()?.let(::applyBridgeDesktopSettings)
            runCatching { bridge.fetchState() }.getOrNull()?.let(::applyBridgeSnapshot)
        }
    }

    override fun desktopCheckWindowsKey(mode: String) {
        if (!bridge.isRunning) return
        _uiState.update {
            it.copy(
                desktop = it.desktop.copy(
                    keyFeedbackMode = mode,
                    keyFeedback = "Testing $mode key…",
                    keyFeedbackOk = null,
                )
            )
        }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.checkDesktopKey(mode) }.getOrNull()
            val ok = res?.optBoolean("ok", false) ?: false
            val txt = res?.optString("text", "")?.ifBlank { if (ok) "Key OK ✓" else "Key check failed" }
                ?: "Key check failed"
            _uiState.update {
                it.copy(
                    desktop = it.desktop.copy(
                        keyFeedbackMode = mode,
                        keyFeedback = txt,
                        keyFeedbackOk = ok,
                    )
                )
            }
        }
    }

    override fun desktopCaptureTalkKey() {
        if (!bridge.isRunning) return
        _uiState.update { it.copy(desktop = it.desktop.copy(capturingKey = true)) }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.captureTalkKey() }.getOrNull()
            val captured = res?.optString("key", res.optString("talkKey", "")).orEmpty()
            _uiState.update { prev ->
                prev.copy(
                    desktop = prev.desktop.copy(
                        capturingKey = false,
                        talkKey = captured.ifBlank { prev.desktop.talkKey },
                    )
                )
            }
            runCatching { bridge.fetchDesktopSettings() }.getOrNull()?.let(::applyBridgeDesktopSettings)
        }
    }

    override fun desktopAddTrustedFolder(path: String) {
        if (!bridge.isRunning) return
        desktopSetHostSetting("add_folder", path.trim())
    }

    override fun desktopRemoveTrustedFolder(path: String) {
        if (!bridge.isRunning) return
        desktopSetHostSetting("remove_folder", path)
    }

    override fun desktopStartRemoteServer(port: Int?) {
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.startRemote(port) }.getOrNull()?.let(::applyBridgeRemoteStatus)
        }
    }

    override fun desktopStopRemoteServer() {
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.stopRemote() }.getOrNull()?.let(::applyBridgeRemoteStatus)
        }
    }

    override fun desktopRegenerateRemotePin() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.regenerateRemotePin() }.getOrNull()?.let(::applyBridgeRemoteStatus)
        }
    }

    override fun desktopDisconnectAllRemoteClients() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.disconnectAllRemote() }.getOrNull()?.let(::applyBridgeRemoteStatus)
        }
    }

    override fun desktopRefreshUsage() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            val obj = runCatching { bridge.fetchUsage() }.getOrNull() ?: return@launch
            val summary = buildList {
                val keys = listOf("claude_pro", "pro", "gemini", "antigravity", "claude", "opencode")
                for (k in keys) {
                    val v = obj.opt(k) ?: continue
                    val text = formatUsageNode(v)
                    if (text.isNotBlank()) {
                        add(k.replace('_', ' ').uppercase() to text)
                    }
                }
            }
            val detail = parseDesktopUsageDetail(obj)
            _uiState.update { prev ->
                prev.copy(
                    desktop = prev.desktop.copy(
                        usageSummaryLines = summary,
                        usageDetail = detail,
                    )
                )
            }
        }
    }

    private fun parseProviderStatRows(node: JSONObject?): Triple<Int, Long, List<DesktopProviderModelStat>> {
        if (node == null || node.has("error")) return Triple(0, 0L, emptyList())
        var reqs = 0
        var tok = 0L
        val rows = mutableListOf<DesktopProviderModelStat>()
        val iter = node.keys()
        while (iter.hasNext()) {
            val model = iter.next()
            val v = node.optJSONObject(model) ?: continue
            val r = v.optInt("requests", v.optInt("answers", 0))
            val t = v.optLong("input", 0L) + v.optLong("output", 0L)
            val lim = v.optString("limited_at", "").takeIf { it.isNotBlank() }?.let { "429 limit at $it" }
                ?: v.optString("busy_at", "").takeIf { it.isNotBlank() }?.let { "Busy at $it" }
                ?: ""
            reqs += r
            tok += t
            rows += DesktopProviderModelStat(model = model, requests = r, tokens = t, limitedNote = lim)
        }
        return Triple(reqs, tok, rows)
    }

    private fun parseDesktopUsageDetail(u: JSONObject): DesktopUsageDetail {
        val (gemReqs, gemTok, gemRows) = parseProviderStatRows(u.optJSONObject("gemini"))
        val (agReqs, agTok, agRows) = parseProviderStatRows(u.optJSONObject("antigravity"))
        val (ocReqs, ocTok, ocRows) = parseProviderStatRows(u.optJSONObject("opencode"))

        val proToday = u.optJSONObject("claude_pro")?.optJSONObject("today")
        val proTodayReqs = proToday?.optInt("requests", 0) ?: 0
        val proTodayTok = (proToday?.optLong("input", 0L) ?: 0L) + (proToday?.optLong("output", 0L) ?: 0L)

        val claudeRoot = u.optJSONObject("claude")
        val apiToday = claudeRoot?.optJSONObject("today")
        val apiTodayReqs = apiToday?.optInt("requests", 0) ?: 0
        val apiTodayTok = (apiToday?.optLong("input", 0L) ?: 0L) + (apiToday?.optLong("output", 0L) ?: 0L)

        val proObj = u.optJSONObject("pro")
        val proWindows = buildList {
            val wins = proObj?.optJSONObject("windows")
            if (wins != null) {
                val iter = wins.keys()
                while (iter.hasNext()) {
                    val k = iter.next()
                    val w = wins.optJSONObject(k) ?: continue
                    val pct = (w.optDouble("used", 0.0) * 100.0).roundToInt()
                    val resets = fmtIsoClock(w.optString("resets", ""))
                    add(DesktopPlanWindow(key = k, usedPct = pct, resetsAt = resets))
                }
            }
        }

        return DesktopUsageDetail(
            loaded = true,
            todayTotalReqs = gemReqs + agReqs + ocReqs + proTodayReqs + apiTodayReqs,
            todayTotalTokens = gemTok + agTok + ocTok + proTodayTok + apiTodayTok,
            proSeenAt = fmtIsoClock(proObj?.optString("seen", "").orEmpty()),
            claudeProWindows = proWindows,
            antigravityTodayReqs = agReqs,
            antigravityTodayTokens = agTok,
            antigravityModels = agRows,
            geminiResetAt = fmtIsoClock(u.optString("gemini_reset", "")),
            geminiModels = gemRows,
            openCodeTodayReqs = ocReqs,
            openCodeModels = ocRows,
            claudeTotalReqs = claudeRoot?.optJSONObject("all")?.optInt("requests", 0) ?: 0,
            claudeTodayUsd = apiToday?.optDouble("usd", 0.0) ?: 0.0,
            claudeMonthUsd = claudeRoot?.optJSONObject("month")?.optDouble("usd", 0.0) ?: 0.0,
            claudeAllUsd = claudeRoot?.optJSONObject("all")?.optDouble("usd", 0.0) ?: 0.0,
        )
    }

    private fun fmtIsoClock(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        val tIdx = clean.indexOf('T')
        if (tIdx >= 0 && clean.length >= tIdx + 6) {
            return clean.substring(tIdx + 1, tIdx + 6)
        }
        return clean
    }

    private fun formatUsageNode(node: Any): String = when (node) {
        is String -> node
        is Number, is Boolean -> node.toString()
        is JSONObject -> {
            if (node.has("error")) {
                ""
            } else if (node.has("today") && node.optJSONObject("today") != null) {
                val today = node.getJSONObject("today")
                val reqs = today.optInt("requests", 0)
                val tok = today.optLong("input", 0L) + today.optLong("output", 0L)
                val usd = today.optDouble("usd", 0.0)
                val monthUsd = node.optJSONObject("month")?.optDouble("usd", 0.0) ?: 0.0
                buildList {
                    add("Today: $reqs req · $tok tok")
                    if (usd > 0.0005) add(String.format(java.util.Locale.US, "$%.2f", usd))
                    if (monthUsd > 0.0005) add(String.format(java.util.Locale.US, "Month: $%.2f", monthUsd))
                }.joinToString(" · ")
            } else if (node.has("windows") && node.optJSONObject("windows") != null) {
                val wins = node.getJSONObject("windows")
                val labels = listOf(
                    "five_hour" to "5h",
                    "seven_day" to "7d",
                    "seven_day_opus" to "Opus 7d",
                    "seven_day_sonnet" to "Sonnet 7d",
                )
                val winParts = buildList {
                    for ((wk, wLabel) in labels) {
                        val wObj = wins.optJSONObject(wk) ?: continue
                        val pct = (wObj.optDouble("used", 0.0) * 100.0).roundToInt()
                        add("$wLabel: $pct%")
                    }
                }
                winParts.joinToString(" · ").ifBlank { node.optString("status", "") }
            } else {
                val flatParts = mutableListOf<String>()
                var nestedCalls = 0
                var nestedTokens = 0L
                var sawNestedCounters = false
                val iter = node.keys()
                while (iter.hasNext()) {
                    val key = iter.next()
                    val v = node.opt(key)
                    when (v) {
                        is String, is Number -> if (flatParts.size < 4) flatParts += "$key: $v"
                        is JSONObject -> {
                            if (v.has("requests") || v.has("answers")) {
                                sawNestedCounters = true
                                nestedCalls += v.optInt("requests", v.optInt("answers", 0))
                                nestedTokens += v.optLong("input", 0L) + v.optLong("output", 0L)
                            }
                        }
                    }
                }
                when {
                    flatParts.isNotEmpty() -> flatParts.joinToString(" · ")
                    sawNestedCounters && (nestedCalls > 0 || nestedTokens > 0L) ->
                        "Today: $nestedCalls req · $nestedTokens tok"
                    else -> ""
                }
            }
        }
        else -> ""
    }

    override fun desktopSavePopupChat() {
        _uiState.update {
            it.copy(desktop = it.desktop.copy(ephemeralPopupSaved = true, ephemeralHasTurns = false))
        }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.savePopupChat() } }
        }
    }

    override fun desktopDiscardPopupChat() {
        _uiState.update {
            it.copy(
                currentAssistAnswer = null,
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                desktop = it.desktop.copy(ephemeralPopupSaved = false, ephemeralHasTurns = false),
            )
        }
        if (bridge.isRunning) {
            scope.launch(Dispatchers.IO) { runCatching { bridge.discardPopupChat() } }
        }
    }

    override fun desktopOpenCompactPopup() {
        onRequestCompactPopup()
    }

    override fun desktopOpenExternalUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            if (bridge.isRunning) {
                runCatching { bridge.openExternalUrl(clean) }
            } else {
                runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(clean)) }
            }
        }
    }

    override fun desktopSaveQuickItems(items: List<DesktopQuickItem>) {
        _uiState.update { prev -> prev.copy(desktop = prev.desktop.copy(quickItems = items)) }
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            val arr = JSONArray()
            for (item in items) {
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("label", item.label)
                        .put("cmd", item.cmd)
                        .put("accent", item.accent)
                )
            }
            val saved = runCatching { bridge.saveQuickItems(arr) }.getOrNull()
            if (saved != null) applyBridgeQuickItems(saved)
        }
    }

    override fun desktopRefreshLocalAi() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.fetchLocalAiStatus(true) }.getOrNull()?.let(::applyBridgeLocalAiStatus)
        }
    }

    override fun desktopInstallLocalAi(model: String) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.installLocalAi(model) }.getOrNull()?.let(::applyBridgeLocalAiStatus)
        }
    }

    override fun desktopCancelLocalAi() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.cancelLocalAi() }.getOrNull()?.let(::applyBridgeLocalAiStatus)
        }
    }

    override fun desktopDeleteLocalAi(model: String) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.deleteLocalAi(model) }.getOrNull()
            val status = res?.optJSONObject("status") ?: res
            if (status != null) applyBridgeLocalAiStatus(status)
        }
    }

    override fun desktopRefreshHome() {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.fetchHomeLights() }.getOrNull()
            if (res != null) applyBridgeHomeState(res)
        }
    }

    override fun desktopControlHome(action: String, target: String, brightness: Int?) {
        if (!bridge.isRunning) return
        scope.launch(Dispatchers.IO) {
            runCatching { bridge.controlHome(action, target, brightness) }
            runCatching { bridge.fetchHomeLights() }.getOrNull()?.let(::applyBridgeHomeState)
        }
    }

    override fun desktopDiscoverHomeGateway() {
        if (!bridge.isRunning) return
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(home = prev.desktop.home.copy(pairMessage = "Searching…")))
        }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.discoverHome() }.getOrNull()
            val ok = res?.optBoolean("ok", false) ?: false
            val txt = res?.optString("text", "").orEmpty()
            _uiState.update { prev ->
                prev.copy(
                    desktop = prev.desktop.copy(
                        home = prev.desktop.home.copy(
                            discoveredIp = if (ok && txt.isNotBlank()) txt else prev.desktop.home.discoveredIp,
                            pairMessage = txt.ifBlank { if (ok) "OK" else "Not found" },
                        )
                    )
                )
            }
        }
    }

    override fun desktopPairHomeGateway(ip: String, code: String) {
        if (!bridge.isRunning) return
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(home = prev.desktop.home.copy(pairing = true, pairMessage = "Pairing…")))
        }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { bridge.pairHome(ip, code) }.getOrNull()
            val ok = res?.optBoolean("ok", false) ?: false
            val txt = res?.optString("text", "").orEmpty()
            _uiState.update { prev ->
                prev.copy(
                    desktop = prev.desktop.copy(
                        home = prev.desktop.home.copy(pairing = false, pairMessage = txt)
                    )
                )
            }
            if (ok) {
                runCatching { bridge.fetchHomeLights() }.getOrNull()?.let(::applyBridgeHomeState)
            }
        }
    }

    override fun desktopAddCustomApp(name: String, target: String) {
        if (!bridge.isRunning) return
        val obj = JSONObject().put("name", name).put("target", target)
        desktopSetHostSetting("add_app", obj)
    }

    override fun desktopRemoveCustomApp(name: String) {
        if (!bridge.isRunning) return
        desktopSetHostSetting("remove_app", name)
    }

    private var liveWatchAlertDismissJob: Job? = null

    private fun applyBridgeLiveWatchStatus(raw: JSONObject) {
        val obj = raw.optJSONObject("watch") ?: raw
        val ollamaModels = buildList {
            val arr = obj.optJSONArray("ollamaModels")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val m = arr.optString(i, "").trim()
                    if (m.isNotBlank()) add(m)
                }
            }
        }
        val geminiModels = buildList {
            val arr = obj.optJSONArray("geminiModels")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val m = arr.optString(i, "").trim()
                    if (m.isNotBlank()) add(m)
                }
            }
        }
        _uiState.update { prev ->
            val cur = prev.desktop.liveWatch
            prev.copy(
                desktop = prev.desktop.copy(
                    liveWatch = cur.copy(
                        running = obj.optBoolean("running", cur.running),
                        testing = false,
                        objective = if (obj.has("objective")) obj.optString("objective", "") else cur.objective,
                        referencePath = if (obj.has("referencePath")) obj.optString("referencePath", "") else cur.referencePath,
                        hasReference = obj.optBoolean("hasReference", cur.hasReference),
                        backend = obj.optString("backend", cur.backend).ifBlank { cur.backend },
                        geminiModel = obj.optString("geminiModel", cur.geminiModel).ifBlank { cur.geminiModel },
                        ollamaModel = obj.optString("ollamaModel", cur.ollamaModel).ifBlank { cur.ollamaModel },
                        intervalSec = obj.optDouble("intervalSec", cur.intervalSec.toDouble()).toFloat(),
                        cooldownSec = obj.optDouble("cooldownSec", cur.cooldownSec.toDouble()).toFloat(),
                        monitor = obj.optString("monitor", cur.monitor).ifBlank { cur.monitor },
                        minConfidence = obj.optInt("minConfidence", cur.minConfidence),
                        smartSkip = obj.optBoolean("smartSkip", cur.smartSkip),
                        checksCount = obj.optInt("checksCount", cur.checksCount),
                        skippedCount = obj.optInt("skippedCount", cur.skippedCount),
                        hitsCount = obj.optInt("hitsCount", cur.hitsCount),
                        lastCheckAt = obj.optString("lastCheckAt", cur.lastCheckAt),
                        lastLatencyMs = obj.optInt("lastLatencyMs", cur.lastLatencyMs),
                        lastFound = obj.optBoolean("lastFound", cur.lastFound),
                        lastConfidence = obj.optInt("lastConfidence", cur.lastConfidence),
                        lastLocation = obj.optString("lastLocation", cur.lastLocation),
                        lastSummary = obj.optString("lastSummary", cur.lastSummary),
                        lastError = obj.optString("lastError", ""),
                        lastHitAt = obj.optString("lastHitAt", cur.lastHitAt),
                        geminiReady = obj.optBoolean("geminiReady", cur.geminiReady),
                        ollamaRunning = if (obj.has("ollamaRunning")) obj.optBoolean("ollamaRunning", false) else cur.ollamaRunning,
                        ollamaModels = if (obj.has("ollamaModels")) ollamaModels else cur.ollamaModels,
                        geminiModels = if (geminiModels.isNotEmpty()) geminiModels else cur.geminiModels,
                    )
                )
            )
        }
    }

    private fun handleLiveWatchAlert(obj: JSONObject) {
        val alert = DesktopLiveWatchAlert(
            nonce = obj.optInt("nonce", (_uiState.value.desktop.liveWatch.activeAlert?.nonce ?: 0) + 1),
            objective = obj.optString("objective", "Target").ifBlank { "Target" },
            where = obj.optString("where", "").trim(),
            note = obj.optString("note", "").trim(),
            confidence = obj.optInt("confidence", 0),
            ts = obj.optString("ts", ""),
            triggeredAtMs = System.currentTimeMillis(),
        )
        _uiState.update { prev ->
            prev.copy(
                desktop = prev.desktop.copy(
                    liveWatch = prev.desktop.liveWatch.copy(activeAlert = alert)
                )
            )
        }
        liveWatchAlertDismissJob?.cancel()
        liveWatchAlertDismissJob = scope.launch {
            delay(6500L)
            _uiState.update { prev ->
                val cur = prev.desktop.liveWatch.activeAlert
                if (cur != null && cur.nonce == alert.nonce) {
                    prev.copy(desktop = prev.desktop.copy(liveWatch = prev.desktop.liveWatch.copy(activeAlert = null)))
                } else prev
            }
        }
    }

    override fun desktopRefreshLiveWatch(probe: Boolean) {
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.fetchLiveWatchStatus(probe) }.getOrNull()?.let(::applyBridgeLiveWatchStatus)
        }
    }

    override fun desktopStartLiveWatch(
        objective: String,
        referencePath: String,
        backend: String,
        geminiModel: String,
        ollamaModel: String,
        intervalSec: Float,
        cooldownSec: Float,
        monitor: String,
        minConfidence: Int,
        smartSkip: Boolean,
    ) {
        val payload = JSONObject()
            .put("objective", objective)
            .put("referencePath", referencePath)
            .put("backend", backend)
            .put("geminiModel", geminiModel)
            .put("ollamaModel", ollamaModel)
            .put("intervalSec", intervalSec.toDouble())
            .put("cooldownSec", cooldownSec.toDouble())
            .put("monitor", monitor)
            .put("minConfidence", minConfidence)
            .put("smartSkip", smartSkip)
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.startLiveWatch(payload) }.getOrNull()?.let(::applyBridgeLiveWatchStatus)
        }
    }

    override fun desktopStopLiveWatch() {
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.stopLiveWatch() }.getOrNull()?.let(::applyBridgeLiveWatchStatus)
        }
    }

    override fun desktopUpdateLiveWatch(
        objective: String,
        referencePath: String,
        backend: String,
        geminiModel: String,
        ollamaModel: String,
        intervalSec: Float,
        cooldownSec: Float,
        monitor: String,
        minConfidence: Int,
        smartSkip: Boolean,
    ) {
        val payload = JSONObject()
            .put("objective", objective)
            .put("referencePath", referencePath)
            .put("backend", backend)
            .put("geminiModel", geminiModel)
            .put("ollamaModel", ollamaModel)
            .put("intervalSec", intervalSec.toDouble())
            .put("cooldownSec", cooldownSec.toDouble())
            .put("monitor", monitor)
            .put("minConfidence", minConfidence)
            .put("smartSkip", smartSkip)
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) return@launch
            runCatching { bridge.updateLiveWatch(payload) }.getOrNull()?.let(::applyBridgeLiveWatchStatus)
        }
    }

    override fun desktopTestLiveWatch(
        objective: String,
        referencePath: String,
        backend: String,
        geminiModel: String,
        ollamaModel: String,
        monitor: String,
        minConfidence: Int,
    ) {
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(liveWatch = prev.desktop.liveWatch.copy(testing = true, lastError = "")))
        }
        val payload = JSONObject()
            .put("objective", objective)
            .put("referencePath", referencePath)
            .put("backend", backend)
            .put("geminiModel", geminiModel)
            .put("ollamaModel", ollamaModel)
            .put("monitor", monitor)
            .put("minConfidence", minConfidence)
        scope.launch(Dispatchers.IO) {
            if (!ensureBridgeAlive()) {
                _uiState.update { prev ->
                    prev.copy(desktop = prev.desktop.copy(liveWatch = prev.desktop.liveWatch.copy(testing = false)))
                }
                return@launch
            }
            val res = runCatching { bridge.testLiveWatch(payload) }.getOrNull()
            if (res != null) {
                applyBridgeLiveWatchStatus(res)
            } else {
                _uiState.update { prev ->
                    prev.copy(
                        desktop = prev.desktop.copy(
                            liveWatch = prev.desktop.liveWatch.copy(
                                testing = false,
                                lastError = "Live Watch test failed",
                            )
                        )
                    )
                }
            }
        }
    }

    override fun desktopDismissLiveWatchAlert() {
        liveWatchAlertDismissJob?.cancel()
        _uiState.update { prev ->
            prev.copy(desktop = prev.desktop.copy(liveWatch = prev.desktop.liveWatch.copy(activeAlert = null)))
        }
    }

    fun shutdown() {
        liveWatchAlertDismissJob?.cancel()
        runCatching { pcRemoteManager.disconnect() }
        runCatching { bridge.shutdown() }
        scope.cancel()
    }
}
