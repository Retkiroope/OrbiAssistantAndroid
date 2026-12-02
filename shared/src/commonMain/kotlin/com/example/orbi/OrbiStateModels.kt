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

data class DesktopQuickItem(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val cmd: String,
    val accent: String = "neutral", // neutral | lime | amber | cyan
)

data class DesktopStepItem(
    val id: String,
    val desc: String,
    val cmd: String = "",
    val detail: String = "",
    val result: String = "",
    val status: String = "running", // running | done | error | skipped
    val durationSec: Double = 0.0,
)

data class DesktopLocalAiModelOption(
    val id: String,
    val name: String,
    val desc: String,
)

data class DesktopLocalAiState(
    val installed: Boolean = false,
    val running: Boolean = false,
    val modelReady: Boolean = false,
    val enabled: Boolean = false,
    val smartRouting: Boolean = true,
    val installing: Boolean = false,
    val progress: Int = 0,
    val stage: String = "",
    val message: String = "",
    val error: String = "",
    val model: String = "qwen2.5:3b",
    val installedModels: List<String> = emptyList(),
    val recommended: List<DesktopLocalAiModelOption> = emptyList(),
)

data class DesktopHomeGroup(
    val id: String,
    val name: String,
    val on: Boolean,
)

data class DesktopHomeLight(
    val id: String,
    val name: String,
    val on: Boolean,
    val brightness: Int? = null,
)

data class DesktopHomeState(
    val loaded: Boolean = false,
    val ok: Boolean = false,
    val paired: Boolean = false,
    val error: String = "",
    val groups: List<DesktopHomeGroup> = emptyList(),
    val lights: List<DesktopHomeLight> = emptyList(),
    val pairing: Boolean = false,
    val pairMessage: String = "",
    val discoveredIp: String = "",
)

data class DesktopPlanWindow(
    val key: String,
    val usedPct: Int,
    val resetsAt: String = "",
)

data class DesktopProviderModelStat(
    val model: String,
    val requests: Int,
    val tokens: Long,
    val limitedNote: String = "",
)

