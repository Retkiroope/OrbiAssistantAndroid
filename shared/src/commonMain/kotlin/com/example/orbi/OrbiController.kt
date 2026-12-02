package com.example.orbi

import com.example.orbi.core.Chat
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import kotlinx.coroutines.flow.StateFlow

interface OrbiController {
    val uiState: StateFlow<OrbiUiState>

    fun refreshPlatformStatus()
    fun updateSettings(settings: Settings)
    fun saveKey(provider: Provider, value: String, index: Int = 1)
    fun resetMonthlyCreditCounter()
    fun testGeminiKeyAndFetchModels(index: Int = 0)
    fun fetchLiveProviderModels(provider: Provider)
    fun setFreeOnly(freeOnly: Boolean)
    fun setThinkingLevel(level: String)
    fun pickModel(provider: Provider, modelId: String)

    fun setLocalAiEnabled(enabled: Boolean)
    fun downloadLocalModel(modelId: String)
    fun cancelLocalDownload()
    fun importLocalModelRef(ref: String)
    fun deleteLocalModel(modelId: String)
    fun unloadLocalModel()

    fun toggleLang()
    fun toggleVoice()
    fun testVoice()
    fun speakTurn(text: String)

    fun addManualNote(fact: String)
    fun removeNote(index: Int)
    fun addSpeechRule(heard: String, replacement: String): Boolean
    fun removeSpeechRule(heard: String)
    fun saveCustomCommand(trigger: String, sentence: String, existingId: String? = null): Boolean
    fun removeCustomCommand(id: String)
    fun clearLearnedBanner()

    fun updateDraft(text: String)
    fun addAttachmentRefs(refs: List<String>)
    fun removePendingAttachment(id: String)
    fun replaceDraftWord(index: Int, replacement: String)
    fun undoAutoFixedWord(index: Int)
    fun cancelDraft()
    fun stopConfirmListening()
    fun cancelTimer(id: String)
    fun removeQueuedPrompt(id: String)

    fun newChat()
    fun refreshChats()
    fun openChat(chat: Chat)
    fun deleteChat(chat: Chat)
    fun sendDraft()
    fun send(raw: String, spoken: Boolean = false)
    fun askAiInstead(prompt: String)
    fun stop()
    fun talkStart()
    fun talkEnd()

    // Android-specific permission/overlay actions (safe no-ops on Desktop)
    fun openAccessibilitySettings() {}
    fun testOrRequestOverlay() {}

    // Windows PC Remote Client (api: 2)
    fun pcClearFeedback()
    fun pcPing(baseUrl: String)
    fun pcPairAndConnect(baseUrl: String, pin: String, onConnected: () -> Unit = {})
    fun pcReconnectSaved(onConnected: () -> Unit = {})
    fun pcDisconnect()
    fun pcSendMessage(text: String)
    fun pcStop()
    fun pcNewChat()
    fun pcSetMode(mode: String)
    fun pcSetModel(mode: String, model: String)
    fun pcToggleLanguage()
    fun pcToggleMute()
    fun pcSpeak(text: String)
    fun pcRefreshSavedChats()
    fun pcOpenSavedChat(id: String)
    fun pcDeleteSavedChat(id: String)
    fun pcRemoveQueueItem(index: Int)
    fun pcCancelTimer(label: String)
    fun pcRespondConfirm(id: String, allow: Boolean)

    // Windows Desktop Host & Phone Remote Server actions (safe no-ops on Android)
    fun desktopToggleAlwaysOnTop() {}
    fun desktopSelectHostMode(mode: String) {}
    fun desktopSelectHostModel(mode: String, modelId: String) {}
    fun desktopRespondConfirm(id: String, allow: Boolean, addTrusted: Boolean = false) {}
    fun desktopSetHostSetting(key: String, value: Any) {}
    fun desktopSaveWindowsKey(mode: String, value: String) {}
    fun desktopCheckWindowsKey(mode: String) {}
    fun desktopCaptureTalkKey() {}
    fun desktopAddTrustedFolder(path: String) {}
    fun desktopRemoveTrustedFolder(path: String) {}
    fun desktopStartRemoteServer(port: Int? = null) {}
    fun desktopStopRemoteServer() {}
    fun desktopReconnectBridge() {}
    fun activateLicense(key: String) {}
    fun refreshLicense() {}
    fun desktopRegenerateRemotePin() {}
    fun desktopDisconnectAllRemoteClients() {}
    fun desktopRefreshUsage() {}
    fun desktopSavePopupChat() {}
    fun desktopDiscardPopupChat() {}
    fun desktopOpenCompactPopup() {}
    fun desktopOpenExternalUrl(url: String) {}
    fun desktopSaveQuickItems(items: List<DesktopQuickItem>) {}
    fun desktopRefreshLocalAi() {}
    fun desktopInstallLocalAi(model: String) {}
    fun desktopCancelLocalAi() {}
    fun desktopDeleteLocalAi(model: String) {}
    fun desktopRefreshHome() {}
    fun desktopControlHome(action: String, target: String = "all", brightness: Int? = null) {}
    fun desktopDiscoverHomeGateway() {}
    fun desktopPairHomeGateway(ip: String, code: String) {}
    fun desktopAddCustomApp(name: String, target: String) {}
    fun desktopRemoveCustomApp(name: String) {}
    fun desktopRefreshLiveWatch(probe: Boolean = true) {}
    fun desktopStartLiveWatch(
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
    ) {}
    fun desktopStopLiveWatch() {}
    fun desktopUpdateLiveWatch(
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
    ) {}
    fun desktopTestLiveWatch(
        objective: String,
        referencePath: String,
        backend: String,
        geminiModel: String,
        ollamaModel: String,
        monitor: String,
        minConfidence: Int,
    ) {}
    fun desktopDismissLiveWatchAlert() {}
}
