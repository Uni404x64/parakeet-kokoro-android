package com.uni404.speechkit.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.Mode
import com.uni404.speechkit.TextSource
import com.uni404.speechkit.TranscriptState

/**
 * Text mode: whatever a file, a YouTube link or the mic turned into words, in the
 * same text buffer Speak reads from. Copy is one tap.
 */
@Composable
fun TextScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val spec = LocalSpec.current
    val text = vm.speakText
    val job: TranscriptState? = when (vm.textSource) {
        TextSource.FILE -> vm.files
        TextSource.YOUTUBE -> vm.yt
        else -> null
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startLive() else vm.toast = "Mic permission is needed for live dictation"
    }
    val scroll = rememberScrollState()
    // Follow the newest words while a transcript is still coming in.
    LaunchedEffect(text.length, vm.liveDraftText.length) { if (vm.textJobRunning) scroll.animateScrollTo(scroll.maxValue) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Plain", "Para", "Time").forEachIndexed { i, l ->
                    FilterChip(
                        selected = vm.transcriptView == i, onClick = { vm.setView(i) }, label = { Text(l) },
                        enabled = vm.textSource != TextSource.NONE,
                    )
                }
                if (!vm.saveHistoryOn && text.isNotBlank()) AssistChip(
                    onClick = { vm.saveStageToHistory() }, label = { Text("Save to History") },
                    leadingIcon = { Icon(Icons.Filled.Save, null) },
                )
            }
            IconButton(onClick = { copyText(ctx, text); vm.toast = "Copied" }, enabled = text.isNotEmpty()) { Icon(Icons.Filled.ContentCopy, "Copy") }
            IconButton(onClick = { shareText(ctx, text) }, enabled = text.isNotEmpty()) { Icon(Icons.Filled.Share, "Share") }
        }

        if (job != null && (job.running || job.title.isNotEmpty())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    job.title.ifEmpty { "…" }, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                if (job.running) IconButton(onClick = { if (vm.textSource == TextSource.YOUTUBE) vm.cancelYouTube() else vm.cancelFiles() }) {
                    Icon(Icons.Filled.Close, "Cancel")
                }
            }
        }
        job?.let { ProgressLine(it) }
        // yt-dlp updates itself before downloads; the manual button only shows after a failure.
        if (vm.textSource == TextSource.YOUTUBE && vm.yt.error != null && !vm.yt.running) Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("yt-dlp ${vm.ytVersion}")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.updateYtDlp() }, enabled = !vm.ytUpdating) {
                Icon(Icons.Filled.SystemUpdateAlt, null); Spacer(Modifier.width(6.dp))
                Text(if (vm.ytUpdating) "Updating…" else "Update yt-dlp")
            }
        }
        if (vm.textSource == TextSource.LIVE) {
            if (vm.liveRunning) LevelMeter(vm.liveLevel, vm.liveSpeech)
            if (vm.liveStarting) Muted("Loading Parakeet… you can start talking, nothing is lost.")
            if (vm.liveDroppedSec > 0f) Text(
                "Your phone fell behind, so %.1f s of audio was skipped. Closing other apps helps.".format(vm.liveDroppedSec),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
            vm.liveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .background(spec.background.c().copy(alpha = 0.6f), MaterialTheme.shapes.small)
                .verticalScroll(scroll).padding(12.dp)
        ) {
            SelectionContainer {
                // While dictating, the words still being spoken show as a muted, italic tail that
                // the committed sentence replaces. Copy and Share only ever take the committed text.
                val draft = if (vm.textSource == TextSource.LIVE && vm.liveRunning) vm.liveDraftText else ""
                val shown = when {
                    draft.isNotEmpty() -> androidx.compose.ui.text.buildAnnotatedString {
                        append(text)
                        if (text.isNotEmpty()) append(' ')
                        withStyle(androidx.compose.ui.text.SpanStyle(color = spec.textMuted.c(), fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) {
                            append(draft)
                        }
                    }
                    else -> androidx.compose.ui.text.AnnotatedString(
                        text.ifEmpty { "Transcripts land here. Talk into the mic, or load a file or YouTube link in Clip." }
                    )
                }
                Text(
                    shown,
                    style = TextStyle(
                        // the app-wide text scale already applies to sp, so undo it here:
                        // the transcript has its own size slider
                        fontSize = (spec.transcriptFontSize / spec.fontScale).sp,
                        lineHeight = (spec.transcriptFontSize * 1.45f / spec.fontScale).sp,
                        fontFamily = if (spec.monoTranscript) FontFamily.Monospace else FontFamily.Default,
                        color = if (text.isEmpty() && draft.isEmpty()) spec.textMuted.c() else spec.transcriptText.c(),
                    ),
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!vm.liveRunning) {
                Button(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startLive()
                    else askMic.launch(Manifest.permission.RECORD_AUDIO)
                }, enabled = !vm.textJobRunning, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.Mic, null); Spacer(Modifier.width(8.dp)); Text("Start talking")
                }
            } else {
                // A soft glow around Stop while the mic is open.
                val glow by rememberInfiniteTransition(label = "glow").animateFloat(
                    0.25f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "glow",
                )
                OutlinedButton(
                    onClick = { vm.stopLive() },
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = glow)),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) { Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop") }
            }
            OutlinedButton(onClick = { vm.clearStage() }, enabled = text.isNotEmpty() && !vm.textJobRunning, modifier = Modifier.heightIn(min = 52.dp)) {
                Text("Clear")
            }
            OutlinedButton(onClick = { vm.mode = Mode.SPEAK }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 52.dp)) {
                Icon(Icons.Filled.RecordVoiceOver, "Read in Speak")
            }
        }
    }
}

@Composable
private fun LevelMeter(level: Float, speech: Boolean) {
    val l by animateFloatAsState(targetValue = (level * 3f).coerceIn(0.02f, 1f), label = "lvl")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.fillMaxWidth().height(6.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)
        ) {
            Box(Modifier.fillMaxWidth(l).fillMaxHeight().background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall))
        }
        Muted(if (speech) "Hearing speech…" else "Listening")
    }
}
