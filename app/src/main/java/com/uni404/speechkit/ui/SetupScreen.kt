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
            if (vm.downloading) {
                vm.downloadProgress.forEach { (n, f) ->
                    Text("$n  ${(f * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
                }
            } else {
                Button(onClick = { vm.downloadCore() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (vm.downloadError != null) "Try again" else "Download models")
                }
            }
            vm.downloadError?.let { Text("Download stopped: $it", color = MaterialTheme.colorScheme.error) }
        }
        if (Models.isSm8750() && vm.engine.apkHasQnn()) {
            Muted("Your phone has a Snapdragon 8 Elite. Once this finishes, the Style tab has an optional NPU pack that speeds up transcription.")
        }
    }
}
