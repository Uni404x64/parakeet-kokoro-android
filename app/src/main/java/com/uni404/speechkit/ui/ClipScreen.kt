package com.uni404.speechkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.AppViewModel

/** Clip mode: pick a source. The trim editor builds on this. */
@Composable
fun ClipScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val busy = vm.yt.running || vm.files.running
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
                Button(onClick = { vm.transcribeSharedLink() }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Subtitles, null); Spacer(Modifier.width(8.dp)); Text("Transcribe audio now")
                }
            }
        }

        Panel {
            SectionTitle("Local file")
            if (vm.clipFile != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(vm.clipFileName.ifBlank { "Shared file" }, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.unloadClipFile() }) { Icon(Icons.Filled.Close, "Unload") }
                }
                Button(
                    onClick = { vm.clipFile?.let { vm.transcribeUri(it) } }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Icon(Icons.Filled.Subtitles, null); Spacer(Modifier.width(8.dp)); Text("Transcribe") }
            } else Muted("Audio or video: voice memos, mp3, m4a, opus, wav, mp4. You can also share a file to SpeechKit from any app.")
            OutlinedButton(onClick = { pick.launch(arrayOf("audio/*", "video/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Icon(Icons.Filled.AudioFile, null); Spacer(Modifier.width(8.dp)); Text(if (vm.clipFile == null) "Pick a file" else "Pick another file")
            }
        }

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
            Button(
                onClick = { vm.transcribeYouTube() }, enabled = vm.ytUrl.isNotBlank() && !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Icon(Icons.Filled.Subtitles, null); Spacer(Modifier.width(8.dp)); Text("Transcribe audio") }
        }
    }
}
