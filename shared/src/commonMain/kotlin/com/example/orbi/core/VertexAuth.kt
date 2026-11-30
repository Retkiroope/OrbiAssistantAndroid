package com.example.orbi.core

import org.json.JSONObject
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Pure-JDK / Android-standard Google Cloud Service Account RS256 JWT signer & OAuth2
 * Bearer token exchange for Vertex AI Model Garden (Claude & other Vertex endpoints).
 *
 * Security boundaries:
 * - Always pins the OAuth token exchange URL to https://oauth2.googleapis.com/token
 *   (ignores arbitrary token_uri values from user-supplied JSON to prevent SSRF).
 * - Strictly validates project_id, region allowlist, and model ID characters before URL construction.
 * - Keeps short-lived Bearer tokens in memory only; never persists or logs tokens or private keys.
 */
object VertexAuth {
    private const val OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val CLOUD_PLATFORM_SCOPE = "https://www.googleapis.com/auth/cloud-platform"
    private const val GRANT_TYPE_JWT = "urn:ietf:params:oauth:grant-type:jwt-bearer"

    private val PROJECT_ID_REGEX = Regex("^[a-z0-9][a-z0-9-]{2,62}$")
    private val MODEL_ID_REGEX = Regex("^[a-zA-Z0-9._@-]{2,80}$")

    val SUPPORTED_REGIONS: List<String> = listOf(
        "global",
        "europe-west1",
        "us-east5",
        "eu",
        "us",
        "us-central1",
        "europe-west4",
    )

    data class ServiceAccount(
        val projectId: String,
        val clientEmail: String,
        val privateKeyPem: String,
        val privateKeyId: String,
    )

    data class AccessToken(
        val token: String,
        val projectId: String,
        val expiresAtMs: Long,
    )

    data class ValidationResult(
        val ok: Boolean,
        val message: String,
        val projectId: String? = null,
        val clientEmail: String? = null,
    )

    private data class CachedToken(
        val cacheKey: String,
        val token: AccessToken,
    )

    @Volatile
    private var cached: CachedToken? = null

    fun sanitizeRegion(region: String?): String {
        val clean = region?.trim()?.lowercase().orEmpty()
        return if (clean in SUPPORTED_REGIONS) clean else "global"
    }

    fun endpointHost(region: String): String = when (val r = sanitizeRegion(region)) {
        "global" -> "https://aiplatform.googleapis.com"
        "us" -> "https://aiplatform.us.rep.googleapis.com"
        "eu" -> "https://aiplatform.eu.rep.googleapis.com"
        else -> "https://$r-aiplatform.googleapis.com"
    }

    fun claudeRawPredictUrl(projectId: String, region: String, modelId: String): String {
        val cleanProject = projectId.trim()
        val cleanRegion = sanitizeRegion(region)
        val cleanModel = modelId.trim()
        require(PROJECT_ID_REGEX.matches(cleanProject)) { "Invalid Google Cloud project_id format." }
        require(MODEL_ID_REGEX.matches(cleanModel)) { "Invalid Vertex AI model ID format." }
        return "${endpointHost(cleanRegion)}/v1/projects/$cleanProject/locations/$cleanRegion/publishers/anthropic/models/$cleanModel:rawPredict"
    }

    fun claudeStreamRawPredictUrl(projectId: String, region: String, modelId: String): String {
        val cleanProject = projectId.trim()
        val cleanRegion = sanitizeRegion(region)
        val cleanModel = modelId.trim()
        require(PROJECT_ID_REGEX.matches(cleanProject)) { "Invalid Google Cloud project_id format." }
        require(MODEL_ID_REGEX.matches(cleanModel)) { "Invalid Vertex AI model ID format." }
        return "${endpointHost(cleanRegion)}/v1/projects/$cleanProject/locations/$cleanRegion/publishers/anthropic/models/$cleanModel:streamRawPredict"
    }

