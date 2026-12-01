package com.example.orbi.platform

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.example.orbi.core.ScreenElementMatcher
import com.example.orbi.core.ScreenNodeCandidate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot
import kotlin.math.roundToInt

class OrbiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _enabledFlow.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString()?.trim().orEmpty()
        if (pkg.isEmpty() || pkg == packageName || pkg == "com.android.systemui") return
        val type = ev.eventType
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            _foregroundPackage.value = pkg
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (instance == this) {
            instance = null
            _enabledFlow.value = false
        }
    }

    private fun getUnderlyingRoot(): AccessibilityNodeInfo? {
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        val fgPkg = _foregroundPackage.value
        val candidates = windowList
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .mapNotNull { w ->
                val root = w.root ?: return@mapNotNull null
                val pkg = root.packageName?.toString().orEmpty()
                if (pkg.isEmpty() || pkg == packageName || pkg == "com.android.systemui") {
                    return@mapNotNull null
                }
                Triple(w, root, pkg)
            }
            .sortedWith(
                compareByDescending<Triple<AccessibilityWindowInfo, AccessibilityNodeInfo, String>> { it.first.isActive }
                    .thenByDescending { !fgPkg.isNullOrBlank() && it.third == fgPkg }
                    .thenByDescending { it.first.layer }
            )

        val picked = candidates.firstOrNull()?.second ?: rootInActiveWindow ?: return null
        runCatching { picked.refresh() }
        return picked
    }

    fun captureScreenJpegBase64(maxDim: Int = 1080, quality: Int = 72): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val resultRef = AtomicReference<String?>(null)
        val latch = CountDownLatch(1)
        OrbiScreenIndicatorOverlay.hideImmediately(this)
        OrbiFloatingOverlay.setTouchPassThroughSync(this, true)
        return try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hw = screenshot.hardwareBuffer
                            val cs = screenshot.colorSpace
                            val wrapped = Bitmap.wrapHardwareBuffer(hw, cs)
                            hw.close()
                            if (wrapped != null) {
                                val soft = wrapped.copy(Bitmap.Config.ARGB_8888, false)
                                wrapped.recycle()
                                if (soft != null) {
                                    val w = soft.width
                                    val h = soft.height
                                    val scaled = if (w > maxDim || h > maxDim) {
                                        val ratio = maxDim.toFloat() / maxOf(w, h).toFloat()
                                        Bitmap.createScaledBitmap(
                                            soft,
                                            (w * ratio).roundToInt().coerceAtLeast(1),
                                            (h * ratio).roundToInt().coerceAtLeast(1),
                                            true,
                                        ).also { if (it !== soft) soft.recycle() }
                                    } else {
                                        soft
                                    }
                                    val baos = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                                    scaled.recycle()
                                    resultRef.set(Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP))
                                }
                            }
                        } catch (_: Throwable) {
                        } finally {
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                },
            )
            latch.await(4, TimeUnit.SECONDS)
            resultRef.get()
        } catch (_: Throwable) {
            null
        } finally {
            OrbiFloatingOverlay.setTouchPassThroughSync(this, false)
        }
    }

    fun readScreenText(includeCoordinates: Boolean = false): String {
        val root = getUnderlyingRoot() ?: return "Could not read screen content (no active window)."
        OrbiScreenIndicatorOverlay.showScan(this)
        val sb = StringBuilder()
        val dm = resources.displayMetrics
        if (includeCoordinates) {
            sb.append("[Screen: ").append(dm.widthPixels).append('x').append(dm.heightPixels).append("]\n")
        }
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            val appLabel = runCatching {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString().trim()
            }.getOrNull()?.takeIf { it.isNotBlank() }
            if (appLabel != null) {
                sb.append("[Active app: ").append(appLabel).append("]\n")
            }
        }
        if (includeCoordinates) {
            val entries = collectVisibleEntries(root, dm.widthPixels, dm.heightPixels)
            for (entry in entries) {
                sb.append(entry.displayText)
                    .append(" @(")
                    .append(entry.bounds.centerX())
                    .append(", ")
                    .append(entry.bounds.centerY())
                    .append(")\n")
            }
        } else {
            var visited = 0
            collectText(root, sb, depth = 0) { visited++ < MAX_NODES }
        }
        val result = sb.toString().trim()
        return if (result.isEmpty()) "Screen is empty or text could not be read." else result.take(MAX_SCREEN_CHARS)
    }

    private data class VisibleNodeEntry(
        val node: AccessibilityNodeInfo,
        val rawLabel: String,
        val displayText: String,
        val coreKey: String,
        val bounds: Rect,
    )

    private fun collectVisibleEntries(
        root: AccessibilityNodeInfo,
        screenW: Int,
        screenH: Int,
    ): List<VisibleNodeEntry> {
        val rawList = mutableListOf<VisibleNodeEntry>()
        var visited = 0

        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || visited++ > MAX_NODES) return
            if (node.isVisibleToUser) {
                val text = node.text?.toString()?.trim()
                val desc = node.contentDescription?.toString()?.trim()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.trim()
                } else null
                val editable = isEditableNode(node)
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val onScreen = !rect.isEmpty &&
                    rect.width() > 2 &&
                    rect.height() > 2 &&
                    rect.right > 0 &&
                    rect.bottom > 0 &&
                    rect.left < screenW &&
                    rect.top < screenH

                if (onScreen) {
                    if (editable) {
                        val label = hint?.takeIf { it.isNotEmpty() }
                            ?: desc?.takeIf { it.isNotEmpty() }
                            ?: text?.takeIf { it.isNotEmpty() }
                            ?: "input"
                        val valuePart = if (!text.isNullOrEmpty() && text != hint) " = \"$text\"" else ""
                        val disp = "[TextBox: $label$valuePart]"
                        rawList.add(
                            VisibleNodeEntry(
                                node = node,
                                rawLabel = label,
                                displayText = disp,
                                coreKey = "textbox:${ScreenElementMatcher.cleanCoreText(label)}",
                                bounds = rect,
                            )
                        )
                    } else {
                        val chosen = text?.takeIf { it.isNotEmpty() } ?: desc?.takeIf { it.isNotEmpty() }
                        if (chosen != null) {
                            val core = ScreenElementMatcher.cleanCoreText(chosen).ifEmpty { chosen.lowercase() }
                            rawList.add(
                                VisibleNodeEntry(
                                    node = node,
                                    rawLabel = chosen,
                                    displayText = chosen.replace('\n', ' '),
                                    coreKey = core,
                                    bounds = rect,
                                )
                            )
                        }
                    }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
            }
        }

        walk(root, 0)

        // Deduplicate wrapper + child pairs sharing the same core text & overlapping bounds
        val deduped = mutableListOf<VisibleNodeEntry>()
        val minDupDistPx = 38f * resources.displayMetrics.density
        for (item in rawList) {
            val dupIdx = deduped.indexOfFirst { prev ->
                prev.coreKey == item.coreKey && (
                    prev.bounds.contains(item.bounds) ||
                        item.bounds.contains(prev.bounds) ||
                        hypot(
                            (prev.bounds.centerX() - item.bounds.centerX()).toFloat(),
                            (prev.bounds.centerY() - item.bounds.centerY()).toFloat(),
                        ) < minDupDistPx
                    )
            }
            if (dupIdx < 0) {
                deduped.add(item)
            } else {
                val prev = deduped[dupIdx]
                // Prefer richer label (e.g. "💧 Water" over "Water") while keeping tighter clickable bounds
                if (item.rawLabel.length > prev.rawLabel.length && item.rawLabel.length <= prev.rawLabel.length + 6) {
                    deduped[dupIdx] = item
                }
            }
        }

        return deduped.sortedWith(
            compareBy<VisibleNodeEntry> { it.bounds.centerY() / 18 }
                .thenBy { it.bounds.centerX() }
        )
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        sb: StringBuilder,
        depth: Int,
        canContinue: () -> Boolean,
    ) {
        if (depth > MAX_DEPTH || !canContinue()) return
        val text = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.trim()
        } else null
        val editable = isEditableNode(node)
        if (editable) {
            val label = hint?.takeIf { it.isNotEmpty() }
                ?: desc?.takeIf { it.isNotEmpty() }
                ?: text?.takeIf { it.isNotEmpty() }
                ?: "input"
            val valuePart = if (!text.isNullOrEmpty() && text != hint) " = \"$text\"" else ""
            sb.append("[TextBox: ").append(label).append(valuePart).append("]\n")
        } else if (!text.isNullOrEmpty()) {
            sb.append(text).append('\n')
        } else if (!desc.isNullOrEmpty()) {
            sb.append(desc).append('\n')
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectText(child, sb, depth + 1, canContinue)
        }
    }

    private fun isEditableNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isEditable) return true
        val cls = node.className?.toString().orEmpty()
        return cls.contains("EditText", ignoreCase = true) ||
            cls.contains("AutoCompleteTextView", ignoreCase = true)
    }

    private fun nodeMatchesField(node: AccessibilityNodeInfo, targetLower: String): Boolean {
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.lowercase().orEmpty()
        } else ""
        val viewId = node.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
        return text.contains(targetLower) ||
            desc.contains(targetLower) ||
            hint.contains(targetLower) ||
            viewId.contains(targetLower)
    }

    private fun findEditableNode(root: AccessibilityNodeInfo, fieldHint: String?): AccessibilityNodeInfo? {
        val targetLower = fieldHint?.trim()?.lowercase().orEmpty()
        val editables = mutableListOf<AccessibilityNodeInfo>()
        var visited = 0
        fun collectEditables(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > MAX_DEPTH || visited++ > MAX_NODES) return
            if (isEditableNode(node) && node.isVisibleToUser) {
                editables.add(node)
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                collectEditables(child, depth + 1)
            }
        }
        collectEditables(root, 0)

        if (targetLower.isNotEmpty()) {
            editables.firstOrNull { nodeMatchesField(it, targetLower) }?.let { return it }
            // Check parent labels for Compose / custom input wrappers
            editables.firstOrNull { ed ->
                val parent = ed.parent
                parent != null && nodeMatchesField(parent, targetLower)
            }?.let { return it }
        }

        val focused = runCatching { root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }.getOrNull()
        if (focused != null && isEditableNode(focused) && focused.packageName != packageName) {
            return focused
        }
        return editables.firstOrNull()
    }

    private fun showBoundsIndicator(node: AccessibilityNodeInfo, label: String) {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            val cx = rect.centerX().toFloat()
            val cy = rect.centerY().toFloat()
            OrbiFloatingOverlay.avoidPointIfCovering(this, cx, cy)
            OrbiScreenIndicatorOverlay.showTap(this, rect, cx, cy, label)
        } else {
            OrbiScreenIndicatorOverlay.showActionPulse(this, label)
        }
    }

    private fun setClipboardSync(text: String): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val runnable = Runnable {
            ok = runCatching {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Orbi", text))
                true
            }.getOrDefault(false)
            latch.countDown()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            Handler(Looper.getMainLooper()).post(runnable)
            runCatching { latch.await(1500L, TimeUnit.MILLISECONDS) }
        }
        return ok
    }

    private fun readClipboardSync(): String? {
        val latch = CountDownLatch(1)
        var value: String? = null
        val runnable = Runnable {
            value = runCatching {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            }.getOrNull()
            latch.countDown()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run()
        } else {
            Handler(Looper.getMainLooper()).post(runnable)
            runCatching { latch.await(1500L, TimeUnit.MILLISECONDS) }
        }
        return value
    }

    private fun submitEditableNode(root: AccessibilityNodeInfo, node: AccessibilityNodeInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val imeActionId = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            if (node.performAction(imeActionId)) return true
        }
        // Fallback: tap a visible Send / Search / Go / Submit button if present
        val submitWords = listOf("send", "search", "go", "submit", "lähetä", "hae")
        for (word in submitWords) {
            if (findAndClickNode(root, word, word, depth = 0)) return true
        }
        return false
    }

    fun typeTextIntoField(
        text: String,
        fieldHint: String? = null,
        append: Boolean = false,
        submit: Boolean = false,
    ): Pair<Boolean, String> {
        val root = getUnderlyingRoot()
            ?: return false to "Could not find active app window to type into."
        val target = findEditableNode(root, fieldHint)
            ?: return false to if (!fieldHint.isNullOrBlank()) {
                "Could not find a text box matching \"$fieldHint\" on screen."
            } else {
                "No text box is visible or focused on screen. Tap a text box first, then ask Orbi to type."
            }

        showBoundsIndicator(target, "Type")
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val existing = target.text?.toString().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            target.hintText?.toString().orEmpty()
        } else ""
        val effectiveExisting = if (existing == hint) "" else existing
        val finalText = if (append && effectiveExisting.isNotEmpty()) {
            "$effectiveExisting$text"
        } else {
            text
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        var typed = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        // Fallback for WebViews / custom editors that reject ACTION_SET_TEXT: paste via clipboard
        if (!typed) {
            if (setClipboardSync(if (append) text else finalText)) {
                if (!append && effectiveExisting.isNotEmpty()) {
                    val selArgs = Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, effectiveExisting.length)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                }
                typed = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            }
        }

        if (!typed) {
            return false to "This text box blocked automated typing."
        }
        val submitted = if (submit) submitEditableNode(root, target) else false
        val preview = text.take(60) + if (text.length > 60) "…" else ""
        return true to if (submitted) {
            "Typed \"$preview\" and submitted."
        } else {
            "Typed \"$preview\" into the text box."
        }
    }

    fun pasteIntoField(fieldHint: String? = null, submit: Boolean = false): Pair<Boolean, String> {
        val root = getUnderlyingRoot()
            ?: return false to "Could not find active app window to paste into."
        val target = findEditableNode(root, fieldHint)
            ?: return false to if (!fieldHint.isNullOrBlank()) {
                "Could not find a text box matching \"$fieldHint\" on screen."
            } else {
                "No text box is visible or focused on screen to paste into."
            }

        showBoundsIndicator(target, "Paste")
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        var pasted = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (!pasted) {
            val clipText = readClipboardSync()
            if (!clipText.isNullOrEmpty()) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, clipText)
                }
                pasted = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }
        if (!pasted) {
            return false to "Could not paste clipboard into the text box (clipboard may be empty or blocked)."
        }
        val submitted = if (submit) submitEditableNode(root, target) else false
        return true to if (submitted) "Pasted clipboard and submitted." else "Pasted clipboard into the text box."
    }

    fun clearTextField(fieldHint: String? = null): Pair<Boolean, String> {
        val root = getUnderlyingRoot()
            ?: return false to "Could not find active app window."
        val target = findEditableNode(root, fieldHint)
            ?: return false to "No text box found on screen to clear."

        showBoundsIndicator(target, "Clear")
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        val cleared = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return if (cleared) {
            true to "Cleared the text box."
        } else {
            false to "Could not clear this text box."
        }
    }

    private fun dispatchGestureSync(
        gesture: GestureDescription,
        timeoutMs: Long = 1600L,
        settleMs: Long = 120L,
    ): Boolean {
        val onMainLooper = Looper.myLooper() == Looper.getMainLooper()
        if (onMainLooper) {
            return dispatchGesture(gesture, null, null)
        }
        OrbiFloatingOverlay.setTouchPassThroughSync(this, true)
        return try {
            val latch = CountDownLatch(1)
            var completed = false
            val callback = object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    completed = true
                    latch.countDown()
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    completed = false
                    latch.countDown()
                }
            }
            val accepted = dispatchGesture(gesture, callback, Handler(Looper.getMainLooper()))
            if (!accepted) return false
            val finishedInTime = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (settleMs > 0L) {
                runCatching { Thread.sleep(settleMs) }
            }
            if (finishedInTime) completed else true
        } finally {
            OrbiFloatingOverlay.setTouchPassThroughSync(this, false)
        }
    }

    fun longPressText(target: String): Boolean {
        val root = getUnderlyingRoot() ?: return false
        val dm = resources.displayMetrics
        val entries = collectVisibleEntries(root, dm.widthPixels, dm.heightPixels)
        val candidates = entries.mapIndexed { idx, e ->
            ScreenNodeCandidate(
                index = idx,
                label = e.rawLabel,
                centerX = e.bounds.centerX().toFloat(),
                centerY = e.bounds.centerY().toFloat(),
                width = e.bounds.width(),
                height = e.bounds.height(),
            )
        }
        val best = ScreenElementMatcher.pickBestTapCandidate(target, candidates)
        if (best != null) {
            val picked = entries[best.index]
            var current: AccessibilityNodeInfo? = picked.node
            var hops = 0
            while (current != null && hops++ < 10) {
                if (current.isLongClickable) {
                    showBoundsIndicator(picked.node, "Hold ${picked.rawLabel}")
                    if (current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
                }
                current = current.parent
            }
            val cx = picked.bounds.centerX().toFloat()
            val cy = picked.bounds.centerY().toFloat()
            OrbiFloatingOverlay.avoidPointIfCovering(this, cx, cy)
            OrbiScreenIndicatorOverlay.showTap(this, picked.bounds, cx, cy, "Hold ${picked.rawLabel}")
            val path = Path().apply { moveTo(cx, cy) }
            val stroke = GestureDescription.StrokeDescription(path, 0, 650)
            return dispatchGestureSync(GestureDescription.Builder().addStroke(stroke).build(), timeoutMs = 1200L)
        }
        return findAndLongClickNode(root, target.lowercase(), target, depth = 0)
    }

    private fun findAndLongClickNode(
        node: AccessibilityNodeInfo,
        targetLower: String,
        displayTarget: String,
        depth: Int,
    ): Boolean {
        if (depth > MAX_DEPTH) return false
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (text.contains(targetLower) || desc.contains(targetLower)) {
            val label = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: displayTarget
            val rect = Rect()
            node.getBoundsInScreen(rect)
            var current: AccessibilityNodeInfo? = node
            var hops = 0
            while (current != null && hops++ < 10) {
                if (current.isLongClickable) {
                    showBoundsIndicator(node, "Hold $label")
                    if (current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
                }
                current = current.parent
            }
            if (!rect.isEmpty) {
                val cx = rect.centerX().toFloat()
                val cy = rect.centerY().toFloat()
                OrbiFloatingOverlay.avoidPointIfCovering(this, cx, cy)
                OrbiScreenIndicatorOverlay.showTap(this, rect, cx, cy, "Hold $label")
                val path = Path().apply { moveTo(cx, cy) }
                val stroke = GestureDescription.StrokeDescription(path, 0, 650)
                return dispatchGestureSync(GestureDescription.Builder().addStroke(stroke).build(), timeoutMs = 1200L)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndLongClickNode(child, targetLower, displayTarget, depth + 1)) return true
        }
        return false
    }

    fun swipeDirection(direction: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val (sx, sy, ex, ey, badge) = when (direction.lowercase()) {
            "left" -> listOf(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f, "Swipe Left")
            "right" -> listOf(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f, "Swipe Right")
            "up" -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.25f, "Swipe Up")
            else -> listOf(w * 0.5f, h * 0.25f, w * 0.5f, h * 0.75f, "Swipe Down")
        }
        OrbiScreenIndicatorOverlay.showActionPulse(this, badge as String)
        val path = Path().apply {
            moveTo(sx as Float, sy as Float)
            lineTo(ex as Float, ey as Float)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 260)
        return dispatchGestureSync(GestureDescription.Builder().addStroke(stroke).build(), timeoutMs = 900L, settleMs = 180L)
    }

    fun tapText(target: String): Boolean {
        val root = getUnderlyingRoot() ?: return false
        val dm = resources.displayMetrics
        val entries = collectVisibleEntries(root, dm.widthPixels, dm.heightPixels)
        val candidates = entries.mapIndexed { idx, e ->
            ScreenNodeCandidate(
                index = idx,
                label = e.rawLabel,
                centerX = e.bounds.centerX().toFloat(),
                centerY = e.bounds.centerY().toFloat(),
                width = e.bounds.width(),
                height = e.bounds.height(),
            )
        }
        val best = ScreenElementMatcher.pickBestTapCandidate(target, candidates)
        if (best != null) {
            val picked = entries[best.index]
            if (performClickOnNode(picked.node, picked.rawLabel)) return true
        }
        return findAndClickNode(root, target.lowercase(), target, depth = 0)
    }

    fun tapPoint(x: Int, y: Int): Boolean {
        val dm = resources.displayMetrics
        val cx = x.toFloat().coerceIn(2f, (dm.widthPixels - 2).coerceAtLeast(2).toFloat())
        val cy = y.toFloat().coerceIn(2f, (dm.heightPixels - 2).coerceAtLeast(2).toFloat())
        return tapCoordinates(cx, cy, showIndicator = true)
    }

    fun dragScreen(
        from: String?,
        to: String?,
        fromX: Int?,
        fromY: Int?,
        toX: Int?,
        toY: Int?,
        durationMs: Int = 480,
    ): Pair<Boolean, String> {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(320)
        val screenH = dm.heightPixels.coerceAtLeast(480)

        val needNodes = (fromX == null || fromY == null) ||
            ((toX == null || toY == null) && !ScreenElementMatcher.isWorkspaceAlias(to) && !to.isNullOrBlank())
        val entries = if (needNodes) {
            val root = getUnderlyingRoot()
                ?: return false to "Could not read active window on screen to locate drag elements."
            collectVisibleEntries(root, screenW, screenH)
        } else {
            emptyList()
        }

        val candidates = entries.mapIndexed { idx, e ->
            ScreenNodeCandidate(
                index = idx,
                label = e.rawLabel,
                centerX = e.bounds.centerX().toFloat(),
                centerY = e.bounds.centerY().toFloat(),
                width = e.bounds.width(),
                height = e.bounds.height(),
            )
        }

        val resolved = ScreenElementMatcher.resolveDrag(
            candidates = candidates,
            screenW = screenW,
            screenH = screenH,
            from = from,
            to = to,
            fromX = fromX,
            fromY = fromY,
            toX = toX,
            toY = toY,
        ).getOrElse { err ->
            return false to (err.message ?: "Could not resolve drag coordinates.")
        }

        val startBounds = resolved.sourceNodeIndex?.let { entries.getOrNull(it)?.bounds }
        val endBounds = resolved.targetNodeIndex?.let { entries.getOrNull(it)?.bounds }
        val clampedDur = durationMs.coerceIn(240, 1500).toLong()
        val indicatorLabel = "${resolved.fromLabel} → ${resolved.toLabel}"

        OrbiFloatingOverlay.avoidPointsIfCovering(
            this,
            resolved.startX,
            resolved.startY,
            resolved.endX,
            resolved.endY,
        )

        OrbiScreenIndicatorOverlay.showDrag(
            ctx = this,
            startBounds = startBounds,
            endBounds = endBounds,
            startX = resolved.startX,
            startY = resolved.startY,
            endX = resolved.endX,
            endY = resolved.endY,
            label = indicatorLabel,
            durationMs = clampedDur + 420L,
        )

        val gesture = buildDragGesture(
            startX = resolved.startX,
            startY = resolved.startY,
            endX = resolved.endX,
            endY = resolved.endY,
            glideDurationMs = clampedDur,
        )
        // Wait for stroke completion + 420ms settle so web drag-and-drop / pair APIs update the DOM
        val ok = dispatchGestureSync(
            gesture = gesture,
            timeoutMs = clampedDur + 1200L,
            settleMs = 420L,
        )
        val sx = resolved.startX.roundToInt()
        val sy = resolved.startY.roundToInt()
        val ex = resolved.endX.roundToInt()
        val ey = resolved.endY.roundToInt()
        return if (ok) {
            true to "Dragged \"${resolved.fromLabel}\" ($sx, $sy) onto \"${resolved.toLabel}\" ($ex, $ey)."
        } else {
            false to "Android rejected the drag gesture from ($sx, $sy) to ($ex, $ey)."
        }
    }

    private fun buildDragGesture(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        glideDurationMs: Long,
    ): GestureDescription {
        // Single continuous stroke starting immediately at (startX, startY) and gliding smoothly
        // to (endX, endY). Using continueStroke() in one Builder drops prior strokes and turns
        // into a stationary tap at the end point; a single Path dispatches real DOWN -> MOVE -> UP.
        val singlePath = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(singlePath, 0L, glideDurationMs.coerceAtLeast(280L))
        return GestureDescription.Builder().addStroke(stroke).build()
    }

    private fun findAndClickNode(
        node: AccessibilityNodeInfo,
        targetLower: String,
        displayTarget: String,
        depth: Int,
    ): Boolean {
        if (depth > MAX_DEPTH) return false
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (text.contains(targetLower) || desc.contains(targetLower)) {
            val label = node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                ?: displayTarget
            if (performClickOnNode(node, label)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndClickNode(child, targetLower, displayTarget, depth + 1)) return true
        }
        return false
    }

    private fun performClickOnNode(node: AccessibilityNodeInfo, label: String?): Boolean {
        val targetBounds = Rect()
        node.getBoundsInScreen(targetBounds)

        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops++ < 10) {
            if (current.isClickable) {
                val clickBounds = Rect()
                current.getBoundsInScreen(clickBounds)
                val visualBounds = if (!targetBounds.isEmpty) targetBounds else clickBounds
                if (!visualBounds.isEmpty) {
                    OrbiScreenIndicatorOverlay.showTap(
                        ctx = this,
                        bounds = visualBounds,
                        x = visualBounds.centerX().toFloat(),
                        y = visualBounds.centerY().toFloat(),
                        label = label,
                    )
                }
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        if (!targetBounds.isEmpty) {
            val cx = targetBounds.centerX().toFloat()
            val cy = targetBounds.centerY().toFloat()
            OrbiFloatingOverlay.avoidPointIfCovering(this, cx, cy)
            OrbiScreenIndicatorOverlay.showTap(this, targetBounds, cx, cy, label)
            tapCoordinates(cx, cy, showIndicator = false)
            return true
        }
        return false
    }

    fun tapCoordinates(x: Float, y: Float, showIndicator: Boolean = true): Boolean {
        if (showIndicator) {
            OrbiFloatingOverlay.avoidPointIfCovering(this, x, y)
            OrbiScreenIndicatorOverlay.showTap(this, null, x, y, null)
        }
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 90)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSync(gesture, timeoutMs = 750L, settleMs = 140L)
    }

    private fun swipeScroll(down: Boolean): Boolean {
        val dm = resources.displayMetrics
        val startX = dm.widthPixels / 2f
        val startY = if (down) dm.heightPixels * 0.75f else dm.heightPixels * 0.25f
        val endY = if (down) dm.heightPixels * 0.25f else dm.heightPixels * 0.75f
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(startX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, 280)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureSync(gesture, timeoutMs = 950L, settleMs = 180L)
    }

    fun scroll(forward: Boolean): Boolean {
        OrbiScreenIndicatorOverlay.showScroll(this, forward)
        val root = getUnderlyingRoot()
        val nodeScrolled = if (root != null) performScroll(root, forward, depth = 0) else false
        if (nodeScrolled) return true
        return swipeScroll(forward)
    }

    private fun performScroll(node: AccessibilityNodeInfo, forward: Boolean, depth: Int): Boolean {
        if (depth > MAX_DEPTH) return false
        if (node.isScrollable) {
            val action = if (forward) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (node.performAction(action)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (performScroll(child, forward, depth + 1)) return true
        }
        return false
    }

    fun performGlobal(action: Int): Boolean {
        val badge = when (action) {
            GLOBAL_ACTION_HOME -> "Home"
            GLOBAL_ACTION_BACK -> "Back"
            GLOBAL_ACTION_RECENTS -> "Recents"
            GLOBAL_ACTION_NOTIFICATIONS -> "Notifications"
            GLOBAL_ACTION_QUICK_SETTINGS -> "Quick Settings"
            GLOBAL_ACTION_LOCK_SCREEN -> "Lock Screen"
            else -> null
        }
        if (badge != null) {
            OrbiScreenIndicatorOverlay.showActionPulse(this, badge)
        }
        return performGlobalAction(action)
    }

    /**
     * Returns true once [targetPackage] has a visible application window AND has rendered
     * meaningful UI nodes (text or clickable controls), skipping past blank splash screens.
     */
    fun isAppReadyOnScreen(targetPackage: String): Boolean {
        val root = findAppWindowRoot(targetPackage) ?: return false
        var meaningful = 0
        var visited = 0
        fun scan(node: AccessibilityNodeInfo, depth: Int) {
            if (depth > 16 || visited++ > 120 || meaningful >= 4) return
            val hasText = !node.text.isNullOrBlank() || !node.contentDescription.isNullOrBlank()
            if (hasText || node.isClickable) {
                meaningful++
                if (meaningful >= 4) return
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                scan(child, depth + 1)
                if (meaningful >= 4) return
            }
        }
        scan(root, 0)
        return meaningful >= 4
    }

    fun isPackageInForeground(targetPackage: String): Boolean =
        findAppWindowRoot(targetPackage) != null || _foregroundPackage.value == targetPackage

    private fun findAppWindowRoot(targetPackage: String): AccessibilityNodeInfo? {
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        for (w in windowList) {
            if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                val root = w.root
                if (root != null && root.packageName?.toString() == targetPackage) {
                    return root
                }
            }
        }
        val active = rootInActiveWindow
        return if (active?.packageName?.toString() == targetPackage) active else null
    }

    companion object {
        private const val MAX_DEPTH = 32
        private const val MAX_NODES = 400
        private const val MAX_SCREEN_CHARS = 6000

        @Volatile
        var instance: OrbiAccessibilityService? = null
            private set

        private val _enabledFlow = MutableStateFlow(false)
        val enabledFlow: StateFlow<Boolean> = _enabledFlow.asStateFlow()

        private val _foregroundPackage = MutableStateFlow<String?>(null)
        val foregroundPackage: StateFlow<String?> = _foregroundPackage.asStateFlow()

        val isEnabled: Boolean get() = instance != null

        /**
         * Event-driven wait until [targetPackage] actually opens and renders interactive UI
         * (skipping splash screens). Returns quickly (~400ms) for warm apps and waits up to
         * [timeoutMs] for cold-starting heavy apps like Spotify.
         */
        suspend fun awaitAppReady(targetPackage: String?, timeoutMs: Long = 8500L): Boolean {
            val svc = instance ?: return false
            if (targetPackage.isNullOrBlank()) return false

            val startMs = System.currentTimeMillis()
            var seenInForegroundAt: Long? = null

            // Brief initial yield so startActivity begins transitioning away from Orbi
            delay(250L)

            while (System.currentTimeMillis() - startMs < timeoutMs) {
                val ready = runCatching { svc.isAppReadyOnScreen(targetPackage) }.getOrDefault(false)
                if (ready) {
                    // Short settle breath so the app finishes binding its MediaSession / click handlers
                    delay(400L)
                    return true
                }
                val inFg = runCatching { svc.isPackageInForeground(targetPackage) }.getOrDefault(false)
                if (inFg) {
                    val now = System.currentTimeMillis()
                    if (seenInForegroundAt == null) {
                        seenInForegroundAt = now
                    } else if (now - seenInForegroundAt >= 3000L) {
                        // App window is open (e.g. canvas/game without accessibility nodes); proceed
                        return true
                    }
                }
                delay(150L)
            }
            return runCatching { svc.isPackageInForeground(targetPackage) }.getOrDefault(false)
        }
    }
}
