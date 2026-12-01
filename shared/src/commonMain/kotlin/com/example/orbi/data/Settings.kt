package com.example.orbi.data

import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.core.ThinkingLevel

data class Settings(
    val provider: Provider = Provider.GEMINI,
    val geminiModel: String = Models.default(Provider.GEMINI),
    val openRouterModel: String = Models.default(Provider.OPENROUTER),
    val claudeModel: String = Models.default(Provider.CLAUDE),
    val localModel: String = Models.default(Provider.LOCAL),
    val orbiToolsModel: String = Models.default(Provider.ORBI_TOOLS),
    val thinkingLevel: String = ThinkingLevel.AUTO.id,
    val localAiEnabled: Boolean = false,
    val localUseGpu: Boolean = false,
    val localAutoUnloadMinutes: Int = 5,
    val freeOnly: Boolean = false,
    val lang: Lang = Lang.EN,
    val voiceOn: Boolean = true,
    val voiceSummaryOnly: Boolean = true,
    val readTypedReplies: Boolean = false,
    val reviewSpeech: Boolean = true,
    val handsFreeConfirm: Boolean = false,
    val reopenLastChat: Boolean = true,
    val speechRate: Float = 1.0f,
    val monthlyCreditBudgetUsd: Float = 40f,
    val enforceCreditCap: Boolean = true,
    val autoFallbackToFreeOnCap: Boolean = true,
    val autoMinimizePopupOnBackground: Boolean = false,
    val customLocalPrompt: String = "",
    val customCloudPrompt: String = "",
    val onboardingCompleted: Boolean = true,
) {
    val model: String
        get() = when (provider) {
            Provider.ORBI_TOOLS -> orbiToolsModel
            Provider.LOCAL -> localModel
            Provider.GEMINI -> geminiModel
            Provider.OPENROUTER -> openRouterModel
            Provider.CLAUDE -> claudeModel
        }
}

interface RemoteSessionStore {
    var pcRemoteBaseUrl: String?
    var pcRemoteHost: String?
    fun getPcRemoteToken(): String
    fun setPcRemoteToken(token: String)
    fun hasPcRemoteToken(): Boolean
}
