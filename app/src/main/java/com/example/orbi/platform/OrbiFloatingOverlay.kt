package com.example.orbi.platform

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.MainActivity
import com.example.orbi.OrbiEngine
import com.example.orbi.ui.AssistChipOverlay
import com.example.ui.theme.OrbiTheme
import kotlin.math.roundToInt

/**
 * Crash-proof, main-thread-enforced, moveable floating assistant overlay:
 * - Every WindowManager and Lifecycle operation is guaranteed to execute on the Main Looper,
 *   preventing CalledFromWrongThreadException / zombie overlay lockouts when triggered from IO threads.
 * - Self-heals if Android detached the overlay view or rotated the screen.
 * - Never leaves stale state if WindowManager.addView fails.
 */
object OrbiFloatingOverlay {
    private const val TAG = "OrbiFloatingOverlay"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var floatingView: ComposeView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null
    private var isCurrentlyFocusable = false

    // Remember user's last dragged position across popup opens
    private var savedX: Int? = null
    private var savedY: Int? = null
    private var preEditY: Int? = null

    val isShowing: Boolean
        get() = floatingView?.isAttachedToWindow == true

    fun canDraw(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun show(ctx: Context, engine: OrbiEngine, silentIfNoPermission: Boolean = false) {
        val appCtx = ctx.applicationContext
        onMain { showOnMain(appCtx, engine, silentIfNoPermission) }
    }

    private fun showOnMain(appCtx: Context, engine: OrbiEngine, silentIfNoPermission: Boolean) {
        if (!canDraw(appCtx)) {
            if (silentIfNoPermission) return
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${appCtx.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appCtx.startActivity(intent) }
            return
        }

        // If an overlay reference already exists:
        // - If it is still genuinely attached to the window, re-clamp its bounds and ensure visibility.
        // - If it was detached/corrupted by the OS, tear it down cleanly and recreate fresh!
        val existing = floatingView
        if (existing != null) {
            if (existing.isAttachedToWindow) {
                runCatching {
                    val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                    windowParams?.let { params ->
                        clampToScreen(appCtx, params)
                        wm.updateViewLayout(existing, params)
                    }
                }.onFailure { e ->
                    Log.w(TAG, "Existing overlay layout update failed; recreating", e)
                    dismissOnMain(appCtx)
                }
                if (floatingView != null) return
            } else {
                dismissOnMain(appCtx)
            }
        }

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = appCtx.resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(320)
        val screenH = dm.heightPixels.coerceAtLeast(480)
        val popupWidth = (screenW * 0.94f).roundToInt()
        val defaultX = (screenW - popupWidth) / 2
        val defaultY = (screenH * 0.66f).roundToInt()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            popupWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            nonFocusableFlags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX ?: defaultX
            y = savedY ?: defaultY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        clampToScreen(appCtx, params)

        val owner = OverlayLifecycleOwner()
        try {
            owner.performRestore(null)
            owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
            owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

            val composeView = ComposeView(appCtx).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setViewTreeLifecycleOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setContent {
                    OrbiTheme {
                        AssistChipOverlay(
                            engine = engine,
                            onRequestFocusable = { focusable -> setFocusable(appCtx, focusable) },
                            onDrag = { dx, dy -> moveBy(appCtx, dx, dy) },
                            onClose = {
                                engine.stop()
                                engine.setAssistMode(false)
                                OrbiScreenIndicatorOverlay.hideImmediately(appCtx)
                                dismiss(appCtx)
                            },
                            onOpenApp = {
                                engine.prepareOpenFromOverlay()
                                val intent = Intent(appCtx, MainActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                                }
                                runCatching { appCtx.startActivity(intent) }
                                dismiss(appCtx)
                            },
                        )
                    }
                }
            }

            // Only store references AFTER WindowManager.addView succeeds so a failure can never lock out future opens!
            wm.addView(composeView, params)
            floatingView = composeView
            windowParams = params
            lifecycleOwner = owner
            isCurrentlyFocusable = false
            preEditY = null
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to show floating overlay", e)
            runCatching { owner.destroySafely() }
            floatingView = null
            windowParams = null
            lifecycleOwner = null
            isCurrentlyFocusable = false
            preEditY = null
        }
    }

