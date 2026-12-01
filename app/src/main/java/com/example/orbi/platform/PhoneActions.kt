package com.example.orbi.platform

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.app.SearchManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import android.view.KeyEvent
import com.example.orbi.core.FastCommands
import com.example.orbi.core.NoteStore
import com.example.orbi.core.OfflineMath
import com.example.orbi.core.ToolRunner
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.random.Random

class PhoneActions(private val ctx: Context, private val notes: NoteStore) : ToolRunner {
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var torchEnabled = false
    var onScreenControlStarted: ((toolName: String, opensExternalApp: Boolean) -> Unit)? = null
    var onStepProgress: ((label: String) -> Unit)? = null
    var isCancelled: (() -> Boolean)? = null
    var onBeforeScreenshot: (() -> Unit)? = null
    var onTimerStarted: ((seconds: Int, label: String) -> Unit)? = null
    @Volatile var lastOpenedPackage: String? = null

    override fun run(name: String, args: JSONObject): String {
        fun str(k: String): String = args.optString(k, "").trim()
        fun int(k: String): Int? {
            if (!args.has(k) || args.isNull(k)) return null
            return runCatching { args.getInt(k) }.getOrNull()
                ?: args.optString(k).toDoubleOrNull()?.toInt()
        }

        fun bool(k: String, default: Boolean = false): Boolean {
            if (!args.has(k) || args.isNull(k)) return default
            return runCatching { args.getBoolean(k) }.getOrElse {
                args.optString(k).equals("true", ignoreCase = true)
            }
        }

        return when (name) {
            "open_app" -> openApp(str("name"))
            "open_website" -> openUrl(str("url"))
            "web_search_in_browser" -> openUrl("https://www.google.com/search?q=" + enc(str("query")))
            "play_on_youtube" -> openUrl("https://www.youtube.com/results?search_query=" + enc(str("query")))
            "play_on_spotify" -> playOnSpotify(str("query"))
            "set_volume" -> setVolume(int("percent") ?: return "Missing volume percentage.")
            "volume_adjust" -> adjustVolume(str("direction") != "down", int("step_percent") ?: 15)
            "media_control" -> media(str("action"))
            "toggle_flashlight" -> toggleFlashlight(str("mode").ifEmpty { "toggle" })
            "set_timer" -> setTimer(int("seconds") ?: return "Missing timer duration.", str("label"))
            "set_alarm" -> setAlarm(int("hour") ?: return "Missing alarm hour.", int("minute") ?: 0, str("label"))
            "calculate" -> OfflineMath.evaluate(str("expression")) ?: "Could not calculate \"${str("expression")}\"."
            "clipboard_read" -> readClipboard()
            "clipboard_write" -> writeClipboard(str("text"))
            "open_settings" -> openDeviceSettings(str("page"))
            "flip_coin" -> if (Random.nextBoolean()) "Heads (Kruuna)" else "Tails (Klaava)"
            "roll_dice" -> {
                val sides = (int("sides") ?: 6).coerceIn(2, 1000)
                val roll = Random.nextInt(1, sides + 1)
                "Rolled d$sides: $roll"
            }
            "get_datetime" -> SimpleDateFormat("EEEE, d MMMM yyyy · HH:mm", Locale.getDefault()).format(Date())
            "system_status" -> status()
            "remember" -> notes.add(str("fact"))
            "recall" -> notes.all().let { list ->
                if (list.isEmpty()) "No saved notes yet." else list.joinToString("\n") { "- $it" }
            }
            "read_screen" -> readScreen(bool("include_coordinates", false))
            "capture_screen_vision" -> captureScreenVision()
            "tap_screen" -> tapScreen(str("target"), int("x"), int("y"))
            "drag_screen" -> dragScreen(
                from = str("from").ifEmpty { null },
                to = str("to").ifEmpty { null },
                fromX = int("from_x"),
                fromY = int("from_y"),
                toX = int("to_x"),
                toY = int("to_y"),
                durationMs = int("duration_ms") ?: 480,
            )
            "run_screen_steps" -> runScreenSteps(args)
            "wait" -> waitSeconds(int("seconds") ?: 2)
            "long_press_screen" -> longPressScreen(str("target"))
            "type_text" -> typeText(
                text = args.optString("text", ""),
                field = str("field").ifEmpty { null },
                append = bool("append", false),
                submit = bool("submit", false),
            )
            "paste_text" -> pasteText(
                field = str("field").ifEmpty { null },
                submit = bool("submit", false),
            )
            "clear_text_field" -> clearTextField(str("field").ifEmpty { null })
            "scroll_screen" -> scrollScreen(str("direction") != "up")
            "swipe_screen" -> swipeScreen(str("direction").ifEmpty { "left" })
            "press_home" -> globalAction(AccessibilityService.GLOBAL_ACTION_HOME, "Pressed Home.", "press_home")
            "press_back" -> globalAction(AccessibilityService.GLOBAL_ACTION_BACK, "Pressed Back.", "press_back")
            "open_recents" -> globalAction(AccessibilityService.GLOBAL_ACTION_RECENTS, "Opened Recent Apps.", "open_recents")
            "open_notifications" -> globalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Opened Notifications.", "open_notifications")
            "open_quick_settings" -> globalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Opened Quick Settings.", "open_quick_settings")
            "lock_screen" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                globalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Locked screen.", "lock_screen")
            } else {
                "Locking the screen via accessibility requires Android 9 or newer."
            }
            "take_screenshot" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                globalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "Took screenshot.", "take_screenshot")
            } else {
                "Screenshots via accessibility require Android 9 or newer."
            }
            else -> "Unknown tool: $name"
        }
    }

    private fun toggleFlashlight(mode: String): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "No flashlight found on this device."

            val nextState = when (mode.lowercase()) {
                "on" -> true
                "off" -> false
                else -> !torchEnabled
            }
            cm.setTorchMode(cameraId, nextState)
            torchEnabled = nextState
            if (nextState) "Flashlight turned on." else "Flashlight turned off."
        } catch (e: Exception) {
            "Could not toggle flashlight: ${e.message}"
        }
    }

    private fun adjustVolume(up: Boolean, stepPercent: Int): String {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val currentPct = ((current * 100f) / max).roundToInt()
        val delta = stepPercent.coerceIn(5, 50) * (if (up) 1 else -1)
        val targetPct = (currentPct + delta).coerceIn(0, 100)
        return setVolume(targetPct)
    }

    private fun readClipboard(): String {
        return try {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
            if (text.isNullOrBlank()) {
                "Clipboard is empty (or restricted while app is in background)."
            } else {
                "Clipboard: $text"
            }
        } catch (e: Exception) {
            "Could not read clipboard: ${e.message}"
        }
    }

    private fun writeClipboard(text: String): String {
        if (text.isEmpty()) return "Missing text to copy to clipboard."
        val latch = CountDownLatch(1)
        var err: String? = null
        val runnable = Runnable {
            try {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Orbi", text))
            } catch (e: Exception) {
                err = e.message
            } finally {
                latch.countDown()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            Handler(Looper.getMainLooper()).post(runnable)
            runCatching { latch.await(1500L, TimeUnit.MILLISECONDS) }
        }
        if (err != null) return "Could not copy to clipboard: $err"
        val preview = text.take(60) + if (text.length > 60) "…" else ""
        return "Copied to clipboard: \"$preview\"."
    }

    private fun openDeviceSettings(page: String): String {
        val action = when (page.lowercase()) {
            "wifi" -> AndroidSettings.ACTION_WIFI_SETTINGS
            "bluetooth" -> AndroidSettings.ACTION_BLUETOOTH_SETTINGS
            "display" -> AndroidSettings.ACTION_DISPLAY_SETTINGS
            "sound" -> AndroidSettings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "apps" -> AndroidSettings.ACTION_APPLICATION_SETTINGS
            else -> AndroidSettings.ACTION_SETTINGS
        }
        return start(Intent(action), "Opened ${page.ifEmpty { "device" }} settings.", toolName = "open_settings")
    }

    private fun readScreen(includeCoordinates: Boolean = false): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to read the screen."
        onScreenControlStarted?.invoke("read_screen", false)
        return service.readScreenText(includeCoordinates = includeCoordinates)
    }

    private fun captureScreenVision(): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to view the screen."
        onScreenControlStarted?.invoke("capture_screen_vision", false)
        val b64 = service.captureScreenJpegBase64()
            ?: return "Could not capture screen image (requires Android 11+ with Accessibility Service enabled)."
        return "[[SCREEN_IMAGE_JPEG_BASE64:$b64]]\nLive screenshot of the active Android screen attached."
    }

    private fun tapScreen(target: String, x: Int? = null, y: Int? = null): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to tap items on screen."
        onScreenControlStarted?.invoke("tap_screen", false)
        if (x != null && y != null) {
            return if (service.tapPoint(x, y)) "Tapped ($x, $y)." else "Could not tap ($x, $y)."
        }
        if (target.isEmpty()) return "Missing target text or (x, y) coordinates to tap."
        return if (service.tapText(target)) "Tapped \"$target\"." else "Could not find \"$target\" on screen."
    }

    private fun dragScreen(
        from: String?,
        to: String?,
        fromX: Int?,
        fromY: Int?,
        toX: Int?,
        toY: Int?,
        durationMs: Int,
    ): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to drag items on screen."
        onScreenControlStarted?.invoke("drag_screen", false)
        return service.dragScreen(
            from = from,
            to = to,
            fromX = fromX,
            fromY = fromY,
            toX = toX,
            toY = toY,
            durationMs = durationMs,
        ).second
    }

    private fun sleepInterruptibly(totalMs: Long) {
        if (totalMs <= 0L || Looper.myLooper() == Looper.getMainLooper()) return
        var remaining = totalMs
        while (remaining > 0L) {
            if (isCancelled?.invoke() == true || Thread.currentThread().isInterrupted) {
                throw CancellationException("Stopped by user")
            }
            val chunk = minOf(remaining, 50L)
            try {
                Thread.sleep(chunk)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw CancellationException("Stopped by user")
            }
            remaining -= chunk
        }
    }

    private fun runScreenSteps(args: JSONObject): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to run screen steps."
        val rawSteps = mutableListOf<Any>()
        val arr = args.optJSONArray("steps")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.opt(i) ?: continue
                if (item is JSONObject || item is String) rawSteps.add(item)
            }
        } else {
            val rawStr = args.optString("steps", "").trim()
            if (rawStr.isNotEmpty()) {
                rawStr.split('\n', ';')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .forEach { rawSteps.add(it) }
            }
        }
        if (rawSteps.isEmpty()) return "No steps provided for run_screen_steps."

        val capped = rawSteps.take(60)
        val total = capped.size
        val delayMs = args.optInt("delay_ms", 350).coerceIn(50, 3000).toLong()
        val continueOnError = args.optBoolean("continue_on_error", false)

        onScreenControlStarted?.invoke("run_screen_steps", false)

        var completed = 0
        val failures = mutableListOf<String>()
        for (idx in capped.indices) {
            if (isCancelled?.invoke() == true || Thread.currentThread().isInterrupted) {
                throw CancellationException("Stopped by user")
            }
            val item = capped[idx]
            val stepNum = idx + 1
            val label = when (item) {
                is String -> item.trim()
                is JSONObject -> formatStepObjectLabel(item)
                else -> item.toString()
            }
            onStepProgress?.invoke("Step $stepNum/$total: $label")

            val (ok, msg) = executeSingleBatchStep(service, item)
            if (ok) {
                completed++
            } else {
                val failLine = "step $stepNum ($label): $msg"
                failures.add(failLine)
                if (!continueOnError) {
                    return "Completed $completed/$total steps. Stopped at $failLine"
                }
            }

            if (idx < total - 1) {
                sleepInterruptibly(delayMs)
            }
        }

        return if (failures.isEmpty()) {
            "Completed all $completed/$total screen steps."
        } else {
            "Completed $completed/$total screen steps with ${failures.size} failure(s): ${failures.take(3).joinToString("; ")}"
        }
    }

    private fun formatStepObjectLabel(obj: JSONObject): String {
        val action = obj.optString("action", "").trim().lowercase()
            .ifEmpty { if (obj.has("from") || obj.has("from_x")) "drag" else "tap" }
        return when (action) {
            "drag", "drag_screen" -> {
                val from = obj.optString("from", "").trim().ifEmpty { "(${obj.optInt("from_x")},${obj.optInt("from_y")})" }
                val to = obj.optString("to", "").trim().ifEmpty { "(${obj.optInt("to_x")},${obj.optInt("to_y")})" }
                "drag $from -> $to"
            }
            "tap", "tap_screen" -> "tap ${obj.optString("target", "").trim().ifEmpty { "(${obj.optInt("x")},${obj.optInt("y")})" }}"
            "long_press", "long_press_screen" -> "long_press ${obj.optString("target", "").trim()}"
            "type", "type_text" -> "type ${obj.optString("text", "").take(24)}"
            "scroll", "scroll_screen" -> "scroll ${obj.optString("direction", "down")}"
            "swipe", "swipe_screen" -> "swipe ${obj.optString("direction", "left")}"
            "wait" -> "wait ${obj.optInt("ms", obj.optInt("seconds", 1) * 1000)}ms"
            "back", "press_back" -> "back"
            else -> action
        }
    }

    private fun executeSingleBatchStep(
        service: OrbiAccessibilityService,
        item: Any,
    ): Pair<Boolean, String> {
        if (item is JSONObject) {
            fun optIntOrNull(k: String): Int? =
                if (!item.has(k) || item.isNull(k)) null else item.optString(k, "").trim().toIntOrNull()
            val action = item.optString("action", "").trim().lowercase()
                .ifEmpty { if (item.has("from") || item.has("from_x")) "drag" else "tap" }
            return when (action) {
                "drag", "drag_screen" -> service.dragScreen(
                    from = item.optString("from", "").trim().ifEmpty { null },
                    to = item.optString("to", "").trim().ifEmpty { null },
                    fromX = optIntOrNull("from_x"),
                    fromY = optIntOrNull("from_y"),
                    toX = optIntOrNull("to_x"),
                    toY = optIntOrNull("to_y"),
                    durationMs = optIntOrNull("duration_ms") ?: 480,
                )
                "tap", "tap_screen" -> {
                    val x = optIntOrNull("x")
                    val y = optIntOrNull("y")
                    val target = item.optString("target", "").trim()
                    if (x != null && y != null) {
                        val ok = service.tapPoint(x, y)
                        ok to if (ok) "Tapped ($x, $y)." else "Could not tap ($x, $y)."
                    } else if (target.isNotEmpty()) {
                        val ok = service.tapText(target)
                        ok to if (ok) "Tapped \"$target\"." else "Could not find \"$target\" on screen."
                    } else {
                        false to "Missing tap target."
                    }
                }
                "long_press", "long_press_screen" -> {
                    val target = item.optString("target", "").trim()
                    if (target.isEmpty()) false to "Missing long_press target."
                    else {
                        val ok = service.longPressText(target)
                        ok to if (ok) "Long-pressed \"$target\"." else "Could not find \"$target\" on screen."
                    }
                }
                "type", "type_text" -> service.typeTextIntoField(
                    text = item.optString("text", ""),
                    fieldHint = item.optString("field", "").trim().ifEmpty { null },
                    append = item.optBoolean("append", false),
                    submit = item.optBoolean("submit", false),
                )
                "scroll", "scroll_screen" -> {
                    val forward = item.optString("direction", "down").trim().lowercase() != "up"
                    val ok = service.scroll(forward)
                    ok to if (ok) "Scrolled." else "Could not scroll screen."
                }
                "swipe", "swipe_screen" -> {
                    val dir = item.optString("direction", "left").trim().lowercase()
                    val ok = service.swipeDirection(dir)
                    ok to if (ok) "Swiped $dir." else "Could not swipe $dir."
                }
                "wait" -> {
                    val ms = optIntOrNull("ms")?.toLong()
                        ?: (optIntOrNull("seconds")?.toLong()?.times(1000L) ?: 500L)
                    sleepInterruptibly(ms.coerceIn(50L, 10_000L))
                    true to "Waited ${ms}ms."
                }
                "back", "press_back" -> {
                    val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    ok to if (ok) "Pressed Back." else "Could not press Back."
                }
                else -> false to "Unknown step action '$action'."
            }
        }

        val raw = (item as? String)?.trim().orEmpty()
        if (raw.isEmpty()) return false to "Empty step."
        val cleaned = raw.replace(Regex("""^\d+[.)]\s*"""), "").trim()
        val lower = cleaned.lowercase()

        // wait <ms> / wait <n>s
        if (lower.startsWith("wait")) {
            val arg = lower.removePrefix("wait").trim()
            val ms = when {
                arg.endsWith("ms") -> arg.removeSuffix("ms").trim().toLongOrNull() ?: 500L
                arg.endsWith("s") -> ((arg.removeSuffix("s").trim().toDoubleOrNull() ?: 1.0) * 1000.0).toLong()
                else -> {
                    val n = arg.toLongOrNull() ?: 500L
                    if (n in 1L..15L) n * 1000L else n
                }
            }
            sleepInterruptibly(ms.coerceIn(50L, 10_000L))
            return true to "Waited ${ms}ms."
        }

        if (lower == "back" || lower == "press_back" || lower == "press back") {
            val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return ok to if (ok) "Pressed Back." else "Could not press Back."
        }

        if (lower.startsWith("scroll")) {
            val forward = !lower.contains("up")
            val ok = service.scroll(forward)
            return ok to if (ok) "Scrolled." else "Could not scroll screen."
        }

        if (lower.startsWith("swipe")) {
            val dir = lower.removePrefix("swipe").trim().ifEmpty { "left" }
            val ok = service.swipeDirection(dir)
            return ok to if (ok) "Swiped $dir." else "Could not swipe $dir."
        }

        if (lower.startsWith("long_press ") || lower.startsWith("long press ")) {
            val target = cleaned.substringAfter(' ').removePrefix("press ").trim().trim('"', '\'')
            val ok = service.longPressText(target)
            return ok to if (ok) "Long-pressed \"$target\"." else "Could not find \"$target\" on screen."
        }

        if (lower.startsWith("tap ")) {
            val arg = cleaned.substringAfter(' ').trim()
            val coord = Regex("""^(\d+)\s*,\s*(\d+)$""").matchEntire(arg)
            return if (coord != null) {
                val x = coord.groupValues[1].toInt()
                val y = coord.groupValues[2].toInt()
                val ok = service.tapPoint(x, y)
                ok to if (ok) "Tapped ($x, $y)." else "Could not tap ($x, $y)."
            } else {
                val target = arg.trim('"', '\'')
                val ok = service.tapText(target)
                ok to if (ok) "Tapped \"$target\"." else "Could not find \"$target\" on screen."
            }
        }

        if (lower.startsWith("type ")) {
            val rest = cleaned.substringAfter(' ').trim()
            val inIdx = rest.lastIndexOf(" in ", ignoreCase = true)
            val text = (if (inIdx > 0) rest.substring(0, inIdx) else rest).trim().trim('"', '\'')
            val field = if (inIdx > 0) rest.substring(inIdx + 4).trim().trim('"', '\'').ifEmpty { null } else null
            return service.typeTextIntoField(text = text, fieldHint = field, append = false, submit = false)
        }

        // drag <from> -> <to> | drag <from> to <to> | <from> + <to> | <from> -> <to>
        val dragBody = when {
            lower.startsWith("drag ") -> cleaned.substring(5).trim()
            else -> cleaned
        }
        val arrowMatch = Regex("""^(.+?)\s*(?:->|→|=>|\+|onto|\bto\b)\s*(.+)$""", RegexOption.IGNORE_CASE).matchEntire(dragBody)
        if (arrowMatch != null) {
            val from = arrowMatch.groupValues[1].trim().trim('"', '\'')
            val to = arrowMatch.groupValues[2].trim().trim('"', '\'')
                .substringBefore('=').trim()
            if (from.isNotEmpty() && to.isNotEmpty()) {
                return service.dragScreen(
                    from = from,
                    to = to,
                    fromX = null,
                    fromY = null,
                    toX = null,
                    toY = null,
                    durationMs = 480,
                )
            }
        }

        return false to "Could not parse step '$cleaned'."
    }

    private fun waitSeconds(seconds: Int): String {
        val clamped = seconds.coerceIn(1, 10)
        sleepInterruptibly(clamped * 1000L)
        return "Waited ${clamped}s."
    }

    private fun longPressScreen(target: String): String {
        if (target.isEmpty()) return "Missing target text to long-press."
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to long-press items on screen."
        onScreenControlStarted?.invoke("long_press_screen", false)
        return if (service.longPressText(target)) "Long-pressed \"$target\"." else "Could not find \"$target\" on screen."
    }

    private fun typeText(text: String, field: String?, append: Boolean, submit: Boolean): String {
        if (text.isEmpty()) return "Missing text to type."
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to type into text boxes."
        onScreenControlStarted?.invoke("type_text", false)
        return service.typeTextIntoField(text, field, append, submit).second
    }

    private fun pasteText(field: String?, submit: Boolean): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to paste into text boxes."
        onScreenControlStarted?.invoke("paste_text", false)
        return service.pasteIntoField(field, submit).second
    }

    private fun clearTextField(field: String?): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to clear text boxes."
        onScreenControlStarted?.invoke("clear_text_field", false)
        return service.clearTextField(field).second
    }

    private fun scrollScreen(forward: Boolean): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to scroll."
        onScreenControlStarted?.invoke("scroll_screen", false)
        val ok = service.scroll(forward)
        return if (ok) "Scrolled ${if (forward) "down" else "up"}." else "Could not scroll screen."
    }

    private fun swipeScreen(direction: String): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility to swipe."
        onScreenControlStarted?.invoke("swipe_screen", false)
        val ok = service.swipeDirection(direction)
        return if (ok) "Swiped ${direction.lowercase()}." else "Could not swipe screen."
    }

    private fun globalAction(action: Int, okMessage: String, toolName: String): String {
        val service = OrbiAccessibilityService.instance
            ?: return "Accessibility Service is off. Enable Orbi in Settings > Accessibility for navigation actions."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            action == AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
        ) {
            onBeforeScreenshot?.invoke()
            runCatching { Thread.sleep(150L) }
            val done = service.performGlobal(action)
            return if (done) okMessage else "Failed to perform action."
        }
        onScreenControlStarted?.invoke(toolName, true)
        val done = service.performGlobal(action)
        return if (done) okMessage else "Failed to perform action."
    }

    fun canOpenAppOrSite(spoken: String): Boolean {
        if (spoken.isBlank()) return false
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = runCatching { pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL) }.getOrDefault(emptyList())
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        val want = spoken.lowercase(Locale.getDefault()).removeSuffix(" app").removeSuffix(" sovellus").trim()
        val hit = apps.firstOrNull { it.first.lowercase() == want }
            ?: apps.firstOrNull { it.first.lowercase().startsWith(want) }
            ?: apps.firstOrNull { it.first.lowercase().contains(want) }
            ?: apps.firstOrNull { it.second.lowercase().contains(want.replace(" ", "")) }
        if (hit != null && pm.getLaunchIntentForPackage(hit.second) != null) return true
        return FastCommands.SITES[want] != null
    }

    private fun playOnSpotify(query: String): String {
        if (query.isEmpty()) return "Missing song or artist to play on Spotify."
        val spotifyPkg = "com.spotify.music"
        lastOpenedPackage = spotifyPkg
        val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage(spotifyPkg)
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pm = ctx.packageManager
        if (playIntent.resolveActivity(pm) != null) {
            return start(playIntent, "Playing \"$query\" on Spotify.", toolName = "play_on_spotify")
        }
        val searchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${enc(query)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (searchIntent.resolveActivity(pm) != null) {
            return start(searchIntent, "Opened Spotify search for \"$query\".", toolName = "play_on_spotify")
        }
        return openUrl("https://open.spotify.com/search/${enc(query)}")
    }

    private fun openApp(spoken: String): String {
        lastOpenedPackage = null
        if (spoken.isEmpty()) return "Missing app name."
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, PackageManager.MATCH_ALL)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        val want = spoken.lowercase(Locale.getDefault()).removeSuffix(" app").removeSuffix(" sovellus").trim()
        val hit = apps.firstOrNull { it.first.lowercase() == want }
            ?: apps.firstOrNull { it.first.lowercase().startsWith(want) }
            ?: apps.firstOrNull { it.first.lowercase().contains(want) }
            ?: apps.firstOrNull { it.second.lowercase().contains(want.replace(" ", "")) }
        if (hit != null) {
            val intent = pm.getLaunchIntentForPackage(hit.second)
            if (intent != null) {
                lastOpenedPackage = hit.second
                return start(intent, "Opened ${hit.first}.", toolName = "open_app")
            }
        }
        val site = FastCommands.SITES[want]
        if (site != null) return openUrl(site)
        return "No app called \"$spoken\" is installed on this phone."
    }

    private fun openUrl(raw: String): String {
        if (raw.isEmpty()) return "Missing URL."
        val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        val res = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)), "Opened $url", toolName = "open_website")
        // Give the browser a moment to enter foreground and render initial DOM when Accessibility is active
        if (OrbiAccessibilityService.isEnabled && Looper.myLooper() != Looper.getMainLooper()) {
            runCatching { Thread.sleep(1500L) }
        }
        return res
    }

    private fun setVolume(percent: Int): String {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val p = percent.coerceIn(0, 100)
        val targetIdx = ((max * p) / 100f).roundToInt().coerceIn(0, max)

        runCatching {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, AudioManager.FLAG_SHOW_UI)
        }
        var actualIdx = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (actualIdx != targetIdx) {
            runCatching {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
            }
            actualIdx = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        }

        // Fallback when called from background / floating popup while another app holds audio focus:
        // briefly request transient audio focus and apply via setStreamVolume / adjustStreamVolume.
        if (actualIdx != targetIdx) {
            val focusReq = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .build()
            } else null

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                    runCatching { audio.requestAudioFocus(focusReq) }
                }
                runCatching {
                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, targetIdx, 0)
                }
                actualIdx = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                var guard = 0
                while (actualIdx != targetIdx && guard++ < max) {
                    val dir = if (actualIdx < targetIdx) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                    runCatching { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
                    val nextIdx = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (nextIdx == actualIdx) break
                    actualIdx = nextIdx
                }
            } finally {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusReq != null) {
                    runCatching { audio.abandonAudioFocusRequest(focusReq) }
                }
            }
        }

        val actualPct = ((actualIdx * 100f) / max).roundToInt()
        return when {
            actualIdx < targetIdx && p >= 65 ->
                "Media volume set to $actualPct% (requested $p% — Android safe-volume limit may cap high volume with headphones)."
            actualIdx != targetIdx ->
                "Media volume is $actualPct% (Android blocked changing volume to $p% while another app had foreground focus)."
            else ->
                "Media volume set to $actualPct%."
        }
    }

    private fun dispatchMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audio.dispatchMediaKeyEvent(KeyEvent(now, now + 40L, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun media(action: String): String {
        val code = when (action) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        dispatchMediaKey(code)
        // If starting playback (e.g. right after launching Spotify), retry PLAY once if audio hasn't started yet
        if (action == "play" && !audio.isMusicActive) {
            runCatching { Thread.sleep(1300L) }
            if (!audio.isMusicActive) {
                dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            }
        }
        return "Sent $action to media player."
    }

    private fun setTimer(seconds: Int, label: String): String {
        if (seconds <= 0) return "Timer needs a positive duration."
        // Always register Orbi's compact floating countdown chip
        onTimerStarted?.invoke(seconds, label)

        // Also notify system Clock app when available
        val intent = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (label.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

        val formatted = formatDuration(seconds)
        return if (label.isNotBlank()) "Timer started: $formatted ($label)." else "Timer started: $formatted."
    }

    private fun setAlarm(hour: Int, minute: Int, label: String): String {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (label.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        return start(intent, "Alarm set for %02d:%02d.".format(h, m))
    }

    private fun status(): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        val st = StatFs(Environment.getDataDirectory().path)
        val freeGb = st.availableBytes / 1_000_000_000.0
        val totalGb = st.totalBytes / 1_000_000_000.0
        val freeStr = String.format(Locale.US, "%.1f", freeGb)
        val totalStr = String.format(Locale.US, "%.1f", totalGb)
        val chargeTag = if (charging) " (charging)" else ""
        return "Battery: $level%$chargeTag. Storage: $freeStr GB free of $totalStr GB."
    }

    private fun start(intent: Intent, ok: String, toolName: String? = null): String = try {
        if (toolName != null) {
            onScreenControlStarted?.invoke(toolName, true)
        }
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ok
    } catch (_: ActivityNotFoundException) {
        "No app on this phone can handle that action."
    } catch (e: SecurityException) {
        "Android blocked that action: ${e.message}"
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    companion object {
        fun formatDuration(seconds: Int): String {
            val h = seconds / 3600
            val m = (seconds % 3600) / 60
            val s = seconds % 60
            return buildString {
                if (h > 0) append("${h}h ")
                if (m > 0) append("${m}m ")
                if (s > 0 || isEmpty()) append("${s}s")
            }.trim()
        }
    }
}
