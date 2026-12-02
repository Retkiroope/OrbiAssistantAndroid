package com.example.orbi

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.orbi.core.Ask
import com.example.orbi.core.Brain
import com.example.orbi.core.BrainError
import com.example.orbi.core.Chat
import com.example.orbi.core.ChatStore
import com.example.orbi.core.ClaudeBrain
import com.example.orbi.core.CommandUsage
import com.example.orbi.core.CommandUsageStore
import com.example.orbi.core.CreditMonitor
import com.example.orbi.core.CustomCommand
import com.example.orbi.core.CustomCommandStore
import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.GeminiBrain
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.MonthlyCreditSnapshot
import com.example.orbi.core.NoteStore
import com.example.orbi.core.OkHttpPost
import com.example.orbi.core.OpenAiCompatBrain
import com.example.orbi.core.PhoneTools
import com.example.orbi.core.PromptAttachment
import com.example.orbi.core.Provider
import com.example.orbi.core.QuickCommand
import com.example.orbi.core.SpeechLearner
import com.example.orbi.core.Turn
import com.example.orbi.core.UsageBucket
import com.example.orbi.core.VoiceText
import com.example.orbi.core.WordToken
import com.example.orbi.data.AndroidRemoteSessionStore
import com.example.orbi.data.Prefs
import com.example.orbi.data.SecureKeys
import com.example.orbi.data.Settings
import com.example.BuildConfig
import com.example.orbi.platform.AndroidLicenseManager
import com.example.orbi.platform.AttachmentProcessor
import com.example.orbi.platform.LocalLlmManager
import com.example.orbi.platform.OrbiAccessibilityService
import com.example.orbi.platform.OrbiFloatingOverlay
import com.example.orbi.platform.OrbiForegroundService
import com.example.orbi.platform.OrbiNotification
import com.example.orbi.platform.OrbiScreenIndicatorOverlay
import com.example.orbi.platform.PhoneActions
import com.example.orbi.platform.VoiceListener
import com.example.orbi.platform.VoiceSpeaker
import com.example.orbi.remote.PcRemoteManager
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Application-scoped Orbi engine shared safely by MainActivity, AssistActivity,
 * and OrbiFloatingOverlay. Manages voice capture, Tap-a-Word speech learning,
 * hands-free review confirmation, chained/delayed OrbiTools, live timers,
 * Live Steps, collapsible thinking, smart retry, and prompt queueing.
 */
class OrbiEngine(private val app: Application) : VoiceListener.Callback {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val prefs = Prefs(app)
    private val keys = SecureKeys(app)
    private val chatStore = ChatStore(File(app.filesDir, "chats.json"))
    private val noteStore = NoteStore(File(app.filesDir, "memory.json"))
    private val speechLearner = SpeechLearner(File(app.filesDir, "speech_learning.json"))
    private val customCommandStore = CustomCommandStore(File(app.filesDir, "custom_commands.json"))
    private val commandUsageStore = CommandUsageStore(File(app.filesDir, "command_usage.json"))
    private val creditMonitor = CreditMonitor(File(app.filesDir, "credit_usage.json"))
    private val localLlm = LocalLlmManager(app)
    private val pcRemoteManager = PcRemoteManager(scope, AndroidRemoteSessionStore(prefs, keys))
    private val licenseManager = AndroidLicenseManager(app, scope, isDebugBuild = BuildConfig.DEBUG)
    private val actions = PhoneActions(app, noteStore).apply {
        onScreenControlStarted = { toolName, opensExternalApp ->
            scope.launch {
                if (stoppedManually) return@launch
                val stepText = PhoneTools.step(toolName, _uiState.value.lang)
                _uiState.update {
                    it.copy(
                        isScreenControlling = true,
                        screenControlAction = stepText,
                    )
                }
                OrbiScreenIndicatorOverlay.setActiveControl(app, true)
                if ((opensExternalApp || !isAppInForeground) && !OrbiFloatingOverlay.isShowing) {
                    autoOpenedOverlay = true
                    OrbiFloatingOverlay.show(app, this@OrbiEngine, silentIfNoPermission = true)
                }
            }
        }
        onBeforeScreenshot = {
            OrbiScreenIndicatorOverlay.hideImmediately(app)
            OrbiFloatingOverlay.dismiss(app)
            autoOpenedOverlay = false
        }
        onStepProgress = { label ->
            scope.launch {
                if (!stoppedManually) {
                    _uiState.update { st ->
                        st.copy(
                            status = label,
                            screenControlAction = label,
                        )
                    }
                }
            }
        }
        isCancelled = { stoppedManually }
        onTimerStarted = { seconds, label ->
            scope.launch {
                startFloatingTimer(
                    seconds = seconds,
                    label = label.ifBlank { _uiState.value.lang.t("Timer", "Ajastin") },
                    delayedTool = null,
                )
            }
        }
    }
    private val listener = VoiceListener(app, this)
    private val speaker = VoiceSpeaker(app) { speaking ->
        scope.launch {
            if (speaking) {
                updateOrb(OrbState.SPEAKING)
            } else if (_uiState.value.orb == OrbState.SPEAKING) {
                updateOrb(OrbState.READY)
            }
        }
    }

    private val _uiState = MutableStateFlow(
        OrbiUiState(
            settings = prefs.load(),
            appVersionLabel = "${com.example.BuildConfig.VERSION_NAME} (build ${com.example.BuildConfig.VERSION_CODE})",
            notes = noteStore.all(),
            learnedCorrections = speechLearner.all(),
            customCommands = customCommandStore.all(),
            hasGeminiKey1 = keys.has(Provider.GEMINI, 1),
            hasGeminiKey2 = keys.has(Provider.GEMINI, 2),
            hasOpenRouterKey = keys.has(Provider.OPENROUTER, 1),
            hasClaudeKey = keys.has(Provider.CLAUDE, 1),
            geminiKey1Preview = keys.maskedPreview(Provider.GEMINI, 1),
            geminiKey2Preview = keys.maskedPreview(Provider.GEMINI, 2),
            openRouterKeyPreview = keys.maskedPreview(Provider.OPENROUTER, 1),
            claudeKeyPreview = keys.maskedPreview(Provider.CLAUDE, 1),
            monthlyCredits = creditMonitor.load(),
            accessibilityEnabled = OrbiAccessibilityService.isEnabled,
            overlayGranted = OrbiFloatingOverlay.canDraw(app),
            localLlm = localLlm.state.value,
            pcRemote = pcRemoteManager.state.value,
        )
    )
    val uiState: StateFlow<OrbiUiState> = _uiState.asStateFlow()

    private var chatId: String = UUID.randomUUID().toString()
    private var chatUpdated: Long = System.currentTimeMillis()
    private var assistTurns: List<Turn> = emptyList()
    private var assistSavedChatId: String? = null
    private var draftBase: String = ""
    private var rawSpokenBaseline: String? = null
    private var activeJob: Job? = null
    private var confirmJob: Job? = null
    private var isConfirmMode: Boolean = false
    private var dictateToFieldMode: Boolean = false
    @Volatile
    private var stoppedManually: Boolean = false
    private val activeRunGeneration = AtomicLong(0L)
    private var isAppInForeground: Boolean = false
    private var autoOpenedOverlay: Boolean = false
    private val timerJobs = mutableMapOf<String, Job>()

    private val silenceHandler = Handler(Looper.getMainLooper())
    private val silenceRunnable = Runnable {
        if (_uiState.value.orb == OrbState.LISTENING) talkEnd()
    }

    init {
        val loaded = _uiState.value.settings
        if (loaded.reopenLastChat) {
            prefs.lastChatId?.let { id ->
                chatStore.load().firstOrNull { it.id == id }
            }?.let { openChat(it) }
        }
        refreshChats()
        refreshRankedCommands()
        scope.launch {
            OrbiAccessibilityService.enabledFlow.collect { enabled ->
                _uiState.update { it.copy(accessibilityEnabled = enabled) }
            }
        }
        scope.launch {
            localLlm.state.collect { llmState ->
                _uiState.update { it.copy(localLlm = llmState) }
            }
        }
        scope.launch {
            pcRemoteManager.state.collect { remoteState ->
                _uiState.update { it.copy(pcRemote = remoteState) }
            }
        }
        scope.launch {
            licenseManager.state.collect { lic ->
                _uiState.update { it.copy(license = lic) }
                if (lic.isLocked) {
                    stop()
                    OrbiFloatingOverlay.dismiss(app)
                }
            }
        }
    }

    fun activateLicense(key: String) = licenseManager.activateAsync(key)

    fun refreshLicense() = licenseManager.refreshAsync(forceOnline = true)

    fun setAppInForeground(foreground: Boolean) {
        isAppInForeground = foreground
        if (foreground) {
            refreshPlatformStatus()
            if (autoOpenedOverlay || (OrbiFloatingOverlay.isShowing && !_uiState.value.isAssistMode)) {
                autoOpenedOverlay = false
                OrbiFloatingOverlay.dismiss(app)
            }
        } else {
            val snap = _uiState.value
            if (snap.license.isLocked) return
            val autoMini = snap.settings.autoMinimizePopupOnBackground
            if ((snap.isBusy || snap.isScreenControlling || autoMini) && !OrbiFloatingOverlay.isShowing) {
                autoOpenedOverlay = true
                OrbiFloatingOverlay.show(
                    ctx = app,
                    engine = this,
                    silentIfNoPermission = true,
                    startMinimized = autoMini,
                )
            }
        }
    }

    fun refreshPlatformStatus() {
        localLlm.refreshDownloadedFiles()
        val customs = customCommandStore.all()
        val lang = _uiState.value.lang
        _uiState.update {
            it.copy(
                accessibilityEnabled = OrbiAccessibilityService.isEnabled,
                overlayGranted = OrbiFloatingOverlay.canDraw(app),
                notes = noteStore.all(),
                learnedCorrections = speechLearner.all(),
                customCommands = customs,
                rankedQuickCommands = commandUsageStore.rankedCommands(customs, lang),
                monthlyCredits = creditMonitor.load(),
            )
        }
    }

    private fun refreshRankedCommands(langOverride: Lang? = null) {
        val customs = customCommandStore.all()
        val lang = langOverride ?: _uiState.value.lang
        val ranked = commandUsageStore.rankedCommands(customs, lang)
        _uiState.update {
            it.copy(
                customCommands = customs,
                rankedQuickCommands = ranked,
            )
        }
    }

