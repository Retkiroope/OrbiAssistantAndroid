package com.example.orbi

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.lifecycle.AndroidViewModel
import com.example.orbi.core.Chat
import com.example.orbi.core.Provider
import com.example.orbi.data.Settings
import com.example.orbi.platform.OrbiFloatingOverlay
import kotlinx.coroutines.flow.StateFlow

class OrbiViewModel(private val app: Application) : AndroidViewModel(app), OrbiController {
    val engine: OrbiEngine = (app as OrbiApplication).engine
    override val uiState: StateFlow<OrbiUiState> = engine.uiState

    fun setAppInForeground(foreground: Boolean) = engine.setAppInForeground(foreground)
    override fun refreshPlatformStatus() = engine.refreshPlatformStatus()
    override fun updateSettings(settings: Settings) = engine.updateSettings(settings)
    override fun saveKey(provider: Provider, value: String, index: Int) = engine.saveKey(provider, value, index)
    override fun saveVertexServiceAccountJson(rawJson: String) = engine.saveVertexServiceAccountJson(rawJson)
    fun importVertexServiceAccountUri(uri: Uri) = engine.importVertexServiceAccountUri(uri)
    override fun importVertexServiceAccountRef(ref: String) {
        runCatching { engine.importVertexServiceAccountUri(Uri.parse(ref)) }
    }
    override fun testVertexCredentials() = engine.testVertexCredentials()
    override fun resetMonthlyCreditCounter() = engine.resetMonthlyCreditCounter()
    override fun testGeminiKeyAndFetchModels(index: Int) = engine.testGeminiKeyAndFetchModels(index)
    override fun fetchLiveProviderModels(provider: Provider) = engine.fetchLiveProviderModels(provider)
    override fun setFreeOnly(freeOnly: Boolean) = engine.setFreeOnly(freeOnly)
    override fun pickModel(provider: Provider, modelId: String) = engine.pickModel(provider, modelId)
    override fun setLocalAiEnabled(enabled: Boolean) = engine.setLocalAiEnabled(enabled)
    override fun downloadLocalModel(modelId: String) = engine.downloadLocalModel(modelId)
    override fun cancelLocalDownload() = engine.cancelLocalDownload()
    fun importLocalModelUri(uri: Uri) = engine.importLocalModelUri(uri)
    override fun importLocalModelRef(ref: String) {
        runCatching { engine.importLocalModelUri(Uri.parse(ref)) }
    }
    override fun deleteLocalModel(modelId: String) = engine.deleteLocalModel(modelId)
    override fun unloadLocalModel() = engine.unloadLocalModel()
    override fun toggleLang() = engine.toggleLang()
    override fun toggleVoice() = engine.toggleVoice()
    override fun testVoice() = engine.testVoice()
    override fun speakTurn(text: String) = engine.speakTurn(text)
    override fun addManualNote(fact: String) = engine.addManualNote(fact)
    override fun removeNote(index: Int) = engine.removeNote(index)
    override fun addSpeechRule(heard: String, replacement: String): Boolean = engine.addSpeechRule(heard, replacement)
    override fun removeSpeechRule(heard: String) = engine.removeSpeechRule(heard)
    override fun saveCustomCommand(trigger: String, sentence: String, existingId: String?): Boolean =
        engine.saveCustomCommand(trigger, sentence, existingId)
    override fun removeCustomCommand(id: String) = engine.removeCustomCommand(id)
    override fun clearLearnedBanner() = engine.clearLearnedBanner()
    override fun updateDraft(text: String) = engine.updateDraft(text)
    fun addAttachments(uris: List<Uri>) = engine.addAttachmentsFromUris(uris)
    override fun addAttachmentRefs(refs: List<String>) {
        val uris = refs.mapNotNull { raw -> runCatching { Uri.parse(raw) }.getOrNull() }
        if (uris.isNotEmpty()) engine.addAttachmentsFromUris(uris)
    }
    override fun removePendingAttachment(id: String) = engine.removePendingAttachment(id)
    override fun replaceDraftWord(index: Int, replacement: String) = engine.replaceDraftWord(index, replacement)
    override fun undoAutoFixedWord(index: Int) = engine.undoAutoFixedWord(index)
    override fun cancelDraft() = engine.cancelDraft()
    override fun stopConfirmListening() = engine.stopConfirmListening()
    override fun cancelTimer(id: String) = engine.cancelTimer(id)
    override fun removeQueuedPrompt(id: String) = engine.removeQueuedPrompt(id)
    override fun newChat() = engine.newChat()
    override fun refreshChats() = engine.refreshChats()
    override fun openChat(chat: Chat) = engine.openChat(chat)
    override fun deleteChat(chat: Chat) = engine.deleteChat(chat)
    override fun sendDraft() = engine.sendDraft()
    override fun send(raw: String, spoken: Boolean) = engine.send(raw, spoken)
    override fun askAiInstead(prompt: String) = engine.askAiInstead(prompt)
    override fun stop() = engine.stop()
    override fun talkStart() = engine.talkStart()
    override fun talkEnd() = engine.talkEnd()

    override fun openAccessibilitySettings() {
        runCatching {
            app.startActivity(
                Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    override fun testOrRequestOverlay() {
        if (uiState.value.overlayGranted) {
            engine.setAssistMode(true)
            OrbiFloatingOverlay.show(app, engine)
        } else {
            runCatching {
                app.startActivity(
                    Intent(
                        AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${app.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    // Windows PC Remote Control (api: 2)
    override fun pcClearFeedback() = engine.pcClearFeedback()
    override fun pcPing(baseUrl: String) = engine.pcPing(baseUrl)
    override fun pcPairAndConnect(baseUrl: String, pin: String, onConnected: () -> Unit) =
        engine.pcPairAndConnect(baseUrl, pin, onConnected)
    override fun pcReconnectSaved(onConnected: () -> Unit) = engine.pcReconnectSaved(onConnected)
    override fun pcDisconnect() = engine.pcDisconnect()
    override fun pcSendMessage(text: String) = engine.pcSendMessage(text)
    override fun pcStop() = engine.pcStop()
    override fun pcNewChat() = engine.pcNewChat()
    override fun pcSetMode(mode: String) = engine.pcSetMode(mode)
    override fun pcSetModel(mode: String, model: String) = engine.pcSetModel(mode, model)
    override fun pcToggleLanguage() = engine.pcToggleLanguage()
    override fun pcToggleMute() = engine.pcToggleMute()
    override fun pcSpeak(text: String) = engine.pcSpeak(text)
    override fun pcRefreshSavedChats() = engine.pcRefreshSavedChats()
    override fun pcOpenSavedChat(id: String) = engine.pcOpenSavedChat(id)
    override fun pcDeleteSavedChat(id: String) = engine.pcDeleteSavedChat(id)
    override fun pcRemoveQueueItem(index: Int) = engine.pcRemoveQueueItem(index)
    override fun pcCancelTimer(label: String) = engine.pcCancelTimer(label)
    override fun pcRespondConfirm(id: String, allow: Boolean) = engine.pcRespondConfirm(id, allow)
}
