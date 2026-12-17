package com.uni404.speechkit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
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
    val missing = Models.CORE.filterNot { Models.isInstalled(ctx, it) }
    val mb = missing.sumOf { it.approxMb }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("SpeechKit 404", style = MaterialTheme.typography.headlineMedium)
        Text("Text to speech and speech to text, fully on your phone. No account, no cloud, no fees.")
        Panel {
            SectionTitle("One-time download")
            Muted("The voice and transcription models are about $mb MB. Wi-Fi recommended. After this, everything works offline except YouTube downloads.")
            missing.forEach { Muted("• ${it.title}, about ${it.approxMb} MB") }
            if (Models.hasOldKokoro(ctx) && Models.KOKORO in missing) {
                Muted("New: a clearer Kokoro voice model. The old one had a hiss, like static. It replaces the old one, so you only need this one download.")
            }
            if (vm.downloading) {
                DownloadRows(vm)
                Muted("Unpacking takes a minute or two after each download finishes. The moving bar means it's still working.")
            } else {
                Button(onClick = { vm.downloadCore() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (vm.downloadError != null) "Try again" else "Download models")
                }
            }
            vm.downloadError?.let { Text("Download stopped: $it", color = MaterialTheme.colorScheme.error) }
        }
        if (Models.isSm8750() && vm.engine.apkHasQnn()) {
            Muted("Your phone has a Snapdragon 8 Elite. Once this finishes, the Settings tab has an optional NPU pack that speeds up transcription.")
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
