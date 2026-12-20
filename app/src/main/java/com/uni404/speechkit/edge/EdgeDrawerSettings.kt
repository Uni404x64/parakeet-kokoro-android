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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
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
import com.uni404.speechkit.audio.MicSetup
import com.uni404.speechkit.data.Prefs
import com.uni404.speechkit.engine.Models
import com.uni404.speechkit.ui.Muted
import com.uni404.speechkit.ui.Sub
import com.uni404.speechkit.ui.Panel
import com.uni404.speechkit.ui.SectionTitle

/** Ticked in Android's Accessibility list (it may still not be running, e.g. blocked as a restricted setting). */
fun edgeEnabledInAndroid(ctx: Context): Boolean = runCatching {
    val mine = ComponentName(ctx, SpeechKitEdgeService::class.java)
    val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    list.split(':').any { ComponentName.unflattenFromString(it) == mine }
}.getOrDefault(false)

/**
 * Settings → Share & Edge Dictation → Edge Dictation. Only what's needed shows: while it's off,
 * one button and the restricted-settings help; once it runs, talk mode, the tab's look and a
 * "How it works" dialog. Details live in the user guide.
 */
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
    var blockedOpen by remember { mutableStateOf(false) }
    var customize by remember { mutableStateOf(false) }
    var howItWorks by remember { mutableStateOf(false) }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Edge Dictation")
            Spacer(Modifier.weight(1f))
            if (running) IconButton(onClick = { howItWorks = true }) { Icon(Icons.AutoMirrored.Filled.HelpOutline, "How it works") }
        }
        when {
            running -> Text("On")
            enabled -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Muted("Android hasn't started it. Turn it off and on.")
                OutlinedButton(onClick = openAccessibility) { Text("Open Accessibility") }
            }
            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Muted("Dictate into any app from the screen edge.")
                Button(onClick = openAccessibility) { Text("Turn on Edge Dictation") }
                Row(
                    Modifier.fillMaxWidth().clickable { blockedOpen = !blockedOpen }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Blocked or \"App was denied access\"?", Modifier.weight(1f))
                    Icon(if (blockedOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
                }
                if (blockedOpen) {
                    Muted("1. Tap the greyed-out SpeechKit row once, hit Close/OK.")
                    Muted("2. Tap Open App info below.")
                    Muted("3. ⋮ (top right) → Allow restricted settings.")
                    Muted("4. Come back and turn it on.")
                    OutlinedButton(onClick = openAppInfo) { Text("Open App info") }
                }
            }
        }
        if (!micOk) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Mic permission missing", Modifier.weight(1f))
            TextButton(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow mic") }
        }
        if (!modelsOk) Muted("Download the models first.")

        if (running) {
            Text("Talk mode")
            Choices(listOf("Tap", "Hold", "Continuous"), mode) { mode = it; prefs.talkMode = it }
            Sub(
                when (mode) {
                    EdgePrefs.MODE_HOLD -> "Talk while holding the tab."
                    EdgePrefs.MODE_CONTINUOUS -> "Text goes in at each pause."
                    else -> "Tap to start, tap to stop."
                }
            )
            Row(
                Modifier.fillMaxWidth().clickable { customize = !customize }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Customize Edge Tab", Modifier.weight(1f))
                Icon(if (customize) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
            }
            if (customize) {
                Text("Side")
                Choices(listOf("Left", "Right"), if (right) 1 else 0) { right = it == 1; prefs.right = right }
                Text("Tab size")
                Choices(listOf("Small", "Medium", "Large"), size) { size = it; prefs.size = it }
                Text("Idle visibility")
                Choices(listOf("Faint", "Normal", "Strong"), opacity) { opacity = it; prefs.opacity = it }
            }
        }
        Muted("Offline. Types only into the focused box, never passwords.")
    }
    if (howItWorks) AlertDialog(
        onDismissRequest = { howItWorks = false },
        title = { Text("How it works") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("• Tap the Edge Tab and talk. Tap again to stop.")
                Text("• A text box was focused: the words go in. None: they're copied.")
                Text("• Amber: mic starting. Red: listening. Cyan pulse: finishing.")
                Text("• Swipe the tab toward the middle: the Edge Drawer, your transcripts.")
                Text("• Hold and drag the tab to move it.")
                Text("• Some apps need a paste, so Android may show its own \"Copied\".")
            }
        },
        confirmButton = { TextButton(onClick = { howItWorks = false }) { Text("OK") } },
    )
}

/** Settings → Dictation: which mic dictation uses and what happens to music meanwhile. */
@Composable
fun MicAndMediaSettings() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var source by remember { mutableIntStateOf(prefs.micSource) }
    var media by remember { mutableIntStateOf(prefs.mediaWhileDictating) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mic for dictation")
        Choices(listOf("Auto", "Phone mic", "Bluetooth"), source) { source = it; prefs.micSource = it }
        when (source) {
            MicSetup.SOURCE_PHONE -> Sub("Ignores headsets and hubs.")
            MicSetup.SOURCE_BLUETOOTH -> Sub("Earbuds mic; phone mic after 4 s.")
            else -> {}
        }
        Text("Music and videos while dictating")
        Choices(listOf("Lower volume", "Pause", "Leave alone"), media) { media = it; prefs.mediaWhileDictating = it }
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
