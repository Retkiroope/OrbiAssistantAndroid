package com.example.orbi.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import com.example.orbi.core.VertexAuth
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Settings(
    val provider: Provider = Provider.GEMINI,
    val geminiModel: String = Models.default(Provider.GEMINI),
    val openRouterModel: String = Models.default(Provider.OPENROUTER),
    val claudeModel: String = Models.default(Provider.CLAUDE),
    val localModel: String = Models.default(Provider.LOCAL),
    val orbiToolsModel: String = Models.default(Provider.ORBI_TOOLS),
    val localAiEnabled: Boolean = false,
    val localFirstRouter: Boolean = false,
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
    val claudeUseVertex: Boolean = false,
    val vertexRegion: String = "global",
    val monthlyCreditBudgetUsd: Float = 40f,
    val enforceCreditCap: Boolean = true,
    val autoFallbackToFreeOnCap: Boolean = true,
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

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("orbi", Context.MODE_PRIVATE)

    fun load(): Settings = Settings(
        provider = Provider.of(sp.getString("brain", null)),
        geminiModel = Models.resolve(Provider.GEMINI, sp.getString("gemini_model", null)),
        openRouterModel = Models.resolve(Provider.OPENROUTER, sp.getString("openrouter_model", null)),
        claudeModel = Models.resolve(Provider.CLAUDE, sp.getString("claude_model", null)),
        localModel = Models.resolve(Provider.LOCAL, sp.getString("local_model", null)),
        orbiToolsModel = Models.resolve(Provider.ORBI_TOOLS, sp.getString("orbitools_model", null)),
        localAiEnabled = sp.getBoolean("local_ai_enabled", false),
        localFirstRouter = sp.getBoolean("local_first_router", false),
        localUseGpu = sp.getBoolean("local_use_gpu", false),
        localAutoUnloadMinutes = sp.getInt("local_auto_unload_minutes", 5).coerceIn(0, 60),
        freeOnly = sp.getBoolean("free_only", false),
        lang = Lang.of(sp.getString("language", null)),
        voiceOn = sp.getBoolean("voice_on", true),
        voiceSummaryOnly = sp.getBoolean("voice_summary_only", true),
        readTypedReplies = sp.getBoolean("read_typed_replies", false),
        reviewSpeech = sp.getBoolean("review_speech", true),
        handsFreeConfirm = sp.getBoolean("hands_free_confirm", false),
        reopenLastChat = sp.getBoolean("reopen_last_chat", true),
        speechRate = sp.getFloat("speech_rate", 1.0f).coerceIn(0.6f, 1.8f),
        claudeUseVertex = sp.getBoolean("claude_use_vertex", false),
        vertexRegion = VertexAuth.sanitizeRegion(sp.getString("vertex_region", "global")),
        monthlyCreditBudgetUsd = sp.getFloat("monthly_credit_budget_usd", 40f).coerceIn(5f, 500f),
        enforceCreditCap = sp.getBoolean("enforce_credit_cap", true),
        autoFallbackToFreeOnCap = sp.getBoolean("auto_fallback_free_on_cap", true),
    )

    fun save(s: Settings) {
        sp.edit()
            .putString("brain", s.provider.id)
            .putString("gemini_model", s.geminiModel)
            .putString("openrouter_model", s.openRouterModel)
            .putString("claude_model", s.claudeModel)
            .putString("local_model", s.localModel)
            .putString("orbitools_model", s.orbiToolsModel)
            .putBoolean("local_ai_enabled", s.localAiEnabled)
            .putBoolean("local_first_router", s.localFirstRouter)
            .putBoolean("local_use_gpu", s.localUseGpu)
            .putInt("local_auto_unload_minutes", s.localAutoUnloadMinutes.coerceIn(0, 60))
            .putBoolean("free_only", s.freeOnly)
            .putString("language", s.lang.code)
            .putBoolean("voice_on", s.voiceOn)
            .putBoolean("voice_summary_only", s.voiceSummaryOnly)
            .putBoolean("read_typed_replies", s.readTypedReplies)
            .putBoolean("review_speech", s.reviewSpeech)
            .putBoolean("hands_free_confirm", s.handsFreeConfirm)
            .putBoolean("reopen_last_chat", s.reopenLastChat)
            .putFloat("speech_rate", s.speechRate)
            .putBoolean("claude_use_vertex", s.claudeUseVertex)
            .putString("vertex_region", VertexAuth.sanitizeRegion(s.vertexRegion))
            .putFloat("monthly_credit_budget_usd", s.monthlyCreditBudgetUsd.coerceIn(5f, 500f))
            .putBoolean("enforce_credit_cap", s.enforceCreditCap)
            .putBoolean("auto_fallback_free_on_cap", s.autoFallbackToFreeOnCap)
            .apply()
    }

    var lastChatId: String?
        get() = sp.getString("last_chat", null)
        set(v) = sp.edit().putString("last_chat", v).apply()

    var assistChatId: String?
        get() = sp.getString("assist_chat_id", null)
        set(v) {
            if (v == null) sp.edit().remove("assist_chat_id").apply()
            else sp.edit().putString("assist_chat_id", v).apply()
        }

    var pcRemoteBaseUrl: String?
        get() = sp.getString("pc_remote_base_url", null)
        set(v) {
            if (v.isNullOrBlank()) sp.edit().remove("pc_remote_base_url").apply()
            else sp.edit().putString("pc_remote_base_url", v.trim()).apply()
        }

    var pcRemoteHost: String?
        get() = sp.getString("pc_remote_host", null)
        set(v) {
            if (v.isNullOrBlank()) sp.edit().remove("pc_remote_host").apply()
            else sp.edit().putString("pc_remote_host", v.trim()).apply()
        }
}

