package com.example.orbi

import android.app.Application
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.orbi.core.Ask
import com.example.orbi.core.Brain
import com.example.orbi.core.Chat
import com.example.orbi.core.ChatStore
import com.example.orbi.core.ClaudeBrain
import com.example.orbi.core.CommandUsage
import com.example.orbi.core.CommandUsageStore
import com.example.orbi.core.CustomCommand
import com.example.orbi.core.CustomCommandStore
import com.example.orbi.core.Fast
import com.example.orbi.core.FastCommands
import com.example.orbi.core.GeminiBrain
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.NoteStore
import com.example.orbi.core.OpenAiCompatBrain
import com.example.orbi.core.PhoneTools
import com.example.orbi.core.PromptAttachment
import com.example.orbi.core.Provider
import com.example.orbi.core.QuickCommand
import com.example.orbi.core.SpeechLearner
import com.example.orbi.core.Turn
import com.example.orbi.core.VoiceText
import com.example.orbi.core.WordToken
import com.example.orbi.data.Prefs
import com.example.orbi.data.SecureKeys
import com.example.orbi.data.Settings
import com.example.orbi.platform.AttachmentProcessor
import com.example.orbi.platform.OrbiAccessibilityService
import com.example.orbi.platform.OrbiFloatingOverlay
import com.example.orbi.platform.OrbiForegroundService
import com.example.orbi.platform.OrbiNotification
import com.example.orbi.platform.PhoneActions
import com.example.orbi.platform.VoiceListener
import com.example.orbi.platform.VoiceSpeaker
import kotlinx.coroutines.CancellationException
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

enum class OrbState { READY, LISTENING, THINKING, SPEAKING }

data class ActiveTimer(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val isDelayedAction: Boolean = false,
)

data class QueuedPrompt(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val spoken: Boolean = false,
    val attachments: List<PromptAttachment> = emptyList(),
)

data class LiveStep(
    val label: String,
    val startedAtMs: Long = System.currentTimeMillis(),
)

