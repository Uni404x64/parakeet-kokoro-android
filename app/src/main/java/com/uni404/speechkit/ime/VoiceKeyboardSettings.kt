package com.uni404.speechkit.ime

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.ui.Muted
import com.uni404.speechkit.ui.Panel
import com.uni404.speechkit.ui.SectionTitle

/** Settings → Share → Voice keyboard: the on/off switch, setup status and talk mode. */
@Composable
fun VoiceKeyboardSettings() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(runCatching { VoiceIme.isOn(ctx) }.getOrDefault(false)) }
    var micOk by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(false) }
    var modelsOk by remember { mutableStateOf(false) }
    var mode by remember { mutableIntStateOf(VoiceIme.mode(ctx)) }
    var back by remember { mutableStateOf(VoiceIme.returnPrev(ctx)) }
    fun refresh() {
        micOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        enabled = VoiceIme.enabledInAndroid(ctx)
        modelsOk = runCatching { VoiceIme.modelsReady(ctx) }.getOrDefault(false)
    }
    // Re-check when coming back from Android's keyboard settings or the permission prompt.
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    Panel {
        SectionTitle("Voice keyboard")
        Muted("A keyboard that's just a big mic button: talk, and Parakeet types it into whatever app you're in. Offline, like the rest of the app.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Voice keyboard")
                Muted(if (on) "On. Android lists it as SpeechKit 404 voice." else "Off. Nothing shows in Android's keyboard list.")
            }
            Switch(checked = on, onCheckedChange = { want ->
                runCatching { VoiceIme.set(ctx, want) }
                    .onSuccess { on = want; refresh() }
                    .onFailure {
                        CrashLog.error(ctx, "Voice keyboard switch", it)
                        Toast.makeText(ctx, "Couldn't change that: ${it.message}", Toast.LENGTH_LONG).show()
                    }
            })
        }
        if (on) {
            when {
                !micOk -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Mic permission missing"); Muted("The keyboard needs the microphone to hear you.") }
                    TextButton(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow mic") }
                }
                !enabled -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text("Not enabled in Android yet"); Muted("Tap Open, then turn on SpeechKit 404 voice in the keyboard list.") }
                    TextButton(onClick = {
                        runCatching { ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { Toast.makeText(ctx, "Couldn't open Android's keyboard settings.", Toast.LENGTH_LONG).show() }
                    }) { Text("Open") }
                }
                !modelsOk -> Muted("Download the models first (Parakeet and the speech detector); the keyboard uses the same ones.")
                else -> Text("Ready — switch keyboards from the nav bar icon to dictate.")
            }
            Text("Talk mode")
            ModeRow("Tap to talk", "Tap the mic, talk, tap again. The text goes in once you stop.", mode == VoiceIme.MODE_TAP) {
                mode = VoiceIme.MODE_TAP; VoiceIme.setMode(ctx, mode)
            }
            ModeRow("Continuous", "Text goes in at each pause until you tap Stop. Good for long notes.", mode == VoiceIme.MODE_CONTINUOUS) {
                mode = VoiceIme.MODE_CONTINUOUS; VoiceIme.setMode(ctx, mode)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Return to previous keyboard after commit")
                    Muted("Tap to talk only. Hops back to your normal keyboard once the text is in.")
                }
                Switch(checked = back, enabled = mode == VoiceIme.MODE_TAP, onCheckedChange = { back = it; VoiceIme.setReturnPrev(ctx, it) })
            }
            Muted("The mic is open only while the keyboard is on screen. If a share action is transcribing, the keyboard waits its turn. Parakeet is freed from memory about 2.5 minutes after you stop, unless the app or a share action is using it.")
        }
    }
}

@Composable
private fun ModeRow(title: String, desc: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) { Text(title); Muted(desc) }
    }
}
