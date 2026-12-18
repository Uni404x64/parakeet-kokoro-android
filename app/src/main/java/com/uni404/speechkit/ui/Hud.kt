package com.uni404.speechkit.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import kotlin.math.roundToInt
import kotlin.math.abs
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.BuildConfig
import com.uni404.speechkit.Mode
import com.uni404.speechkit.SpeakState
import kotlin.math.sqrt
import kotlin.random.Random

/** History on the left, the Speak | Clip | Text switcher in the middle, Settings on the right. */
@Composable
fun HudTopBar(vm: AppViewModel, position: () -> Float) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { vm.showHistory = true }) { Icon(Icons.Filled.History, "History") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { ModeSwitcher(vm, position) }
        IconButton(onClick = { vm.showSettings = true }) { Icon(Icons.Filled.Settings, "Settings") }
    }
}

/**
 * The fixed-height strip under the top bar. Idle, it shows the build stamp; while something
 * runs, the status with a short build tag, so a screenshot always carries the build number.
 * Its height never changes, so nothing below it moves.
 */
@Composable
fun HudStrip(vm: AppViewModel, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val spec = LocalSpec.current
    val muted = spec.textMuted.c().copy(alpha = 0.8f)
    Row(
        modifier.fillMaxWidth().height(22.dp).clip(CircleShape).clickable(onClick = onTap).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pill = vm.pillText
        if (pill == null) {
            Spacer(Modifier.weight(1f))
            Text("SpeechKit 404 · build ${BuildConfig.BUILD_NUMBER}", fontSize = 11.sp, color = muted, maxLines = 1)
            Spacer(Modifier.weight(1f))
        } else {
            if (vm.busy || vm.downloading || vm.saving) {
                CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = spec.accent.c())
                Spacer(Modifier.width(6.dp))
            }
            Text(pill, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(" · b${BuildConfig.BUILD_NUMBER}", fontSize = 10.sp, color = muted, maxLines = 1)
            Spacer(Modifier.weight(1f))
        }
    }
}

/**
 * Speak | Clip | Text, in the top bar. The lit pill follows the pager's live position, so it
 * slides with a swipe instead of waiting for the page to settle. Taps still set vm.mode.
 * [position] is page + offset fraction; it's read only where it's drawn.
 */
