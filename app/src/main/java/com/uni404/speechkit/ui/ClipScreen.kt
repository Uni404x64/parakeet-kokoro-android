@file:OptIn(UnstableApi::class)

package com.uni404.speechkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.clip.ClipOut
import com.uni404.speechkit.clip.ClipTools
import com.uni404.speechkit.clip.TimelineMath
import androidx.compose.ui.text.drawText
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import kotlinx.coroutines.launch
import com.uni404.speechkit.engine.YouTube
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Clip mode, the pre-editor: load a YouTube video or a file once, then cut as many
 * parts out of it as you like. The source stays loaded after every save.
 */
@Composable
fun ClipScreen(vm: AppViewModel) {
    if (vm.clipSource == null) SourcePicker(vm) else ClipEditor(vm)
}

@Composable
private fun SourcePicker(vm: AppViewModel) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.pickClipFile(it) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        vm.sharedLink?.let { link ->
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Shared link", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.sharedLink = null }) { Icon(Icons.Filled.Close, "Dismiss") }
                }
                Text(link, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                QualityChips(vm)
                Button(onClick = { vm.loadSharedLinkForClip() }, enabled = !vm.clipBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.ContentCut, null); Spacer(Modifier.width(8.dp)); Text("Load video for clipping")
                }
                OutlinedButton(onClick = { vm.transcribeSharedLink() }, enabled = !vm.yt.running, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Subtitles, null); Spacer(Modifier.width(8.dp)); Text("Transcribe audio now")
                }
            }
        }

        if (vm.clipLoading) Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (vm.clipLoadProgress < 0f) "Fetching video…" else "Downloading ${(vm.clipLoadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.cancelClipLoad() }) { Icon(Icons.Filled.Close, "Cancel") }
            }
            if (vm.clipLoadProgress < 0f) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { vm.clipLoadProgress }, modifier = Modifier.fillMaxWidth())
        }
        ErrorBanner(vm)

        Panel {
            SectionTitle("YouTube")
            OutlinedTextField(
                value = vm.ytUrl,
                onValueChange = { vm.ytUrl = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("https://youtu.be/…") },
                trailingIcon = {
                    IconButton(onClick = { pasteText(ctx)?.let { vm.ytUrl = it.trim() } ?: run { vm.toast = "Clipboard is empty" } }) {
                        Icon(Icons.Filled.ContentPaste, "Paste")
                    }
                },
            )
            QualityChips(vm)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.loadYouTubeClip() }, enabled = vm.ytUrl.isNotBlank() && !vm.clipBusy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Icon(Icons.Filled.ContentCut, null); Spacer(Modifier.width(8.dp)); Text("Load") }
                OutlinedButton(
                    onClick = { vm.transcribeYouTube() }, enabled = vm.ytUrl.isNotBlank() && !vm.yt.running,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Icon(Icons.Filled.Subtitles, null); Spacer(Modifier.width(6.dp)); Text("Transcribe") }
            }
        }

        Panel {
            SectionTitle("Your files")
            Muted("Any video or audio on your phone.")
            OutlinedButton(onClick = { pick.launch(arrayOf("video/*", "audio/*")) }, enabled = !vm.clipBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Filled.AudioFile, null); Spacer(Modifier.width(8.dp)); Text("Pick a file")
            }
        }
    }
}

@Composable
private fun QualityChips(vm: AppViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        YouTube.Quality.entries.forEach { q ->
            FilterChip(selected = vm.clipQuality == q, onClick = { vm.clipQuality = q }, label = { Text(q.label) })
        }
    }
}

