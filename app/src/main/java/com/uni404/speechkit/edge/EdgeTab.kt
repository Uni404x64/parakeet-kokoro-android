package com.uni404.speechkit.edge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The Edge Tab: a compact rounded tab flush to the screen edge, in the app icon's colours (dark
 * with the cyan mic), the mic half peeking out from the edge.
 *
 * States: idle (faint, set by How visible when idle), lit (a text box has focus), connecting
 * (amber: listening, but no sound from the mic yet), listening (red, glow and mic pulse with
 * your voice), finishing (cyan breathing while Parakeet finishes). The view is wider and taller
 * than the tab so the glow has room; only the tab itself is kept clear of Android's Back swipe.
 */
open class EdgeTab(ctx: Context) : View(ctx) {
    enum class State { IDLE, LIT, CONNECTING, LISTENING, FINISHING }

    var right = true
    /** The tab's own size in px; the view adds [glowX] inward and [glowY] above and below. */
    var tabW = 24f
    var tabH = 76f
    var glowX = 14f
    var glowY = 8f
    var idleAlpha = 0.4f
    var state = State.IDLE
        set(v) { if (field != v) { field = v; invalidate() } }
    /** Mic level, 0..1, while listening. */
    var level = 0f
        set(v) { field = v.coerceIn(0f, 1f); if (state == State.LISTENING) invalidate() }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mic: Path = runCatching { PathParser.createPathFromPathData(MIC_PATH) }.getOrElse { Path() }
    private val drawnMic = Path()
    private val m = Matrix()
    private val rect = RectF()
    private var shownLevel = 0f
    private var pulseUntil = 0L

    /** A short pulse so the tab is easy to spot, e.g. when the service has just started. */
    fun pulse() {
        pulseUntil = SystemClock.uptimeMillis() + PULSE_MS
        postInvalidateOnAnimation()
    }

    /** Keeps Android's Back swipe (and Samsung's Edge panel) off the tab. Call after every move. */
    fun refreshExclusion() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || width == 0) return
        val l = if (right) (width - tabW).toInt() else 0
        val t = glowY.toInt()
        systemGestureExclusionRects = listOf(Rect(l, t, l + tabW.toInt(), t + tabH.toInt()))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        refreshExclusion()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val w = width.toFloat()
        val top = glowY
        val bottom = glowY + tabH
        val r = min(tabW, tabH / 2f)
        // The tab rect runs past the screen edge so the outer corners stay square.
        val inner = if (right) w - tabW else tabW
        val accent = when (state) {
            State.LISTENING -> RED
            State.CONNECTING -> AMBER
            else -> CYAN
        }
        var animating = false

        // Glow: grows with your voice while listening, breathes while finishing, pulses on start.
        shownLevel += (level - shownLevel) * 0.45f
        val pulseLeft = pulseUntil - now
        val glow = when {
            state == State.LISTENING -> shownLevel.also { if (it > 0.01f) animating = true }
            state == State.FINISHING || state == State.CONNECTING -> {
                animating = true
                0.25f + 0.2f * sin(now / 260.0 * PI).toFloat()
            }
            pulseLeft > 0 -> {
                animating = true
                val p = 1f - pulseLeft.toFloat() / PULSE_MS
                sin(p * 3 * PI).toFloat().let { if (it < 0) -it else it } * (1f - p)
            }
            else -> 0f
        }
        if (glow > 0.01f) {
            val gx = glowX * glow
            val gy = glowY * glow
            fill.color = accent
            fill.alpha = (90 * min(1f, glow + 0.3f)).toInt()
            if (right) rect.set(inner - gx, top - gy, w + r, bottom + gy) else rect.set(-r, top - gy, inner + gx, bottom + gy)
            canvas.drawRoundRect(rect, r + gx, r + gx, fill)
        }

        // The tab itself: dark like the app icon, with a thin accent edge.
        val active = state != State.IDLE
        val a = if (active || pulseLeft > 0) 0.92f else idleAlpha
        if (right) rect.set(inner, top, w + r, bottom) else rect.set(-r, top, inner, bottom)
        fill.color = DARK
        fill.alpha = (255 * a).toInt()
        canvas.drawRoundRect(rect, r, r, fill)
        stroke.strokeWidth = max(1f, tabW / 16f)
        stroke.color = accent
        stroke.alpha = (255 * if (active) 0.9f else a * 0.8f).toInt()
        canvas.drawRoundRect(rect, r, r, stroke)

        // The mic, centred a little past the tab's middle toward the edge, so about half peeks out.
        val micH = min(tabH * 0.72f, tabW * 1.9f) * (1f + if (state == State.LISTENING) 0.18f * shownLevel else 0f)
        val scale = micH / MIC_H
        val cx = if (right) w - tabW * 0.32f else tabW * 0.32f
        val cy = (top + bottom) / 2f
        m.reset()
        m.postTranslate(-MIC_W / 2f, -MIC_H / 2f)
        m.postScale(scale, scale)
        m.postTranslate(cx, cy)
        drawnMic.reset()
        mic.transform(m, drawnMic)
        canvas.save()
        canvas.clipRect(rect)
        iconPaint.color = if (state == State.IDLE) CYAN else accent
        iconPaint.alpha = (255 * if (active) 0.95f else min(1f, a + 0.15f) * 0.85f).toInt()
        canvas.drawPath(drawnMic, iconPaint)
        canvas.restore()

        if (animating) postInvalidateOnAnimation()
    }

    companion object {
        const val PULSE_MS = 1400L
        const val CYAN = 0xFF38BDF8.toInt()
        const val RED = 0xFFFF5252.toInt()
        const val AMBER = 0xFFFFB300.toInt()
        const val DARK = 0xFF0B0F14.toInt()
        // The launcher icon's mic glyph (24 x 30 units).
        private const val MIC_PATH = "M12,0a5,5 0,0 0,-5 5v9a5,5 0,0 0,10 0V5a5,5 0,0 0,-5 -5zM3,13h2a7,7 0,0 0,14 0h2a9,9 0,0 1,-8 8.9V27h4v3H7v-3h4v-5.1A9,9 0,0 1,3 13z"
        private const val MIC_W = 24f
        private const val MIC_H = 30f
    }
}
