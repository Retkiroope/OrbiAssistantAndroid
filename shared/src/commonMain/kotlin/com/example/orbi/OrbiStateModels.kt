package com.example.orbi

import com.example.orbi.core.Chat
import com.example.orbi.core.CustomCommand
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.MonthlyCreditSnapshot
import com.example.orbi.core.PromptAttachment
import com.example.orbi.core.Provider
import com.example.orbi.core.QuickCommand
import com.example.orbi.core.Turn
import com.example.orbi.core.WordToken
import com.example.orbi.data.Settings
import com.example.orbi.platform.LocalLlmState
import com.example.orbi.remote.PcRemoteModeOption
import com.example.orbi.remote.PcRemoteUiState
import java.util.UUID

enum class OrbState { READY, LISTENING, THINKING, SPEAKING }

data class ActiveTimer(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val totalSeconds: Int,
    val remainingSeconds: Int,
    val isDelayedAction: Boolean = false,
    val cancelLabel: String = label,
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

data class DesktopKeyInfo(
    val mode: String,
    val name: String,
    val has: Boolean,
    val masked: String = "",
)

data class DesktopRemoteHostStatus(
    val running: Boolean = false,
    val url: String = "",
    val pairUrl: String = "",
    val ip: String = "",
    val port: Int = 8765,
    val pin: String = "",
    val autostart: Boolean = false,
    val clientCount: Int = 0,
    val clients: List<String> = emptyList(),
    val host: String = "",
    val version: String = "",
)

data class DesktopPendingConfirm(
    val id: String,
    val question: String,
    val folder: String = "",
    val canAlways: Boolean = false,
)

data class DesktopHostState(
    val isDesktopApp: Boolean = false,
    val bridgeConnected: Boolean = false,
    val bridgeStatus: String = "",
    val alwaysOnTop: Boolean = false,
    val startWithWindows: Boolean = false,
    val startMinimized: Boolean = false,
    val popupWhenMinimized: Boolean = true,
    val talkKey: String = "F8",
    val capturingKey: Boolean = false,
    val micName: String = "",
    val voiceAvailable: Boolean = true,
    val permissionMode: String = "ask_once",
    val trustedFolders: List<String> = emptyList(),
    val windowsKeys: Map<String, DesktopKeyInfo> = emptyMap(),
    val keyFeedback: String? = null,
    val keyFeedbackOk: Boolean? = null,
    val remoteHost: DesktopRemoteHostStatus = DesktopRemoteHostStatus(),
    val modes: List<PcRemoteModeOption> = emptyList(),
    val activeMode: String = "",
    val activeModelId: String = "",
    val activeModelLabel: String = "",
    val pendingConfirm: DesktopPendingConfirm? = null,
    val usageSummaryLines: List<Pair<String, String>> = emptyList(),
    val ephemeralPopupSaved: Boolean = false,
    val ephemeralHasTurns: Boolean = false,
    val requestedDestination: String? = null,
    val requestedDestinationNonce: Int = 0,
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
    val streamingText: String = "",
    val streamingThinking: String = "",
    val isScreenControlling: Boolean = false,
    val screenControlAction: String? = null,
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
    val lastAnswerWasOrbiTools: Boolean = false,
    val lastOrbiToolsPrompt: String? = null,
    val assistChatSaved: Boolean = false,
    val assistChatTitle: String? = null,
    val assistHasTurns: Boolean = false,
    val sessionRequests: Int = 0,
    val sessionTokens: Int = 0,
    val hasGeminiKey1: Boolean = false,
    val hasGeminiKey2: Boolean = false,
    val hasOpenRouterKey: Boolean = false,
    val hasClaudeKey: Boolean = false,
    val hasVertexAccount: Boolean = false,
    val geminiKey1Preview: String? = null,
    val geminiKey2Preview: String? = null,
    val openRouterKeyPreview: String? = null,
    val claudeKeyPreview: String? = null,
    val vertexProjectPreview: String? = null,
    val keyTestBusy: Boolean = false,
    val keyTestMessage: String? = null,
    val keyTestOk: Boolean? = null,
    val vertexTestBusy: Boolean = false,
    val vertexTestMessage: String? = null,
    val vertexTestOk: Boolean? = null,
    val monthlyCredits: MonthlyCreditSnapshot = MonthlyCreditSnapshot(),
    val discoveredGeminiModels: List<String> = emptyList(),
    val discoveredOpenRouterFreeModels: List<String> = emptyList(),
    val providerModelsBusy: Boolean = false,
    val providerModelsMessage: String? = null,
    val providerModelsOk: Boolean? = null,
    val accessibilityEnabled: Boolean = false,
    val overlayGranted: Boolean = false,
    val localLlm: LocalLlmState = LocalLlmState(),
    val pcRemote: PcRemoteUiState = PcRemoteUiState(),
    val desktop: DesktopHostState = DesktopHostState(),
    val openChatNonce: Int = 0,
) {
    val lang: Lang get() = settings.lang
    val isBusy: Boolean get() = orb == OrbState.THINKING
    val hasAnyAiKey: Boolean
        get() = hasGeminiKey1 || hasGeminiKey2 || hasOpenRouterKey || hasClaudeKey || hasVertexAccount ||
            desktop.windowsKeys.values.any { it.has }
    val isClaudeUsingVertex: Boolean
        get() = (settings.claudeUseVertex && hasVertexAccount) || (!hasClaudeKey && hasVertexAccount)
    val hasActiveProviderKey: Boolean
        get() = when {
            desktop.bridgeConnected -> true
            settings.provider == Provider.ORBI_TOOLS -> settings.orbiToolsModel != Models.ORBI_TOOLS_SMART_ID ||
                (settings.localAiEnabled && localLlm.hasAnyModel)
            settings.provider == Provider.LOCAL -> settings.localAiEnabled && (localLlm.isDownloaded(settings.localModel) || localLlm.hasAnyModel)
            settings.provider == Provider.GEMINI -> if (settings.freeOnly) hasGeminiKey1 else (hasGeminiKey2 || hasGeminiKey1)
            settings.provider == Provider.OPENROUTER -> hasOpenRouterKey
            settings.provider == Provider.CLAUDE -> if (settings.claudeUseVertex) hasVertexAccount else (hasClaudeKey || hasVertexAccount)
            else -> false
        }
}
