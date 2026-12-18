package com.uni404.speechkit.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.engine.Models

@Composable
fun SetupScreen(vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // Suggest High quality on phones with about 8 GB of memory or more (some report 7.x).
    var hq by rememberSaveable { mutableStateOf(vm.phoneRamGb >= 7f) }
    val missing = Models.missingCore(ctx).map { if (hq && it == Models.KOKORO) Models.KOKORO_HQ else it }
    val mb = missing.sumOf { it.approxMb }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("SpeechKit 404", style = MaterialTheme.typography.headlineMedium)
        Text("Text to speech and speech to text, fully on your phone. No account, no cloud, no fees.")
        Panel {
            SectionTitle("One-time download")
            Muted("Wi-Fi recommended. After this, everything works offline except YouTube downloads.")
            if (!vm.downloading && Models.missingCore(ctx).contains(Models.KOKORO)) {
                Text("Voice quality", style = MaterialTheme.typography.titleSmall)
                Muted("This phone has about ${"%.0f".format(vm.phoneRamGb)} GB of memory. You can switch any time in Settings > Engine > Voice quality.")
                VoiceChoice(
                    selected = hq, value = true, title = "High quality (about ${Models.KOKORO_HQ.approxMb} MB)",
                    desc = "Clean, natural sound. Best for phones with 8 GB of memory or more.",
                ) { hq = true }
                VoiceChoice(
                    selected = !hq, value = false, title = "Lighter (about ${Models.KOKORO.approxMb} MB)",
                    desc = "Smaller and easier on older or low-memory phones. Can sound slightly hissy.",
                ) { hq = false }
            }
            Muted("Downloads, about $mb MB in total:")
            missing.forEach { Muted("• ${it.title}, about ${it.approxMb} MB") }
            if (vm.downloading) {
                DownloadRows(vm)
                Muted("Unpacking takes a minute or two after each download finishes. The moving bar means it's still working.")
            } else if (vm.npuOffered) {
                // Snapdragon 8 Elite: offer the NPU pack right here, so nobody has to hunt for it.
                Muted("Your phone has a Snapdragon 8 Elite. The optional NPU pack (about ${Models.PARAKEET_NPU_SM8750.approxMb} MB more) makes transcription faster. You can add or remove it later in Settings > Engine.")
                Button(onClick = { vm.downloadCore(withNpu = true, hq = hq) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Download with the NPU pack (about ${mb + Models.PARAKEET_NPU_SM8750.approxMb} MB)")
                }
                OutlinedButton(onClick = { vm.downloadCore(hq = hq) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Skip the NPU pack (about $mb MB)")
                }
            } else {
                Button(onClick = { vm.downloadCore(hq = hq) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (vm.downloadError != null) "Try again" else "Download models")
                }
            }
            vm.downloadError?.let { Text("Download stopped: $it", color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** Shows each model's stage (downloading, unpacking) so a long unpack never looks frozen. */
@Composable
fun DownloadRows(vm: AppViewModel) {
    vm.downloadProgress.forEach { row ->
        val pct = if (row.fraction >= 0f && row.stage != "Done" && row.stage != "Waiting") "  ${(row.fraction * 100).toInt()}%" else ""
        Text("${row.title}: ${row.stage}$pct", style = MaterialTheme.typography.bodySmall)
        when {
            row.stage == "Waiting" -> LinearProgressIndicator(progress = { 0f }, modifier = Modifier.fillMaxWidth())
            row.fraction < 0f || row.stage == "Finishing up" ->
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) // moving bar: still working
            else -> LinearProgressIndicator(progress = { row.fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun VoiceChoice(selected: Boolean, value: Boolean, title: String, desc: String, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onPick)
        Column(Modifier.padding(start = 4.dp)) {
            Text(title)
            Muted(desc)
        }
    }
}
