package com.example.orbi.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.orbi.core.Lang
import com.example.orbi.core.Models
import com.example.orbi.core.Provider
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Settings(
    val provider: Provider = Provider.GEMINI,
    val geminiModel: String = Models.default(Provider.GEMINI),
    val groqModel: String = Models.default(Provider.GROQ),
    val openRouterModel: String = Models.default(Provider.OPENROUTER),
    val claudeModel: String = Models.default(Provider.CLAUDE),
    val freeOnly: Boolean = false,
    val lang: Lang = Lang.EN,
    val voiceOn: Boolean = true,
    val voiceSummaryOnly: Boolean = true,
    val readTypedReplies: Boolean = false,
    val reviewSpeech: Boolean = true,
    val handsFreeConfirm: Boolean = false,
    val reopenLastChat: Boolean = true,
    val speechRate: Float = 1.0f,
) {
    val model: String
        get() = when (provider) {
            Provider.ORBI_TOOLS -> Models.ORBI_TOOLS_ID
            Provider.GEMINI -> geminiModel
            Provider.GROQ -> groqModel
            Provider.OPENROUTER -> openRouterModel
            Provider.CLAUDE -> claudeModel
        }
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("orbi", Context.MODE_PRIVATE)

    fun load(): Settings = Settings(
        provider = Provider.of(sp.getString("brain", null)),
        geminiModel = Models.resolve(Provider.GEMINI, sp.getString("gemini_model", null)),
        groqModel = Models.resolve(Provider.GROQ, sp.getString("groq_model", null)),
        openRouterModel = Models.resolve(Provider.OPENROUTER, sp.getString("openrouter_model", null)),
        claudeModel = Models.resolve(Provider.CLAUDE, sp.getString("claude_model", null)),
        freeOnly = sp.getBoolean("free_only", false),
        lang = Lang.of(sp.getString("language", null)),
        voiceOn = sp.getBoolean("voice_on", true),
        voiceSummaryOnly = sp.getBoolean("voice_summary_only", true),
        readTypedReplies = sp.getBoolean("read_typed_replies", false),
        reviewSpeech = sp.getBoolean("review_speech", true),
        handsFreeConfirm = sp.getBoolean("hands_free_confirm", false),
        reopenLastChat = sp.getBoolean("reopen_last_chat", true),
        speechRate = sp.getFloat("speech_rate", 1.0f).coerceIn(0.6f, 1.8f),
    )

    fun save(s: Settings) {
        sp.edit()
            .putString("brain", s.provider.id)
            .putString("gemini_model", s.geminiModel)
            .putString("groq_model", s.groqModel)
            .putString("openrouter_model", s.openRouterModel)
            .putString("claude_model", s.claudeModel)
            .putBoolean("free_only", s.freeOnly)
            .putString("language", s.lang.code)
            .putBoolean("voice_on", s.voiceOn)
            .putBoolean("voice_summary_only", s.voiceSummaryOnly)
            .putBoolean("read_typed_replies", s.readTypedReplies)
            .putBoolean("review_speech", s.reviewSpeech)
            .putBoolean("hands_free_confirm", s.handsFreeConfirm)
            .putBoolean("reopen_last_chat", s.reopenLastChat)
            .putFloat("speech_rate", s.speechRate)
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
    }
}
