package com.uni404.speechkit.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Background "Scope": an old phosphor oscilloscope drawing Lissajous figures.
 * Your pitch picks the figure (deep voice: a calm 1:1 ellipse; higher: knottier ratios),
 * loudness sets its size and spin, and the beam leaves a fading trail like a CRT.
 * Purely decorative; it reads only the same two numbers the other backgrounds do.
 */
internal class PhosphorScope {
    private class Trace(val fx: Float, val fy: Float, val phase: Float, val amp: Float)

    // Frequency pairs, from calm to knotty.
    private val ratios = arrayOf(1f to 1f, 1f to 2f, 2f to 3f, 3f to 4f, 3f to 5f, 4f to 5f, 5f to 6f)
    private var fx = 1f
    private var fy = 1f
    private var phase = 0f
    private var amp = 0f
    private var lastNanos = 0L
    private val trail = ArrayDeque<Trace>()
    private val path = Path()

    fun step(w: Float, h: Float, frameNanos: Long, energy: Float, pitch: Float) {
        val dt = if (lastNanos == 0L) 0.033f else ((frameNanos - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
        lastNanos = frameNanos
        // Pitch -1..1 → which figure; ease toward it so shapes morph instead of jumping.
        val idx = (((pitch + 1f) / 2f) * (ratios.size - 1)).toInt().coerceIn(0, ratios.size - 1)
        val (tx, ty) = if (energy < 0.02f) ratios[0] else ratios[idx]
        fx += (tx - fx) * (dt * 3f).coerceAtMost(1f)
        fy += (ty - fy) * (dt * 3f).coerceAtMost(1f)
        phase = (phase + dt * (0.35f + energy * 4f)) % (2f * PI.toFloat())
        val target = min(w, h) * (0.14f + energy * 0.24f)
        amp += (target - amp) * (dt * 6f).coerceAtMost(1f)
        trail.addFirst(Trace(fx, fy, phase, amp))
        while (trail.size > PERSISTENCE) trail.removeLast()
    }

    fun draw(scope: DrawScope, color: Color, alpha: Float, energy: Float) = with(scope) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        // A faint graticule, like the scope's glass.
        val side = min(size.width, size.height) * 0.8f
        val cell = side / 8f
        val grid = color.copy(alpha = 0.06f * alpha)
        for (i in 0..8) {
            val o = -side / 2f + i * cell
            drawLine(grid, Offset(cx + o, cy - side / 2f), Offset(cx + o, cy + side / 2f), strokeWidth = 1f)
            drawLine(grid, Offset(cx - side / 2f, cy + o), Offset(cx + side / 2f, cy + o), strokeWidth = 1f)
        }
        // Oldest first, so the newest beam sits on top.
        val glowW = 7f * density
        val beamW = (1.4f + energy * 1.6f) * density
        trail.reversed().forEachIndexed { i, t ->
            val age = 1f - i.toFloat() / PERSISTENCE // 0 = oldest … ~1 = newest
            val fade = age * age
            trace(t, cx, cy)
            drawPath(path, color.copy(alpha = (0.10f * fade * alpha).coerceIn(0f, 1f)), style = Stroke(glowW, cap = StrokeCap.Round))
            drawPath(path, color.copy(alpha = (0.75f * fade * alpha).coerceIn(0f, 1f)), style = Stroke(beamW, cap = StrokeCap.Round))
        }
        // The hot spot where the beam is right now.
        trail.firstOrNull()?.let { t ->
            val p = point(t, cx, cy, POINTS - 1)
            drawCircle(Color.White.copy(alpha = (0.6f + energy * 0.4f) * alpha), radius = (2f + energy * 3f) * density, center = p)
        }
    }

    private fun point(t: Trace, cx: Float, cy: Float, i: Int): Offset {
        val s = i.toFloat() / (POINTS - 1) * 2f * PI.toFloat()
        return Offset(cx + t.amp * sin(t.fx * s + t.phase), cy + t.amp * sin(t.fy * s))
    }

    private fun trace(t: Trace, cx: Float, cy: Float) {
        path.reset()
        val p0 = point(t, cx, cy, 0)
        path.moveTo(p0.x, p0.y)
        for (i in 1 until POINTS) { val p = point(t, cx, cy, i); path.lineTo(p.x, p.y) }
    }

    private companion object {
        const val POINTS = 240
        const val PERSISTENCE = 8
    }
}
