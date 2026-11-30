package com.example.orbi

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.orbi.core.Chat
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import kotlinx.coroutines.flow.StateFlow

class OrbiViewModel(app: Application) : AndroidViewModel(app) {
    val engine: OrbiEngine = (app as OrbiApplication).engine
    val uiState: StateFlow<OrbiUiState> = engine.uiState

    fun setAppInForeground(foreground: Boolean) = engine.setAppInForeground(foreground)
    fun refreshPlatformStatus() = engine.refreshPlatformStatus()
    fun updateSettings(settings: Settings) = engine.updateSettings(settings)
    fun saveKey(provider: Provider, value: String, index: Int = 1) = engine.saveKey(provider, value, index)
    fun saveVertexServiceAccountJson(rawJson: String) = engine.saveVertexServiceAccountJson(rawJson)
    fun importVertexServiceAccountUri(uri: Uri) = engine.importVertexServiceAccountUri(uri)
    fun testVertexCredentials() = engine.testVertexCredentials()
    fun resetMonthlyCreditCounter() = engine.resetMonthlyCreditCounter()
    fun testGeminiKeyAndFetchModels(index: Int = 0) = engine.testGeminiKeyAndFetchModels(index)
    fun fetchLiveProviderModels(provider: Provider) = engine.fetchLiveProviderModels(provider)
    fun setFreeOnly(freeOnly: Boolean) = engine.setFreeOnly(freeOnly)
    fun pickModel(provider: Provider, modelId: String) = engine.pickModel(provider, modelId)
    fun setLocalAiEnabled(enabled: Boolean) = engine.setLocalAiEnabled(enabled)
    fun downloadLocalModel(modelId: String) = engine.downloadLocalModel(modelId)
    fun cancelLocalDownload() = engine.cancelLocalDownload()
    fun importLocalModelUri(uri: Uri) = engine.importLocalModelUri(uri)
    fun deleteLocalModel(modelId: String) = engine.deleteLocalModel(modelId)
    fun unloadLocalModel() = engine.unloadLocalModel()
    fun toggleLang() = engine.toggleLang()
    fun toggleVoice() = engine.toggleVoice()
    fun testVoice() = engine.testVoice()
    fun speakTurn(text: String) = engine.speakTurn(text)
    fun addManualNote(fact: String) = engine.addManualNote(fact)
    fun removeNote(index: Int) = engine.removeNote(index)
    fun addSpeechRule(heard: String, replacement: String): Boolean = engine.addSpeechRule(heard, replacement)
    fun removeSpeechRule(heard: String) = engine.removeSpeechRule(heard)
    fun saveCustomCommand(trigger: String, sentence: String, existingId: String? = null): Boolean =
        engine.saveCustomCommand(trigger, sentence, existingId)
    fun removeCustomCommand(id: String) = engine.removeCustomCommand(id)
    fun clearLearnedBanner() = engine.clearLearnedBanner()
    fun updateDraft(text: String) = engine.updateDraft(text)
    fun addAttachments(uris: List<Uri>) = engine.addAttachmentsFromUris(uris)
    fun removePendingAttachment(id: String) = engine.removePendingAttachment(id)
    fun replaceDraftWord(index: Int, replacement: String) = engine.replaceDraftWord(index, replacement)
    fun undoAutoFixedWord(index: Int) = engine.undoAutoFixedWord(index)
    fun cancelDraft() = engine.cancelDraft()
    fun stopConfirmListening() = engine.stopConfirmListening()
    fun cancelTimer(id: String) = engine.cancelTimer(id)
    fun removeQueuedPrompt(id: String) = engine.removeQueuedPrompt(id)
    fun newChat() = engine.newChat()
    fun refreshChats() = engine.refreshChats()
    fun openChat(chat: Chat) = engine.openChat(chat)
    fun deleteChat(chat: Chat) = engine.deleteChat(chat)
    fun sendDraft() = engine.sendDraft()
    fun send(raw: String, spoken: Boolean = false) = engine.send(raw, spoken)
    fun askAiInstead(prompt: String) = engine.askAiInstead(prompt)
    fun stop() = engine.stop()
    fun talkStart() = engine.talkStart()
    fun talkEnd() = engine.talkEnd()

    // Windows PC Remote Control (api: 2)
    fun pcClearFeedback() = engine.pcClearFeedback()
    fun pcPing(baseUrl: String) = engine.pcPing(baseUrl)
    fun pcPairAndConnect(baseUrl: String, pin: String, onConnected: () -> Unit = {}) =
        engine.pcPairAndConnect(baseUrl, pin, onConnected)
    fun pcReconnectSaved(onConnected: () -> Unit = {}) = engine.pcReconnectSaved(onConnected)
    fun pcDisconnect() = engine.pcDisconnect()
    fun pcSendMessage(text: String) = engine.pcSendMessage(text)
    fun pcStop() = engine.pcStop()
    fun pcNewChat() = engine.pcNewChat()
    fun pcSetMode(mode: String) = engine.pcSetMode(mode)
    fun pcSetModel(mode: String, model: String) = engine.pcSetModel(mode, model)
    fun pcToggleLanguage() = engine.pcToggleLanguage()
    fun pcToggleMute() = engine.pcToggleMute()
    fun pcSpeak(text: String) = engine.pcSpeak(text)
    fun pcRefreshSavedChats() = engine.pcRefreshSavedChats()
    fun pcOpenSavedChat(id: String) = engine.pcOpenSavedChat(id)
    fun pcDeleteSavedChat(id: String) = engine.pcDeleteSavedChat(id)
    fun pcRemoveQueueItem(index: Int) = engine.pcRemoveQueueItem(index)
    fun pcCancelTimer(label: String) = engine.pcCancelTimer(label)
    fun pcRespondConfirm(id: String, allow: Boolean) = engine.pcRespondConfirm(id, allow)
}
