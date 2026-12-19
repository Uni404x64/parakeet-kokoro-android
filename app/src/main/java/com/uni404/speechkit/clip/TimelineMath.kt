package com.uni404.speechkit.clip

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * The Clip timeline's geometry, kept pure so it can be unit tested.
 *
 * The playhead is a fixed line in the middle of the strip and the strip slides under it:
 * the visible window is [centre - span/2, centre + span/2]. Dragging the strip moves the
 * centre (that is the scrub), pinching changes the span around the centre (that is the zoom).
 */
object TimelineMath {
    /** The closest zoom: 2 seconds across, or 1/400 of a very long source, never more than the whole thing. */
    fun minSpan(durMs: Long): Long = min(max(2_000L, durMs / 400), durMs.coerceAtLeast(1L))

    /** The widest zoom shows the whole source across the strip (half of it either side of the playhead at the ends). */
    fun maxSpan(durMs: Long): Long = durMs.coerceAtLeast(1L)

    fun clampSpan(spanMs: Long, durMs: Long): Long = spanMs.coerceIn(minSpan(durMs), maxSpan(durMs))

    /** Pinch: fingers [factor] times further apart show [factor] times less time. */
    fun zoom(spanMs: Long, factor: Float, durMs: Long): Long {
        if (factor <= 0f || factor.isNaN()) return clampSpan(spanMs, durMs)
        return clampSpan((spanMs / factor.toDouble()).roundToLong(), durMs)
    }

    fun startOf(centreMs: Long, spanMs: Long): Long = centreMs - spanMs / 2

    /** The time under [x] (not clamped to the source; the caller clamps). */
    fun msAt(x: Float, widthPx: Float, centreMs: Long, spanMs: Long): Long =
        startOf(centreMs, spanMs) + (x / widthPx.coerceAtLeast(1f) * spanMs).roundToLong()

    fun xOf(ms: Long, widthPx: Float, centreMs: Long, spanMs: Long): Float =
        (ms - startOf(centreMs, spanMs)).toFloat() / spanMs.coerceAtLeast(1L) * widthPx

    /** A one-finger drag of [dxPx]: the strip follows the finger, so the time under the playhead goes the other way. */
    fun scrub(centreMs: Long, dxPx: Float, widthPx: Float, spanMs: Long, durMs: Long): Long =
        (centreMs - (dxPx / widthPx.coerceAtLeast(1f) * spanMs).roundToLong()).coerceIn(0L, durMs.coerceAtLeast(0L))

    /** A fling's speed in ms of source per second, from the finger's speed in px per second. */
    fun flingMsPerSec(pxPerSec: Float, widthPx: Float, spanMs: Long): Float = -pxPerSec / widthPx.coerceAtLeast(1f) * spanMs

    /**
     * Dragging a trim handle into the outer [zone] of the strip slides the strip that way, faster
     * the deeper the finger goes. Returns ms to move per ~16 ms frame (0 when not at an edge).
     */
    fun edgePan(x: Float, widthPx: Float, spanMs: Long, zone: Float = 0.1f): Long {
        val w = widthPx.coerceAtLeast(1f)
        val edge = w * zone
        val depth = when {
            x < edge -> -((edge - x) / edge).coerceIn(0f, 1f)
            x > w - edge -> ((x - (w - edge)) / edge).coerceIn(0f, 1f)
            else -> 0f
        }
        return (spanMs * 0.03f * depth).roundToLong()
    }

    private val rulerSteps = longArrayOf(
        100, 200, 500, 1_000, 2_000, 5_000, 10_000, 15_000, 30_000,
        60_000, 120_000, 300_000, 600_000, 900_000, 1_800_000, 3_600_000,
    )

    /** The ruler's labelled step: the smallest one that leaves at least [minLabelPx] between labels. */
    fun rulerStep(spanMs: Long, widthPx: Float, minLabelPx: Float): Long {
        val pxPerMs = widthPx / spanMs.coerceAtLeast(1L)
        return rulerSteps.firstOrNull { it * pxPerMs >= minLabelPx } ?: rulerSteps.last()
    }

    // ---- Thumbnails. Level 0 is the 10 frames made when a source loads (the middle of each
    // tenth). Each level up halves the time a frame covers, so frames made at one zoom stay
    // useful at the next and can be cached by (level, index).
    const val MAX_TILE_LEVEL = 12

    fun tileMs(durMs: Long, level: Int): Long = max(1L, durMs / (10L shl level))

    /** The coarsest level whose frames are no wider than [tilePx] on screen. */
    fun tileLevel(durMs: Long, spanMs: Long, widthPx: Float, tilePx: Float): Int {
        val wanted = spanMs * tilePx / widthPx.coerceAtLeast(1f)
        var l = 0
        while (l < MAX_TILE_LEVEL && tileMs(durMs, l) > wanted) l++
        return l
    }

    /** Frame indexes at [level] that touch the visible window, plus [extra] either side for a little scrolling. */
    fun visibleTiles(durMs: Long, level: Int, centreMs: Long, spanMs: Long, extra: Int = 0): IntRange {
        val t = tileMs(durMs, level)
        val count = ((durMs + t - 1) / t).toInt()
        if (count <= 0) return IntRange.EMPTY
        val first = (startOf(centreMs, spanMs) / t).toInt() - extra
        val last = ((startOf(centreMs, spanMs) + spanMs) / t).toInt() + extra
        return first.coerceAtLeast(0)..last.coerceAtMost(count - 1)
    }

    /** Where in a tile's time span its frame is taken: the middle. */
    fun tileFrameMs(durMs: Long, level: Int, index: Int): Long {
        val t = tileMs(durMs, level)
        return (index * t + t / 2).coerceAtMost(durMs - 1).coerceAtLeast(0L)
    }
}