data class DesktopUsageDetail(
    val loaded: Boolean = false,
    val todayTotalReqs: Int = 0,
    val todayTotalTokens: Long = 0L,
    val proSeenAt: String = "",
    val claudeProWindows: List<DesktopPlanWindow> = emptyList(),
    val antigravityTodayReqs: Int = 0,
    val antigravityTodayTokens: Long = 0L,
    val antigravityModels: List<DesktopProviderModelStat> = emptyList(),
    val geminiResetAt: String = "",
    val geminiModels: List<DesktopProviderModelStat> = emptyList(),
    val openCodeTodayReqs: Int = 0,
    val openCodeModels: List<DesktopProviderModelStat> = emptyList(),
    val claudeTotalReqs: Int = 0,
    val claudeTodayUsd: Double = 0.0,
    val claudeMonthUsd: Double = 0.0,
    val claudeAllUsd: Double = 0.0,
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

data class DesktopLiveWatchAlert(
    val nonce: Int = 0,
    val objective: String = "",
    val where: String = "",
    val note: String = "",
    val confidence: Int = 0,
    val ts: String = "",
    val triggeredAtMs: Long = 0L,
)

data class DesktopLiveWatchState(
    val running: Boolean = false,
    val testing: Boolean = false,
    val objective: String = "",
    val referencePath: String = "",
    val hasReference: Boolean = false,
    val backend: String = "gemini", // "gemini" | "ollama"
    val geminiModel: String = "gemini-3.8-flash",
    val ollamaModel: String = "gemma3:4b",
    val intervalSec: Float = 3.0f,
    val cooldownSec: Float = 8.0f,
    val monitor: String = "main", // "main" | "all"
    val minConfidence: Int = 65,
    val smartSkip: Boolean = true,
    val checksCount: Int = 0,
    val skippedCount: Int = 0,
    val hitsCount: Int = 0,
    val lastCheckAt: String = "",
    val lastLatencyMs: Int = 0,
    val lastFound: Boolean = false,
    val lastConfidence: Int = 0,
    val lastLocation: String = "",
    val lastSummary: String = "",
    val lastError: String = "",
    val lastHitAt: String = "",
    val geminiReady: Boolean = false,
    val ollamaRunning: Boolean = false,
    val ollamaModels: List<String> = emptyList(),
    val geminiModels: List<String> = listOf(
        "gemini-3.8-flash",
        "gemini-3.5-flash-lite",
        "gemini-3.6-flash",
        "gemini-3-flash-preview",
    ),
    val activeAlert: DesktopLiveWatchAlert? = null,
)

data class DesktopHostState(
    val isDesktopApp: Boolean = false,
    val isDev: Boolean = false,
    val sharedEdition: Boolean = false,
    val version: String = "1.5.0",
    val bridgeConnected: Boolean = false,
    val bridgeStatus: String = "",
    val alwaysOnTop: Boolean = false,
    val startWithWindows: Boolean = false,
    val startMinimized: Boolean = false,
    val popupOnBackground: Boolean = true,
    val popupWhenMinimized: Boolean = false,
    val smartModelSuggest: Boolean = true,
    val customInstructions: String = "",
    val googleSearchGrounding: Boolean = false,
    val urlContext: Boolean = false,
    val mediaResolution: String = "default",
    val safetyLevel: String = "default",
    val maxOutputTokens: Int = 0,
    val shellAccess: Boolean = false,
    val alwaysAllowList: List<String> = emptyList(),
    val customApps: Map<String, String> = emptyMap(),
    val quickItems: List<DesktopQuickItem> = emptyList(),
    val detailedSteps: List<DesktopStepItem> = emptyList(),
    val localAi: DesktopLocalAiState = DesktopLocalAiState(),
    val home: DesktopHomeState = DesktopHomeState(),
    val usageDetail: DesktopUsageDetail = DesktopUsageDetail(),
    val talkKey: String = "Right Ctrl",
    val capturingKey: Boolean = false,
    val micName: String = "",
    val voiceAvailable: Boolean = true,
    val permissionMode: String = "ask_once",
    val trustedFolders: List<String> = emptyList(),
    val windowsKeys: Map<String, DesktopKeyInfo> = emptyMap(),
    val keyFeedback: String? = null,
    val keyFeedbackOk: Boolean? = null,
    val keyFeedbackMode: String? = null,
    val remoteHost: DesktopRemoteHostStatus = DesktopRemoteHostStatus(),
    val liveWatch: DesktopLiveWatchState = DesktopLiveWatchState(),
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
    val requestedSideTab: String? = null,
    val requestedSideTabNonce: Int = 0,
)

data class LicenseState(
    val enforced: Boolean = false,
    val valid: Boolean = true,
    val isTrial: Boolean = false,
    val isDebugBypass: Boolean = false,
    val tier: String = "none",
    val maskedKey: String? = null,
    val secondsLeft: Int = 0,
    val busy: Boolean = false,
    val message: String = "",
    val error: String? = null,
) {
    val isLocked: Boolean get() = enforced && !valid && !isDebugBypass
}

data class OrbiUiState(
    val settings: Settings = Settings(),
    val appVersionLabel: String = "2.0.7",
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
    val geminiKey1Preview: String? = null,
    val geminiKey2Preview: String? = null,
    val openRouterKeyPreview: String? = null,
    val claudeKeyPreview: String? = null,
    val keyTestBusy: Boolean = false,
    val keyTestMessage: String? = null,
    val keyTestOk: Boolean? = null,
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
    val license: LicenseState = LicenseState(),
    val openChatNonce: Int = 0,
) {
    val lang: Lang get() = settings.lang
    val isBusy: Boolean get() = orb == OrbState.THINKING
    val hasAnyAiKey: Boolean
        get() = hasGeminiKey1 || hasGeminiKey2 || hasOpenRouterKey || hasClaudeKey ||
            desktop.windowsKeys.values.any { it.has }
    val hasActiveProviderKey: Boolean
        get() = when {
            desktop.bridgeConnected -> true
            settings.provider == Provider.ORBI_TOOLS -> settings.orbiToolsModel != Models.ORBI_TOOLS_SMART_ID ||
                (settings.localAiEnabled && localLlm.hasAnyModel)
            settings.provider == Provider.LOCAL -> settings.localAiEnabled && (localLlm.isDownloaded(settings.localModel) || localLlm.hasAnyModel)
            settings.provider == Provider.GEMINI -> if (settings.freeOnly) hasGeminiKey1 else (hasGeminiKey2 || hasGeminiKey1)
            settings.provider == Provider.OPENROUTER -> hasOpenRouterKey
            settings.provider == Provider.CLAUDE -> hasClaudeKey
            else -> false
        }
}