@Composable
fun ModeSwitcher(vm: AppViewModel, position: () -> Float, modifier: Modifier = Modifier) {
    val spec = LocalSpec.current
    val accent = spec.accent.c()
    val gap = 2.dp
    val last = (Mode.entries.size - 1).toFloat()
    // Fits between the two corner icons down to a 360dp-wide phone: slots shrink to share
    // whatever width is left, up to 84dp each.
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
    val slot = ((maxWidth - 8.dp - gap * 2) / 3).coerceIn(56.dp, 84.dp)
    Surface(
        shape = CircleShape,
        color = spec.surface.c().copy(alpha = 0.92f),
        contentColor = spec.text.c(),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.height(40.dp),
    ) {
        Box(Modifier.padding(3.dp).fillMaxHeight()) {
            // The one lit pill, moved in the layout phase (no recomposition per frame).
            Box(
                Modifier
                    .offset { IntOffset(((slot + gap).toPx() * position().coerceIn(0f, last)).roundToInt(), 0) }
                    .width(slot).fillMaxHeight()
                    .background(accent, CircleShape)
            )
            Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                Mode.entries.forEachIndexed { i, m ->
                    Box(
                        Modifier.fillMaxHeight().width(slot).clip(CircleShape).clickable { vm.mode = m },
                        contentAlignment = Alignment.Center,
                    ) {
                        // How much of the pill sits under this label: 1 = fully, 0 = none.
                        val lit = (1f - abs(position().coerceIn(0f, last) - i)).coerceIn(0f, 1f)
                        Text(
                            m.label,
                            // the lit pill keeps its own on-accent color, not the theme text
                            color = lerp(spec.text.c(), spec.onAccent.c(), lit),
                            fontWeight = if (lit > 0.5f) FontWeight.SemiBold else FontWeight.Normal,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * Optional moving background: a drifting neural net or matrix rain. About 30 frames a
 * second, stopped while the app is in the background or busy with speech work (it stays
 * drawn, just dimmed and still), so it never takes time from Kokoro or Parakeet.
 */
@Composable
fun BackgroundCanvas(vm: AppViewModel) {
    val effect = vm.bgEffect
    if (effect == 0) return
    val owner = LocalLifecycleOwner.current
    val state by owner.lifecycle.currentStateFlow.collectAsState()
    val busy = vm.busy || vm.downloading
    val active = state.isAtLeast(Lifecycle.State.RESUMED) && !busy
    val dim by animateFloatAsState(if (busy) 0.35f else 1f, label = "bg-dim")
    val accent = LocalSpec.current.accent.c()
    val intensity = vm.bgIntensity.coerceIn(0.05f, 1f)

    val net = remember { NeuralNet() }
    val rain = remember { MatrixRain() }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active, effect) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (t - last >= 33_000_000L) { last = t; frame = t }
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val f = frame // read here so only drawing repeats, not layout
        val a = intensity * dim
        if (effect == 1) net.step(size.width, size.height, f).let { net.draw(this, accent, a) }
        else rain.step(size.width, size.height, density, f).let { rain.draw(this, accent, a) }
    }
}

private class NeuralNet {
    private val n = 30
    private val x = FloatArray(n); private val y = FloatArray(n)
    private val vx = FloatArray(n); private val vy = FloatArray(n)
    private var w = 0f; private var h = 0f
    private var lastFrame = -1L

    fun step(width: Float, height: Float, frame: Long) {
        if (width != w || height != h) {
            w = width; h = height
            val r = Random(404)
            for (i in 0 until n) {
                x[i] = r.nextFloat() * w; y[i] = r.nextFloat() * h
                vx[i] = (r.nextFloat() - 0.5f) * 0.9f; vy[i] = (r.nextFloat() - 0.5f) * 0.9f
            }
        }
        if (frame == lastFrame) return
        lastFrame = frame
        for (i in 0 until n) {
            x[i] += vx[i]; y[i] += vy[i]
            if (x[i] < 0f || x[i] > w) vx[i] = -vx[i]
            if (y[i] < 0f || y[i] > h) vy[i] = -vy[i]
        }
    }

    fun draw(s: androidx.compose.ui.graphics.drawscope.DrawScope, c: Color, a: Float) {
        val reach = minOf(w, h) * 0.28f
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val dx = x[i] - x[j]; val dy = y[i] - y[j]
                val d = sqrt(dx * dx + dy * dy)
                if (d < reach) s.drawLine(c.copy(alpha = (1f - d / reach) * 0.35f * a), Offset(x[i], y[i]), Offset(x[j], y[j]), strokeWidth = 1.2f)
            }
            s.drawCircle(c.copy(alpha = 0.55f * a), radius = 3.2f, center = Offset(x[i], y[i]))
        }
    }
}

private class MatrixRain {
    private val glyphs = "01アイウエオカキクケコサシスセソタチツテト404ﾊﾋﾌﾍﾎ".toCharArray()
    private var cols = 0
    private var cell = 0f
    private var heads = FloatArray(0)
    private var speeds = FloatArray(0)
    private var chars = CharArray(0)
    private val rows = 64
    private val r = Random(404)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private var lastFrame = -1L
    private var h = 0f

    fun step(width: Float, height: Float, density: Float, frame: Long) {
        val c = 16f * density
        val nc = (width / c).toInt().coerceAtLeast(1)
        if (nc != cols || c != cell || height != h) {
            cols = nc; cell = c; h = height
            heads = FloatArray(cols) { r.nextFloat() * height / c }
            speeds = FloatArray(cols) { 0.25f + r.nextFloat() * 0.45f }
            chars = CharArray(cols * rows) { glyphs[r.nextInt(glyphs.size)] }
            paint.textSize = c * 0.9f
        }
        if (frame == lastFrame) return
        lastFrame = frame
        for (i in 0 until cols) {
            heads[i] += speeds[i]
            if (heads[i] * cell > h + 14 * cell) heads[i] = -r.nextFloat() * 10f
            if (r.nextFloat() < 0.08f) chars[i * rows + r.nextInt(rows)] = glyphs[r.nextInt(glyphs.size)]
        }
    }

    fun draw(s: androidx.compose.ui.graphics.drawscope.DrawScope, c: Color, a: Float) {
        s.drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            for (i in 0 until cols) {
                val head = heads[i].toInt()
                for (k in 0 until 14) {
                    val row = head - k
                    if (row < 0) break
                    val yPos = row * cell
                    if (yPos > h) continue
                    val alpha = (if (k == 0) 0.9f else (1f - k / 14f) * 0.45f) * a
                    paint.color = c.copy(alpha = alpha).toArgb()
                    nc.drawText(chars, i * rows + (row % rows), 1, i * cell, yPos, paint)
                }
            }
        }
    }
}