@Composable
private fun ErrorBanner(vm: AppViewModel) {
    val err = vm.clipError ?: return
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(err, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.clipError = null }, modifier = Modifier.size(28.dp)) { Icon(Icons.Filled.Close, "Dismiss") }
            }
            // yt-dlp updates itself before downloads; this button only shows after a download fails.
            if (err.contains("ERROR") || err.contains("yt-dlp")) TextButton(onClick = { vm.updateYtDlp() }, enabled = !vm.ytUpdating) {
                Icon(Icons.Filled.SystemUpdateAlt, null); Spacer(Modifier.width(6.dp))
                Text(if (vm.ytUpdating) "Updating…" else "Update yt-dlp")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipEditor(vm: AppViewModel) {
    val player = vm.clipPlayer
    var pos by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    // How much time the timeline shows across; starts at the whole source.
    var span by remember(vm.clipSource, vm.clipDurationMs) { mutableLongStateOf(TimelineMath.maxSpan(vm.clipDurationMs)) }
    var fine by remember { mutableStateOf(false) }
    var askExport by remember { mutableStateOf(false) }
    var askClose by remember { mutableStateOf(false) }
    val inMs by rememberUpdatedState(vm.clipIn)
    val outMs by rememberUpdatedState(vm.clipOut)
    val loop by rememberUpdatedState(vm.clipLoop)

    // Playhead, plus stopping (or looping) at the Out point.
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        var before = p.currentPosition
        while (true) {
            pos = p.currentPosition
            playing = p.isPlaying
            if (playing) vm.clipProbe(pos)
            // Stop (or loop) only when playback runs across Out, so a file played on past Out
            // from Watch mode isn't paused the moment you come back.
            if (p.isPlaying && !vm.clipWatching && before < outMs && pos >= outMs) {
                if (loop) p.seekTo(inMs) else { p.pause(); p.seekTo(outMs) }
            }
            before = pos
            delay(40)
        }
    }
    // No pause when the screen turns off: audio keeps playing like any player, with Stop in
    // the notification. Leaving Clip (another mode, Settings) still pauses it.
    DisposableEffect(player) { onDispose { player?.pause() } }

    fun playPause() {
        val p = player ?: return
        if (p.isPlaying) { p.pause(); return }
        if (p.currentPosition < vm.clipIn || p.currentPosition >= vm.clipOut - 50 || p.playbackState == Player.STATE_ENDED) p.seekTo(vm.clipIn)
        p.play()
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(vm.clipTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Muted(ClipTools.clock(vm.clipDurationMs, false) + if (vm.clipHasVideo) " · video" else " · audio")
            }
            // × closes the source (the same icon Speak uses to dismiss its player strip).
            IconButton(
                onClick = { if (vm.clipMarks.isNotEmpty()) askClose = true else vm.closeClip() },
                enabled = !vm.clipBusy,
            ) { Icon(Icons.Filled.Close, "Close") }
        }
        if (askClose) androidx.compose.material3.AlertDialog(
            onDismissRequest = { askClose = false },
            title = { Text("Close this source?") },
            text = { Text("Your ${vm.clipMarks.size} marked part${if (vm.clipMarks.size == 1) "" else "s"} will be dropped.") },
            confirmButton = { TextButton(onClick = { askClose = false; vm.closeClip() }) { Text("Close") } },
            dismissButton = { TextButton(onClick = { askClose = false }) { Text("Keep") } },
        )

        // Preview: the video at its own shape (square at the tallest, so the editor stays in
        // reach), or a plain strip for audio. Tap plays, double tap or the corner button
        // opens Watch mode.
        Box(
            Modifier.fillMaxWidth().aspectRatio(if (vm.clipHasVideo) vm.clipVideoAspect.coerceIn(1f, 2.4f) else 4f)
                .background(Color.Black, MaterialTheme.shapes.medium)
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { vm.clipWatching = true }, onTap = { playPause() }) },
            contentAlignment = Alignment.Center,
        ) {
            // While Watch mode shows the video, this frame lets go of the player: one surface
            // at a time, and it takes the picture back when Watch mode closes.
            if (vm.clipHasVideo) { if (!vm.clipWatching) ContentFrame(player, Modifier.fillMaxSize(), surfaceType = SURFACE_TYPE_TEXTURE_VIEW, contentScale = ContentScale.Fit) }
            else Icon(Icons.Filled.MusicNote, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(36.dp))
            if (!playing) Icon(Icons.Filled.PlayArrow, "Play", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(48.dp))
            IconButton(
                onClick = { vm.clipWatching = true },
                modifier = Modifier.align(Alignment.BottomEnd),
            ) { Icon(Icons.Filled.Fullscreen, if (vm.clipHasVideo) "Watch full screen" else "Open the big player", tint = Color.White.copy(alpha = 0.85f)) }
        }

        Text(
            ClipTools.clock(pos), style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Timeline(
            vm, pos, span,
            onSpan = { span = it },
            onSeek = { ms, fast ->
                player?.let { p ->
                    // Nearest keyframe while the finger moves (fast on long files), exact once it stops.
                    p.setSeekParameters(if (fast) SeekParameters.CLOSEST_SYNC else SeekParameters.EXACT)
                    p.seekTo(ms)
                }
                pos = ms; vm.clipProbe(ms)
            },
            onScrubStart = { val p = player; val was = p?.isPlaying == true; if (was) p?.pause(); was },
            onScrubEnd = { was -> if (was) player?.play() },
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(ClipTools.clock(vm.clipIn), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.weight(1f))
            Text("Selection: " + ClipTools.clock(vm.clipOut - vm.clipIn), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            Text(ClipTools.clock(vm.clipOut), style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace)
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = { playPause() }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play") }
            IconButton(onClick = { vm.clipLoop = !vm.clipLoop }) {
                Icon(
                    Icons.Filled.Repeat, if (vm.clipLoop) "Looping the selection" else "Loop the selection",
                    tint = if (vm.clipLoop) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Slim padding and no word wrap: with the default 24 dp padding "Set Out" wrapped and
            // only "Set" showed (build 71).
            val trimPad = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
            OutlinedButton(onClick = { vm.moveClipIn(pos) }, modifier = Modifier.weight(1f), contentPadding = trimPad) {
                Text("Set In", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { vm.moveClipOut(pos) }, modifier = Modifier.weight(1f), contentPadding = trimPad) {
                Text("Set Out", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            // Pinch zooms; this button jumps between the whole source and the selection.
            val whole = span >= TimelineMath.maxSpan(vm.clipDurationMs)
            IconButton(onClick = {
                if (!whole) span = TimelineMath.maxSpan(vm.clipDurationMs)
                else {
                    span = TimelineMath.clampSpan((vm.clipOut - vm.clipIn) * 3 / 2, vm.clipDurationMs)
                    val mid = (vm.clipIn + vm.clipOut) / 2
                    player?.seekTo(mid); pos = mid
                }
            }) { Icon(if (whole) Icons.Filled.ZoomIn else Icons.Filled.ZoomOut, if (whole) "Zoom to the selection" else "Show the whole source") }
        }

        TextButton(onClick = { fine = !fine }) {
            Text(if (fine) "Fine adjust ▴" else "Fine adjust ▾", style = MaterialTheme.typography.labelLarge)
        }
        if (fine) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(selected = vm.clipNudgeIn, onClick = { vm.clipNudgeIn = true }, label = { Text("In") })
            FilterChip(selected = !vm.clipNudgeIn, onClick = { vm.clipNudgeIn = false }, label = { Text("Out") })
            Spacer(Modifier.weight(1f))
            listOf(-500L to "−0.5", -100L to "−0.1", 100L to "+0.1", 500L to "+0.5").forEach { (d, l) ->
                TextButton(onClick = { vm.nudgeClip(d) }, modifier = Modifier.width(54.dp)) { Text(l, maxLines = 1) }
            }
        }
        if (fine) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Snap to quiet", modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(checked = vm.clipSnap, onCheckedChange = { vm.clipSnap = it })
        }

        if (vm.clipMarks.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            vm.clipMarks.toList().forEachIndexed { i, m ->
                InputChip(
                    selected = m.inMs == vm.clipIn && m.outMs == vm.clipOut,
                    onClick = { vm.jumpToMark(m) },
                    label = { Text("#${i + 1} ${ClipTools.clock(m.inMs, false)}–${ClipTools.clock(m.outMs, false)}") },
                    trailingIcon = {
                        IconButton(onClick = { vm.removeClipMark(m) }, modifier = Modifier.size(20.dp)) {
                            Icon(Icons.Filled.Close, "Remove mark ${i + 1}", Modifier.size(16.dp))
                        }
                    },
                )
            }
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ClipOut.entries.filter { vm.clipHasVideo || !it.video }.forEach { f ->
                FilterChip(selected = vm.clipOutFormat == f, onClick = { vm.clipOutFormat = f }, label = { Text(f.label) })
            }
        }

        vm.clipExportLabel?.let { label ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Muted("$label… ${(vm.clipExportProgress * 100).toInt()}%")
                    LinearProgressIndicator(progress = { vm.clipExportProgress }, modifier = Modifier.fillMaxWidth())
                }
                IconButton(onClick = { vm.cancelClipExport() }) { Icon(Icons.Filled.Close, "Cancel export") }
            }
        }
        ErrorBanner(vm)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { vm.saveClip() }, enabled = !vm.clipBusy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                Icon(Icons.Filled.ContentCut, null); Spacer(Modifier.width(8.dp)); Text("Save clip", maxLines = 1)
            }
            OutlinedButton(onClick = { vm.addClipMark() }, modifier = Modifier.heightIn(min = 52.dp)) {
                Icon(Icons.Filled.Add, null); Spacer(Modifier.width(4.dp)); Text("Mark")
            }
            // Tap: transcribe the selection. Long-press: the whole source.
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                color = Color.Transparent,
                modifier = Modifier.combinedClickable(
                    enabled = !vm.files.running,
                    onClickLabel = "Transcribe the selection",
                    onLongClickLabel = "Transcribe the whole source",
                    onLongClick = { vm.transcribeClip(full = true) },
                    onClick = { vm.transcribeClip(full = false) },
                ),
            ) {
                Box(Modifier.height(52.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Subtitles, "Transcribe")
                }
            }
        }
        if (vm.clipMarks.isNotEmpty()) OutlinedButton(
            onClick = { askExport = true }, enabled = !vm.clipBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Export all (${vm.clipMarks.size})") }
        Muted(
            "Saves to " + (if (vm.clipOutFormat.video) "Movies" else "Music") + "/SpeechKit404."
        )
    }

    if (askExport) AlertDialog(
        onDismissRequest = { askExport = false },
        title = { Text("Export ${vm.clipMarks.size} marked parts") },
        text = { Text("Separate files, or one joined file?") },
        confirmButton = { TextButton(onClick = { askExport = false; vm.exportMarks(joined = false) }) { Text("Separate files") } },
        dismissButton = { TextButton(onClick = { askExport = false; vm.exportMarks(joined = true) }) { Text("One joined file") } },
    )
}

