package com.example.orbi.platform

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
        for (w in windowList) {
            if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                val root = w.root
                if (root != null && root.packageName != packageName) {
                    return root
                }
            }
        }
        return rootInActiveWindow
    }

    fun readScreenText(): String {
        val root = getUnderlyingRoot() ?: return "Could not read screen content (no active window)."
        val sb = StringBuilder()
        var visited = 0
        collectText(root, sb, depth = 0) { visited++ < MAX_NODES }
        val result = sb.toString().trim()
        return if (result.isEmpty()) "Screen is empty or text could not be read." else result.take(MAX_SCREEN_CHARS)
    }

    private fun collectText(
        node: AccessibilityNodeInfo,
        sb: StringBuilder,
        depth: Int,
        canContinue: () -> Boolean,
    ) {
        if (depth > MAX_DEPTH || !canContinue()) return
        val text = node.text?.toString()?.trim()
        if (!text.isNullOrEmpty()) {
            sb.append(text).append('\n')
        } else {
            val desc = node.contentDescription?.toString()?.trim()
            if (!desc.isNullOrEmpty()) sb.append(desc).append('\n')
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectText(child, sb, depth + 1, canContinue)
        }
    }

    fun tapText(target: String): Boolean {
        val root = getUnderlyingRoot() ?: return false
        return findAndClickNode(root, target.lowercase(), depth = 0)
    }

    private fun findAndClickNode(node: AccessibilityNodeInfo, targetLower: String, depth: Int): Boolean {
        if (depth > MAX_DEPTH) return false
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (text.contains(targetLower) || desc.contains(targetLower)) {
            if (performClickOnNode(node)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findAndClickNode(child, targetLower, depth + 1)) return true
        }
        return false
    }

    private fun performClickOnNode(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops++ < 10) {
            if (current.isClickable) {
                return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            current = current.parent
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (!bounds.isEmpty) {
            tapCoordinates(bounds.centerX().toFloat(), bounds.centerY().toFloat())
            return true
        }
        return false
    }

    fun tapCoordinates(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 90)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = getUnderlyingRoot()
        val nodeScrolled = if (root != null) performScroll(root, forward, depth = 0) else false
        if (nodeScrolled) return true
        swipeScroll(forward)
        return true
    }

    private fun swipeScroll(down: Boolean) {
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
        dispatchGesture(gesture, null, null)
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

    fun performGlobal(action: Int): Boolean = performGlobalAction(action)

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
