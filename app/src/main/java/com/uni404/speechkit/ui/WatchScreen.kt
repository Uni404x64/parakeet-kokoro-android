package com.uni404.speechkit.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.clip.ClipTools
import kotlinx.coroutines.delay

/** Playback speeds the speed button steps through, in order. */
internal val WATCH_SPEEDS = listOf(1f, 1.25f, 1.5f, 2f, 0.5f, 0.75f)

/** The speed after [now] in [WATCH_SPEEDS]; an odd speed goes back to normal. */
internal fun nextSpeed(now: Float): Float {
    val i = WATCH_SPEEDS.indexOfFirst { kotlin.math.abs(it - now) < 0.01f }
    return if (i < 0) 1f else WATCH_SPEEDS[(i + 1) % WATCH_SPEEDS.size]
}

/** "1×", "1.25×", "0.5×". */
internal fun speedLabel(s: Float): String =
    (if (s == s.toInt().toFloat()) s.toInt().toString() else s.toString().trimEnd('0').trimEnd('.')) + "×"

/** Where a double tap at [x] across a [width] goes: -1 back, 1 forward, 0 play/pause. */
internal fun tapZone(x: Float, width: Float): Int = when {
    width <= 0f -> 0
    x < width / 3f -> -1
    x > width * 2f / 3f -> 1
    else -> 0
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Watch mode: Clip's file full screen, for watching or listening rather than editing.
 * The whole file plays (In and Out are left alone), the system bars hide, a wide video
 * turns the screen sideways, and the controls are big. Tap shows or hides them, double tap
 * on the left or right third skips 10 seconds, Back returns to the editor.
 */
@Composable
fun WatchScreen(vm: AppViewModel) {
    val player = vm.clipPlayer ?: return
    val video = vm.clipHasVideo
    val activity = LocalContext.current.activity()
    val view = LocalView.current
    // Wide video turns the phone sideways; the rotate button flips it either way.
    var landscape by remember { mutableStateOf(video && vm.clipVideoAspect > 1.05f) }

    DisposableEffect(Unit) {
        val ctl = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(WindowInsetsCompat.Type.systemBars())
        val before = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose {
            ctl?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = before
            // Speed is for watching; the editor always plays at normal speed.
            player.setPlaybackSpeed(1f)
            player.setSeekParameters(SeekParameters.EXACT)
        }
    }
    if (video) LaunchedEffect(landscape) {
        activity?.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }
    BackHandler { vm.clipWatching = false }

    var pos by remember { mutableLongStateOf(player.currentPosition) }
    var dur by remember { mutableLongStateOf(vm.clipDurationMs) }
    var ended by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableStateOf(player.playbackParameters.speed) }
    var showControls by remember { mutableStateOf(true) }
    var poke by remember { mutableIntStateOf(0) }
    // The "-10 s" / "+10 s" bubble: side and how far the taps have gone so far.
    var flashSide by remember { mutableIntStateOf(0) }
    var flashSec by remember { mutableIntStateOf(0) }
    var flashKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(player) {
        while (true) {
            if (!dragging) pos = player.currentPosition
            player.duration.takeIf { it > 0 }?.let { dur = it }
            ended = player.playbackState == Player.STATE_ENDED
            delay(200)
        }
    }
    // Controls fade out after 3 s of playing untouched; audio keeps them up, there's nothing to see.
    LaunchedEffect(showControls, poke, vm.clipPlaying, dragging) {
        if (video && showControls && vm.clipPlaying && !dragging) { delay(3000); showControls = false }
    }
    LaunchedEffect(ended) { if (ended) showControls = true }
    LaunchedEffect(flashKey) { if (flashKey > 0) { delay(700); flashSide = 0; flashSec = 0 } }

    fun toggle() {
        when {
            player.isPlaying -> player.pause()
            player.playbackState == Player.STATE_ENDED -> { player.seekTo(0); player.play() }
            else -> player.play()
        }
        poke++
    }
    fun skip(ms: Long) {
        val to = (player.currentPosition + ms).coerceIn(0L, dur.coerceAtLeast(0L))
        player.setSeekParameters(SeekParameters.EXACT)
        player.seekTo(to); pos = to
        val side = if (ms < 0) -1 else 1
        flashSec = if (flashSide == side) flashSec + (ms / 1000).toInt() else (ms / 1000).toInt()
        flashSide = side; flashKey++
        poke++
    }

    val white = Color.White
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { showControls = !showControls; poke++ },
                    onDoubleTap = { o ->
                        when (tapZone(o.x, size.width.toFloat())) {
                            -1 -> skip(-10_000)
                            1 -> skip(10_000)
                            else -> toggle()
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (video) ContentFrame(player, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
            Icon(Icons.Filled.MusicNote, null, tint = white.copy(alpha = 0.5f), modifier = Modifier.size(120.dp))
            Text(
                vm.clipTitle, color = white, style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 16.dp, bottom = 160.dp),
            )
        }

        if (flashSide != 0) Box(
            Modifier.fillMaxSize().padding(horizontal = 48.dp),
            contentAlignment = if (flashSide < 0) Alignment.CenterStart else Alignment.CenterEnd,
        ) {
            Text(
                (if (flashSec > 0) "+" else "−") + "${kotlin.math.abs(flashSec)} s",
                color = white, style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        AnimatedVisibility(showControls || !video, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize()
                    .background(if (video) Color.Black.copy(alpha = 0.35f) else Color.Transparent)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.clipWatching = false }) { Icon(Icons.Filled.FullscreenExit, "Back to the editor", tint = white) }
                    Text(
                        if (video) vm.clipTitle else "", color = white, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { speed = nextSpeed(speed); player.setPlaybackSpeed(speed); poke++ }) {
                        Text(speedLabel(speed), color = white, style = MaterialTheme.typography.titleMedium)
                    }
                    if (video) IconButton(onClick = { landscape = !landscape; poke++ }) {
                        Icon(Icons.Filled.ScreenRotation, if (landscape) "Turn upright" else "Turn sideways", tint = white)
                    }
                }

                Row(
                    Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BigButton(Icons.Filled.Replay10, "Back 10 seconds", 48.dp) { skip(-10_000) }
                    BigButton(
                        when { vm.clipPlaying -> Icons.Filled.Pause; ended -> Icons.Filled.Replay; else -> Icons.Filled.PlayArrow },
                        when { vm.clipPlaying -> "Pause"; ended -> "Play again"; else -> "Play" },
                        72.dp,
                    ) { toggle() }
                    BigButton(Icons.Filled.Forward10, "Forward 10 seconds", 48.dp) { skip(10_000) }
                }

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Slider(
                        value = (if (dragging) dragPos else pos).toFloat().coerceIn(0f, dur.toFloat().coerceAtLeast(1f)),
                        valueRange = 0f..dur.toFloat().coerceAtLeast(1f),
                        onValueChange = {
                            // Nearest keyframe while the finger moves, the exact frame once it lets go.
                            dragging = true; dragPos = it.toLong(); poke++
                            player.setSeekParameters(SeekParameters.CLOSEST_SYNC); player.seekTo(dragPos)
                        },
                        onValueChangeFinished = {
                            player.setSeekParameters(SeekParameters.EXACT); player.seekTo(dragPos)
                            pos = dragPos; dragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = white, activeTrackColor = white, inactiveTrackColor = white.copy(alpha = 0.3f),
                        ),
                    )
                    Row {
                        Text(ClipTools.clock(if (dragging) dragPos else pos, false), color = white, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.weight(1f))
                        Text(ClipTools.clock(dur, false), color = white.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

@Composable
private fun BigButton(icon: ImageVector, label: String, size: Dp, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(size + 24.dp).background(Color.Black.copy(alpha = 0.35f), CircleShape),
    ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(size)) }
}
