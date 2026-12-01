package com.example.orbi.desktop

import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.core.ThinkingLevel
import com.example.orbi.data.RemoteSessionStore
import com.example.orbi.data.Settings
import com.sun.jna.platform.win32.Crypt32Util
import org.json.JSONObject
import java.io.File
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

class DesktopPrefsStore(private val dataDir: File) : RemoteSessionStore {
    private val prefsFile = File(dataDir, "desktop_settings.json")
    private val secretsFile = File(dataDir, "desktop_secrets.json")

    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)

    init {
        dataDir.mkdirs()
    }

    @Synchronized
    fun loadSettings(): Settings {
        val obj = readJson(prefsFile)
        return Settings(
            provider = Provider.of(obj.optString("brain", Provider.GEMINI.id)),
            geminiModel = Models.resolve(Provider.GEMINI, obj.optString("gemini_model", "").ifBlank { null }),
            openRouterModel = Models.resolve(Provider.OPENROUTER, obj.optString("openrouter_model", "").ifBlank { null }),
            claudeModel = Models.resolve(Provider.CLAUDE, obj.optString("claude_model", "").ifBlank { null }),
            localModel = Models.resolve(Provider.LOCAL, obj.optString("local_model", "").ifBlank { null }),
            orbiToolsModel = Models.resolve(Provider.ORBI_TOOLS, obj.optString("orbitools_model", "").ifBlank { null }),
            thinkingLevel = ThinkingLevel.of(obj.optString("thinking_level", ThinkingLevel.AUTO.id)).id,
            localAiEnabled = obj.optBoolean("local_ai_enabled", false),
            localUseGpu = obj.optBoolean("local_use_gpu", false),
            localAutoUnloadMinutes = obj.optInt("local_auto_unload_minutes", 5).coerceIn(0, 60),
            freeOnly = obj.optBoolean("free_only", false),
            lang = Lang.of(obj.optString("language", "en")),
            voiceOn = obj.optBoolean("voice_on", true),
            voiceSummaryOnly = obj.optBoolean("voice_summary_only", true),
            readTypedReplies = obj.optBoolean("read_typed_replies", false),
            reviewSpeech = obj.optBoolean("review_speech", true),
            handsFreeConfirm = obj.optBoolean("hands_free_confirm", false),
            reopenLastChat = obj.optBoolean("reopen_last_chat", true),
            speechRate = obj.optDouble("speech_rate", 1.0).toFloat().coerceIn(0.6f, 1.8f),
            monthlyCreditBudgetUsd = obj.optDouble("monthly_credit_budget_usd", 40.0).toFloat().coerceIn(5f, 500f),
            enforceCreditCap = obj.optBoolean("enforce_credit_cap", true),
            autoFallbackToFreeOnCap = obj.optBoolean("auto_fallback_free_on_cap", true),
            autoMinimizePopupOnBackground = obj.optBoolean("auto_minimize_popup_on_bg", false),
            customLocalPrompt = obj.optString("custom_local_prompt", ""),
            customCloudPrompt = obj.optString("custom_cloud_prompt", ""),
            onboardingCompleted = obj.optBoolean("onboarding_completed", obj.length() > 0),
        )
    }

    @Synchronized
    fun saveSettings(s: Settings) {
        val obj = readJson(prefsFile).apply {
            put("brain", s.provider.id)
            put("gemini_model", s.geminiModel)
            put("openrouter_model", s.openRouterModel)
            put("claude_model", s.claudeModel)
            put("local_model", s.localModel)
            put("orbitools_model", s.orbiToolsModel)
            put("thinking_level", s.thinkingLevel)
            put("local_ai_enabled", s.localAiEnabled)
            put("local_use_gpu", s.localUseGpu)
            put("local_auto_unload_minutes", s.localAutoUnloadMinutes)
            put("free_only", s.freeOnly)
            put("language", s.lang.code)
            put("voice_on", s.voiceOn)
            put("voice_summary_only", s.voiceSummaryOnly)
            put("read_typed_replies", s.readTypedReplies)
            put("review_speech", s.reviewSpeech)
            put("hands_free_confirm", s.handsFreeConfirm)
            put("reopen_last_chat", s.reopenLastChat)
            put("speech_rate", s.speechRate.toDouble())
            put("monthly_credit_budget_usd", s.monthlyCreditBudgetUsd.toDouble())
            put("enforce_credit_cap", s.enforceCreditCap)
            put("auto_fallback_free_on_cap", s.autoFallbackToFreeOnCap)
            put("auto_minimize_popup_on_bg", s.autoMinimizePopupOnBackground)
            put("custom_local_prompt", s.customLocalPrompt)
            put("custom_cloud_prompt", s.customCloudPrompt)
            put("onboarding_completed", s.onboardingCompleted)
        }
        writeJson(prefsFile, obj)
    }

    var lastChatId: String?
        @Synchronized get() = readJson(prefsFile).optString("last_chat", "").takeIf { it.isNotBlank() }
        @Synchronized set(value) {
            val obj = readJson(prefsFile)
            if (value.isNullOrBlank()) obj.remove("last_chat") else obj.put("last_chat", value)
            writeJson(prefsFile, obj)
        }

    var alwaysOnTop: Boolean
        @Synchronized get() = readJson(prefsFile).optBoolean("always_on_top", false)
        @Synchronized set(value) {
            val obj = readJson(prefsFile).put("always_on_top", value)
            writeJson(prefsFile, obj)
        }

    data class PopupSavedBounds(
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int,
        val customSize: Boolean,
    )

    var popupBounds: PopupSavedBounds?
        @Synchronized get() {
            val obj = readJson(prefsFile).optJSONObject("popup_bounds") ?: return null
            val w = obj.optInt("w", -1)
            val h = obj.optInt("h", -1)
            if (w < 320 || h < 140) return null
            val x = obj.optInt("x", Int.MIN_VALUE)
            val y = obj.optInt("y", Int.MIN_VALUE)
            val customSize = obj.optBoolean("customSize", false)
            return PopupSavedBounds(x = x, y = y, width = w, height = h, customSize = customSize)
        }
        @Synchronized set(value) {
            val root = readJson(prefsFile)
            if (value == null) {
                root.remove("popup_bounds")
            } else {
                root.put(
                    "popup_bounds",
                    JSONObject()
                        .put("x", value.x)
                        .put("y", value.y)
                        .put("w", value.width)
                        .put("h", value.height)
                        .put("customSize", value.customSize),
                )
            }
            writeJson(prefsFile, root)
        }

    override var pcRemoteBaseUrl: String?
        @Synchronized get() = readJson(prefsFile).optString("pc_remote_base_url", "").takeIf { it.isNotBlank() }
        @Synchronized set(value) {
            val obj = readJson(prefsFile)
            if (value.isNullOrBlank()) obj.remove("pc_remote_base_url") else obj.put("pc_remote_base_url", value.trim())
            writeJson(prefsFile, obj)
        }

    override var pcRemoteHost: String?
        @Synchronized get() = readJson(prefsFile).optString("pc_remote_host", "").takeIf { it.isNotBlank() }
        @Synchronized set(value) {
            val obj = readJson(prefsFile)
            if (value.isNullOrBlank()) obj.remove("pc_remote_host") else obj.put("pc_remote_host", value.trim())
            writeJson(prefsFile, obj)
        }

    override fun getPcRemoteToken(): String = getSecret("pc_remote_bearer_token")
    override fun setPcRemoteToken(token: String) = setSecret("pc_remote_bearer_token", token.trim())
    override fun hasPcRemoteToken(): Boolean = getPcRemoteToken().isNotEmpty()

    fun getKey(provider: Provider, index: Int = 1): String =
        sanitizeKey(getSecret(slot(provider, index)))

    fun setKey(provider: Provider, value: String, index: Int = 1) {
        setSecret(slot(provider, index), sanitizeKey(value))
    }

    fun hasKey(provider: Provider, index: Int = 1): Boolean = getKey(provider, index).isNotEmpty()

    fun maskedPreview(provider: Provider, index: Int = 1): String? {
        val k = getKey(provider, index)
        if (k.length < 8) return if (k.isNotEmpty()) "••••" else null
        return "${k.take(5)}…${k.takeLast(4)}"
    }

    private fun slot(provider: Provider, index: Int): String =
        if (index > 1) "${provider.id}_$index" else provider.id

    private fun sanitizeKey(raw: String): String =
        raw.trim().replace(Regex("[\\s\\u200B-\\u200D\\uFEFF\"']+"), "")

    @OptIn(ExperimentalEncodingApi::class)
    @Synchronized
    private fun getSecret(name: String): String {
        val encoded = readJson(secretsFile).optString(name, "")
        if (encoded.isBlank()) return ""
        return runCatching {
            val rawBytes = Base64.Default.decode(encoded)
            val plainBytes = if (isWindows) {
                Crypt32Util.cryptUnprotectData(rawBytes)
            } else {
                rawBytes
            }
            plainBytes.toString(Charsets.UTF_8)
        }.getOrDefault("")
    }

    @OptIn(ExperimentalEncodingApi::class)
    @Synchronized
    private fun setSecret(name: String, value: String) {
        val obj = readJson(secretsFile)
        if (value.isEmpty()) {
            obj.remove(name)
            writeJson(secretsFile, obj)
            return
        }
        runCatching {
            val plainBytes = value.toByteArray(Charsets.UTF_8)
            val protectedBytes = if (isWindows) {
                Crypt32Util.cryptProtectData(plainBytes)
            } else {
                plainBytes
            }
            obj.put(name, Base64.Default.encode(protectedBytes))
            writeJson(secretsFile, obj)
        }
    }

    private fun readJson(file: File): JSONObject = runCatching {
        if (!file.isFile) JSONObject() else JSONObject(file.readText(Charsets.UTF_8))
    }.getOrDefault(JSONObject())

    private fun writeJson(file: File, obj: JSONObject) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(obj.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(obj.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }
}
