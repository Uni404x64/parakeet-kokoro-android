package com.uni404.speechkit.edge

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.uni404.speechkit.SpeechKitApp
import com.uni404.speechkit.audio.MicSetup
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.ui.Muted
import com.uni404.speechkit.ui.Panel
import com.uni404.speechkit.ui.SectionTitle

/** Ticked in Android's Accessibility list (it may still not be running, e.g. blocked as a restricted setting). */
fun edgeEnabledInAndroid(ctx: Context): Boolean = runCatching {
    val mine = ComponentName(ctx, SpeechKitEdgeService::class.java)
    val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    list.split(':').any { ComponentName.unflattenFromString(it) == mine }
}.getOrDefault(false)

/** Settings → Share → Edge Drawer: setup status, the one-time Android steps, and the tab's options. */
@Composable
fun EdgeDrawerSettings() {
    val ctx = LocalContext.current
    val prefs = remember { EdgePrefs(ctx) }
    var enabled by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var micOk by remember { mutableStateOf(false) }
    var modelsOk by remember { mutableStateOf(false) }
    var right by remember { mutableStateOf(prefs.right) }
    var size by remember { mutableIntStateOf(prefs.size) }
    var opacity by remember { mutableIntStateOf(prefs.opacity) }
    var mode by remember { mutableIntStateOf(prefs.talkMode) }
    var autoCopy by remember { mutableStateOf(prefs.autoCopy) }
    var cap by remember { mutableIntStateOf(Prefs(ctx).historyCap) }
    fun refresh() {
        enabled = edgeEnabledInAndroid(ctx)
        running = SpeechKitEdgeService.running
        micOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        modelsOk = Models.isInstalled(ctx, Models.PARAKEET) && Models.isInstalled(ctx, Models.VAD)
    }
    // Re-check when coming back from Android's settings or the permission prompt.
    LifecycleResumeEffect(Unit) {
        refresh()
        onPauseOrDispose { }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    fun open(intent: Intent, what: String) {
        runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(ctx, "Couldn't open $what.", Toast.LENGTH_LONG).show() }
    }
    val openAccessibility = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Accessibility settings") }
    val openAppInfo = { open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)), "App info") }

    Panel {
        SectionTitle("Edge Drawer")
        Muted("A slim tab on the edge of the screen, over any app. Tap it to dictate with Parakeet into the text box you're in, or into a note if there isn't one. Swipe it out for your transcripts, to copy or insert them. Drag it up or down to move it.")
        when {
            running -> Text("On and running.")
            enabled -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Turned on, but Android hasn't started it")
                Muted("Turn SpeechKit 404 Edge Drawer off and on again in Accessibility. If the switch won't stay on, do the restricted-settings step below.")
                OutlinedButton(onClick = openAccessibility) { Text("Open Accessibility") }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Off")
                Muted("Turn it on in Android's Accessibility settings: Installed apps (or Downloaded apps) → SpeechKit 404 Edge Drawer → on.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = openAccessibility) { Text("Open Accessibility") }
                    OutlinedButton(onClick = openAppInfo) { Text("Open App info") }
                }
                Muted("Android 13 and later block this for apps installed from a file, once. If it says \"Restricted setting\": tap the switch once anyway, then Open App info → ⋮ (top right) → Allow restricted settings, confirm, come back here and turn it on again.")
            }
        }
        if (!micOk) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Mic permission missing"); Muted("The tab needs the microphone to hear you.") }
            TextButton(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow mic") }
        }
        if (!modelsOk) Muted("Download the models first (Parakeet and the speech detector); the Edge Drawer uses the same ones.")

        Text("Talk mode")
        Choices(listOf("Tap to talk", "Hold to talk", "Continuous"), mode) { mode = it; prefs.talkMode = it }
        Muted(
            when (mode) {
                EdgePrefs.MODE_HOLD -> "Talk while you hold the tab; the text goes in when you let go."
                EdgePrefs.MODE_CONTINUOUS -> "Tap to start and stop; the text goes in at each pause while you talk."
                else -> "Tap to start, tap again to stop; the text goes in when you stop. Pauses to think never end it."
            }
        )
        Text("Side")
        Choices(listOf("Left", "Right"), if (right) 1 else 0) { right = it == 1; prefs.right = right }
        Text("Tab size")
        Choices(listOf("Small", "Medium", "Large"), size) { size = it; prefs.size = it }
        Text("How visible when idle")
        Choices(listOf("Faint", "Normal", "Strong"), opacity) { opacity = it; prefs.opacity = it }
        Muted("It lights up blue while a text box has focus, and red while listening.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Copy notes when done")
                Muted("A note (dictated with no text box focused) is saved to History and copied too.")
            }
            Switch(checked = autoCopy, onCheckedChange = { autoCopy = it; prefs.autoCopy = it })
        }
        Text("History keeps")
        val caps = listOf(500, 2000, 0)
        Choices(listOf("500", "2,000", "No limit"), caps.indexOf(cap).let { if (it < 0) 2 else it }) { i ->
            cap = caps[i]; Prefs(ctx).historyCap = cap; SpeechKitApp.history(ctx).cap = cap
        }
        Muted("Pinned transcripts are always kept. Text is tiny, so No limit is the default.")
        Muted("Privacy: Android calls this an accessibility service. SpeechKit 404 uses it only to see whether a text box is focused and to put your dictation in it, never in password boxes. Nothing leaves the phone.")
    }
}

/** Settings → Engine: which mic dictation uses and what happens to music meanwhile. */
@Composable
fun MicAndMediaSettings() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var source by remember { mutableIntStateOf(prefs.micSource) }
    var media by remember { mutableIntStateOf(prefs.mediaWhileDictating) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mic for dictation")
        Choices(listOf("Auto", "Phone mic", "Bluetooth"), source) { source = it; prefs.micSource = it }
        Muted(
            when (source) {
                MicSetup.SOURCE_PHONE -> "Always the phone's own mic, even with a headset or USB-C hub plugged in."
                MicSetup.SOURCE_BLUETOOTH -> "A Bluetooth headset's mic when one is connected (call quality), otherwise the phone mic."
                else -> "Whatever Android picks."
            }
        )
        Text("Music and videos while dictating")
        Choices(listOf("Lower volume", "Pause", "Leave alone"), media) { media = it; prefs.mediaWhileDictating = it }
        Muted("Applies to Start talking and the Edge Drawer, from the next time you start.")
    }
}

@Composable
private fun Choices(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, l ->
            FilterChip(selected = selected == i, onClick = { onPick(i) }, label = { Text(l, maxLines = 1) }, modifier = Modifier.weight(1f))
        }
    }
}
