package com.example.orbi.platform

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.orbi.LicenseState
import com.example.orbi.core.OkHttpPost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Orbi Android license & 1-hour free trial manager.
 * Matches the desktop Stripe + Cloudflare Worker protocol (`orbiassistant.app/api/license`):
 * - Machine-locked via SHA-256(ANDROID_ID | Build.MODEL)[:24].
 * - 1-hour free trial stored in two places (SharedPreferences + noBackupFilesDir/.orbi_ts),
 *   earliest positive timestamp wins.
 * - Online re-check every 7 days; offline grace up to 30 days after last good validation.
 * - Debug builds (`BuildConfig.DEBUG`) bypass lock enforcement while still allowing live
 *   license activation testing in Settings.
 */
class AndroidLicenseManager(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val isDebugBuild: Boolean,
) {
    private val sp = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val backupTsFile = File(appContext.noBackupFilesDir, ".orbi_ts")

    private val _state = MutableStateFlow(
        LicenseState(
            enforced = true,
            valid = true,
            isDebugBypass = isDebugBuild,
        )
    )
    val state: StateFlow<LicenseState> = _state.asStateFlow()

    private var lastNetAttemptMs: Long = 0L
    private var trialTickerJob: Job? = null

    init {
        refreshAsync(forceOnline = false)
    }

    @SuppressLint("HardwareIds")
    fun deviceFingerprint(): String {
        val androidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty().ifBlank { "unknown" }
        val raw = "$androidId|${Build.MODEL.orEmpty()}|${Build.BOARD.orEmpty()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    fun refreshAsync(forceOnline: Boolean = false) {
        scope.launch {
            val evaluated = withContext(Dispatchers.IO) { evaluateStatus(forceOnline) }
            _state.value = evaluated
            updateTrialTicker(evaluated)
        }
    }

    fun activateAsync(rawKey: String) {
        val key = rawKey.trim().uppercase()
        if (key.isEmpty()) {
            _state.update { it.copy(error = "Please enter your Orbi license key.") }
            return
        }
        if (_state.value.busy) return

        _state.update { it.copy(busy = true, error = null) }
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { activateBlocking(key) }
            val evaluated = withContext(Dispatchers.IO) { evaluateStatus(forceOnline = false) }
            _state.value = if (ok) {
                evaluated.copy(busy = false, error = null, message = msg)
            } else {
                evaluated.copy(busy = false, error = msg)
            }
            updateTrialTicker(_state.value)
        }
    }

    private fun updateTrialTicker(current: LicenseState) {
        trialTickerJob?.cancel()
        trialTickerJob = null
        if (!current.isTrial || !current.valid) return

        trialTickerJob = scope.launch {
            while (isActive) {
                delay(15_000L)
                val next = withContext(Dispatchers.IO) { evaluateStatus(forceOnline = false) }
                _state.value = next
                if (!next.isTrial || !next.valid) break
            }
        }
    }

    private fun readBackupTrialStart(): Long = runCatching {
        if (!backupTsFile.isFile) 0L
        else backupTsFile.readText(Charsets.UTF_8).trim().toLongOrNull() ?: 0L
    }.getOrDefault(0L)

    private fun writeBackupTrialStart(tsSec: Long) {
        runCatching {
            backupTsFile.parentFile?.mkdirs()
            backupTsFile.writeText(tsSec.toString(), Charsets.UTF_8)
        }
    }

    private fun resolveTrialStartSec(fp: String, nowSec: Long): Long {
        val prefTs = if (sp.getString("trial_fp", null) == fp) sp.getLong("trial_start", 0L) else 0L
        val fileTs = readBackupTrialStart()
        val candidates = listOf(prefTs, fileTs).filter { it > 0L }
        val earliest = candidates.minOrNull() ?: nowSec
        if (prefTs != earliest || sp.getString("trial_fp", null) != fp) {
            sp.edit()
                .putLong("trial_start", earliest)
                .putString("trial_fp", fp)
                .apply()
        }
        if (fileTs != earliest) {
            writeBackupTrialStart(earliest)
        }
        return earliest
    }

    private fun maskKey(key: String): String {
        val clean = key.trim()
        if (clean.length <= 8) return "••••"
        return "${clean.take(5)}…${clean.takeLast(4)}"
    }

    private fun activateBlocking(key: String): Pair<Boolean, String> {
        val fp = deviceFingerprint()
        val instanceName = "${Build.MODEL.orEmpty().ifBlank { "Android" }}-${fp.take(8)}"
        val payload = JSONObject()
            .put("action", "activate")
            .put("license_key", key)
            .put("machine_fp", fp)
            .put("instance_name", instanceName)
            .toString()

        val (status, rawBody) = try {
            OkHttpPost.post(
                API_URL,
                mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "User-Agent" to "OrbiAndroid/2.0",
                ),
                payload,
            )
        } catch (e: Exception) {
            return false to "Could not reach license server: ${e.message ?: "network error"}"
        }

        val data = runCatching { JSONObject(rawBody) }.getOrNull() ?: JSONObject()
        if (status == 200 && data.optBoolean("activated", false)) {
            val instanceId = data.optString("instance_id", "").trim()
            val tier = data.optString("tier", "standard").trim().lowercase().ifEmpty { "standard" }
            val nowSec = System.currentTimeMillis() / 1000L
            sp.edit()
                .putString("license_key", key)
                .putString("instance_id", instanceId)
                .putString("machine_fp", fp)
                .putString("tier", tier)
                .putLong("last_validated", nowSec)
                .apply()
            val label = if (tier == "pro") "Orbi Pro" else "Orbi"
            return true to "$label activated on this device!"
        }

        val err = data.optString("error", "").trim()
            .ifEmpty { "Invalid license key, or activation limit reached." }
        return false to err
    }

    private fun evaluateStatus(forceOnline: Boolean): LicenseState {
        val fp = deviceFingerprint()
        val nowSec = System.currentTimeMillis() / 1000L

        val key = sp.getString("license_key", null).orEmpty().trim()
        val instanceId = sp.getString("instance_id", null).orEmpty().trim()
        val savedFp = sp.getString("machine_fp", null).orEmpty().trim()

        if (key.isNotEmpty() && instanceId.isNotEmpty() && savedFp == fp) {
            var tier = sp.getString("tier", "standard").orEmpty().lowercase().ifEmpty { "standard" }
            val lastVal = sp.getLong("last_validated", 0L)
            if (!forceOnline && nowSec - lastVal < REVALIDATE_SECONDS) {
                return LicenseState(
                    enforced = true,
                    valid = true,
                    isTrial = false,
                    isDebugBypass = isDebugBuild,
                    tier = tier,
                    maskedKey = maskKey(key),
                    secondsLeft = 0,
                    message = if (tier == "pro") "Pro" else "Licensed",
                )
            }

            val nowMs = System.currentTimeMillis()
            var status: Int? = null
            var data = JSONObject()
            if (forceOnline || nowMs - lastNetAttemptMs >= NET_RETRY_MS) {
                lastNetAttemptMs = nowMs
                val payload = JSONObject()
                    .put("action", "validate")
                    .put("license_key", key)
                    .put("instance_id", instanceId)
                    .put("machine_fp", fp)
                    .toString()
                runCatching {
                    OkHttpPost.post(
                        API_URL,
                        mapOf(
                            "Accept" to "application/json",
                            "Content-Type" to "application/json",
                            "User-Agent" to "OrbiAndroid/2.0",
                        ),
                        payload,
                    )
                }.onSuccess { (code, raw) ->
                    if (code < 500) {
                        status = code
                        data = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                    }
                }
            }

            if (status == 200 && data.optBoolean("valid", false)) {
                tier = data.optString("tier", tier).trim().lowercase().ifEmpty { tier }
                sp.edit()
                    .putString("tier", tier)
                    .putLong("last_validated", nowSec)
                    .apply()
                return LicenseState(
                    enforced = true,
                    valid = true,
                    isTrial = false,
                    isDebugBypass = isDebugBuild,
                    tier = tier,
                    maskedKey = maskKey(key),
                    secondsLeft = 0,
                    message = if (tier == "pro") "Pro" else "Licensed",
                )
            }

            if (status == null && nowSec - lastVal < OFFLINE_GRACE_SECONDS) {
                return LicenseState(
                    enforced = true,
                    valid = true,
                    isTrial = false,
                    isDebugBypass = isDebugBuild,
                    tier = tier,
                    maskedKey = maskKey(key),
                    secondsLeft = 0,
                    message = if (tier == "pro") "Pro (offline)" else "Licensed (offline)",
                )
            }

            if (status == null) {
                return LicenseState(
                    enforced = true,
                    valid = false,
                    isTrial = false,
                    isDebugBypass = isDebugBuild,
                    tier = "none",
                    maskedKey = maskKey(key),
                    secondsLeft = 0,
                    message = "Orbi needs the internet once to check your license.",
                )
            }

            return LicenseState(
                enforced = true,
                valid = false,
                isTrial = false,
                isDebugBypass = isDebugBuild,
                tier = "none",
                maskedKey = maskKey(key),
                secondsLeft = 0,
                message = data.optString("error", "").trim().ifEmpty { "This license is no longer valid." },
            )
        }

        val startSec = resolveTrialStartSec(fp, nowSec)
        val leftSec = (TRIAL_SECONDS - (nowSec - startSec)).coerceAtLeast(0L).toInt()
        if (leftSec > 0) {
            val mins = ((leftSec + 59) / 60).coerceAtLeast(1)
            val leftLabel = if (mins >= 60) {
                val hrs = mins / 60
                val rem = mins % 60
                if (rem > 0) "${hrs}h ${rem}m left" else "${hrs}h left"
            } else {
                "$mins min left"
            }
            return LicenseState(
                enforced = true,
                valid = true,
                isTrial = true,
                isDebugBypass = isDebugBuild,
                tier = "trial",
                maskedKey = null,
                secondsLeft = leftSec,
                message = "24-hour free trial · $leftLabel",
            )
        }

        return LicenseState(
            enforced = true,
            valid = false,
            isTrial = false,
            isDebugBypass = isDebugBuild,
            tier = "none",
            maskedKey = null,
            secondsLeft = 0,
            message = "Your 24-hour free trial has ended. Enter your Orbi license key to continue.",
        )
    }

    companion object {
        const val API_URL = "https://orbiassistant.app/api/license"
        const val BUY_URL = "https://orbiassistant.app/#pricing"
        private const val PREFS_NAME = "orbi_license"
        private const val REVALIDATE_SECONDS = 7L * 24L * 3600L
        private const val OFFLINE_GRACE_SECONDS = 30L * 24L * 3600L
        private const val TRIAL_SECONDS = 24L * 60L * 60L // 24-hour free trial
        private const val NET_RETRY_MS = 15L * 60L * 1000L
    }
}