    fun moveBy(ctx: Context, dx: Float, dy: Float) {
        val appCtx = ctx.applicationContext
        onMain {
            val view = floatingView ?: return@onMain
            val params = windowParams ?: return@onMain
            if (!view.isAttachedToWindow) {
                dismissOnMain(appCtx)
                return@onMain
            }
            params.x += dx.roundToInt()
            params.y += dy.roundToInt()
            clampToScreen(appCtx, params)

            if (!isCurrentlyFocusable) {
                savedX = params.x
                savedY = params.y
            }

            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    fun setFocusable(ctx: Context, focusable: Boolean) {
        val appCtx = ctx.applicationContext
        onMain {
            val view = floatingView ?: return@onMain
            val params = windowParams ?: return@onMain
            if (!view.isAttachedToWindow) {
                dismissOnMain(appCtx)
                return@onMain
            }
            if (isCurrentlyFocusable == focusable) return@onMain
            isCurrentlyFocusable = focusable

            val dm = appCtx.resources.displayMetrics
            val screenH = dm.heightPixels.coerceAtLeast(480)

            if (focusable) {
                val safeAboveKeyboardY = (screenH * 0.16f).roundToInt()
                if (params.y > (screenH * 0.34f).roundToInt()) {
                    preEditY = params.y
                    params.y = safeAboveKeyboardY
                }
                params.flags = focusableFlags()
                params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            } else {
                params.flags = nonFocusableFlags()
                params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                preEditY?.let { restoredY ->
                    params.y = restoredY
                    preEditY = null
                }
            }
            clampToScreen(appCtx, params)

            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    /**
     * If a synthetic Accessibility tap coordinate falls inside the popup's current
     * window bounds, smoothly shifts the popup to the opposite vertical half so the
     * tap reaches the underlying app unobstructed.
     */
    fun avoidPointIfCovering(ctx: Context, x: Float, y: Float) {
        val appCtx = ctx.applicationContext
        onMain {
            val view = floatingView ?: return@onMain
            val params = windowParams ?: return@onMain
            if (!view.isAttachedToWindow) return@onMain

            val vw = view.width.takeIf { it > 0 } ?: params.width
            val vh = view.height.takeIf { it > 0 } ?: (appCtx.resources.displayMetrics.heightPixels * 0.28f).roundToInt()
            val margin = (24f * appCtx.resources.displayMetrics.density).roundToInt()
            val left = params.x - margin
            val top = params.y - margin
            val right = params.x + vw + margin
            val bottom = params.y + vh + margin

            if (x in left.toFloat()..right.toFloat() && y in top.toFloat()..bottom.toFloat()) {
                val screenH = appCtx.resources.displayMetrics.heightPixels.coerceAtLeast(480)
                params.y = if (y > screenH * 0.5f) {
                    (screenH * 0.08f).roundToInt()
                } else {
                    (screenH * 0.72f).roundToInt()
                }
                clampToScreen(appCtx, params)
                val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                runCatching { wm.updateViewLayout(view, params) }
            }
        }
    }

    fun dismiss(ctx: Context) {
        val appCtx = ctx.applicationContext
        onMain { dismissOnMain(appCtx) }
    }

    private fun dismissOnMain(appCtx: Context) {
        val view = floatingView
        val owner = lifecycleOwner
        // Always clear state immediately so no exception can ever leave a zombie overlay!
        floatingView = null
        windowParams = null
        lifecycleOwner = null
        isCurrentlyFocusable = false
        preEditY = null

        if (view != null) {
            runCatching { view.disposeComposition() }
            val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            runCatching { wm.removeViewImmediate(view) }
                .onFailure { runCatching { wm.removeView(view) } }
        }
        owner?.destroySafely()
    }

    private fun clampToScreen(appCtx: Context, params: WindowManager.LayoutParams) {
        val dm = appCtx.resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(320)
        val screenH = dm.heightPixels.coerceAtLeast(480)
        val popupW = (screenW * 0.94f).roundToInt()
        params.width = popupW
        val minX = -(popupW / 3)
        val maxX = (screenW - (popupW * 2 / 3)).coerceAtLeast(minX)
        val minY = (screenH * 0.05f).roundToInt()
        val maxY = (screenH * 0.84f).roundToInt().coerceAtLeast(minY)
        params.x = params.x.coerceIn(minX, maxX)
        params.y = params.y.coerceIn(minY, maxY)
    }

    private fun nonFocusableFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

    private fun focusableFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH

    private class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val viewModelStore: ViewModelStore get() = store
        override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

        fun performRestore(savedState: Bundle?) = savedStateRegistryController.performRestore(savedState)

        fun handleLifecycleEvent(event: Lifecycle.Event) {
            lifecycleRegistry.handleLifecycleEvent(event)
        }

        fun destroySafely() {
            runCatching {
                val cur = lifecycleRegistry.currentState
                if (cur.isAtLeast(Lifecycle.State.RESUMED)) {
                    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                }
                if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                }
                if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED &&
                    lifecycleRegistry.currentState != Lifecycle.State.INITIALIZED
                ) {
                    lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                }
            }
            runCatching { store.clear() }
        }
    }
}