/**
 * Encrypts user-provided API keys with AES/GCM inside the Android Keystore.
 * Combined with allowBackup="false", keys never leave the device.
 */
class SecureKeys(context: Context) {
    private val sp = context.getSharedPreferences("orbi_keys", Context.MODE_PRIVATE)

    fun get(provider: Provider, index: Int = 1): String {
        val keyName = keySlot(provider, index)
        val stored = sp.getString(keyName, null) ?: return ""
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return ""
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, IV_LEN))
            sanitizeKey(String(cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8))
        }.getOrDefault("")
    }

    fun set(provider: Provider, value: String, index: Int = 1) {
        val keyName = keySlot(provider, index)
        val clean = sanitizeKey(value)
        if (clean.isEmpty()) {
            sp.edit().remove(keyName).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        sp.edit().putString(keyName, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun has(provider: Provider, index: Int = 1): Boolean = sp.contains(keySlot(provider, index))

    fun maskedPreview(provider: Provider, index: Int = 1): String? {
        val k = get(provider, index)
        if (k.length < 8) return if (k.isNotEmpty()) "••••" else null
        return "${k.take(5)}…${k.takeLast(4)}"
    }

    private fun sanitizeKey(raw: String): String =
        raw.trim().replace(Regex("[\\s\\u200B-\\u200D\\uFEFF\"']+"), "")

    fun hasAny(provider: Provider): Boolean =
        has(provider, 1) || (provider == Provider.GEMINI && has(provider, 2))

    fun getVertexServiceAccountJson(): String {
        val stored = sp.getString(VERTEX_SA_SLOT, null) ?: return ""
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return ""
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, IV_LEN))
            String(cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8).trim()
        }.getOrDefault("")
    }

    fun setVertexServiceAccountJson(rawJson: String) {
        val clean = rawJson.trim()
        VertexAuth.clearTokenCache()
        if (clean.isEmpty()) {
            sp.edit().remove(VERTEX_SA_SLOT).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        sp.edit().putString(VERTEX_SA_SLOT, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun hasVertexServiceAccount(): Boolean = sp.contains(VERTEX_SA_SLOT)

    fun vertexProjectPreview(): String? {
        val raw = getVertexServiceAccountJson()
        if (raw.isEmpty()) return null
        return VertexAuth.previewSummary(raw)
    }

    fun getPcRemoteToken(): String {
        val stored = sp.getString(PC_REMOTE_TOKEN_SLOT, null) ?: return ""
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_LEN) return ""
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, IV_LEN))
            String(cipher.doFinal(raw, IV_LEN, raw.size - IV_LEN), Charsets.UTF_8).trim()
        }.getOrDefault("")
    }

    fun setPcRemoteToken(token: String) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            sp.edit().remove(PC_REMOTE_TOKEN_SLOT).apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
        sp.edit().putString(PC_REMOTE_TOKEN_SLOT, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun hasPcRemoteToken(): Boolean = sp.contains(PC_REMOTE_TOKEN_SLOT)

    private fun keySlot(provider: Provider, index: Int): String =
        if (index > 1) "${provider.id}_$index" else provider.id

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    private companion object {
        const val ALIAS = "orbi_api_keys"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_LEN = 12
        const val VERTEX_SA_SLOT = "vertex_service_account_json"
        const val PC_REMOTE_TOKEN_SLOT = "pc_remote_bearer_token"
    }
}