/**
 * The trim timeline. The playhead is the fixed white line in the middle and the strip slides
 * under it, like phone video editors:
 * - drag the strip (or the ruler) to scrub, and let go mid-swipe to fling;
 * - pinch to zoom in or out around the playhead;
 * - tap anywhere to jump there;
 * - drag a trim handle to move In or Out (it wins over scrubbing when the touch starts on it);
 *   holding it near either edge slides the strip that way.
 * Every touch here is consumed, so it never swipes to another tab.
 */
@Composable
private fun Timeline(
    vm: AppViewModel,
    pos: Long,
    span: Long,
    onSpan: (Long) -> Unit,
    onSeek: (Long, Boolean) -> Unit,
    onScrubStart: () -> Boolean,
    onScrubEnd: (Boolean) -> Unit,
) {
    val dur = vm.clipDurationMs.coerceAtLeast(1L)
    val accent = MaterialTheme.colorScheme.primary
    val stripBg = MaterialTheme.colorScheme.surfaceVariant
    val rulerInk = MaterialTheme.colorScheme.onSurfaceVariant
    val density = LocalDensity.current
    val handleGrab = with(density) { 28.dp.toPx() }
    val rulerH = with(density) { 22.dp.toPx() }
    val minLabelPx = with(density) { 64.dp.toPx() }
    val tilePx = with(density) { 84.dp.toPx() }
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = rulerInk)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val frames = vm.clipFrames
    val wave = vm.clipWave
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    // While a finger (or a fling) moves the strip, this is the time under the playhead; null = follow the player.
    var held by remember { mutableStateOf<Long?>(null) }
    var flingJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Whether the player was playing before the fling that a new touch interrupts.
    var flingWasPlaying by remember { mutableStateOf(false) }
    val posNow by rememberUpdatedState(pos)
    val centre = (held ?: pos).coerceIn(0L, dur)
    val seek by rememberUpdatedState(onSeek)
    val spanNow by rememberUpdatedState(span)
    val setSpan by rememberUpdatedState(onSpan)
    val startScrub by rememberUpdatedState(onScrubStart)
    val endScrub by rememberUpdatedState(onScrubEnd)

    BoxWithConstraints(Modifier.fillMaxWidth().height(106.dp)) {
        val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val heightPx = constraints.maxHeight.toFloat()

        // Sharper frames for what's on screen once the zoom settles.
        val level = TimelineMath.tileLevel(dur, span, widthPx, tilePx)
        val wanted = TimelineMath.visibleTiles(dur, level, centre, span, extra = 3)
        LaunchedEffect(level, wanted.first, wanted.last, vm.clipSource) {
            if (level > 0 && vm.clipHasVideo) { delay(250); vm.requestClipTiles(level, wanted) }
        }

        Canvas(
            Modifier.fillMaxSize().pointerInput(dur, widthPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val fling = flingJob
                    val caughtFling = fling?.isActive == true
                    fling?.cancel()
                    var c = held ?: posNow.coerceIn(0L, dur)
                    held = c
                    // Catching a fling carries on its scrub; the player is already paused by it.
                    val wasPlaying = if (caughtFling) flingWasPlaying else startScrub()
                    val xIn = TimelineMath.xOf(vm.clipIn, widthPx, c, spanNow)
                    val xOut = TimelineMath.xOf(vm.clipOut, widthPx, c, spanNow)
                    val dIn = abs(down.position.x - xIn)
                    val dOut = abs(down.position.x - xOut)
                    // 0 = strip, 1 = In handle, 2 = Out handle. Handles only in the strip, not on the ruler.
                    val target = when {
                        down.position.y < rulerH -> 0
                        dIn <= handleGrab && (dIn < dOut || (dIn == dOut && down.position.x < xIn)) -> 1
                        dOut <= handleGrab -> 2
                        else -> 0
                    }
                    val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var moved = false
                    var pinched = false
                    var lastX = down.position.x
                    var lastSeekAt = 0L
                    var pinchDist = 0f
                    fun seekThrottled(ms: Long, now: Long) {
                        if (now - lastSeekAt >= 60) { seek(ms, true); lastSeekAt = now }
                    }
                    fun moveHandle(x: Float) {
                        val ms = TimelineMath.msAt(x, widthPx, c, spanNow).coerceIn(0L, dur)
                        if (target == 1) vm.moveClipIn(ms) else vm.moveClipOut(ms)
                    }
                    while (true) {
                        val ev = withTimeoutOrNull(16L) { awaitPointerEvent() }
                        if (ev == null) {
                            // No movement this frame: keep sliding if a handle is held at an edge.
                            if (target != 0 && moved && !pinched) {
                                val step = TimelineMath.edgePan(lastX, widthPx, spanNow)
                                if (step != 0L) {
                                    c = (c + step).coerceIn(0L, dur); held = c
                                    moveHandle(lastX)
                                }
                            }
                            continue
                        }
                        ev.changes.forEach { it.consume() }
                        val pressed = ev.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            // Pinch: the span shrinks as the fingers spread, around the playhead.
                            val d = (pressed[0].position - pressed[1].position).getDistance()
                            if (!pinched || pinchDist <= 0f) { pinched = true; pinchDist = d; continue }
                            if (d > 0f) { setSpan(TimelineMath.zoom(spanNow, d / pinchDist, dur)); pinchDist = d }
                            continue
                        }
                        if (pinched) continue // one finger left after a pinch: wait for it to lift
                        val ch = pressed[0]
                        tracker.addPosition(ch.uptimeMillis, ch.position)
                        val dx = ch.position.x - ch.previousPosition.x
                        if (!moved && abs(ch.position.x - down.position.x) < viewConfiguration.touchSlop) continue
                        moved = true
                        lastX = ch.position.x
                        if (target == 0) {
                            c = TimelineMath.scrub(c, dx, widthPx, spanNow, dur); held = c
                            seekThrottled(c, ch.uptimeMillis)
                        } else {
                            moveHandle(ch.position.x)
                            // Show the frame at the handle while it moves.
                            seekThrottled(if (target == 1) vm.clipIn else vm.clipOut, ch.uptimeMillis)
                        }
                    }
                    when {
                        pinched -> { seek(c, false); held = null; endScrub(wasPlaying) }
                        !moved -> {
                            // A tap: jump to the time under the finger.
                            val ms = TimelineMath.msAt(down.position.x, widthPx, c, spanNow).coerceIn(0L, dur)
                            seek(ms, false); held = null; endScrub(wasPlaying)
                        }
                        target != 0 -> {
                            // A clean cut: let go next to a quiet spot and the handle moves onto it.
                            if (vm.snapClipEdge(isIn = target == 1)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            // The strip stays where it is; the player goes back under the playhead.
                            seek(c, false); held = null; endScrub(wasPlaying)
                        }
                        else -> {
                            val v = TimelineMath.flingMsPerSec(tracker.calculateVelocity().x, widthPx, spanNow)
                            if (abs(v) < spanNow * 0.3f) { seek(c, false); held = null; endScrub(wasPlaying) }
                            else {
                                flingWasPlaying = wasPlaying
                                flingJob = scope.launch {
                                    var vel = v
                                    var at = c.toFloat()
                                    var last = 0L
                                    while (abs(vel) > spanNow * 0.05f) {
                                        delay(16)
                                        at = (at + vel * 0.016f).coerceIn(0f, dur.toFloat())
                                        vel *= 0.92f
                                        held = at.toLong()
                                        last += 16
                                        if (last >= 60) { seek(at.toLong(), true); last = 0 }
                                        if (at <= 0f || at >= dur) break
                                    }
                                    // Only reached when the fling runs out; a new touch cancels it and takes over.
                                    seek(at.toLong(), false); held = null; endScrub(wasPlaying)
                                }
                            }
                        }
                    }
                }
            }
        ) {
            @Suppress("UNUSED_VARIABLE") val tiles = vm.clipTileVersion // read here so new frames redraw the strip
            val stripTop = rulerH
            val h = heightPx - stripTop
            fun x(ms: Long) = TimelineMath.xOf(ms, size.width, centre, span)
            val x0 = x(0L).coerceIn(0f, size.width)
            val x1 = x(dur).coerceIn(0f, size.width)

            // Ruler: ticks and times that adapt to the zoom.
            val step = TimelineMath.rulerStep(span, size.width, minLabelPx)
            val minor = if (step / 5 * size.width / span >= 8f) step / 5 else step / 2
            val viewStart = TimelineMath.startOf(centre, span)
            var t = (viewStart.coerceAtLeast(0L) / minor) * minor
            while (t <= minOf(dur, viewStart + span)) {
                val tx = x(t)
                val major = t % step == 0L
                drawRect(rulerInk.copy(alpha = if (major) 0.8f else 0.4f), Offset(tx, stripTop - if (major) 10f * density.density else 5f * density.density), Size(1.5f, if (major) 10f * density.density else 5f * density.density))
                if (major) {
                    val label = ClipTools.clock(t, tenths = step < 1000)
                    val m = measurer.measure(label, labelStyle)
                    drawText(m, topLeft = Offset(tx - m.size.width / 2f, 0f))
                }
                t += minor
            }

            // The strip: frames (video, sharper ones layered on as they land) or loudness bars.
            drawRect(stripBg.copy(alpha = 0.35f), Offset(0f, stripTop), Size(size.width, h))
            drawRect(stripBg, Offset(x0, stripTop), Size(x1 - x0, h))
            clipRect(left = 0f, top = stripTop, right = size.width, bottom = heightPx) {
                if (vm.clipHasVideo) {
                    fun tile(img: androidx.compose.ui.graphics.ImageBitmap, fromMs: Long, toMs: Long) {
                        val a = x(fromMs); val b = x(minOf(toMs, dur))
                        if (b < 0f || a > size.width || b - a < 1f) return
                        // Centre-crop the frame to the tile's shape instead of squashing it.
                        val dstW = (b - a); val aspect = dstW / h
                        val srcW = minOf(img.width.toFloat(), img.height * aspect)
                        val srcH = minOf(img.height.toFloat(), img.width / aspect)
                        drawImage(
                            img,
                            srcOffset = IntOffset(((img.width - srcW) / 2).toInt(), ((img.height - srcH) / 2).toInt()),
                            srcSize = IntSize(srcW.toInt().coerceAtLeast(1), srcH.toInt().coerceAtLeast(1)),
                            dstOffset = IntOffset(a.toInt(), stripTop.toInt()),
                            dstSize = IntSize(dstW.toInt().coerceAtLeast(1), h.toInt()),
                        )
                    }
                    val n = frames.size
                    for (i in 0 until n) tile(frames[i], dur * i / n, dur * (i + 1) / n)
                    for (l in 1..level) {
                        val tm = TimelineMath.tileMs(dur, l)
                        for (i in TimelineMath.visibleTiles(dur, l, centre, span)) {
                            vm.clipTile(l, i)?.let { tile(it, i * tm, (i + 1) * tm) }
                        }
                    }
                } else if (wave != null) {
                    val n = wave.size
                    for (i in 0 until n) {
                        val a = x(dur * i / n); val b = x(dur * (i + 1) / n)
                        if (b < 0f || a > size.width) continue
                        val bh = (wave[i] * 0.9f + 0.05f) * h
                        drawRect(accent.copy(alpha = 0.55f), Offset(a, stripTop + (h - bh) / 2f), Size((b - a) * 0.75f, bh))
                    }
                }
            }

            // Dim what's outside the selection, then its edges and the two handles.
            val dim = Color.Black.copy(alpha = 0.55f)
            val a = x(vm.clipIn).coerceIn(x0, x1)
            val b = x(vm.clipOut).coerceIn(x0, x1)
            drawRect(dim, Offset(x0, stripTop), Size(a - x0, h))
            drawRect(dim, Offset(b, stripTop), Size(x1 - b, h))
            drawRect(accent, Offset(a, stripTop), Size(b - a, 3f))
            drawRect(accent, Offset(a, heightPx - 3f), Size(b - a, 3f))
            val hw = 12f
            drawRect(accent, Offset(x(vm.clipIn) - hw / 2, stripTop), Size(hw, h))
            drawRect(accent, Offset(x(vm.clipOut) - hw / 2, stripTop), Size(hw, h))
            // Grip marks so the handles read as draggable.
            for (hx in listOf(x(vm.clipIn), x(vm.clipOut))) {
                drawRect(Color.White.copy(alpha = 0.9f), Offset(hx - 1f, stripTop + h * 0.35f), Size(2f, h * 0.3f))
            }

            // The playhead: fixed in the middle, over the ruler and the strip.
            val px = size.width / 2f
            drawRect(Color.White, Offset(px - 1.5f, stripTop - 4f), Size(3f, h + 4f))
            drawCircle(Color.White, radius = 4f * density.density, center = Offset(px, stripTop - 4f))
        }
    }
}