data class OrbiUiState(
    val settings: Settings = Settings(),
    val turns: List<Turn> = emptyList(),
    val draft: String = "",
    val draftFromSpeech: Boolean = false,
    val draftTokens: List<WordToken> = emptyList(),
    val pendingAttachments: List<PromptAttachment> = emptyList(),
    val confirmListening: Boolean = false,
    val status: String = "",
    val liveSteps: List<LiveStep> = emptyList(),
    val activeTimers: List<ActiveTimer> = emptyList(),
    val queuedPrompts: List<QueuedPrompt> = emptyList(),
    val orb: OrbState = OrbState.READY,
    val rmsLevel: Float = 0f,
    val savedChats: List<Chat> = emptyList(),
    val notes: List<String> = emptyList(),
    val learnedCorrections: Map<String, String> = emptyMap(),
    val customCommands: List<CustomCommand> = emptyList(),
    val rankedQuickCommands: List<QuickCommand> = emptyList(),
    val lastLearnedBanner: String? = null,
    val isAssistMode: Boolean = false,
    val currentAssistAnswer: String? = null,
    val assistChatSaved: Boolean = false,
    val assistChatTitle: String? = null,
    val assistHasTurns: Boolean = false,
    val sessionRequests: Int = 0,
    val sessionTokens: Int = 0,
    val hasGeminiKey1: Boolean = false,
    val hasGeminiKey2: Boolean = false,
    val hasOpenRouterKey: Boolean = false,
    val hasClaudeKey: Boolean = false,
    val geminiKey1Preview: String? = null,
    val geminiKey2Preview: String? = null,
    val openRouterKeyPreview: String? = null,
    val claudeKeyPreview: String? = null,
    val keyTestBusy: Boolean = false,
    val keyTestMessage: String? = null,
    val keyTestOk: Boolean? = null,
    val discoveredGeminiModels: List<String> = emptyList(),
    val discoveredOpenRouterFreeModels: List<String> = emptyList(),
    val providerModelsBusy: Boolean = false,
    val providerModelsMessage: String? = null,
    val providerModelsOk: Boolean? = null,
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
) {
    val lang: Lang get() = settings.lang
    val isBusy: Boolean get() = orb == OrbState.THINKING
    val hasActiveProviderKey: Boolean
        get() = when (settings.provider) {
            Provider.ORBI_TOOLS -> true
            Provider.GEMINI -> if (settings.freeOnly) hasGeminiKey1 else (hasGeminiKey2 || hasGeminiKey1)
            Provider.OPENROUTER -> hasOpenRouterKey
            Provider.CLAUDE -> hasClaudeKey
        }
}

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
    private val actions = PhoneActions(app, noteStore).apply {
        onAppSwitched = {
            scope.launch {
                OrbiFloatingOverlay.dismiss(app)
                setAssistMode(false)
            }
        }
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
            accessibilityEnabled = OrbiAccessibilityService.isEnabled,
            overlayGranted = OrbiFloatingOverlay.canDraw(app),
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
    private var stoppedManually: Boolean = false
    private var isAppInForeground: Boolean = false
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
    }

    fun setAppInForeground(foreground: Boolean) {
        isAppInForeground = foreground
        if (foreground) refreshPlatformStatus()
    }

    fun refreshPlatformStatus() {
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
        val chat = Chat(id = id, title = title, updated = now, turns = assistTurns)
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
        prefs.save(newSettings)
        _uiState.update { it.copy(settings = newSettings) }
        refreshRankedCommands(newSettings.lang)
        if (!newSettings.handsFreeConfirm) stopConfirmListening()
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

    fun fetchLiveProviderModels(provider: Provider) {
        if (provider == Provider.GEMINI) {
            testGeminiKeyAndFetchModels()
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
            Provider.ORBI_TOOLS -> current.copy(provider = Provider.ORBI_TOOLS)
            Provider.GEMINI -> current.copy(provider = Provider.GEMINI, geminiModel = modelId.trim())
            Provider.OPENROUTER -> current.copy(provider = Provider.OPENROUTER, openRouterModel = modelId.trim())
            Provider.CLAUDE -> current.copy(provider = Provider.CLAUDE, claudeModel = modelId.trim())
        }
        updateSettings(updated)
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
        stopConfirmListening()
        activeJob?.cancel()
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
        stopConfirmListening()
        activeJob?.cancel()
        speaker.stop()
        chatId = chat.id
        chatUpdated = chat.updated
        prefs.lastChatId = chat.id
        _uiState.update {
            it.copy(
                turns = chat.turns,
                status = "",
                liveSteps = emptyList(),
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

    fun send(raw: String, spoken: Boolean, attachments: List<PromptAttachment> = emptyList()) {
        val text = raw.trim()
        val snapshot = _uiState.value
        if (text.isEmpty() && attachments.isEmpty()) return

        val inAssist = snapshot.isAssistMode
        val matchedCustom = if (attachments.isEmpty()) customCommandStore.match(text) else null
        val effectiveText = matchedCustom?.sentence ?: text
        val fast = if (attachments.isEmpty()) FastCommands.parse(effectiveText) else null
        if (fast == Fast.NewChat) {
            if (inAssist) detachAssistChat() else newChat()
            return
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
                    currentAssistAnswer = null,
                    assistHasTurns = true,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    turns = it.turns + userTurn,
                    status = initialStep,
                    liveSteps = listOf(LiveStep(initialStep)),
                    currentAssistAnswer = null,
                )
            }
        }
        updateOrb(OrbState.THINKING)

        activeJob = scope.launch {
            val recordedSteps = mutableListOf<String>()
            fun pushStep(label: String) {
                if (recordedSteps.lastOrNull() != label) recordedSteps.add(label)
                _uiState.update { st ->
                    val nextList = if (st.liveSteps.lastOrNull()?.label == label) st.liveSteps
                    else st.liveSteps + LiveStep(label)
                    st.copy(status = label, liveSteps = nextList)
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
                        deliverAnswer(msg, "OrbiTools", spoken, thinking = null, steps = emptyList(), inAssist = inAssist)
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
                        deliverAnswer(msg, "OrbiTools", spoken, thinking = null, steps = listOf(msg), inAssist = inAssist)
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
                        var everOpenedApp = false
                        var openedPkg: String? = null
                        var lastStepName = ""
                        actions.deferAppSwitchCallback = true
                        try {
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
                                    stepTool.name in setOf("media_control", "tap_screen", "scroll_screen", "read_screen")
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
                                    everOpenedApp = true
                                    openedPkg = if (stepTool.name == "open_app") actions.lastOpenedPackage else null
                                }
                                lastStepName = stepTool.name
                            }
                        } finally {
                            actions.deferAppSwitchCallback = false
                        }
                        if (everOpenedApp) {
                            actions.onAppSwitched?.invoke()
                        }
                        _uiState.update { it.copy(notes = noteStore.all()) }
                        deliverAnswer(
                            reply = results.joinToString("\n"),
                            modelLabel = "OrbiTools",
                            spoken = spoken,
                            thinking = null,
                            steps = recordedSteps.toList(),
                            inAssist = inAssist,
                        )
                    }

                    is Fast.Tool -> {
                        val stepLabel = PhoneTools.step(fast.name, lang)
                        pushStep(stepLabel)
                        val argsJson = JSONObject().apply {
                            fast.args.forEach { (k, v) -> put(k, v) }
                        }
                        val result = withContext(Dispatchers.IO) { actions.run(fast.name, argsJson) }
                        _uiState.update { it.copy(notes = noteStore.all()) }
                        deliverAnswer(
                            reply = result,
                            modelLabel = "OrbiTools",
                            spoken = spoken,
                            thinking = null,
                            steps = recordedSteps.toList(),
                            inAssist = inAssist,
                        )
                    }

                    else -> if (_uiState.value.settings.provider == Provider.ORBI_TOOLS) {
                        val hint = if (attachments.isNotEmpty()) {
                            lang.t(
                                "OrbiTools runs local phone commands only and cannot inspect photos or files. Switch to Gemini, OpenRouter, or Claude in the model picker.",
                                "OrbiTools käyttää vain paikallisia työkaluja eikä voi tutkia kuvia tai tiedostoja. Vaihda Gemini-, OpenRouter- tai Claude-malliin mallivalikosta.",
                            )
                        } else {
                            lang.t(
                                "OrbiTools runs local phone commands only (no AI quota).\nTry: \"volume 30 and pause music\", \"mute in 10 minutes\", \"100 km to miles\", \"20% off 85\", \"flashlight on\", \"clipboard\", \"open wifi settings\", \"flip a coin\", \"roll d20\", \"timer 5 minutes\", \"alarm 07:30\", \"battery\", \"remember ...\", or \"open Spotify\".",
                                "OrbiTools käyttää vain paikallisia työkaluja (ei AI-kiintiötä).\nKokeile: \"äänenvoimakkuus 30 ja tauko\", \"mykistä 10 minuutin päästä\", \"100 km maileiksi\", \"20% alennusta 85\", \"taskulamppu päälle\", \"leikepöytä\", \"avaa wifi asetukset\", \"heitä kolikkoa\", \"heitä noppaa\", \"ajastin 5 min\", \"herätys 07:30\", \"akku\" tai \"avaa Spotify\".",
                            )
                        }
                        deliverAnswer(hint, "OrbiTools", spoken, thinking = null, steps = emptyList(), inAssist = inAssist)
                    } else {
                        val brain = buildBrain()
                        val s = _uiState.value.settings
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
                                        scope.launch { pushStep(stepText) }
                                    },
                                )
                            )
                        }
                        val estTokens = (history.sumOf { it.text.length } + effectiveText.length + reply.text.length) / 4
                        _uiState.update {
                            it.copy(
                                sessionRequests = it.sessionRequests + 1,
                                sessionTokens = it.sessionTokens + estTokens,
                                notes = noteStore.all(),
                            )
                        }
                        deliverAnswer(
                            reply = reply.text,
                            modelLabel = Models.badgeLabel(reply.model),
                            spoken = spoken,
                            thinking = reply.thinking,
                            steps = recordedSteps.toList(),
                            inAssist = inAssist,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errText = e.message ?: e.toString()
                if (!inAssist) addNote(errText)
                _uiState.update { it.copy(currentAssistAnswer = errText) }
                updateOrb(OrbState.READY)
            } finally {
                _uiState.update { it.copy(status = "", liveSteps = emptyList()) }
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

    fun stop() {
        stoppedManually = true
        stopConfirmListening()
        silenceHandler.removeCallbacks(silenceRunnable)
        activeJob?.cancel()
        speaker.stop()
        listener.cancel()
        _uiState.update {
            it.copy(
                status = "",
                liveSteps = emptyList(),
                queuedPrompts = emptyList(),
                rmsLevel = 0f,
            )
        }
        updateOrb(OrbState.READY)
    }

    // ---- Voice Capture & Hands-Free Review Confirmation ----

    fun talkStart() {
        val snapshot = _uiState.value
        stopConfirmListening()
        if (!listener.available) {
            addNote(
                snapshot.lang.t(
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
                currentAssistAnswer = if (it.isAssistMode) null else it.currentAssistAnswer,
                status = it.lang.t("Listening…", "Kuunnellaan…"),
                lastLearnedBanner = null,
                draftTokens = emptyList(),
            )
        }
        updateOrb(OrbState.LISTENING)
        listener.start(snapshot.lang, fastSilence = snapshot.isAssistMode)
    }

    override fun onReady() {
        if (isConfirmMode) return
        if (_uiState.value.isAssistMode && _uiState.value.orb == OrbState.LISTENING) {
            silenceHandler.removeCallbacks(silenceRunnable)
            silenceHandler.postDelayed(silenceRunnable, 4500L)
        }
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
            _uiState.update { it.copy(draft = draftBase) }
            return
        }

        val analysis = speechLearner.analyzeCandidates(candidates)
        val combinedRaw = joinText(draftBase, analysis.rawPrimary)
        val combinedCorrected = joinText(draftBase, analysis.correctedText)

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
    ) {
        val s = _uiState.value.settings
        val split = VoiceText.split(reply)
        val combinedThinking = listOfNotNull(
            thinking?.takeIf { it.isNotBlank() },
            split.inlineThinking?.takeIf { it.isNotBlank() },
        ).joinToString("\n\n").ifBlank { null }

        val textToShow = split.shown.ifBlank { s.lang.t("(no answer)", "(ei vastausta)") }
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
                    currentAssistAnswer = if (it.isAssistMode) textToShow else null,
                    assistHasTurns = assistTurns.any { t -> t.role == "user" },
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    turns = it.turns + assistantTurn,
                    currentAssistAnswer = textToShow,
                )
            }
        }
        updateOrb(OrbState.READY)

        if (!isAppInForeground && !_uiState.value.isAssistMode && !inAssist) {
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

    private fun buildBrain(): Brain {
        val s = _uiState.value.settings
        return when (s.provider) {
            Provider.GEMINI -> GeminiBrain(
                apiKey = activeGeminiKey(s),
                model = s.geminiModel,
                tools = actions,
                secondaryApiKey = "",
            )
            Provider.OPENROUTER -> OpenAiCompatBrain(
                provider = Provider.OPENROUTER,
                apiKey = keys.get(Provider.OPENROUTER, 1),
                model = s.openRouterModel,
                tools = actions,
            )
            else -> ClaudeBrain(
                apiKey = keys.get(Provider.CLAUDE, 1),
                model = s.claudeModel,
                tools = actions,
            )
        }
    }

    private fun addNote(text: String) {
        _uiState.update { it.copy(turns = it.turns + Turn(role = "note", text = text)) }
    }

    private fun persistCurrentChat() {
        val turns = _uiState.value.turns
        val firstUser = turns.firstOrNull { it.role == "user" } ?: return
        val rawTitle = firstUser.text.ifBlank {
            firstUser.attachments.firstOrNull()?.name ?: _uiState.value.lang.t("Attachment", "Liite")
        }
        chatUpdated = System.currentTimeMillis()
        chatStore.save(Chat(chatId, ChatStore.title(rawTitle), chatUpdated, turns))
        prefs.lastChatId = chatId
        refreshChats()
    }

    private fun persistAssistSavedChat() {
        val savedId = assistSavedChatId ?: return
        val firstUser = assistTurns.firstOrNull { it.role == "user" } ?: return
        val rawTitle = firstUser.text.ifBlank {
            firstUser.attachments.firstOrNull()?.name ?: _uiState.value.lang.t("Attachment", "Liite")
        }
        val now = System.currentTimeMillis()
        val title = ChatStore.title(rawTitle)
        chatStore.save(Chat(savedId, title, now, assistTurns))
        prefs.assistChatId = savedId
        if (chatId == savedId) {
            chatUpdated = now
            _uiState.update { it.copy(turns = assistTurns, assistChatTitle = title) }
        } else {
            _uiState.update { it.copy(assistChatTitle = title) }
        }
        refreshChats()
    }

    private fun joinText(a: String, b: String): String =
        listOf(a, b.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    private companion object {
        val SEND_WORDS = setOf("send", "ok", "okay", "yes", "go", "submit", "lähetä", "joo", "kyllä", "okei")
        val CANCEL_WORDS = setOf("cancel", "clear", "no", "stop", "never mind", "nevermind", "peru", "peruuta", "ei", "tyhjennä")
    }
}