    fun setAssistMode(assist: Boolean) {
        if (assist) {
            stopConfirmListening()
            val savedId = prefs.assistChatId
            val existing = savedId?.let { id -> chatStore.load().firstOrNull { it.id == id } }
            val now = System.currentTimeMillis()
            if (existing != null && !ChatStore.isStale(existing, now)) {
                assistSavedChatId = existing.id
                assistTurns = existing.turns
                _uiState.update {
                    it.copy(
                        isAssistMode = true,
                        assistChatSaved = true,
                        assistChatTitle = existing.title,
                        assistHasTurns = existing.turns.isNotEmpty(),
                        currentAssistAnswer = null,
                        draft = "",
                        draftFromSpeech = false,
                        draftTokens = emptyList(),
                        lastLearnedBanner = null,
                    )
                }
            } else {
                if (savedId != null) prefs.assistChatId = null
                assistSavedChatId = null
                assistTurns = emptyList()
                _uiState.update {
                    it.copy(
                        isAssistMode = true,
                        assistChatSaved = false,
                        assistChatTitle = null,
                        assistHasTurns = false,
                        currentAssistAnswer = null,
                        draft = "",
                        draftFromSpeech = false,
                        draftTokens = emptyList(),
                        lastLearnedBanner = null,
                    )
                }
            }
        } else {
            stopConfirmListening()
            val wasAssist = _uiState.value.isAssistMode
            if (assistSavedChatId == null) {
                assistTurns = emptyList()
            }
            _uiState.update {
                it.copy(
                    isAssistMode = false,
                    currentAssistAnswer = null,
                    assistHasTurns = false,
                    draft = if (wasAssist) "" else it.draft,
                    draftFromSpeech = if (wasAssist) false else it.draftFromSpeech,
                    draftTokens = if (wasAssist) emptyList() else it.draftTokens,
                )
            }
        }
    }

    fun saveAssistChat() {
        val firstUser = assistTurns.firstOrNull { it.role == "user" } ?: return
        val id = assistSavedChatId ?: UUID.randomUUID().toString()
        val title = ChatStore.title(firstUser.text)
        val now = System.currentTimeMillis()
        val curSettings = _uiState.value.settings
        val chat = Chat(
            id = id,
            title = title,
            updated = now,
            turns = assistTurns,
            providerId = curSettings.provider.id,
            modelId = curSettings.model,
        )
        chatStore.save(chat)
        assistSavedChatId = id
        prefs.assistChatId = id
        // Also make it the active chat in the main app so opening Orbi shows it immediately
        chatId = id
        chatUpdated = now
        prefs.lastChatId = id
        _uiState.update {
            it.copy(
                turns = assistTurns,
                savedChats = chatStore.load(),
                assistChatSaved = true,
                assistChatTitle = title,
                assistHasTurns = true,
            )
        }
    }

    fun prepareOpenFromOverlay() {
        if (_uiState.value.isAssistMode) {
            saveAssistChat()
        }
        setAssistMode(false)
        _uiState.update { it.copy(openChatNonce = it.openChatNonce + 1) }
    }

    fun detachAssistChat() {
        stopConfirmListening()
        prefs.assistChatId = null
        assistSavedChatId = null
        assistTurns = emptyList()
        _uiState.update {
            it.copy(
                assistChatSaved = false,
                assistChatTitle = null,
                assistHasTurns = false,
                currentAssistAnswer = null,
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                status = "",
            )
        }
    }

    fun runQuickCommandFromAssist(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        stop()
        send(clean, spoken = false)
    }

    // ---- Settings & Keys ----

    fun updateSettings(newSettings: Settings) {
        val prev = _uiState.value.settings
        var finalSettings = newSettings
        if (!finalSettings.localAiEnabled && prev.localAiEnabled) {
            localLlm.unload()
            if (finalSettings.provider == Provider.LOCAL) {
                finalSettings = finalSettings.copy(
                    provider = Provider.ORBI_TOOLS,
                    orbiToolsModel = Models.ORBI_TOOLS_ID,
                )
            } else if (finalSettings.provider == Provider.ORBI_TOOLS &&
                finalSettings.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID
            ) {
                finalSettings = finalSettings.copy(orbiToolsModel = Models.ORBI_TOOLS_ID)
            }
        } else if (finalSettings.localUseGpu != prev.localUseGpu && localLlm.state.value.isLoaded) {
            localLlm.unload()
        } else if (finalSettings.localAutoUnloadMinutes == 0 &&
            prev.localAutoUnloadMinutes != 0 &&
            localLlm.state.value.isLoaded &&
            !localLlm.state.value.isGenerating
        ) {
            localLlm.unload()
        }
        prefs.save(finalSettings)
        _uiState.update { it.copy(settings = finalSettings) }
        refreshRankedCommands(finalSettings.lang)
        if (!finalSettings.handsFreeConfirm) stopConfirmListening()
    }

    // ---- On-Device Local AI Controls ----

    fun setLocalAiEnabled(enabled: Boolean) {
        val current = _uiState.value.settings
        val updated = when {
            !enabled && current.provider == Provider.LOCAL ->
                current.copy(localAiEnabled = false, provider = Provider.ORBI_TOOLS, orbiToolsModel = Models.ORBI_TOOLS_ID)
            !enabled && current.provider == Provider.ORBI_TOOLS && current.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID ->
                current.copy(localAiEnabled = false, orbiToolsModel = Models.ORBI_TOOLS_ID)
            else -> current.copy(localAiEnabled = enabled)
        }
        updateSettings(updated)
        if (!enabled) localLlm.unload()
    }

    fun downloadLocalModel(modelId: String) {
        localLlm.downloadModel(modelId, _uiState.value.lang)
    }

    fun cancelLocalDownload() {
        localLlm.cancelDownload()
    }

    fun importLocalModelUri(uri: Uri) {
        localLlm.importModelFromUri(uri, _uiState.value.lang) { ok ->
            if (ok) {
                updateSettings(
                    _uiState.value.settings.copy(
                        localModel = Models.LOCAL_IMPORTED_ID,
                        localAiEnabled = true,
                    )
                )
            }
        }
    }

    fun deleteLocalModel(modelId: String) {
        localLlm.deleteModel(modelId, _uiState.value.lang)
    }

    fun unloadLocalModel() {
        localLlm.unload()
    }

    fun saveKey(provider: Provider, value: String, index: Int = 1) {
        keys.set(provider, value, index)
        _uiState.update {
            it.copy(
                hasGeminiKey1 = keys.has(Provider.GEMINI, 1),
                hasGeminiKey2 = keys.has(Provider.GEMINI, 2),
                hasOpenRouterKey = keys.has(Provider.OPENROUTER, 1),
                hasClaudeKey = keys.has(Provider.CLAUDE, 1),
                geminiKey1Preview = keys.maskedPreview(Provider.GEMINI, 1),
                geminiKey2Preview = keys.maskedPreview(Provider.GEMINI, 2),
                openRouterKeyPreview = keys.maskedPreview(Provider.OPENROUTER, 1),
                claudeKeyPreview = keys.maskedPreview(Provider.CLAUDE, 1),
                keyTestMessage = null,
                keyTestOk = null,
            )
        }
        val lang = _uiState.value.lang
        addNote(
            if (value.isBlank()) {
                lang.t("${provider.displayName} key $index removed.", "${provider.displayName}-avain $index poistettu.")
            } else {
                lang.t(
                    "${provider.displayName} key $index encrypted & saved on device.",
                    "${provider.displayName}-avain $index salattu ja tallennettu laitteelle.",
                )
            }
        )
    }

    fun resetMonthlyCreditCounter() {
        val fresh = creditMonitor.resetCurrentMonth()
        _uiState.update { it.copy(monthlyCredits = fresh) }
    }

    fun testGeminiKeyAndFetchModels(index: Int = 0) {
        val s = _uiState.value.settings
        val lang = s.lang
        val effectiveIdx = when {
            index in 1..2 -> index
            s.freeOnly -> 1
            keys.has(Provider.GEMINI, 2) -> 2
            else -> 1
        }
        val keyLabel = if (effectiveIdx == 1) {
            lang.t("Key 1 (Free)", "Avain 1 (Ilmainen)")
        } else {
            lang.t("Key 2 (Paid)", "Avain 2 (Maksullinen)")
        }
        val keyToTest = keys.get(Provider.GEMINI, effectiveIdx)
        if (keyToTest.isBlank()) {
            _uiState.update {
                it.copy(
                    keyTestBusy = false,
                    keyTestOk = false,
                    keyTestMessage = lang.t(
                        "Save Gemini $keyLabel first.",
                        "Tallenna Gemini $keyLabel ensin.",
                    ),
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                keyTestBusy = true,
                keyTestOk = null,
                keyTestMessage = lang.t(
                    "Testing $keyLabel & fetching live models…",
                    "Testataan ($keyLabel) ja haetaan malleja…",
                ),
            )
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                GeminiBrain.testKeyAndListModels(keyToTest, lang)
            }
            _uiState.update {
                it.copy(
                    keyTestBusy = false,
                    keyTestOk = result.ok,
                    keyTestMessage = "$keyLabel: ${result.message}",
                    discoveredGeminiModels = if (result.ok && result.modelIds.isNotEmpty()) {
                        result.modelIds
                    } else {
                        it.discoveredGeminiModels
                    },
                )
            }
        }
    }

    fun setFreeOnly(freeOnly: Boolean) {
        var updated = _uiState.value.settings.copy(freeOnly = freeOnly)
        if (freeOnly) {
            if (updated.provider == Provider.CLAUDE) {
                updated = updated.copy(provider = Provider.GEMINI)
            }
            if (updated.provider == Provider.GEMINI) {
                val isFree = Models.GEMINI.firstOrNull { it.id == updated.geminiModel }?.isFree == true
                if (!isFree) {
                    updated = updated.copy(geminiModel = Models.default(Provider.GEMINI))
                }
            }
        }
        updateSettings(updated)
    }

    fun setThinkingLevel(level: String) {
        val resolved = com.example.orbi.core.ThinkingLevel.of(level).id
        updateSettings(_uiState.value.settings.copy(thinkingLevel = resolved))
    }

