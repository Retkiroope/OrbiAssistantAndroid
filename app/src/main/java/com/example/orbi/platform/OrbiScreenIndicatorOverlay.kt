package com.example.orbi.platform

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Full-screen, strictly touch-pass-through visual indicator layer shown while Orbi
 * is actively controlling or inspecting the screen via AccessibilityService:
 * - Soft pulsing electric-lime perimeter edge glow while active screen control is running
 * - Exact target highlight box + expanding ripple + pill label when tapping a UI element
 * - Animated directional swipe trail + chevron when scrolling up or down
 * - Smooth radar scan sweep when reading screen text
 * - Crisp status pulse pill for navigation / app-launch actions
 *
 * Uses FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE so it NEVER intercepts user taps
 * or Accessibility gestures, and automatically detaches from WindowManager when idle.
 */
object OrbiScreenIndicatorOverlay {
    private const val TAG = "OrbiScreenIndicator"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var indicatorView: IndicatorCanvasView? = null
    private var isActiveControl: Boolean = false

    private fun canDraw(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(ctx)

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    fun setActiveControl(ctx: Context, active: Boolean) {
        val appCtx = ctx.applicationContext
        onMain {
            isActiveControl = active
            if (active) {
                val view = ensureAttached(appCtx) ?: return@onMain
                view.setControlActive(true)
            } else {
                indicatorView?.setControlActive(false)
            }
        }
    }

    fun showTap(ctx: Context, bounds: Rect?, x: Float, y: Float, label: String? = null) {
        val appCtx = ctx.applicationContext
        val boundsCopy = bounds?.takeIf { !it.isEmpty }?.let { Rect(it) }
        onMain {
            val view = ensureAttached(appCtx) ?: return@onMain
            view.addTapEffect(boundsCopy, x, y, label?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

    fun showDrag(
        ctx: Context,
        startBounds: Rect?,
        endBounds: Rect?,
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        label: String? = null,
        durationMs: Long = 900L,
    ) {
        val appCtx = ctx.applicationContext
        val sCopy = startBounds?.takeIf { !it.isEmpty }?.let { Rect(it) }
        val eCopy = endBounds?.takeIf { !it.isEmpty }?.let { Rect(it) }
        onMain {
            val view = ensureAttached(appCtx) ?: return@onMain
            view.addDragEffect(
                sCopy,
                eCopy,
                startX,
                startY,
                endX,
                endY,
                label?.trim()?.takeIf { it.isNotEmpty() },
                durationMs.coerceIn(550L, 1800L),
            )
        }
    }

    fun showScroll(ctx: Context, forward: Boolean) {
        val appCtx = ctx.applicationContext
        onMain {
            val view = ensureAttached(appCtx) ?: return@onMain
            view.addScrollEffect(forward)
        }
    }

    fun showScan(ctx: Context) {
        val appCtx = ctx.applicationContext
        onMain {
            val view = ensureAttached(appCtx) ?: return@onMain
            view.addScanEffect()
        }
    }

    fun showActionPulse(ctx: Context, label: String) {
        val appCtx = ctx.applicationContext
        val clean = label.trim()
        if (clean.isEmpty()) return
        onMain {
            val view = ensureAttached(appCtx) ?: return@onMain
            view.addPulseBadge(clean)
        }
    }

    fun hideImmediately(ctx: Context) {
        val appCtx = ctx.applicationContext
        onMain {
            isActiveControl = false
            detachOnMain(appCtx)
        }
    }

    private fun ensureAttached(appCtx: Context): IndicatorCanvasView? {
        if (!canDraw(appCtx)) return null
        val existing = indicatorView
        if (existing != null && existing.isAttachedToWindow) {
            return existing
        }
        if (existing != null) {
            detachOnMain(appCtx)
        }

        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        return try {
            val view = IndicatorCanvasView(appCtx) {
                if (!isActiveControl) {
                    detachOnMain(appCtx)
                }
            }
            wm.addView(view, params)
            indicatorView = view
            view
        } catch (e: Throwable) {
            Log.w(TAG, "Could not attach screen indicator overlay", e)
            indicatorView = null
            null
        }
    }

    private fun detachOnMain(appCtx: Context) {
        val view = indicatorView ?: return
        indicatorView = null
        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        runCatching { wm.removeViewImmediate(view) }
            .onFailure { runCatching { wm.removeView(view) } }
    }

    // ---- Lightweight 60fps Canvas Renderer ----

    private class IndicatorCanvasView(
        context: Context,
        private val onIdle: () -> Unit,
    ) : View(context) {

        private val density = context.resources.displayMetrics.density
        private fun dp(v: Float): Float = v * density

        // Palette matching Orbi's Electric Lime + Cyan + Obsidian design system
        private val limeColor = Color.rgb(198, 255, 0)     // #C6FF00
        private val cyanColor = Color.rgb(0, 229, 255)     // #00E5FF
        private val badgeBgColor = Color.rgb(15, 19, 26)   // #0F131A

        private var controlActive = false
        private var controlAlpha = 0f
        private var lastFrameMs = SystemClock.uptimeMillis()
        private var pulsePhase = 0f

        private val tapEffects = mutableListOf<TapEffect>()
        private val dragEffects = mutableListOf<DragEffect>()
        private val scrollEffects = mutableListOf<ScrollEffect>()
        private val scanEffects = mutableListOf<ScanEffect>()
        private var pulseBadge: PulseBadge? = null

        private val rectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val borderEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val borderStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2.2f)
        }
        private val swipePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(12.5f)
            isFakeBoldText = true
        }
        private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = badgeBgColor
        }
        private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.2f)
        }
        private val tempRectF = RectF()
        private val chevronPath = Path()

        private var topGrad: LinearGradient? = null
        private var bottomGrad: LinearGradient? = null
        private var leftGrad: LinearGradient? = null
        private var rightGrad: LinearGradient? = null
        private var cachedW = 0
        private var cachedH = 0

        fun setControlActive(active: Boolean) {
            controlActive = active
            lastFrameMs = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        }

        fun addTapEffect(bounds: Rect?, x: Float, y: Float, label: String?) {
            val now = SystemClock.uptimeMillis()
            tapEffects.add(TapEffect(bounds, x, y, label, now, 950L))
            lastFrameMs = now
            postInvalidateOnAnimation()
        }

        fun addDragEffect(
            startBounds: Rect?,
            endBounds: Rect?,
            startX: Float,
            startY: Float,
            endX: Float,
            endY: Float,
            label: String?,
            durationMs: Long,
        ) {
            val now = SystemClock.uptimeMillis()
            dragEffects.add(DragEffect(startBounds, endBounds, startX, startY, endX, endY, label, now, durationMs))
            lastFrameMs = now
            postInvalidateOnAnimation()
        }

        fun addScrollEffect(forward: Boolean) {
            val now = SystemClock.uptimeMillis()
            scrollEffects.add(ScrollEffect(forward, now, 800L))
            lastFrameMs = now
            postInvalidateOnAnimation()
        }

        fun addScanEffect() {
            val now = SystemClock.uptimeMillis()
            scanEffects.add(ScanEffect(now, 720L))
            lastFrameMs = now
            postInvalidateOnAnimation()
        }

        fun addPulseBadge(label: String) {
            val now = SystemClock.uptimeMillis()
            pulseBadge = PulseBadge(label, now, 1150L)
            lastFrameMs = now
            postInvalidateOnAnimation()
        }

        private fun ensureEdgeGradients(w: Int, h: Int) {
            if (w == cachedW && h == cachedH && topGrad != null) return
            cachedW = w
            cachedH = h
            val band = dp(24f)
            val edgeEdge = Color.argb(120, 198, 255, 0)
            val edgeMid = Color.argb(42, 0, 229, 255)
            val edgeClear = Color.argb(0, 0, 229, 255)
            topGrad = LinearGradient(0f, 0f, 0f, band, intArrayOf(edgeEdge, edgeMid, edgeClear), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            bottomGrad = LinearGradient(0f, h.toFloat(), 0f, h - band, intArrayOf(edgeEdge, edgeMid, edgeClear), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            leftGrad = LinearGradient(0f, 0f, band, 0f, intArrayOf(edgeEdge, edgeMid, edgeClear), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            rightGrad = LinearGradient(w.toFloat(), 0f, w - band, 0f, intArrayOf(edgeEdge, edgeMid, edgeClear), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            val w = width
            val h = height
            if (w <= 0 || h <= 0) return

            val now = SystemClock.uptimeMillis()
            val dtSec = ((now - lastFrameMs).coerceIn(0L, 64L)) / 1000f
            lastFrameMs = now

            // Smoothly fade active control border in/out
            val targetAlpha = if (controlActive) 1f else 0f
            val fadeSpeed = if (controlActive) 4.5f else 3.8f
            controlAlpha = when {
                controlAlpha < targetAlpha -> min(targetAlpha, controlAlpha + dtSec * fadeSpeed)
                controlAlpha > targetAlpha -> max(targetAlpha, controlAlpha - dtSec * fadeSpeed)
                else -> controlAlpha
            }
            if (controlAlpha > 0.01f) {
                pulsePhase = (pulsePhase + dtSec * 2.4f) % (2f * PI.toFloat())
                drawActiveEdgeGlow(canvas, w, h)
            }

            // 1. Scan sweep effects
            val scanIt = scanEffects.iterator()
            while (scanIt.hasNext()) {
                val eff = scanIt.next()
                val progress = (now - eff.startedMs).toFloat() / eff.durationMs
                if (progress >= 1f) {
                    scanIt.remove()
                } else {
                    drawScanSweep(canvas, w, h, progress)
                }
            }

            // 2. Scroll / swipe trail effects
            val scrollIt = scrollEffects.iterator()
            while (scrollIt.hasNext()) {
                val eff = scrollIt.next()
                val progress = (now - eff.startedMs).toFloat() / eff.durationMs
                if (progress >= 1f) {
                    scrollIt.remove()
                } else {
                    drawScrollTrail(canvas, w, h, eff.forward, progress)
                }
            }

            // 3. Tap target box + ripple + pill label effects
            val tapIt = tapEffects.iterator()
            while (tapIt.hasNext()) {
                val eff = tapIt.next()
                val progress = (now - eff.startedMs).toFloat() / eff.durationMs
                if (progress >= 1f) {
                    tapIt.remove()
                } else {
                    drawTapEffect(canvas, w, h, eff, progress)
                }
            }

            // 3b. Drag source -> destination arc + touch head + pill label
            val dragIt = dragEffects.iterator()
            while (dragIt.hasNext()) {
                val eff = dragIt.next()
                val progress = (now - eff.startedMs).toFloat() / eff.durationMs
                if (progress >= 1f) {
                    dragIt.remove()
                } else {
                    drawDragEffect(canvas, w, h, eff, progress)
                }
            }

            // 4. Optional top pulse badge
            pulseBadge?.let { badge ->
                val progress = (now - badge.startedMs).toFloat() / badge.durationMs
                if (progress >= 1f) {
                    pulseBadge = null
                } else {
                    drawTopPulseBadge(canvas, w, badge.label, progress)
                }
            }

            val hasWork = controlActive ||
                controlAlpha > 0.01f ||
                tapEffects.isNotEmpty() ||
                dragEffects.isNotEmpty() ||
                scrollEffects.isNotEmpty() ||
                scanEffects.isNotEmpty() ||
                pulseBadge != null

            if (hasWork) {
                postInvalidateOnAnimation()
            } else {
                post { onIdle() }
            }
        }

        private fun drawActiveEdgeGlow(canvas: Canvas, w: Int, h: Int) {
            ensureEdgeGradients(w, h)
            val breath = 0.68f + 0.32f * ((sin(pulsePhase.toDouble()).toFloat() + 1f) * 0.5f)
            val alphaInt = (controlAlpha * breath * 255f).toInt().coerceIn(0, 255)
            val band = dp(24f)

            borderEdgePaint.alpha = alphaInt
            borderEdgePaint.shader = topGrad
            canvas.drawRect(0f, 0f, w.toFloat(), band, borderEdgePaint)

            borderEdgePaint.shader = bottomGrad
            canvas.drawRect(0f, h - band, w.toFloat(), h.toFloat(), borderEdgePaint)

            borderEdgePaint.shader = leftGrad
            canvas.drawRect(0f, 0f, band, h.toFloat(), borderEdgePaint)

            borderEdgePaint.shader = rightGrad
            canvas.drawRect(w - band, 0f, w.toFloat(), h.toFloat(), borderEdgePaint)
            borderEdgePaint.shader = null

            // Crisp luminous inner perimeter rim
            val inset = dp(2f)
            borderStrokePaint.color = limeColor
            borderStrokePaint.alpha = (controlAlpha * breath * 175f).toInt().coerceIn(0, 255)
            tempRectF.set(inset, inset, w - inset, h - inset)
            canvas.drawRoundRect(tempRectF, dp(22f), dp(22f), borderStrokePaint)
        }

        private fun drawScanSweep(canvas: Canvas, w: Int, h: Int, progress: Float) {
            val eased = easeInOut(progress)
            val y = eased * h
            val tailH = dp(76f)
            val fade = when {
                progress < 0.15f -> progress / 0.15f
                progress > 0.8f -> (1f - progress) / 0.2f
                else -> 1f
            }.coerceIn(0f, 1f)

            val trailGrad = LinearGradient(
                0f, y - tailH, 0f, y,
                intArrayOf(
                    Color.argb(0, 0, 229, 255),
                    Color.argb((65 * fade).toInt(), 0, 229, 255),
                    Color.argb((140 * fade).toInt(), 198, 255, 0),
                ),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
            fillPaint.shader = trailGrad
            canvas.drawRect(0f, max(0f, y - tailH), w.toFloat(), y, fillPaint)
            fillPaint.shader = null

            // Bright leading scan beam line
            swipePaint.color = limeColor
            swipePaint.strokeWidth = dp(2.5f)
            swipePaint.alpha = (220 * fade).toInt().coerceIn(0, 255)
            canvas.drawLine(0f, y, w.toFloat(), y, swipePaint)
        }

        private fun drawScrollTrail(canvas: Canvas, w: Int, h: Int, forward: Boolean, progress: Float) {
            val eased = easeOut(progress)
            val fade = if (progress > 0.65f) (1f - progress) / 0.35f else 1f
            val alphaF = fade.coerceIn(0f, 1f)

            val cx = w * 0.5f
            val startY = if (forward) h * 0.64f else h * 0.36f
            val endY = if (forward) h * 0.34f else h * 0.66f
            val curY = startY + (endY - startY) * eased
            val tailStartY = startY + (endY - startY) * max(0f, eased - 0.42f)

            // Luminous swipe trail
            val trailGrad = LinearGradient(
                cx, tailStartY, cx, curY,
                Color.argb(0, 0, 229, 255),
                Color.argb((215 * alphaF).toInt(), 198, 255, 0),
                Shader.TileMode.CLAMP,
            )
            swipePaint.shader = trailGrad
            swipePaint.strokeWidth = dp(7f)
            canvas.drawLine(cx, tailStartY, cx, curY, swipePaint)
            swipePaint.shader = null

            // Glowing touch head
            fillPaint.color = limeColor
            fillPaint.alpha = (230 * alphaF).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, curY, dp(10f), fillPaint)

            fillPaint.color = Color.WHITE
            fillPaint.alpha = (240 * alphaF).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx, curY, dp(4.5f), fillPaint)

            // Directional chevron ahead of touch point
            val dir = if (forward) -1f else 1f
            val tipY = curY + dir * dp(22f)
            val wing = dp(10f)
            chevronPath.reset()
            chevronPath.moveTo(cx - wing, tipY - dir * wing)
            chevronPath.lineTo(cx, tipY)
            chevronPath.lineTo(cx + wing, tipY - dir * wing)
            swipePaint.color = cyanColor
            swipePaint.strokeWidth = dp(2.8f)
            swipePaint.alpha = (220 * alphaF).toInt().coerceIn(0, 255)
            canvas.drawPath(chevronPath, swipePaint)
        }

        private fun drawTapEffect(canvas: Canvas, w: Int, h: Int, eff: TapEffect, progress: Float) {
            val fade = when {
                progress < 0.12f -> progress / 0.12f
                progress > 0.62f -> (1f - progress) / 0.38f
                else -> 1f
            }.coerceIn(0f, 1f)

            // 1. Highlight box around tapped accessibility node bounds (if available)
            eff.bounds?.let { b ->
                val pad = dp(4f)
                tempRectF.set(
                    (b.left - pad).coerceIn(dp(2f), w - dp(2f)),
                    (b.top - pad).coerceIn(dp(2f), h - dp(2f)),
                    (b.right + pad).coerceIn(dp(2f), w - dp(2f)),
                    (b.bottom + pad).coerceIn(dp(2f), h - dp(2f)),
                )
                val corner = dp(12f)
                fillPaint.color = limeColor
                fillPaint.alpha = (46 * fade).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(tempRectF, corner, corner, fillPaint)

                rectPaint.color = limeColor
                rectPaint.strokeWidth = dp(2.4f)
                rectPaint.alpha = (230 * fade).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(tempRectF, corner, corner, rectPaint)
            }

            // 2. Expanding concentric ripple rings at tap point
            val rippleProgress = easeOut(min(1f, progress * 1.25f))
            val outerRadius = dp(12f) + dp(42f) * rippleProgress
            rectPaint.color = limeColor
            rectPaint.strokeWidth = dp(3f) * (1f - rippleProgress * 0.55f)
            rectPaint.alpha = (230 * (1f - rippleProgress)).toInt().coerceIn(0, 255)
            canvas.drawCircle(eff.x, eff.y, outerRadius, rectPaint)

            if (progress > 0.12f) {
                val innerP = easeOut(min(1f, (progress - 0.12f) * 1.35f))
                val innerRadius = dp(8f) + dp(30f) * innerP
                rectPaint.color = cyanColor
                rectPaint.strokeWidth = dp(2.2f)
                rectPaint.alpha = (200 * (1f - innerP)).toInt().coerceIn(0, 255)
                canvas.drawCircle(eff.x, eff.y, innerRadius, rectPaint)
            }

            // 3. Crisp center tap dot
            val dotScale = if (progress < 0.2f) 1f + (0.2f - progress) * 1.5f else 1f
            fillPaint.color = limeColor
            fillPaint.alpha = (235 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(eff.x, eff.y, dp(7f) * dotScale, fillPaint)

            fillPaint.color = Color.WHITE
            fillPaint.alpha = (245 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(eff.x, eff.y, dp(3.2f), fillPaint)

            // 4. Compact pill label near the tap point
            val pillLabel = if (!eff.label.isNullOrBlank()) {
                val trimmed = if (eff.label.length > 26) eff.label.take(25) + "…" else eff.label
                "Tap · $trimmed"
            } else {
                "Tap"
            }
            val anchorY = eff.bounds?.top?.toFloat() ?: (eff.y - dp(16f))
            val placeBelow = anchorY < dp(88f)
            val pillCenterY = if (placeBelow) {
                (eff.bounds?.bottom?.toFloat() ?: (eff.y + dp(18f))) + dp(24f)
            } else {
                anchorY - dp(22f)
            }
            drawPill(canvas, w, eff.x, pillCenterY, pillLabel, fade)
        }

        private fun drawDragEffect(canvas: Canvas, w: Int, h: Int, eff: DragEffect, progress: Float) {
            val fade = when {
                progress < 0.10f -> progress / 0.10f
                progress > 0.76f -> (1f - progress) / 0.24f
                else -> 1f
            }.coerceIn(0f, 1f)
            val travel = easeInOut(min(1f, progress / 0.78f))
            val curX = eff.startX + (eff.endX - eff.startX) * travel
            val curY = eff.startY + (eff.endY - eff.startY) * travel

            fun drawBoundsBox(b: Rect?, strokeColor: Int) {
                if (b == null) return
                val pad = dp(4f)
                tempRectF.set(
                    (b.left - pad).coerceIn(dp(2f), w - dp(2f)),
                    (b.top - pad).coerceIn(dp(2f), h - dp(2f)),
                    (b.right + pad).coerceIn(dp(2f), w - dp(2f)),
                    (b.bottom + pad).coerceIn(dp(2f), h - dp(2f)),
                )
                val corner = dp(11f)
                rectPaint.color = strokeColor
                rectPaint.strokeWidth = dp(2.2f)
                rectPaint.alpha = (205 * fade).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(tempRectF, corner, corner, rectPaint)
            }

            drawBoundsBox(eff.startBounds, cyanColor)
            drawBoundsBox(eff.endBounds, limeColor)

            // Drag beam trail from start to current head
            if (curX != eff.startX || curY != eff.startY) {
                val beamGrad = LinearGradient(
                    eff.startX, eff.startY, curX, curY,
                    Color.argb((110 * fade).toInt(), 0, 229, 255),
                    Color.argb((235 * fade).toInt(), 198, 255, 0),
                    Shader.TileMode.CLAMP,
                )
                swipePaint.shader = beamGrad
                swipePaint.strokeWidth = dp(5.5f)
                canvas.drawLine(eff.startX, eff.startY, curX, curY, swipePaint)
                swipePaint.shader = null
            }

            // Destination ring + moving touch orb
            rectPaint.color = limeColor
            rectPaint.strokeWidth = dp(2.2f)
            rectPaint.alpha = (180 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(eff.endX, eff.endY, dp(14f), rectPaint)

            fillPaint.color = limeColor
            fillPaint.alpha = (235 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(curX, curY, dp(9.5f), fillPaint)

            fillPaint.color = Color.WHITE
            fillPaint.alpha = (245 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(curX, curY, dp(4f), fillPaint)

            val pillText = if (!eff.label.isNullOrBlank()) {
                val trimmed = if (eff.label.length > 30) eff.label.take(29) + "…" else eff.label
                "Drag · $trimmed"
            } else {
                "Drag"
            }
            val pillY = (min(eff.startY, eff.endY) - dp(28f)).coerceAtLeast(dp(56f))
            drawPill(canvas, w, (eff.startX + eff.endX) * 0.5f, pillY, pillText, fade)
        }

        private fun drawTopPulseBadge(canvas: Canvas, w: Int, label: String, progress: Float) {
            val fade = when {
                progress < 0.14f -> progress / 0.14f
                progress > 0.72f -> (1f - progress) / 0.28f
                else -> 1f
            }.coerceIn(0f, 1f)
            val slideOffset = (1f - easeOut(min(1f, progress * 4f))) * dp(-12f)
            drawPill(canvas, w, w * 0.5f, dp(58f) + slideOffset, label, fade)
        }

        private fun drawPill(
            canvas: Canvas,
            screenW: Int,
            desiredCx: Float,
            centerY: Float,
            label: String,
            fade: Float,
        ) {
            val textW = textPaint.measureText(label)
            val padH = dp(12f)
            val dotSpace = dp(12f)
            val pillW = textW + padH * 2 + dotSpace
            val pillH = dp(28f)
            val margin = dp(12f)
            val cx = desiredCx.coerceIn(margin + pillW * 0.5f, max(margin + pillW * 0.5f, screenW - margin - pillW * 0.5f))

            tempRectF.set(cx - pillW * 0.5f, centerY - pillH * 0.5f, cx + pillW * 0.5f, centerY + pillH * 0.5f)
            val r = pillH * 0.5f

            badgeBgPaint.alpha = (232 * fade).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRectF, r, r, badgeBgPaint)

            badgeBorderPaint.color = limeColor
            badgeBorderPaint.alpha = (210 * fade).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(tempRectF, r, r, badgeBorderPaint)

            // Small lime indicator dot on the left of the pill
            fillPaint.color = limeColor
            fillPaint.alpha = (245 * fade).toInt().coerceIn(0, 255)
            canvas.drawCircle(tempRectF.left + padH + dp(2f), centerY, dp(3.5f), fillPaint)

            val fm = textPaint.fontMetrics
            val textY = centerY - (fm.ascent + fm.descent) * 0.5f
            textPaint.alpha = (245 * fade).toInt().coerceIn(0, 255)
            canvas.drawText(label, tempRectF.left + padH + dotSpace, textY, textPaint)
        }

        private fun easeOut(t: Float): Float {
            val clamped = t.coerceIn(0f, 1f)
            val inv = 1f - clamped
            return 1f - inv * inv * inv
        }

        private fun easeInOut(t: Float): Float {
            val clamped = t.coerceIn(0f, 1f)
            return if (clamped < 0.5f) 2f * clamped * clamped else 1f - (-2f * clamped + 2f) * (-2f * clamped + 2f) / 2f
        }

        private data class TapEffect(
            val bounds: Rect?,
            val x: Float,
            val y: Float,
            val label: String?,
            val startedMs: Long,
            val durationMs: Long,
        )

        private data class DragEffect(
            val startBounds: Rect?,
            val endBounds: Rect?,
            val startX: Float,
            val startY: Float,
            val endX: Float,
            val endY: Float,
            val label: String?,
            val startedMs: Long,
            val durationMs: Long,
        )

        private data class ScrollEffect(
            val forward: Boolean,
            val startedMs: Long,
            val durationMs: Long,
        )

        private data class ScanEffect(
            val startedMs: Long,
            val durationMs: Long,
        )

        private data class PulseBadge(
            val label: String,
            val startedMs: Long,
            val durationMs: Long,
        )
    }
}