    fun parseAndValidate(rawJson: String, lang: Lang): Result<ServiceAccount> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(
                IllegalArgumentException(
                    lang.t("Service Account JSON is empty.", "Service Account JSON on tyhjä.")
                )
            )
        }
        val obj = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return Result.failure(
                IllegalArgumentException(
                    lang.t(
                        "Invalid JSON format. Paste the full Google Cloud Service Account JSON file.",
                        "Virheellinen JSON-muoto. Liitä koko Google Cloud Service Account JSON -tiedosto.",
                    )
                )
            )

        val type = obj.optString("type").trim()
        if (type.isNotEmpty() && type != "service_account") {
            return Result.failure(
                IllegalArgumentException(
                    lang.t(
                        "Expected a Google Cloud \"service_account\" JSON key (got \"$type\").",
                        "Odotettiin Google Cloud \"service_account\" JSON -avainta (saatiin \"$type\").",
                    )
                )
            )
        }

        val projectId = obj.optString("project_id").trim()
        val clientEmail = obj.optString("client_email").trim()
        val privateKeyPem = obj.optString("private_key").trim()
        val privateKeyId = obj.optString("private_key_id").trim()

        if (!PROJECT_ID_REGEX.matches(projectId)) {
            return Result.failure(
                IllegalArgumentException(
                    lang.t("Missing or invalid \"project_id\" in Service Account JSON.", "Puuttuva tai virheellinen \"project_id\" JSON-tiedostossa.")
                )
            )
        }
        if (!clientEmail.contains("@") || clientEmail.length < 6) {
            return Result.failure(
                IllegalArgumentException(
                    lang.t("Missing or invalid \"client_email\" in Service Account JSON.", "Puuttuva tai virheellinen \"client_email\" JSON-tiedostossa.")
                )
            )
        }
        if (!privateKeyPem.contains("PRIVATE KEY")) {
            return Result.failure(
                IllegalArgumentException(
                    lang.t("Missing \"private_key\" in Service Account JSON.", "Puuttuva \"private_key\" JSON-tiedostossa.")
                )
            )
        }

        // Verify the private key actually parses as a valid PKCS#8 RSA key right now
        val parsedKey = runCatching { parseRsaPrivateKey(privateKeyPem) }
        if (parsedKey.isFailure) {
            return Result.failure(
                IllegalArgumentException(
                    lang.t(
                        "Could not parse RSA private key in Service Account JSON.",
                        "Service Account JSON:n RSA-yksityisavainta ei voitu lukea.",
                    )
                )
            )
        }

        return Result.success(
            ServiceAccount(
                projectId = projectId,
                clientEmail = clientEmail,
                privateKeyPem = privateKeyPem,
                privateKeyId = privateKeyId,
            )
        )
    }

    fun previewSummary(rawJson: String): String? {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return null
        val project = obj.optString("project_id").trim()
        val email = obj.optString("client_email").trim()
        if (project.isEmpty() || email.isEmpty()) return null
        return project
    }

    fun clearTokenCache() {
        cached = null
    }

    /**
     * Returns a valid short-lived Google OAuth2 Bearer token (cached in memory for ~55 min).
     * Must be called off the main thread.
     */
    fun getAccessToken(rawJson: String, lang: Lang): AccessToken {
        val account = parseAndValidate(rawJson, lang).getOrElse {
            throw BrainError(it.message ?: lang.t("Invalid Vertex AI credentials.", "Virheelliset Vertex AI -tunnukset."))
        }
        val cacheKey = "${account.projectId}|${account.clientEmail}|${account.privateKeyId}"
        val now = System.currentTimeMillis()
        cached?.let { hit ->
            if (hit.cacheKey == cacheKey && hit.token.expiresAtMs - now > 120_000L) {
                return hit.token
            }
        }

        synchronized(this) {
            val now2 = System.currentTimeMillis()
            cached?.let { hit ->
                if (hit.cacheKey == cacheKey && hit.token.expiresAtMs - now2 > 120_000L) {
                    return hit.token
                }
            }

            val assertion = buildSignedJwt(account)
            val (code, body) = try {
                OkHttpPost.postForm(
                    OAUTH_TOKEN_URL,
                    mapOf(
                        "grant_type" to GRANT_TYPE_JWT,
                        "assertion" to assertion,
                    ),
                )
            } catch (e: Exception) {
                throw BrainError(
                    lang.t(
                        "Network error authenticating with Google Cloud OAuth: ${e.message}",
                        "Verkkovirhe Google Cloud OAuth -todennuksessa: ${e.message}",
                    )
                )
            }

            val resp = runCatching { JSONObject(body) }.getOrNull()
            val accessToken = resp?.optString("access_token")?.trim().orEmpty()
            val expiresInSec = resp?.optLong("expires_in", 3600L)?.coerceIn(300L, 7200L) ?: 3600L

            if (code !in 200..299 || accessToken.isEmpty()) {
                val errDesc = resp?.optString("error_description")?.takeIf { it.isNotBlank() }
                    ?: resp?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "HTTP $code"
                throw BrainError(
                    lang.t(
                        "Google Cloud authentication failed ($code): $errDesc",
                        "Google Cloud -todennus epäonnistui ($code): $errDesc",
                    )
                )
            }

            val fresh = AccessToken(
                token = accessToken,
                projectId = account.projectId,
                expiresAtMs = System.currentTimeMillis() + expiresInSec * 1000L,
            )
            cached = CachedToken(cacheKey, fresh)
            return fresh
        }
    }

    fun testCredentials(rawJson: String, region: String, lang: Lang): ValidationResult {
        val parsed = parseAndValidate(rawJson, lang)
        if (parsed.isFailure) {
            return ValidationResult(
                ok = false,
                message = parsed.exceptionOrNull()?.message
                    ?: lang.t("Invalid Service Account JSON.", "Virheellinen Service Account JSON."),
            )
        }
        val account = parsed.getOrThrow()
        return try {
            clearTokenCache()
            val token = getAccessToken(rawJson, lang)
            val cleanRegion = sanitizeRegion(region)
            ValidationResult(
                ok = true,
                projectId = token.projectId,
                clientEmail = account.clientEmail,
                message = lang.t(
                    "Vertex AI auth OK ✓ Project \"${token.projectId}\" ($cleanRegion). Ensure Claude is enabled in Model Garden.",
                    "Vertex AI -todennus OK ✓ Projekti \"${token.projectId}\" ($cleanRegion). Varmista että Claude on käytössä Model Gardenissa.",
                ),
            )
        } catch (e: Exception) {
            ValidationResult(
                ok = false,
                projectId = account.projectId,
                clientEmail = account.clientEmail,
                message = e.message ?: lang.t("Authentication failed.", "Todennus epäonnistui."),
            )
        }
    }

    private fun buildSignedJwt(account: ServiceAccount): String {
        val nowSec = System.currentTimeMillis() / 1000L
        val expSec = nowSec + 3600L

        val header = JSONObject().apply {
            put("alg", "RS256")
            put("typ", "JWT")
            if (account.privateKeyId.isNotEmpty()) {
                put("kid", account.privateKeyId)
            }
        }.toString()

        val claims = JSONObject().apply {
            put("iss", account.clientEmail)
            put("sub", account.clientEmail)
            put("scope", CLOUD_PLATFORM_SCOPE)
            put("aud", OAUTH_TOKEN_URL)
            put("iat", nowSec)
            put("exp", expSec)
        }.toString()

        val signingInput = "${base64Url(header.toByteArray(Charsets.UTF_8))}.${base64Url(claims.toByteArray(Charsets.UTF_8))}"
        val privateKey = parseRsaPrivateKey(account.privateKeyPem)
        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signingInput.toByteArray(Charsets.UTF_8))
        }.sign()

        return "$signingInput.${base64Url(sig)}"
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun parseRsaPrivateKey(pem: String): PrivateKey {
        val normalized = pem
            .replace("\\n", "\n")
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace(Regex("\\s+"), "")
        val der = Base64.Default.decode(normalized)
        return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun base64Url(bytes: ByteArray): String =
        Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(bytes)
}