    fun fetchLiveProviderModels(provider: Provider) {
        if (provider == Provider.GEMINI) {
            testGeminiKeyAndFetchModels()
            return
        }
        if (provider == Provider.CLAUDE) {
            val lang = _uiState.value.lang
            val apiKey = keys.get(provider, 1)
            _uiState.update {
                it.copy(
                    providerModelsBusy = true,
                    providerModelsOk = null,
                    providerModelsMessage = lang.t(
                        "Loading live Claude models…",
                        "Haetaan toimivia Claude-malleja…",
                    ),
                )
            }
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ClaudeBrain.fetchLiveModels(apiKey, lang)
                }
                _uiState.update { st ->
                    st.copy(
                        providerModelsBusy = false,
                        providerModelsOk = result.ok,
                        providerModelsMessage = result.message,
                        discoveredClaudeModels = if (result.ok) result.modelIds else st.discoveredClaudeModels,
                    )
                }
            }
            return
        }
        if (provider != Provider.OPENROUTER) return
        val lang = _uiState.value.lang
        val apiKey = keys.get(provider, 1)
        _uiState.update {
            it.copy(
                providerModelsBusy = true,
                providerModelsOk = null,
                providerModelsMessage = lang.t(
                    "Loading live free OpenRouter models…",
                    "Haetaan toimivia ilmaisia OpenRouter-malleja…",
                ),
            )
        }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                OpenAiCompatBrain.fetchLiveFreeModels(provider, apiKey, lang)
            }
            _uiState.update { st ->
                st.copy(
                    providerModelsBusy = false,
                    providerModelsOk = result.ok,
                    providerModelsMessage = result.message,
                    discoveredOpenRouterFreeModels = if (result.ok) result.modelIds else st.discoveredOpenRouterFreeModels,
                )
            }
        }
    }

    fun pickModel(provider: Provider, modelId: String) {
        val current = _uiState.value.settings
        val updated = when (provider) {
            Provider.ORBI_TOOLS -> {
                val resolved = Models.resolve(Provider.ORBI_TOOLS, modelId)
                current.copy(
                    provider = Provider.ORBI_TOOLS,
                    orbiToolsModel = resolved,
                    localAiEnabled = if (resolved == Models.ORBI_TOOLS_SMART_ID) true else current.localAiEnabled,
                )
            }
            Provider.LOCAL -> current.copy(provider = Provider.LOCAL, localModel = modelId.trim(), localAiEnabled = true)
            Provider.GEMINI -> current.copy(provider = Provider.GEMINI, geminiModel = modelId.trim())
            Provider.OPENROUTER -> current.copy(provider = Provider.OPENROUTER, openRouterModel = modelId.trim())
            Provider.CLAUDE -> current.copy(provider = Provider.CLAUDE, claudeModel = modelId.trim())
        }
        updateSettings(updated)
        if (_uiState.value.turns.any { it.role == "user" }) {
            persistCurrentChat()
        }
    }

    fun toggleLang() {
        val current = _uiState.value.settings
        updateSettings(current.copy(lang = if (current.lang == Lang.FI) Lang.EN else Lang.FI))
    }

    fun toggleVoice() {
        val current = _uiState.value.settings
        val next = !current.voiceOn
        updateSettings(current.copy(voiceOn = next))
        if (!next) speaker.stop()
    }

    fun testVoice() {
        val s = _uiState.value.settings
        val sample = s.lang.t(
            "Hello! Orbi voice output is ready.",
            "Hei! Orbin puheääni on valmis käyttöön.",
        )
        speaker.speak(sample, s.lang, s.speechRate)
    }

    fun speakTurn(text: String) {
        val s = _uiState.value.settings
        val clean = VoiceText.plain(text)
        if (clean.isNotBlank()) {
            speaker.speak(clean, s.lang, s.speechRate)
        }
    }

    // ---- Notes & Speech Learning ----

    fun addManualNote(fact: String) {
        if (fact.isBlank()) return
        noteStore.add(fact)
        _uiState.update { it.copy(notes = noteStore.all()) }
    }

    fun removeNote(index: Int) {
        noteStore.remove(index)
        _uiState.update { it.copy(notes = noteStore.all()) }
    }

    fun addSpeechRule(heard: String, replacement: String): Boolean {
        val added = speechLearner.addRule(heard, replacement)
        if (added) {
            _uiState.update { it.copy(learnedCorrections = speechLearner.all()) }
        }
        return added
    }

    fun removeSpeechRule(heard: String) {
        speechLearner.removeRule(heard)
        _uiState.update { it.copy(learnedCorrections = speechLearner.all()) }
    }

    fun saveCustomCommand(trigger: String, sentence: String, existingId: String? = null): Boolean {
        val saved = customCommandStore.save(trigger, sentence, existingId)
        if (saved != null) {
            refreshRankedCommands()
            return true
        }
        return false
    }

    fun removeCustomCommand(id: String) {
        customCommandStore.remove(id)
        commandUsageStore.removeKey(CommandUsage.customKey(id))
        refreshRankedCommands()
    }

    fun clearLearnedBanner() {
        _uiState.update { it.copy(lastLearnedBanner = null) }
    }

    // ---- Tap-a-Word Speech Corrections & Draft ----

    fun updateDraft(text: String) {
        stopConfirmListening()
        _uiState.update { it.copy(draft = text, draftTokens = emptyList()) }
    }

    fun replaceDraftWord(index: Int, replacement: String) {
        stopConfirmListening()
        val snapshot = _uiState.value
        val tokens = snapshot.draftTokens.toMutableList()
        if (index !in tokens.indices) return
        val old = tokens[index]
        val heard = old.learnedFrom ?: old.text
        val learned = speechLearner.addRule(heard, replacement)

        tokens[index] = WordToken(
            index = index,
            text = replacement,
            alternatives = emptyList(),
            learnedFrom = heard,
        )
        val newDraft = tokens.joinToString(" ") { it.text }
        val banner = if (learned) {
            snapshot.lang.t(
                "Learned speech fix: \"$heard\" → \"$replacement\"",
                "Opittu korjaus: \"$heard\" → \"$replacement\"",
            )
        } else snapshot.lastLearnedBanner

        _uiState.update {
            it.copy(
                draft = newDraft,
                draftTokens = tokens,
                learnedCorrections = speechLearner.all(),
                lastLearnedBanner = banner,
            )
        }
    }

    fun undoAutoFixedWord(index: Int) {
        stopConfirmListening()
        val snapshot = _uiState.value
        val tokens = snapshot.draftTokens.toMutableList()
        if (index !in tokens.indices) return
        val tok = tokens[index]
        val original = tok.learnedFrom ?: return
        speechLearner.removeRule(original)
        tokens[index] = WordToken(
            index = index,
            text = original,
            alternatives = emptyList(),
            learnedFrom = null,
        )
        val newDraft = tokens.joinToString(" ") { it.text }
        _uiState.update {
            it.copy(
                draft = newDraft,
                draftTokens = tokens,
                learnedCorrections = speechLearner.all(),
                lastLearnedBanner = snapshot.lang.t(
                    "Forgot speech rule for \"$original\"",
                    "Unohdettiin puhesääntö sanalle \"$original\"",
                ),
            )
        }
    }

    fun addAttachmentsFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val lang = _uiState.value.lang
        scope.launch {
            val currentCount = _uiState.value.pendingAttachments.size
            val slots = (AttachmentProcessor.MAX_ATTACHMENTS - currentCount).coerceAtLeast(0)
            if (slots == 0) {
                addNote(
                    lang.t(
                        "You can attach up to ${AttachmentProcessor.MAX_ATTACHMENTS} files per message.",
                        "Voit liittää enintään ${AttachmentProcessor.MAX_ATTACHMENTS} tiedostoa viestiin.",
                    )
                )
                return@launch
            }
            val toImport = uris.take(slots)
            val imported = mutableListOf<PromptAttachment>()
            val errors = mutableListOf<String>()
            withContext(Dispatchers.IO) {
                for (uri in toImport) {
                    val res = AttachmentProcessor.importUri(app, uri, lang)
                    if (res.attachment != null) {
                        imported.add(res.attachment)
                    } else if (!res.error.isNullOrBlank()) {
                        errors.add(res.error)
                    }
                }
            }
            if (imported.isNotEmpty()) {
                _uiState.update { st ->
                    st.copy(pendingAttachments = (st.pendingAttachments + imported).take(AttachmentProcessor.MAX_ATTACHMENTS))
                }
            }
            if (uris.size > slots) {
                errors.add(
                    lang.t(
                        "Limit is ${AttachmentProcessor.MAX_ATTACHMENTS} attachments per message.",
                        "Raja on ${AttachmentProcessor.MAX_ATTACHMENTS} liitettä per viesti.",
                    )
                )
            }
            errors.forEach { addNote(it) }
        }
    }

    fun removePendingAttachment(id: String) {
        _uiState.update { st ->
            st.copy(pendingAttachments = st.pendingAttachments.filterNot { it.id == id })
        }
    }

    fun cancelDraft() {
        stopConfirmListening()
        rawSpokenBaseline = null
        draftBase = ""
        _uiState.update {
            it.copy(
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                pendingAttachments = emptyList(),
            )
        }
    }

    // ---- Timers & Prompt Queue ----

    fun cancelTimer(id: String) {
        timerJobs.remove(id)?.cancel()
        _uiState.update { it.copy(activeTimers = it.activeTimers.filterNot { t -> t.id == id }) }
    }

    fun cancelAllTimers(): Int {
        val count = timerJobs.size
        timerJobs.values.forEach { it.cancel() }
        timerJobs.clear()
        _uiState.update { it.copy(activeTimers = emptyList()) }
        return count
    }

    fun removeQueuedPrompt(id: String) {
        _uiState.update { it.copy(queuedPrompts = it.queuedPrompts.filterNot { q -> q.id == id }) }
    }

    private fun startFloatingTimer(seconds: Int, label: String, delayedTool: Fast.Tool?) {
        if (seconds <= 0) return
        val id = UUID.randomUUID().toString()
        val timer = ActiveTimer(
            id = id,
            label = label,
            totalSeconds = seconds,
            remainingSeconds = seconds,
            isDelayedAction = delayedTool != null,
        )
        _uiState.update { it.copy(activeTimers = it.activeTimers + timer) }
        timerJobs[id] = scope.launch {
            var remaining = seconds
            while (remaining > 0) {
                delay(1000L)
                remaining--
                _uiState.update { state ->
                    state.copy(
                        activeTimers = state.activeTimers.map { t ->
                            if (t.id == id) t.copy(remainingSeconds = remaining) else t
                        }
                    )
                }
            }
            timerJobs.remove(id)
            _uiState.update { state ->
                state.copy(activeTimers = state.activeTimers.filterNot { it.id == id })
            }
            val s = _uiState.value.settings
            if (delayedTool != null) {
                val argsJson = JSONObject().apply {
                    delayedTool.args.forEach { (k, v) -> put(k, v) }
                }
                val result = withContext(Dispatchers.IO) { actions.run(delayedTool.name, argsJson) }
                val noteText = s.lang.t("Scheduled action done: $result", "Ajastettu toiminto suoritettu: $result")
                addNote(noteText)
                if (s.voiceOn) speaker.speak(result, s.lang, s.speechRate)
            } else {
                val doneMsg = s.lang.t("Timer finished: $label", "Ajastin päättyi: $label")
                addNote(doneMsg)
                if (s.voiceOn) speaker.speak(doneMsg, s.lang, s.speechRate)
            }
        }
    }

    // ---- Chats ----

    fun newChat() {
        stoppedManually = true
        activeRunGeneration.incrementAndGet()
        stopConfirmListening()
        OkHttpPost.cancelAll()
        localLlm.cancelActiveGeneration()
        activeJob?.cancel()
        activeJob = null
        speaker.stop()
        chatId = UUID.randomUUID().toString()
        chatUpdated = System.currentTimeMillis()
        draftBase = ""
        rawSpokenBaseline = null
        prefs.lastChatId = null
        _uiState.update {
            it.copy(
                turns = emptyList(),
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                pendingAttachments = emptyList(),
                status = "",
                liveSteps = emptyList(),
                streamingText = "",
                streamingThinking = "",
                queuedPrompts = emptyList(),
                currentAssistAnswer = null,
                lastLearnedBanner = null,
            )
        }
        updateOrb(OrbState.READY)
    }

    fun refreshChats() {
        _uiState.update { it.copy(savedChats = chatStore.load()) }
    }

    fun openChat(chat: Chat) {
        stoppedManually = true
        activeRunGeneration.incrementAndGet()
        stopConfirmListening()
        OkHttpPost.cancelAll()
        localLlm.cancelActiveGeneration()
        activeJob?.cancel()
        activeJob = null
        speaker.stop()
        chatId = chat.id
        chatUpdated = chat.updated
        prefs.lastChatId = chat.id
        restoreChatModelIfSaved(chat)
        _uiState.update {
            it.copy(
                turns = chat.turns,
                status = "",
                liveSteps = emptyList(),
                streamingText = "",
                streamingThinking = "",
                queuedPrompts = emptyList(),
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                pendingAttachments = emptyList(),
                lastLearnedBanner = null,
            )
        }
        updateOrb(OrbState.READY)
    }

    private fun restoreChatModelIfSaved(chat: Chat) {
        val savedProvId = chat.providerId ?: return
        val savedModelId = chat.modelId?.takeIf { it.isNotBlank() } ?: return
        val prov = Provider.entries.firstOrNull { it.id == savedProvId } ?: return
        val current = _uiState.value.settings
        val resolved = Models.resolve(prov, savedModelId)
        val needsLocal = prov == Provider.LOCAL ||
            (prov == Provider.ORBI_TOOLS && resolved == Models.ORBI_TOOLS_SMART_ID)
        if (needsLocal && (!current.localAiEnabled || localLlm.firstAvailableModelId() == null)) {
            return
        }
        val restored = when (prov) {
            Provider.ORBI_TOOLS -> current.copy(provider = Provider.ORBI_TOOLS, orbiToolsModel = resolved)
            Provider.LOCAL -> current.copy(provider = Provider.LOCAL, localModel = resolved)
            Provider.GEMINI -> current.copy(provider = Provider.GEMINI, geminiModel = resolved)
            Provider.OPENROUTER -> current.copy(provider = Provider.OPENROUTER, openRouterModel = resolved)
            Provider.CLAUDE -> current.copy(provider = Provider.CLAUDE, claudeModel = resolved)
        }
        if (restored != current) {
            prefs.save(restored)
            _uiState.update { it.copy(settings = restored) }
        }
    }

    private fun hasCloudAssistantTurn(turns: List<Turn>): Boolean =
        turns.any { t ->
            if (t.role != "assistant") return@any false
            val m = t.model.orEmpty()
            m.isNotBlank() &&
                !m.startsWith("OrbiTools", ignoreCase = true) &&
                !m.contains("Local", ignoreCase = true)
        }

    fun deleteChat(chat: Chat) {
        chatStore.delete(chat.id)
        if (prefs.assistChatId == chat.id || assistSavedChatId == chat.id) {
            prefs.assistChatId = null
            assistSavedChatId = null
            assistTurns = emptyList()
            _uiState.update {
                it.copy(
                    assistChatSaved = false,
                    assistChatTitle = null,
                    assistHasTurns = false,
                )
            }
        }
        refreshChats()
        if (chat.id == chatId) newChat()
    }

    // ---- Messaging & Commands ----

    fun sendDraft() {
        stopConfirmListening()
        val snapshot = _uiState.value
        val text = snapshot.draft.trim()
        val attachments = snapshot.pendingAttachments
        val spoken = snapshot.draftFromSpeech
        val rawSpoken = rawSpokenBaseline

        // Automatic speech learning whenever user manually edits a spoken transcript before sending
        var learnedMessage: String? = null
        if (spoken && !rawSpoken.isNullOrBlank() && text.isNotEmpty()) {
            val learned = speechLearner.learnFromEdit(rawSpoken, text)
            if (learned.isNotEmpty()) {
                val (wrong, right) = learned.first()
                learnedMessage = snapshot.lang.t(
                    "Learned speech fix: \"$wrong\" → \"$right\"",
                    "Opittu korjaus: \"$wrong\" → \"$right\"",
                )
            }
        }

        rawSpokenBaseline = null
        _uiState.update {
            it.copy(
                draft = "",
                draftFromSpeech = false,
                draftTokens = emptyList(),
                pendingAttachments = emptyList(),
                learnedCorrections = speechLearner.all(),
                lastLearnedBanner = learnedMessage ?: it.lastLearnedBanner,
            )
        }
        if (text.isNotEmpty() || attachments.isNotEmpty()) {
            send(text, spoken = spoken, attachments = attachments)
        }
    }

    fun askAiInstead(prompt: String) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        stop()
        send(clean, spoken = false, bypassFastCommands = true, forceAi = true)
    }

    fun send(
        raw: String,
        spoken: Boolean,
        attachments: List<PromptAttachment> = emptyList(),
        bypassFastCommands: Boolean = false,
        forceAi: Boolean = false,
    ) {
        val text = raw.trim()
        val snapshot = _uiState.value
        if (snapshot.license.isLocked) return
        if (text.isEmpty() && attachments.isEmpty()) return

        val inAssist = snapshot.isAssistMode
        if (!inAssist && snapshot.pcRemote.isActive) {
            if (text.isNotEmpty()) {
                pcRemoteManager.sendMessage(text)
            }
            return
        }
        val matchedCustom = if (!bypassFastCommands && attachments.isEmpty()) customCommandStore.match(text) else null
        val effectiveText = matchedCustom?.sentence ?: text
        val parsedFast = if (!bypassFastCommands && attachments.isEmpty()) FastCommands.parse(effectiveText) else null
        if (parsedFast == Fast.NewChat) {
            if (inAssist) detachAssistChat() else newChat()
            return
        }

        // Smart fallback: if OrbiTools guessed open_app("...") for something that is NOT an installed app
        // or known site, and an AI provider (or OrbiTools Smart) is active, hand it to AI instead of failing!
        val isSmartOrbiTools = snapshot.settings.provider == Provider.ORBI_TOOLS &&
            snapshot.settings.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID
        val hasLocalSmartAssist = isSmartOrbiTools &&
            snapshot.settings.localAiEnabled &&
            localLlm.firstAvailableModelId() != null
        val fast = if (parsedFast is Fast.Tool &&
            parsedFast.name == "open_app" &&
            (snapshot.settings.provider != Provider.ORBI_TOOLS || hasLocalSmartAssist)
        ) {
            val targetName = parsedFast.args["name"]?.toString().orEmpty()
            if (actions.canOpenAppOrSite(targetName)) parsedFast else null
        } else {
            parsedFast
        }

        // Track instant command usage so New Chat and the popup show most-used commands first
        if (matchedCustom != null) {
            commandUsageStore.recordCustom(matchedCustom)
            refreshRankedCommands()
        } else if (fast != null) {
            commandUsageStore.recordFast(text, fast)
            refreshRankedCommands()
        }

        // Prompt Queue: if Orbi is already busy thinking, enqueue instead of blocking!
        if (snapshot.isBusy) {
            _uiState.update {
                it.copy(
                    queuedPrompts = it.queuedPrompts + QueuedPrompt(
                        text = text.ifEmpty {
                            attachments.joinToString(", ") { a -> a.name }
                        },
                        spoken = spoken,
                        attachments = attachments,
                    )
                )
            }
            return
        }

        stoppedManually = false
        speaker.stop()
        if (!inAssist && snapshot.turns.isNotEmpty() && ChatStore.isStale(Chat(chatId, "", chatUpdated, snapshot.turns), System.currentTimeMillis())) {
            newChat()
        }

        val userTurn = Turn(role = "user", text = text, spoken = spoken, attachments = attachments)
        val history = if (inAssist) assistTurns else _uiState.value.turns
        val lang = _uiState.value.lang
        val initialStep = lang.t("Thinking…", "Mietitään…")
        if (inAssist) {
            assistTurns = assistTurns + userTurn
            _uiState.update {
                it.copy(
                    status = initialStep,
                    liveSteps = listOf(LiveStep(initialStep)),
                    streamingText = "",
                    streamingThinking = "",
                    currentAssistAnswer = null,
                    lastAnswerWasOrbiTools = false,
                    lastOrbiToolsPrompt = null,
                    assistHasTurns = true,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    turns = it.turns + userTurn,
                    status = initialStep,
                    liveSteps = listOf(LiveStep(initialStep)),
                    streamingText = "",
                    streamingThinking = "",
                    currentAssistAnswer = null,
                    lastAnswerWasOrbiTools = false,
                    lastOrbiToolsPrompt = null,
                )
            }
        }
        updateOrb(OrbState.THINKING)

        val runId = activeRunGeneration.incrementAndGet()
        activeJob = scope.launch {
            fun isRunCancelled(): Boolean = stoppedManually || activeRunGeneration.get() != runId
            val recordedSteps = mutableListOf<String>()
            fun shouldReplaceLastStep(prev: String, next: String): Boolean {
                if (prev == next) return true
                if (prev == initialStep) return true
                val prevWriting = prev.startsWith("Writing ") || prev.startsWith("Kirjoitetaan ")
                val nextWriting = next.startsWith("Writing ") || next.startsWith("Kirjoitetaan ")
                val nextCreated = next.startsWith("Created ") || next.startsWith("Luotu ")
                if (prevWriting && nextWriting) {
                    val prevKey = prev.substringBefore(" (").trimEnd('…', '.')
                    val nextKey = next.substringBefore(" (").trimEnd('…', '.')
                    if (prevKey == nextKey) return true
                }
                if (prevWriting && nextCreated) {
                    val prevFile = prev.substringAfter(' ').substringBefore(" (").trimEnd('…', '.')
                    val nextFile = next.substringAfter(' ').substringBefore(" (").trimEnd('…', '.')
                    if (prevFile == nextFile) return true
                }
                val prevRetry = prev.contains("retrying in", ignoreCase = true) || prev.contains("yritetään uudelleen", ignoreCase = true)
                val nextRetry = next.contains("retrying in", ignoreCase = true) || next.contains("yritetään uudelleen", ignoreCase = true)
                if (prevRetry && nextRetry) return true
                return false
            }

            fun pushStep(label: String) {
                if (isRunCancelled()) return
                val trimmed = label.trim()
                if (trimmed.isEmpty()) return
                val lastRecorded = recordedSteps.lastOrNull()
                if (lastRecorded != null && shouldReplaceLastStep(lastRecorded, trimmed)) {
                    recordedSteps[recordedSteps.lastIndex] = trimmed
                } else {
                    recordedSteps.add(trimmed)
                }
                _uiState.update { st ->
                    val lastLive = st.liveSteps.lastOrNull()
                    val nextList = when {
                        lastLive == null -> listOf(LiveStep(trimmed))
                        shouldReplaceLastStep(lastLive.label, trimmed) ->
                            st.liveSteps.dropLast(1) + lastLive.copy(label = trimmed)
                        else -> st.liveSteps + LiveStep(trimmed)
                    }
                    st.copy(status = trimmed, liveSteps = nextList)
                }
            }

            try {
                if (matchedCustom != null) {
                    pushStep(lang.t("Shortcut: ${matchedCustom.trigger}", "Pikakomento: ${matchedCustom.trigger}"))
                }
                when (fast) {
                    is Fast.CancelTimers -> {
                        val n = cancelAllTimers()
                        val msg = if (n > 0) {
                            lang.t("Cancelled $n active timer(s).", "Peruttiin $n aktiivinen ajastin.")
                        } else {
                            lang.t("No active Orbi timers to cancel.", "Ei aktiivisia Orbi-ajastimia peruttavaksi.")
                        }
                        deliverAnswer(msg, "OrbiTools", spoken, thinking = null, steps = emptyList(), inAssist = inAssist, sourcePrompt = text)
                    }

                    is Fast.Delayed -> {
                        val dur = PhoneActions.formatDuration(fast.delaySeconds)
                        startFloatingTimer(
                            seconds = fast.delaySeconds,
                            label = fast.label,
                            delayedTool = fast.inner,
                        )
                        val msg = lang.t(
                            "Scheduled \"${fast.label}\" in $dur.",
                            "Ajastettu \"${fast.label}\" ($dur päästä).",
                        )
                        deliverAnswer(msg, "OrbiTools", spoken, thinking = null, steps = listOf(msg), inAssist = inAssist, sourcePrompt = text)
                    }

                    is Fast.Chain -> {
                        val results = mutableListOf<String>()
                        val appLaunchTools = setOf("open_app", "open_website", "open_settings")
                        val foregroundLocalTools = setOf("set_volume", "volume_adjust", "toggle_flashlight")
                        val hasWait = fast.steps.any { it.name == "wait" }
                        val firstLaunchIdx = fast.steps.indexOfFirst { it.name in appLaunchTools }
                        // Android 12+ may ignore AudioManager.setStreamVolume() once another app takes foreground.
                        // If the chain opens an app and has no explicit wait, run local device adjustments
                        // (volume / flashlight) FIRST while Orbi still has foreground focus!
                        val orderedSteps = if (!hasWait && firstLaunchIdx >= 0) {
                            val earlyLocal = fast.steps.filterIndexed { i, t -> i > firstLaunchIdx && t.name in foregroundLocalTools }
                            if (earlyLocal.isNotEmpty()) {
                                val remaining = fast.steps.filterIndexed { i, t -> !(i > firstLaunchIdx && t.name in foregroundLocalTools) }
                                remaining.take(firstLaunchIdx) + earlyLocal + remaining.drop(firstLaunchIdx)
                            } else {
                                fast.steps
                            }
                        } else {
                            fast.steps
                        }

                        var pendingAppReady = false
                        var openedPkg: String? = null
                        var lastStepName = ""
                        for (stepTool in orderedSteps) {
                            if (stepTool.name == "wait") {
                                val secs = ((stepTool.args["seconds"] as? Number)?.toInt() ?: 2).coerceIn(1, 60)
                                pushStep(lang.t("Waiting ${secs}s…", "Odotetaan ${secs} s…"))
                                delay(secs * 1000L)
                                results.add(lang.t("Waited ${secs}s.", "Odotettiin ${secs} s."))
                                lastStepName = "wait"
                                continue
                            }

                            // Real event-driven app-ready detection via Accessibility Service:
                            // waits until the launched app is actually open & past its splash screen
                            // (fast ~400ms if warm, up to 8.5s if cold-starting), with fallback if Accessibility is off.
                            if (pendingAppReady && lastStepName != "wait" &&
                                stepTool.name in setOf(
                                    "media_control", "tap_screen", "drag_screen", "long_press_screen",
                                    "type_text", "paste_text", "clear_text_field",
                                    "scroll_screen", "swipe_screen", "read_screen",
                                )
                            ) {
                                pushStep(lang.t("Waiting for app to open…", "Odotetaan sovelluksen avautumista…"))
                                if (OrbiAccessibilityService.isEnabled && !openedPkg.isNullOrBlank()) {
                                    OrbiAccessibilityService.awaitAppReady(openedPkg, timeoutMs = 8500L)
                                } else {
                                    delay(2200L)
                                }
                                pendingAppReady = false
                            }

                            val stepLabel = PhoneTools.step(stepTool.name, lang)
                            pushStep(stepLabel)
                            val argsJson = JSONObject().apply {
                                stepTool.args.forEach { (k, v) -> put(k, v) }
                            }
                            val res = withContext(Dispatchers.IO) { actions.run(stepTool.name, argsJson) }
                            results.add(res)
                            if (stepTool.name == "open_app" || stepTool.name == "open_website") {
                                pendingAppReady = true
                                openedPkg = if (stepTool.name == "open_app") actions.lastOpenedPackage else null
                            }
                            lastStepName = stepTool.name
                        }
                        _uiState.update { it.copy(notes = noteStore.all()) }
                        deliverAnswer(
                            reply = results.joinToString("\n"),
                            modelLabel = "OrbiTools",
                            spoken = spoken,
                            thinking = null,
                            steps = recordedSteps.toList(),
                            inAssist = inAssist,
                            sourcePrompt = text,
                        )
                    }

                    is Fast.Tool -> {
                        val sNow = _uiState.value.settings
                        val smartEnabled = sNow.localAiEnabled &&
                            sNow.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID
                        val prewarmLocalId = if (fast.name == "read_screen" && smartEnabled) {
                            if (localLlm.hasModelFile(sNow.localModel)) sNow.localModel else localLlm.firstAvailableModelId()
                        } else null
                        if (prewarmLocalId != null) {
                            // Start loading Local AI into RAM in parallel while Accessibility reads the screen
                            localLlm.prewarm(prewarmLocalId, sNow.localUseGpu, sNow.localAutoUnloadMinutes, lang)
                        }

                        val stepLabel = PhoneTools.step(fast.name, lang)
                        pushStep(stepLabel)
                        val argsJson = JSONObject().apply {
                            fast.args.forEach { (k, v) -> put(k, v) }
                        }
                        val result = withContext(Dispatchers.IO) { actions.run(fast.name, argsJson) }
                        _uiState.update { it.copy(notes = noteStore.all()) }

                        if (fast.name == "read_screen") {
                            OrbiScreenIndicatorOverlay.setActiveControl(app, false)
                            _uiState.update { it.copy(isScreenControlling = false, screenControlAction = null) }
                        }

                        val shouldSummarizeScreen = fast.name == "read_screen" &&
                            smartEnabled &&
                            result.length > 40 &&
                            !result.startsWith("Accessibility Service is off", ignoreCase = true) &&
                            !result.startsWith("No readable text", ignoreCase = true)
                        val chosenLocalId = if (shouldSummarizeScreen) prewarmLocalId else null

                        if (chosenLocalId != null) {
                            val summaryReply = runCatching {
                                localLlm.summarizeToolOutput(
                                    userPrompt = text,
                                    toolName = fast.name,
                                    rawToolOutput = result,
                                    lang = lang,
                                    modelId = chosenLocalId,
                                    useGpu = sNow.localUseGpu,
                                    autoUnloadMinutes = sNow.localAutoUnloadMinutes,
                                    onStep = { st -> scope.launch { pushStep(st) } },
                                    onStreamText = { partial ->
                                        scope.launch { _uiState.update { it.copy(streamingText = partial) } }
                                    },
                                    onStreamThinking = { partialThink ->
                                        scope.launch { _uiState.update { it.copy(streamingThinking = partialThink) } }
                                    },
                                )
                            }.getOrNull()

                            if (summaryReply != null && summaryReply.text.isNotBlank()) {
                                _uiState.update {
                                    it.copy(
                                        sessionRequests = it.sessionRequests + 1,
                                        sessionTokens = it.sessionTokens + summaryReply.usage.totalTokens,
                                    )
                                }
                                deliverAnswer(
                                    reply = summaryReply.text,
                                    modelLabel = "OrbiTools Smart · ${Models.shortLabel(chosenLocalId)}",
                                    spoken = spoken,
                                    thinking = summaryReply.thinking,
                                    steps = recordedSteps.toList(),
                                    inAssist = inAssist,
                                    sourcePrompt = text,
                                )
                            } else {
                                deliverAnswer(
                                    reply = result,
                                    modelLabel = "OrbiTools",
                                    spoken = spoken,
                                    thinking = null,
                                    steps = recordedSteps.toList(),
                                    inAssist = inAssist,
                                    sourcePrompt = text,
                                )
                            }
                        } else {
                            deliverAnswer(
                                reply = result,
                                modelLabel = "OrbiTools",
                                spoken = spoken,
                                thinking = null,
                                steps = recordedSteps.toList(),
                                inAssist = inAssist,
                                sourcePrompt = text,
                            )
                        }
                    }

                    else -> {
                        val currentSettings = _uiState.value.settings
                        val useLocalDirectly = currentSettings.provider == Provider.LOCAL && !forceAi
                        val useLocalForSmartOrbiTools = currentSettings.provider == Provider.ORBI_TOOLS &&
                            currentSettings.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID &&
                            !forceAi

                        var handledLocally = false
                        if (useLocalDirectly || useLocalForSmartOrbiTools) {
                            val localBadgeName = if (useLocalForSmartOrbiTools) {
                                "OrbiTools Smart"
                            } else {
                                "Local AI"
                            }
                            if (!currentSettings.localAiEnabled) {
                                val offMsg = lang.t(
                                    "On-Device Local AI is currently switched OFF (0 MB RAM). Turn it on in Settings → AI & Phone → On-Device Local AI, or switch to standard OrbiTools.",
                                    "Paikallinen AI on nyt POIS päältä (0 Mt RAM). Kytke se päälle Asetukset → AI & Puhelin → Paikallinen AI -kohdasta tai vaihda tavalliseen OrbiTools-tilaan.",
                                )
                                deliverAnswer(offMsg, localBadgeName, spoken, thinking = null, steps = emptyList(), inAssist = inAssist, sourcePrompt = text)
                                handledLocally = true
                            } else if (attachments.isNotEmpty() && effectiveText.isBlank()) {
                                val attachHint = lang.t(
                                    "On-device Local AI handles text and phone commands only. Tap \"Ask AI\" or switch to Gemini/Claude to analyze photos or files.",
                                    "Paikallinen AI käsittelee vain tekstiä ja puhelinkomentoja. Napauta \"Kysy AI:lta\" tai vaihda Gemini/Claude-malliin kuvien ja tiedostojen analysointiin.",
                                )
                                deliverAnswer(attachHint, localBadgeName, spoken, thinking = null, steps = emptyList(), inAssist = inAssist, sourcePrompt = text)
                                handledLocally = true
                            } else {
                                val chosenLocalId = if (localLlm.hasModelFile(currentSettings.localModel)) {
                                    currentSettings.localModel
                                } else {
                                    localLlm.firstAvailableModelId()
                                }
                                if (chosenLocalId == null) {
                                    val missingMsg = lang.t(
                                        "OrbiTools Smart & Local AI need an offline model first. Open Settings → AI & Phone → On-Device Local AI to download Qwen3 0.6B (free) or import a .litertlm file.",
                                        "OrbiTools Smart ja Paikallinen AI vaativat offline-mallin. Avaa Asetukset → AI & Puhelin → Paikallinen AI ladataksesi ilmaisen Qwen3 0.6B -mallin tai tuodaksesi .litertlm-tiedoston.",
                                    )
                                    deliverAnswer(missingMsg, localBadgeName, spoken, thinking = null, steps = emptyList(), inAssist = inAssist, sourcePrompt = text)
                                    handledLocally = true
                                } else {
                                    val outcome = localLlm.respondRouted(
                                        ask = Ask(
                                            history = history,
                                            text = effectiveText,
                                            spoken = spoken,
                                            lang = lang,
                                            notes = noteStore.all(),
                                            accessibilityEnabled = OrbiAccessibilityService.isEnabled,
                                            summaryVoice = currentSettings.voiceSummaryOnly,
                                            onStep = { stepText ->
                                                if (isRunCancelled()) throw CancellationException("Stopped by user")
                                                scope.launch { if (!isRunCancelled()) pushStep(stepText) }
                                            },
                                            onStreamText = { partial ->
                                                if (isRunCancelled()) throw CancellationException("Stopped by user")
                                                scope.launch {
                                                    if (!isRunCancelled()) _uiState.update { it.copy(streamingText = partial) }
                                                }
                                            },
                                            onStreamThinking = { partialThinking ->
                                                if (isRunCancelled()) throw CancellationException("Stopped by user")
                                                scope.launch {
                                                    if (!isRunCancelled()) _uiState.update { it.copy(streamingThinking = partialThinking) }
                                                }
                                            },
                                            isCancelled = { isRunCancelled() },
                                            customLocalPrompt = currentSettings.customLocalPrompt,
                                            customCloudPrompt = currentSettings.customCloudPrompt,
                                        ),
                                        modelId = chosenLocalId,
                                        useGpu = currentSettings.localUseGpu,
                                        autoUnloadMinutes = currentSettings.localAutoUnloadMinutes,
                                        tools = actions,
                                        toolFocused = useLocalForSmartOrbiTools,
                                    )
                                    val reply = outcome.reply
                                    _uiState.update {
                                        it.copy(
                                            sessionRequests = it.sessionRequests + 1,
                                            sessionTokens = it.sessionTokens + reply.usage.totalTokens,
                                            notes = noteStore.all(),
                                        )
                                    }
                                    val badge = if (useLocalForSmartOrbiTools) {
                                        "OrbiTools Smart · ${Models.shortLabel(chosenLocalId)}"
                                    } else {
                                        Models.badgeLabel(chosenLocalId)
                                    }
                                    deliverAnswer(
                                        reply = reply.text,
                                        modelLabel = badge,
                                        spoken = spoken,
                                        thinking = reply.thinking,
                                        steps = recordedSteps.toList(),
                                        inAssist = inAssist,
                                        sourcePrompt = text,
                                    )
                                    handledLocally = true
                                }
                            }
                        }

                        if (!handledLocally) {
                            val targetProvider: Provider? = when {
                                forceAi && (currentSettings.provider == Provider.ORBI_TOOLS || currentSettings.provider == Provider.LOCAL) ->
                                    firstConfiguredAiProvider()
                                currentSettings.provider != Provider.ORBI_TOOLS && currentSettings.provider != Provider.LOCAL ->
                                    currentSettings.provider
                                else -> null
                            }
                            if (targetProvider == null) {
                                val hint = if (forceAi) {
                                    lang.t(
                                        "No cloud AI API key is configured yet. Add a free Gemini, OpenRouter, or Claude key in Settings to redirect prompts to cloud AI.",
                                        "Pilvi-AI-avainta ei ole vielä asetettu. Lisää ilmainen Gemini-, OpenRouter- tai Claude-avain Asetuksissa käyttääksesi pilvitekoälyä.",
                                    )
                                } else if (attachments.isNotEmpty()) {
                                    lang.t(
                                        "OrbiTools runs local phone commands only and cannot inspect photos or files. Switch to Gemini, OpenRouter, or Claude in the model picker.",
                                        "OrbiTools käyttää vain paikallisia työkaluja eikä voi tutkia kuvia tai tiedostoja. Vaihda Gemini-, OpenRouter- tai Claude-malliin mallivalikosta.",
                                    )
                                } else {
                                    lang.t(
                                        "OrbiTools runs instant rule-based phone commands only (0 MB AI RAM).\nTry: \"volume 30 and pause music\", \"mute in 10 minutes\", \"100 km to miles\", \"flashlight on\", \"type hello\", \"paste\", \"timer 5 minutes\", \"alarm 07:30\", \"battery\", or \"open Spotify\".\nTip: Switch to OrbiTools Smart in the model picker to power OrbiTools with free on-device Local AI.",
                                        "OrbiTools käyttää vain välittömiä puhelinkomentoja (0 Mt AI-muistia).\nKokeile: \"äänenvoimakkuus 30 ja tauko\", \"mykistä 10 minuutin päästä\", \"100 km maileiksi\", \"taskulamppu päälle\", \"liitä\", \"ajastin 5 min\", \"herätys 07:30\", \"akku\" tai \"avaa Spotify\".\nVinkki: Valitse mallivalikosta OrbiTools Smart käyttääksesi ilmaista paikallista AI:ta OrbiToolsin tukena.",
                                    )
                                }
                                deliverAnswer(hint, "OrbiTools", spoken, thinking = null, steps = emptyList(), inAssist = inAssist, sourcePrompt = text)
                            } else {
                                var s = currentSettings
                            var bucket = resolveUsageBucket(s, targetProvider)
                            val isGoogleCloudBilled = bucket == UsageBucket.GEMINI_PAID
                            val currentMonthCredits = creditMonitor.load()
                            if (isGoogleCloudBilled && s.enforceCreditCap &&
                                currentMonthCredits.googleCloudTotalUsd >= s.monthlyCreditBudgetUsd.toDouble()
                            ) {
                                val budgetStr = CreditMonitor.formatUsd(s.monthlyCreditBudgetUsd.toDouble())
                                val spentStr = CreditMonitor.formatUsd(currentMonthCredits.googleCloudTotalUsd)
                                if (s.autoFallbackToFreeOnCap) {
                                    setFreeOnly(true)
                                    s = _uiState.value.settings
                                    bucket = resolveUsageBucket(s, targetProvider)
                                    addNote(
                                        lang.t(
                                            "Monthly Google Cloud credit cap reached (~$spentStr / $budgetStr) — automatically switched to Free models.",
                                            "Kuukauden Google Cloud -krediittiraja täynnä (~$spentStr / $budgetStr) — vaihdettiin automaattisesti ilmaisiin malleihin.",
                                        )
                                    )
                                } else {
                                    throw BrainError(
                                        lang.t(
                                            "Monthly Google Cloud credit cap reached (~$spentStr / $budgetStr). Switch to Free mode or raise the limit in Usage & Limits.",
                                            "Kuukauden Google Cloud -krediittiraja täynnä (~$spentStr / $budgetStr). Vaihda ilmaistilaan tai nosta rajaa Käyttö & rajat -näkymässä.",
                                        )
                                    )
                                }
                            }

                            val brain = buildBrain(targetProvider)
                        if (attachments.isNotEmpty()) {
                            pushStep(lang.t("Reading attachment(s)…", "Luetaan liitteitä…"))
                        }
                        val hydratedAttachments = if (attachments.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                attachments.map { AttachmentProcessor.hydrateForSend(it) }
                            }
                        } else {
                            emptyList()
                        }
                        val reply = withContext(Dispatchers.IO) {
                            brain.respond(
                                Ask(
                                    history = history,
                                    text = effectiveText,
                                    spoken = spoken,
                                    lang = lang,
                                    notes = noteStore.all(),
                                    accessibilityEnabled = OrbiAccessibilityService.isEnabled,
                                    summaryVoice = s.voiceSummaryOnly,
                                    attachments = hydratedAttachments,
                                    onStep = { stepText ->
                                        if (isRunCancelled()) throw CancellationException("Stopped by user")
                                        scope.launch { if (!isRunCancelled()) pushStep(stepText) }
                                    },
                                    onStreamText = { partial ->
                                        if (isRunCancelled()) throw CancellationException("Stopped by user")
                                        scope.launch {
                                            if (!isRunCancelled()) _uiState.update { it.copy(streamingText = partial) }
                                        }
                                    },
                                    onStreamThinking = { partialThinking ->
                                        if (isRunCancelled()) throw CancellationException("Stopped by user")
                                        scope.launch {
                                            if (!isRunCancelled()) _uiState.update { it.copy(streamingThinking = partialThinking) }
                                        }
                                    },
                                    isCancelled = { isRunCancelled() },
                                    customLocalPrompt = s.customLocalPrompt,
                                    customCloudPrompt = s.customCloudPrompt,
                                )
                            )
                        }
                        val estTokens = (history.sumOf { it.text.length } + effectiveText.length + reply.text.length) / 4
                        val reportedTokens = if (reply.usage.totalTokens > 0) reply.usage.totalTokens else estTokens
                        var updatedCredits = creditMonitor.record(
                            bucket = bucket,
                            modelId = reply.model,
                            usage = reply.usage,
                            fallbackTokens = estTokens,
                        )
                        if (bucket == UsageBucket.GEMINI_PAID &&
                            !updatedCredits.warned80Pct &&
                            updatedCredits.googleCloudTotalUsd >= s.monthlyCreditBudgetUsd.toDouble() * 0.80
                        ) {
                            updatedCredits = creditMonitor.markWarned80Pct()
                            val spentStr = CreditMonitor.formatUsd(updatedCredits.googleCloudTotalUsd)
                            val budgetStr = CreditMonitor.formatUsd(s.monthlyCreditBudgetUsd.toDouble())
                            addNote(
                                lang.t(
                                    "Heads-up: estimated API credit usage reached 80% (~$spentStr / $budgetStr this month).",
                                    "Huomio: arvioitu API-krediittien käyttö saavutti 80 % (~$spentStr / $budgetStr tässä kuussa).",
                                )
                            )
                        }
                        _uiState.update {
                            it.copy(
                                sessionRequests = it.sessionRequests + 1,
                                sessionTokens = it.sessionTokens + reportedTokens,
                                monthlyCredits = updatedCredits,
                                notes = noteStore.all(),
                            )
                        }
                        val badge = Models.badgeLabel(reply.model)
                                deliverAnswer(
                                    reply = reply.text,
                                    modelLabel = badge,
                                    spoken = spoken,
                                    thinking = reply.thinking,
                                    steps = recordedSteps.toList(),
                                    inAssist = inAssist,
                                )
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isRunCancelled()) return@launch
                val errText = e.message ?: e.toString()
                if (!inAssist) addNote(errText)
                _uiState.update { it.copy(currentAssistAnswer = errText) }
                updateOrb(OrbState.READY)
            } finally {
                if (activeRunGeneration.get() == runId) {
                    OrbiScreenIndicatorOverlay.setActiveControl(app, false)
                    _uiState.update {
                        it.copy(
                            status = "",
                            liveSteps = emptyList(),
                            streamingText = "",
                            streamingThinking = "",
                            isScreenControlling = false,
                            screenControlAction = null,
                        )
                    }
                    if (_uiState.value.orb == OrbState.THINKING) {
                        updateOrb(OrbState.READY)
                    }
                    if (inAssist) {
                        if (assistSavedChatId != null) {
                            persistAssistSavedChat()
                        }
                    } else {
                        persistCurrentChat()
                    }

                    // Auto-drain next prompt in queue if not stopped manually
                    if (!stoppedManually) {
                        val next = _uiState.value.queuedPrompts.firstOrNull()
                        if (next != null) {
                            _uiState.update { it.copy(queuedPrompts = it.queuedPrompts.drop(1)) }
                            scope.launch { send(next.text, next.spoken, next.attachments) }
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        val pcActive = _uiState.value.pcRemote.isActive && !_uiState.value.isAssistMode
        stoppedManually = true
        activeRunGeneration.incrementAndGet()
        stopConfirmListening()
        silenceHandler.removeCallbacks(silenceRunnable)
        if (pcActive) {
            listener.cancel()
            speaker.stop()
            pcRemoteManager.stop()
            _uiState.update { it.copy(status = "", rmsLevel = 0f) }
            updateOrb(OrbState.READY)
            return
        }
        OkHttpPost.cancelAll()
        localLlm.cancelActiveGeneration()
        activeJob?.cancel()
        activeJob = null
        speaker.stop()
        listener.cancel()
        OrbiScreenIndicatorOverlay.setActiveControl(app, false)
        _uiState.update {
            it.copy(
                status = "",
                liveSteps = emptyList(),
                streamingText = "",
                streamingThinking = "",
                isScreenControlling = false,
                screenControlAction = null,
                queuedPrompts = emptyList(),
                rmsLevel = 0f,
            )
        }
        updateOrb(OrbState.READY)
    }

    // ---- Windows PC Remote Control (api: 2) ----

    fun pcClearFeedback() = pcRemoteManager.clearPairingFeedback()

    fun pcPing(baseUrl: String) = pcRemoteManager.ping(baseUrl, _uiState.value.lang)

    fun pcPairAndConnect(baseUrl: String, pin: String, onConnected: () -> Unit = {}) =
        pcRemoteManager.pairAndConnect(baseUrl, pin, _uiState.value.lang, onConnected)

    fun pcReconnectSaved(onConnected: () -> Unit = {}) =
        pcRemoteManager.reconnectSaved(_uiState.value.lang, onConnected)

    fun pcDisconnect() = pcRemoteManager.disconnect()

    fun pcSendMessage(text: String) = pcRemoteManager.sendMessage(text)

    fun pcStop() = pcRemoteManager.stop()

    fun pcNewChat() = pcRemoteManager.newChat()

    fun pcSetMode(mode: String) = pcRemoteManager.setMode(mode)

    fun pcSetModel(mode: String, model: String) = pcRemoteManager.setModel(mode, model)

    fun pcToggleLanguage() = pcRemoteManager.toggleLanguage()

    fun pcToggleMute() = pcRemoteManager.toggleMute()

    fun pcSpeak(text: String) = pcRemoteManager.speak(text)

    fun pcRefreshSavedChats() = pcRemoteManager.refreshSavedChats()

    fun pcOpenSavedChat(id: String) = pcRemoteManager.openSavedChat(id)

    fun pcDeleteSavedChat(id: String) = pcRemoteManager.deleteSavedChat(id)

    fun pcRemoveQueueItem(index: Int) = pcRemoteManager.removeQueueItem(index)

    fun pcCancelTimer(label: String) = pcRemoteManager.cancelTimer(label)

    fun pcRespondConfirm(id: String, allow: Boolean) = pcRemoteManager.respondConfirm(id, allow)

    // ---- Voice Capture & Hands-Free Review Confirmation ----

    fun talkStart() {
        val snapshot = _uiState.value
        if (snapshot.license.isLocked) return
        val activeLang = if (snapshot.pcRemote.isActive && !snapshot.isAssistMode) {
            snapshot.pcRemote.lang
        } else {
            snapshot.lang
        }
        stopConfirmListening()
        if (!listener.available) {
            addNote(
                activeLang.t(
                    "Speech recognition is unavailable on this device.",
                    "Puheentunnistus ei ole käytettävissä tässä laitteessa.",
                )
            )
            return
        }
        speaker.stop()
        draftBase = snapshot.draft.trim()
        rawSpokenBaseline = null
        isConfirmMode = false
        _uiState.update {
            it.copy(
                currentAssistAnswer = if (it.isAssistMode || OrbiFloatingOverlay.isShowing) null else it.currentAssistAnswer,
                status = activeLang.t("Listening…", "Kuunnellaan…"),
                lastLearnedBanner = null,
                draftTokens = emptyList(),
            )
        }
        updateOrb(OrbState.LISTENING)
        listener.start(activeLang, fastSilence = snapshot.isAssistMode)
    }

    override fun onReady() {
        if (isConfirmMode) return
        if (_uiState.value.isAssistMode && _uiState.value.orb == OrbState.LISTENING) {
            silenceHandler.removeCallbacks(silenceRunnable)
            silenceHandler.postDelayed(silenceRunnable, 4500L)
        }
    }

    fun dictateToFieldStart() {
        val snapshot = _uiState.value
        if (snapshot.license.isLocked) return
        if (OrbiAccessibilityService.instance == null) {
            _uiState.update {
                it.copy(
                    currentAssistAnswer = it.lang.t(
                        "Enable Orbi Accessibility Service in Settings to dictate straight into text boxes.",
                        "Ota Orbin esteettömyyspalvelu käyttöön Asetuksissa sanellaksesi suoraan tekstikenttiin.",
                    )
                )
            }
            return
        }
        stopConfirmListening()
        speaker.stop()
        silenceHandler.removeCallbacks(silenceRunnable)
        dictateToFieldMode = true
        draftBase = ""
        _uiState.update {
            it.copy(
                draft = "",
                status = it.lang.t("Dictating into field…", "Sanellaan kenttään…"),
                currentAssistAnswer = null,
            )
        }
        updateOrb(OrbState.LISTENING)
        listener.start(snapshot.lang, fastSilence = true)
    }

    fun talkEnd() {
        silenceHandler.removeCallbacks(silenceRunnable)
        if (_uiState.value.orb == OrbState.LISTENING && !isConfirmMode) {
            listener.stop()
            _uiState.update { it.copy(status = it.lang.t("Finishing…", "Viimeistellään…")) }
        }
    }

    private fun startConfirmListening() {
        if (!_uiState.value.settings.handsFreeConfirm || !listener.available) return
        stopConfirmListening()
        confirmJob = scope.launch {
            delay(350L)
            val snap = _uiState.value
            if (!snap.draftFromSpeech || snap.draft.isBlank() || snap.orb != OrbState.READY) return@launch
            isConfirmMode = true
            _uiState.update { it.copy(confirmListening = true) }
            listener.start(snap.lang, fastSilence = true)
        }
    }

    fun stopConfirmListening() {
        confirmJob?.cancel()
        confirmJob = null
        if (isConfirmMode) {
            isConfirmMode = false
            listener.cancel()
        }
        if (_uiState.value.confirmListening) {
            _uiState.update { it.copy(confirmListening = false) }
        }
    }

    override fun onLevel(rms: Float) {
        if (isConfirmMode) return
        val normalized = ((rms + 2f) / 12f).coerceIn(0f, 1f)
        _uiState.update { it.copy(rmsLevel = normalized) }
    }

    override fun onPartial(text: String) {
        if (isConfirmMode) return
        val corrected = speechLearner.apply(text)
        _uiState.update { it.copy(draft = joinText(draftBase, corrected)) }
        if (_uiState.value.isAssistMode) {
            silenceHandler.removeCallbacks(silenceRunnable)
            silenceHandler.postDelayed(silenceRunnable, 1400L)
        }
    }

    override fun onFinalCandidates(candidates: List<String>) {
        if (isConfirmMode) {
            isConfirmMode = false
            _uiState.update { it.copy(confirmListening = false) }
            val heard = candidates.firstOrNull().orEmpty().trim().lowercase()
                .trimEnd('.', '!', '?', ',')
            when {
                SEND_WORDS.any { heard == it || heard.startsWith("$it ") } -> sendDraft()
                CANCEL_WORDS.any { heard == it || heard.startsWith("$it ") } -> cancelDraft()
            }
            return
        }

        silenceHandler.removeCallbacks(silenceRunnable)
        updateOrb(OrbState.READY)
        _uiState.update { it.copy(status = "", rmsLevel = 0f) }

        val primaryRaw = candidates.firstOrNull().orEmpty()
        if (primaryRaw.isBlank()) {
            dictateToFieldMode = false
            _uiState.update { it.copy(draft = draftBase) }
            return
        }

        val analysis = speechLearner.analyzeCandidates(candidates)
        val combinedRaw = joinText(draftBase, analysis.rawPrimary)
        val combinedCorrected = joinText(draftBase, analysis.correctedText)

        if (dictateToFieldMode) {
            dictateToFieldMode = false
            val cleaned = combinedCorrected
                .replace(Regex("^(?:um+|uh+|er+|ah+|niinku|tota|öö+)\\s*[,.:;-]?\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s{2,}"), " ")
                .trim()
                .replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase() else ch.toString() }
            _uiState.update { it.copy(draft = "", draftFromSpeech = false, draftTokens = emptyList()) }
            if (cleaned.isNotEmpty()) {
                scope.launch(Dispatchers.IO) {
                    val res = OrbiAccessibilityService.instance
                        ?.typeTextIntoField(cleaned, fieldHint = null, append = true, submit = false)
                    val ok = res?.first == true
                    _uiState.update {
                        it.copy(
                            status = if (ok) it.lang.t("Dictated ✓", "Saneltu ✓")
                            else (res?.second ?: it.lang.t("Focus a text box first", "Valitse tekstikenttä ensin")),
                        )
                    }
                }
            }
            return
        }

        // Prepend draftBase tokens if user appended to an existing draft
        val baseTokens = if (draftBase.isNotBlank()) {
            draftBase.split(Regex("\\s+")).mapIndexed { i, w -> WordToken(i, w) }
        } else emptyList()
        val combinedTokens = baseTokens + analysis.tokens.mapIndexed { i, t ->
            t.copy(index = baseTokens.size + i)
        }

        if (_uiState.value.settings.reviewSpeech) {
            rawSpokenBaseline = combinedRaw
            _uiState.update {
                it.copy(
                    draft = combinedCorrected,
                    draftFromSpeech = true,
                    draftTokens = combinedTokens,
                )
            }
            prewarmLocalIfLikelyNeeded(combinedCorrected)
            startConfirmListening()
        } else {
            val attachments = _uiState.value.pendingAttachments
            rawSpokenBaseline = null
            _uiState.update {
                it.copy(
                    draft = "",
                    draftFromSpeech = false,
                    draftTokens = emptyList(),
                    pendingAttachments = emptyList(),
                )
            }
            send(combinedCorrected, spoken = true, attachments = attachments)
        }
    }

    override fun onError(message: String) {
        if (isConfirmMode) {
            isConfirmMode = false
            _uiState.update { it.copy(confirmListening = false) }
            return
        }
        silenceHandler.removeCallbacks(silenceRunnable)
        updateOrb(OrbState.READY)
        _uiState.update {
            it.copy(
                draft = draftBase,
                status = message,
                rmsLevel = 0f,
            )
        }
    }

    // ---- Internal Helpers ----

    private fun deliverAnswer(
        reply: String,
        modelLabel: String,
        spoken: Boolean,
        thinking: String?,
        steps: List<String>,
        inAssist: Boolean = false,
        sourcePrompt: String? = null,
    ) {
        val s = _uiState.value.settings
        val split = VoiceText.split(reply)
        val combinedThinking = listOfNotNull(
            thinking?.takeIf { it.isNotBlank() },
            split.inlineThinking?.takeIf { it.isNotBlank() },
        ).joinToString("\n\n").ifBlank { null }

        val textToShow = split.shown.ifBlank { s.lang.t("(no answer)", "(ei vastausta)") }
        val isOrbiTools = modelLabel.equals("OrbiTools", ignoreCase = true) ||
            modelLabel.contains("Local", ignoreCase = true)
        val assistantTurn = Turn(
            role = "assistant",
            text = textToShow,
            model = modelLabel,
            thinking = combinedThinking,
            steps = steps.filterNot { st -> st == "Thinking…" || st == "Mietitään…" },
        )
        if (inAssist) {
            if (_uiState.value.isAssistMode || assistSavedChatId != null) {
                assistTurns = assistTurns + assistantTurn
            }
            _uiState.update {
                it.copy(
                    streamingText = "",
                    streamingThinking = "",
                    currentAssistAnswer = if (it.isAssistMode) textToShow else null,
                    lastAnswerWasOrbiTools = isOrbiTools,
                    lastOrbiToolsPrompt = if (isOrbiTools) sourcePrompt else null,
                    assistHasTurns = assistTurns.any { t -> t.role == "user" },
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    turns = it.turns + assistantTurn,
                    streamingText = "",
                    streamingThinking = "",
                    currentAssistAnswer = textToShow,
                    lastAnswerWasOrbiTools = isOrbiTools,
                    lastOrbiToolsPrompt = if (isOrbiTools) sourcePrompt else null,
                )
            }
        }
        updateOrb(OrbState.READY)

        if (!isAppInForeground && !_uiState.value.isAssistMode && !inAssist && !OrbiFloatingOverlay.isShowing) {
            OrbiNotification.showAnswer(app, textToShow, s.lang, isInteractive = true)
        }

        val speakText = if (s.voiceOn) {
            VoiceText.speakable(
                reply = reply,
                spoken = spoken,
                readTyped = s.readTypedReplies,
                summaryOnly = s.voiceSummaryOnly,
            )
        } else null
        if (speakText != null) {
            speaker.speak(speakText, s.lang, s.speechRate)
        }
    }

    private fun updateOrb(state: OrbState) {
        _uiState.update { it.copy(orb = state, rmsLevel = if (state == OrbState.LISTENING) it.rmsLevel else 0f) }
        val lang = _uiState.value.lang
        if (state == OrbState.LISTENING) {
            OrbiForegroundService.startIfPermitted(app, lang.t("Listening…", "Kuunnellaan…"))
        } else {
            OrbiForegroundService.stop(app)
            if (state == OrbState.READY && isAppInForeground) {
                OrbiNotification.clear(app)
            }
        }
    }

    private fun activeGeminiKey(s: Settings): String =
        if (s.freeOnly) {
            keys.get(Provider.GEMINI, 1)
        } else {
            keys.get(Provider.GEMINI, 2).ifBlank { keys.get(Provider.GEMINI, 1) }
        }

    private fun firstConfiguredAiProvider(): Provider? = when {
        keys.has(Provider.GEMINI, 1) || keys.has(Provider.GEMINI, 2) -> Provider.GEMINI
        keys.has(Provider.OPENROUTER, 1) -> Provider.OPENROUTER
        keys.has(Provider.CLAUDE, 1) -> Provider.CLAUDE
        else -> null
    }

    private fun resolveUsageBucket(s: Settings, providerOverride: Provider? = null): UsageBucket =
        when (providerOverride ?: s.provider) {
            Provider.CLAUDE -> UsageBucket.ANTHROPIC_DIRECT
            Provider.GEMINI -> if (!s.freeOnly && keys.has(Provider.GEMINI, 2)) UsageBucket.GEMINI_PAID else UsageBucket.FREE_TIER
            else -> UsageBucket.FREE_TIER
        }

    private fun buildBrain(providerOverride: Provider? = null): Brain {
        val s = _uiState.value.settings
        val targetProvider = providerOverride ?: s.provider
        return when (targetProvider) {
            Provider.GEMINI -> {
                val key2 = if (s.freeOnly) "" else keys.get(Provider.GEMINI, 2)
                val usingKey2 = key2.isNotBlank()
                val activeKey = if (usingKey2) key2 else keys.get(Provider.GEMINI, 1)
                GeminiBrain(
                    apiKey = activeKey,
                    model = s.geminiModel,
                    tools = actions,
                    secondaryApiKey = "",
                    keyLabel = Models.geminiKeyLabel(activeKey, isKey2Paid = usingKey2, lang = s.lang),
                    thinkingLevel = Models.effectiveThinkingLevel(Provider.GEMINI, s.geminiModel, s.thinkingLevel),
                )
            }
            Provider.OPENROUTER -> OpenAiCompatBrain(
                provider = Provider.OPENROUTER,
                apiKey = keys.get(Provider.OPENROUTER, 1),
                model = s.openRouterModel,
                tools = actions,
                thinkingLevel = Models.effectiveThinkingLevel(Provider.OPENROUTER, s.openRouterModel, s.thinkingLevel),
            )
            else -> ClaudeBrain(
                apiKey = keys.get(Provider.CLAUDE, 1),
                model = s.claudeModel,
                tools = actions,
                thinkingLevel = Models.effectiveThinkingLevel(Provider.CLAUDE, s.claudeModel, s.thinkingLevel),
            )
        }
    }

    private fun addNote(text: String) {
        _uiState.update { it.copy(turns = it.turns + Turn(role = "note", text = text)) }
    }

    private fun persistCurrentChat() {
        val state = _uiState.value
        val turns = state.turns
        val firstUser = turns.firstOrNull { it.role == "user" } ?: return
        val rawTitle = firstUser.text.ifBlank {
            firstUser.attachments.firstOrNull()?.name ?: state.lang.t("Attachment", "Liite")
        }
        chatUpdated = System.currentTimeMillis()
        chatStore.save(
            Chat(
                id = chatId,
                title = ChatStore.title(rawTitle),
                updated = chatUpdated,
                turns = turns,
                providerId = state.settings.provider.id,
                modelId = state.settings.model,
            )
        )
        prefs.lastChatId = chatId
        refreshChats()
    }

    private fun persistAssistSavedChat() {
        val savedId = assistSavedChatId ?: return
        val firstUser = assistTurns.firstOrNull { it.role == "user" } ?: return
        val state = _uiState.value
        val rawTitle = firstUser.text.ifBlank {
            firstUser.attachments.firstOrNull()?.name ?: state.lang.t("Attachment", "Liite")
        }
        val now = System.currentTimeMillis()
        val title = ChatStore.title(rawTitle)
        chatStore.save(
            Chat(
                id = savedId,
                title = title,
                updated = now,
                turns = assistTurns,
                providerId = state.settings.provider.id,
                modelId = state.settings.model,
            )
        )
        prefs.assistChatId = savedId
        if (chatId == savedId) {
            chatUpdated = now
            _uiState.update { it.copy(turns = assistTurns, assistChatTitle = title) }
        } else {
            _uiState.update { it.copy(assistChatTitle = title) }
        }
        refreshChats()
    }

    private fun prewarmLocalIfLikelyNeeded(candidateText: String) {
        val s = _uiState.value.settings
        if (!s.localAiEnabled) return
        val chosenLocalId = if (localLlm.hasModelFile(s.localModel)) {
            s.localModel
        } else {
            localLlm.firstAvailableModelId()
        } ?: return

        val fast = FastCommands.parse(candidateText)
        val smartEnabled = s.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID
        val willUseLocal = when {
            fast is Fast.Tool && fast.name == "read_screen" -> smartEnabled
            fast != null -> false
            s.provider == Provider.LOCAL -> true
            s.provider == Provider.ORBI_TOOLS && s.orbiToolsModel == Models.ORBI_TOOLS_SMART_ID -> true
            else -> false
        }
        if (willUseLocal) {
            localLlm.prewarm(chosenLocalId, s.localUseGpu, s.localAutoUnloadMinutes, s.lang)
        }
    }

    private fun joinText(a: String, b: String): String =
        listOf(a, b.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    private companion object {
        val SEND_WORDS = setOf("send", "ok", "okay", "yes", "go", "submit", "lähetä", "joo", "kyllä", "okei")
        val CANCEL_WORDS = setOf("cancel", "clear", "no", "stop", "never mind", "nevermind", "peru", "peruuta", "ei", "tyhjennä")
    }
}
