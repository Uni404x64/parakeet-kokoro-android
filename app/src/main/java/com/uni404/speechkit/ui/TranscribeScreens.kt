package com.uni404.speechkit.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.TranscriptState

@Composable
private fun JobHeader(st: TranscriptState, onCancel: () -> Unit) {
    if (st.title.isNotEmpty() || st.running) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                st.title.ifEmpty { "…" }, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (st.running) IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "Cancel") }
        }
    }
    ProgressLine(st)
}

@Composable
fun FilesScreen(vm: AppViewModel, scroll: ScrollState) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.transcribeUri(it) }
    }
    DockedTab(scroll, dock = {
        JobHeader(vm.files) { vm.cancelFiles() }
        TranscriptActions(vm, vm.files.segments)
        Button(
            onClick = { pick.launch(arrayOf("audio/*", "video/*")) },
            enabled = !vm.files.running,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Icon(Icons.Filled.AudioFile, null); Spacer(Modifier.width(8.dp)); Text("Pick a file to transcribe") }
    }) {
        Muted("Any audio or video file: voice memos, mp3, m4a, opus, wav, mp4, call recordings. You can also share a file to SpeechKit from any app.")
        TranscriptBox(vm, vm.files.segments, "The transcript shows up here, chunk by chunk, while it works.")
    }
}

@Composable
fun YouTubeScreen(vm: AppViewModel, scroll: ScrollState) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { if (vm.ytVersion.isEmpty()) vm.refreshYtVersion() }
    DockedTab(scroll, dock = {
        JobHeader(vm.yt) { vm.cancelYouTube() }
        TranscriptActions(vm, vm.yt.segments)
        OutlinedTextField(
            value = vm.ytUrl,
            onValueChange = { vm.ytUrl = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("YouTube link, e.g. https://youtu.be/…") },
            trailingIcon = {
                IconButton(onClick = { pasteText(ctx)?.let { vm.ytUrl = it.trim() } ?: run { vm.toast = "Clipboard is empty" } }) {
                    Icon(Icons.Filled.ContentPaste, "Paste")
                }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.transcribeYouTube() },
                enabled = vm.ytUrl.isNotBlank() && !vm.yt.running,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) { Text("Get transcript") }
            OutlinedButton(
                onClick = { vm.clearYouTube() },
                enabled = !vm.yt.running && (vm.ytUrl.isNotEmpty() || vm.yt.segments.isNotEmpty() || vm.yt.error != null),
                modifier = Modifier.heightIn(min = 52.dp),
            ) { Text("Clear") }
        }
    }) {
        TranscriptBox(vm, vm.yt.segments, "Paste a link below, or share a video to SpeechKit straight from the YouTube app.")
        // yt-dlp updates itself before downloads; the manual button only shows after a failure.
        if (vm.yt.error != null && !vm.yt.running) Row(verticalAlignment = Alignment.CenterVertically) {
            Muted("yt-dlp ${vm.ytVersion}")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.updateYtDlp() }, enabled = !vm.ytUpdating) {
                Icon(Icons.Filled.SystemUpdateAlt, null); Spacer(Modifier.width(6.dp))
                Text(if (vm.ytUpdating) "Updating…" else "Update yt-dlp")
            }
        }
    }
}

@Composable
fun LiveScreen(vm: AppViewModel, scroll: ScrollState) {
    val ctx = LocalContext.current
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startLive() else vm.toast = "Mic permission is needed for live dictation"
    }
    DockedTab(scroll, dock = {
        if (vm.liveRunning) LevelMeter(vm.liveLevel, vm.liveSpeech)
        if (vm.liveStarting) Muted("Loading Parakeet… you can start talking, nothing is lost.")
        vm.liveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        TranscriptActions(vm, vm.liveSegments)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!vm.liveRunning) {
                Button(onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startLive()
                    else askMic.launch(Manifest.permission.RECORD_AUDIO)
                }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Icon(Icons.Filled.Mic, null); Spacer(Modifier.width(8.dp)); Text("Start talking") }
            } else {
                Button(onClick = { vm.stopLive() }, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Icon(Icons.Filled.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop")
                }
            }
            OutlinedButton(onClick = { vm.clearLive() }, enabled = vm.liveSegments.isNotEmpty() && !vm.liveRunning, modifier = Modifier.heightIn(min = 52.dp)) { Text("Clear") }
            IconButton(onClick = { vm.saveLiveToHistory() }, enabled = vm.liveSegments.isNotEmpty()) { Icon(Icons.Filled.Save, "Save to history") }
        }
    }) {
        Muted("Talk normally. Each time you pause, Parakeet writes out what you said. Nothing leaves the phone.")
        TranscriptBox(vm, vm.liveSegments, "Your words land here.")
    }
}

@Composable
private fun LevelMeter(level: Float, speech: Boolean) {
    val l by animateFloatAsState(targetValue = (level * 3f).coerceIn(0.02f, 1f), label = "lvl")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.extraSmall)
        ) {
            Box(Modifier.fillMaxWidth(l).fillMaxHeight().background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall))
        }
        Muted(if (speech) "Hearing speech…" else "Listening")
    }
}
