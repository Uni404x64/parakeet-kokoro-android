package com.uni404.speechkit.ui

import android.graphics.Color as AColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.data.ThemeSpec
import com.uni404.speechkit.engine.Models

private enum class ColorSlot(val label: String) {
    BACKGROUND("Background"), SURFACE("Cards"), ACCENT("Accent / buttons"), ON_ACCENT("Button text"),
    TEXT("Text"), MUTED("Secondary text"), TRANSCRIPT("Transcript text"),
}

private fun ThemeSpec.get(s: ColorSlot): Long = when (s) {
    ColorSlot.BACKGROUND -> background; ColorSlot.SURFACE -> surface; ColorSlot.ACCENT -> accent
    ColorSlot.ON_ACCENT -> onAccent; ColorSlot.TEXT -> text; ColorSlot.MUTED -> textMuted
    ColorSlot.TRANSCRIPT -> transcriptText
}

private fun ThemeSpec.with(s: ColorSlot, v: Long): ThemeSpec = when (s) {
    ColorSlot.BACKGROUND -> copy(background = v); ColorSlot.SURFACE -> copy(surface = v)
    ColorSlot.ACCENT -> copy(accent = v); ColorSlot.ON_ACCENT -> copy(onAccent = v)
    ColorSlot.TEXT -> copy(text = v); ColorSlot.MUTED -> copy(textMuted = v)
    ColorSlot.TRANSCRIPT -> copy(transcriptText = v)
}

private fun hex(v: Long) = if ((v ushr 24) and 0xFF == 0xFFL) "#%06X".format(v and 0xFFFFFF) else "#%08X".format(v and 0xFFFFFFFFL)

private fun parseHex(s: String): Long? {
    val t = s.trim().removePrefix("#")
    if (t.length != 6 && t.length != 8) return null
    val n = t.toLongOrNull(16) ?: return null
    return if (t.length == 6) 0xFF000000L or n else n
}

private enum class Section(val label: String) { LOOK("Appearance"), ENGINE("Engine"), SHARE("Share") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(vm: AppViewModel, onDismiss: () -> Unit) {
    var section by rememberSaveable { mutableStateOf(Section.LOOK) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // M3 1.4.0 oscillation bug: the sheet takes no insets; the list pads itself instead.
        contentWindowInsets = { WindowInsets(0.dp) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).padding(horizontal = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Section.entries.forEach { s ->
                    FilterChip(selected = section == s, onClick = { section = s }, label = { Text(s.label) }, modifier = Modifier.weight(1f))
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .nestedScroll(SheetEdgeGuard)
                    .verticalScroll(rememberScrollState(), overscrollEffect = null)
                    .padding(top = 10.dp, bottom = sheetBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (section) {
                    Section.LOOK -> AppearanceSection(vm)
                    Section.ENGINE -> EngineSection(vm)
                    Section.SHARE -> { ShareSection(); com.uni404.speechkit.edge.EdgeDrawerSettings() }
                }
                Muted("Word pronunciations live in Speak: tap an underlined word, or open ⋮ > Pronunciations.")
                Muted("You're on " + com.uni404.speechkit.buildLabel() + ". Release tags on GitHub use the same number (build-N).")
                LastCrash(vm)
                Muted("Credits: Kokoro-82M by hexgrad (Apache-2.0). Parakeet TDT 0.6B v2 by NVIDIA (CC-BY-4.0). Silero VAD (MIT). sherpa-onnx by k2-fsa (Apache-2.0). yt-dlp and youtubedl-android. Full list in the README on GitHub.")
            }
        }
    }
}

/** The animated layer behind the HUD: off, a drifting net, or falling glyphs. */
@Composable
private fun BackgroundPanel(vm: AppViewModel) {
    Panel {
        SectionTitle("Background")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Off", "Neural net", "Matrix rain", "Scope").forEachIndexed { i, l ->
                FilterChip(selected = vm.bgEffect == i, onClick = { vm.setBackground(i) }, label = { Text(l) }, modifier = Modifier.weight(1f))
            }
        }
        if (vm.bgEffect != 0) LabeledSlider(
            "Intensity", "%d%%".format((vm.bgIntensity * 100).roundToInt()), vm.bgIntensity, 0.1f..1f,
            { vm.setBackgroundIntensity(vm.bgIntensity, true) },
        ) { vm.setBackgroundIntensity(it, false) }
        if (vm.bgEffect != 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Audio-reactive background", style = MaterialTheme.typography.bodyMedium)
                Muted("Pulses with your voice while you dictate, and with Kokoro while it reads.")
            }
            Switch(checked = vm.bgReactive, onCheckedChange = { vm.setBackgroundReactive(it) })
        }
        Muted("It pauses while the app is in the background and holds still, dimmed, during exports, downloads and file transcription, so it never slows a job down.")
    }
}

@Composable
private fun AppearanceSection(vm: AppViewModel) {
    val t = vm.theme
    var slot by remember { mutableStateOf(ColorSlot.ACCENT) }
    var newName by remember { mutableStateOf("") }
    fun edit(n: ThemeSpec) = vm.applyTheme(n.copy(name = "Custom"))
    fun preview(n: ThemeSpec) = vm.previewTheme(n.copy(name = "Custom"))

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BackgroundPanel(vm)
        Panel {
            SectionTitle("Presets")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ThemeSpec.PRESETS) { p -> PresetCard(p, p.name == t.name) { vm.applyTheme(p) } }
            }
            if (vm.savedThemes.isNotEmpty()) {
                SectionTitle("Your themes")
                vm.savedThemes.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Swatch(s.accent, 22)
                        Spacer(Modifier.width(10.dp))
                        Text(s.name, Modifier.weight(1f).clickable { vm.applyTheme(s) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { vm.applyTheme(s) }) { Text("Use") }
                        IconButton(onClick = { vm.deleteSavedTheme(s.name) }) { Icon(Icons.Filled.Delete, "Delete theme") }
                    }
                }
            }
        }

        Panel {
            SectionTitle("Colors")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dark mode", Modifier.weight(1f))
                Switch(checked = t.dark, onCheckedChange = { edit(t.copy(dark = it)) })
            }
            ColorSlot.entries.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().clickable { slot = s }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Swatch(t.get(s), 26, selected = s == slot)
                    Spacer(Modifier.width(12.dp))
                    Text(s.label, Modifier.weight(1f))
                    Muted(hex(t.get(s)))
                }
            }
            ColorEditor(
                slot = slot,
                value = t.get(slot),
                resetKey = t.name,
                onPreview = { preview(vm.theme.with(slot, it)) },
                onCommit = { vm.commitTheme() },
            )
        }

        Panel {
            SectionTitle("Text and shape")
            LabeledSlider("App text size", "%d%%".format((t.fontScale * 100).roundToInt()), t.fontScale, 0.8f..1.4f, { vm.commitTheme() }) {
                preview(t.copy(fontScale = (it * 20).roundToInt() / 20f))
            }
            LabeledSlider("Transcript text size", t.transcriptFontSize.roundToInt().toString(), t.transcriptFontSize, 12f..30f, { vm.commitTheme() }) {
                preview(t.copy(transcriptFontSize = it.roundToInt().toFloat()))
            }
            LabeledSlider("Corner roundness", t.cornerRadius.roundToInt().toString(), t.cornerRadius, 0f..32f, { vm.commitTheme() }) {
                preview(t.copy(cornerRadius = it.roundToInt().toFloat()))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Monospace transcripts", Modifier.weight(1f))
                Switch(checked = t.monoTranscript, onCheckedChange = { edit(t.copy(monoTranscript = it)) })
            }
        }

        Panel {
            SectionTitle("Save this look")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newName, onValueChange = { newName = it.take(30) }, singleLine = true,
                    modifier = Modifier.weight(1f), placeholder = { Text("Theme name") },
                )
                Button(onClick = { vm.saveThemeAs(newName); newName = "" }) { Text("Save") }
            }
            Muted("Everything here is saved on the phone and comes back next time you open the app.")
        }
    }
}

@Composable
private fun PresetCard(p: ThemeSpec, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(96.dp)
            .background(p.background.c(), RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) p.accent.c() else p.textMuted.c().copy(alpha = 0.4f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(18.dp).background(p.surface.c(), RoundedCornerShape(6.dp)))
        Box(Modifier.size(width = 40.dp, height = 10.dp).background(p.accent.c(), RoundedCornerShape(5.dp)))
        Text(p.name, color = p.text.c(), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun Swatch(v: Long, sizeDp: Int, selected: Boolean = false) {
    Box(
        Modifier.size(sizeDp.dp).background(v.c(), CircleShape)
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
    )
}

@Composable
private fun LabeledSlider(
    label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>,
    onFinished: () -> Unit = {}, enabled: Boolean = true, onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Muted(value)
    }
    Slider(value = v.coerceIn(range), onValueChange = onChange, onValueChangeFinished = onFinished, valueRange = range, enabled = enabled)
}

/**
 * Hex box plus hue / saturation / brightness sliders for one color.
 * The sliders keep their own HSV so hue doesn't jump when saturation hits 0,
 * and the hex box only pushes a color once what's typed parses.
 */
@Composable
private fun ColorEditor(slot: ColorSlot, value: Long, resetKey: Any, onPreview: (Long) -> Unit, onCommit: () -> Unit) {
    var hsv by remember(slot, resetKey) { mutableStateOf(FloatArray(3).also { AColor.colorToHSV(value.toInt(), it) }.toList()) }
    var hexText by remember(slot, resetKey) { mutableStateOf(hex(value)) }
    val alpha = (value ushr 24) and 0xFF
    fun emit(h: Float, s: Float, b: Float) {
        hsv = listOf(h, s, b)
        val rgb = AColor.HSVToColor(floatArrayOf(h, s, b)).toLong() and 0xFFFFFFL
        val v = (alpha shl 24) or rgb
        hexText = hex(v)
        onPreview(v)
    }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(value.c(), MaterialTheme.shapes.small))
            Spacer(Modifier.width(12.dp))
            Text("Editing: ${slot.label}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        }
        OutlinedTextField(
            value = hexText,
            onValueChange = { txt ->
                hexText = txt
                parseHex(txt)?.let { v ->
                    hsv = FloatArray(3).also { AColor.colorToHSV(v.toInt(), it) }.toList()
                    onPreview(v); onCommit()
                }
            },
            singleLine = true, label = { Text("Hex") }, modifier = Modifier.fillMaxWidth(),
        )
        Muted("Hue")
        Slider(value = hsv[0], onValueChange = { emit(it, hsv[1], hsv[2]) }, onValueChangeFinished = onCommit, valueRange = 0f..360f)
        Muted("Saturation")
        Slider(value = hsv[1], onValueChange = { emit(hsv[0], it, hsv[2]) }, onValueChangeFinished = onCommit)
        Muted("Brightness")
        Slider(value = hsv[2], onValueChange = { emit(hsv[0], hsv[1], it) }, onValueChangeFinished = onCommit)
    }
}

@Composable
private fun EngineSection(vm: AppViewModel) {
    val eng = vm.engine
    Panel {
        SectionTitle("Engine")
        Muted("Chip: ${Models.deviceSoc()}")
        val locked = vm.busy || vm.settingsBusy
        if (locked) Muted(if (vm.settingsBusy) "Applying…" else "Finish or stop what's running to change engine settings.")
        var threadsUi by remember(vm.threads) { mutableStateOf(vm.threads) }
        LabeledSlider(
            "CPU threads", threadsUi.toString(), threadsUi.toFloat(), 1f..8f,
            onFinished = { vm.setThreadCount(threadsUi) }, enabled = !locked,
        ) { threadsUi = it.roundToInt().coerceIn(1, 8) }

        KokoroQuality(vm, locked)
        MicNoiseFilter(vm)
        com.uni404.speechkit.edge.MicAndMediaSettings()
        BatteryRow()
        UpdateRow()
        if (vm.downloading) DownloadRows(vm)
        vm.downloadError?.let { Text("Download stopped: $it", color = MaterialTheme.colorScheme.error) }

        val qnn = eng.apkHasQnn()
        val sm8750 = Models.isSm8750()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Use the NPU for transcription")
                Muted(
                    when {
                        !qnn -> "This build has no NPU support, so everything runs on the CPU."
                        !sm8750 -> "NPU mode needs a Snapdragon 8 Elite (S25 series). This phone uses the CPU."
                        else -> "Parakeet runs on the Hexagon NPU. Kokoro voices and the speech detector always run on the CPU."
                    }
                )
            }
            Switch(checked = vm.useNpu, onCheckedChange = { vm.setNpu(it) }, enabled = qnn && sm8750 && !locked)
        }
        if (vm.npuCrashed) {
            Text(
                "The NPU crashed last time, so the app switched back to the CPU. Turn the switch off and on to try it again.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        vm.npuError?.let { Text("NPU didn't start this session: $it", color = MaterialTheme.colorScheme.error) }

        if (qnn && sm8750) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NPU model pack")
                    Muted(if (vm.npuPackInstalled) "Installed" else "About ${Models.PARAKEET_NPU_SM8750.approxMb} MB download")
                }
                if (vm.npuPackInstalled) OutlinedButton(onClick = { vm.removeNpuPack() }, enabled = !locked) { Text("Remove") }
                else Button(onClick = { vm.downloadNpuPack() }, enabled = !vm.downloading) { Text("Download") }
            }
        }

        LaunchedEffect(Unit) { if (vm.ytVersion.isEmpty()) vm.refreshYtVersion() }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("YouTube downloader")
                Muted("yt-dlp ${vm.ytVersion}. It updates itself before YouTube downloads; this button forces a check now.")
            }
            OutlinedButton(onClick = { vm.updateYtDlp() }, enabled = !vm.ytUpdating) { Text(if (vm.ytUpdating) "Updating…" else "Update") }
        }
        ClipCacheSettings(vm)
    }
}

/** Settings → Engine → Clip cache: how long YouTube videos loaded in Clip stay, and how much room they get. */
@Composable
private fun ClipCacheSettings(vm: AppViewModel) {
    LaunchedEffect(Unit) { vm.refreshClipCache() }
    val off = vm.clipKeep == com.uni404.speechkit.data.ClipCache.Keep.OFF
    Text("Clip cache")
    Muted("Keeps YouTube videos loaded in Clip so you can reopen them from History. Saved files in Movies and Music are never cleared.")
    Muted("Keep loaded videos")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        com.uni404.speechkit.data.ClipCache.Keep.entries.forEach { k ->
            FilterChip(selected = vm.clipKeep == k, onClick = { vm.chooseClipKeep(k) }, label = { Text(k.label) })
        }
    }
    Muted("Max size")
    val presets = listOf(1f, 2f, 5f)
    var custom by remember { mutableStateOf(vm.clipCacheGb !in presets) }
    var customText by remember { mutableStateOf(if (vm.clipCacheGb in presets) "" else vm.clipCacheGb.toString().removeSuffix(".0")) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        presets.forEach { gb ->
            FilterChip(
                selected = !custom && vm.clipCacheGb == gb, enabled = !off,
                onClick = { custom = false; vm.chooseClipCacheGb(gb) }, label = { Text("${gb.toInt()} GB") },
            )
        }
        FilterChip(selected = custom, enabled = !off, onClick = { custom = true }, label = { Text("Custom") })
    }
    if (custom) {
        OutlinedTextField(
            value = customText,
            onValueChange = { t ->
                customText = t.filter { it.isDigit() || it == '.' }.take(6)
                customText.toFloatOrNull()?.takeIf { it > 0f }?.let { vm.chooseClipCacheGb(it) }
            },
            enabled = !off,
            singleLine = true,
            label = { Text("Max size in GB") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    vm.clipCacheNote?.let { Muted(it) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Using " + formatBytes(vm.clipCacheUsed))
            Muted(if (off) "Off: a loaded video is kept only until you close it in Clip." else "Android may also clear this when the phone runs low on space.")
        }
        TextButton(onClick = { vm.clearClipCache() }, enabled = vm.clipCacheUsed > 0) { Text("Clear") }
    }
}

internal fun formatBytes(b: Long): String = when {
    b >= 1_000_000_000L -> "%.1f GB".format(b / 1e9)
    b >= 1_000_000L -> "%.0f MB".format(b / 1e6)
    b > 0L -> "%.0f KB".format(b / 1e3)
    else -> "0 MB"
}

/**
 * Lighter (int8, small) or high-quality (full precision) Kokoro voices. The lighter
 * model can sound a bit hissy or like static; high quality fixes that.
 */
@Composable
private fun KokoroQuality(vm: AppViewModel, locked: Boolean) {
    Text("Voice quality")
    Muted("High quality sounds clean and natural, and suits phones with 8 GB of memory or more. Lighter is smaller and easier on older or low-memory phones, but can sound slightly hissy.")
    val options = listOf(
        Triple(true, "High quality", "${Models.KOKORO_HQ.approxMb} MB, " + if (vm.kokoroHqInstalled) "downloaded" else "downloads when you pick it"),
        Triple(false, "Lighter", "${Models.KOKORO.approxMb} MB, " + if (vm.kokoroStdInstalled) "downloaded" else "downloads when you pick it"),
    )
    options.forEach { (hq, name, info) ->
        val installed = if (hq) vm.kokoroHqInstalled else vm.kokoroStdInstalled
        val activeHq = (vm.kokoroHq && vm.kokoroHqInstalled) || (!vm.kokoroStdInstalled && vm.kokoroHqInstalled)
        val inUse = installed && hq == activeHq
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = inUse,
                onClick = { vm.chooseKokoroHq(hq) },
                enabled = !locked && !vm.downloading,
            )
            Column(Modifier.weight(1f)) {
                Text(name)
                Muted(info)
            }
            val otherInstalled = if (hq) vm.kokoroStdInstalled else vm.kokoroHqInstalled
            if (installed && otherInstalled) {
                OutlinedButton(onClick = { vm.removeKokoro(hq) }, enabled = !locked && !vm.downloading) { Text("Delete") }
            }
        }
    }
}

/** How easily dictation's speech detector opens. Takes effect at the next Start talking. */
@Composable
private fun MicNoiseFilter(vm: AppViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mic noise filter")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Quiet room", "Normal", "Noisy room").forEachIndexed { i, label ->
                FilterChip(
                    selected = vm.micNoise == i, onClick = { vm.chooseMicNoise(i) },
                    label = { Text(label, maxLines = 1) }, modifier = Modifier.weight(1f),
                )
            }
        }
        Muted(
            when (vm.micNoise) {
                0 -> "Picks up soft or distant speech. Noise may keep the mic open, but long talk still gets cut at a pause."
                2 -> "Ignores fans, machinery and background chatter. Speak up a little."
                else -> "The usual setting."
            } + if (vm.liveRunning) " Applies the next time you tap Start talking." else ""
        )
    }
}

/**
 * Android (and Samsung on top) can slow an app down with the screen off. Shows whether that's
 * on, and opens the app's system page, where Battery can be set to Unrestricted.
 */
@Composable
private fun BatteryRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pm = remember { ctx.getSystemService(android.os.PowerManager::class.java) }
    fun check() = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    var unrestricted by remember { mutableStateOf(check()) }
    // Re-check when coming back from the system page.
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        unrestricted = check()
        onPauseOrDispose { }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Battery use: " + if (unrestricted) "Unrestricted" else "Optimized")
            Muted(
                if (unrestricted) "Long dictation or read-aloud with the screen off won't be slowed down."
                else "Android may slow long screen-off sessions. Tap Open, then Battery, and pick Unrestricted."
            )
        }
        androidx.compose.material3.TextButton(onClick = {
            runCatching {
                ctx.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", ctx.packageName, null),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }) { Text("Open") }
    }
}

/**
 * Bug report tools, always shown: Copy diagnostics, plus the last crash from this build (with
 * Copy crash report) when there is one. Older builds' crashes are deleted on update.
 */
@Composable
private fun LastCrash(vm: AppViewModel) {
    val trace = vm.lastCrash
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Panel {
        SectionTitle("Bug reports")
        if (trace != null) {
            Muted(trace.lineSequence().firstOrNull().orEmpty())
            Text(
                trace.lineSequence().drop(4).take(6).joinToString("\n"),
                style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                maxLines = 6, overflow = TextOverflow.Ellipsis,
            )
        } else {
            Muted("No crashes on this build.")
        }
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.TextButton(onClick = { copyText(ctx, vm.diagnostics()); vm.toast = "Diagnostics copied" }) { Text("Copy diagnostics") }
            if (trace != null) {
                androidx.compose.material3.TextButton(onClick = { copyText(ctx, trace); vm.toast = "Crash report copied" }) { Text("Copy crash report") }
                androidx.compose.material3.TextButton(onClick = { vm.clearLastCrash() }) { Text("Clear") }
            }
        }
    }
}

/**
 * Settings → Share: optional entries in Android's share sheet and text-selection menu. Each
 * switch turns one entry on or off; all start off so the share sheet stays short.
 */
@Composable
private fun ShareSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val states = remember {
        androidx.compose.runtime.mutableStateMapOf<com.uni404.speechkit.jobs.ShareActions.Action, Boolean>().apply {
            com.uni404.speechkit.jobs.ShareActions.Action.entries.forEach { put(it, com.uni404.speechkit.jobs.ShareActions.isOn(ctx, it)) }
        }
    }
    // Background actions report through notifications, so ask for them when one is switched on.
    val askNotifications = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) android.widget.Toast.makeText(ctx, "Without notifications, background actions open the app instead.", android.widget.Toast.LENGTH_LONG).show()
    }
    Panel {
        SectionTitle("Share actions")
        Muted("Extra entries for Android's share menu and the menu that appears when you select text. Switch on only the ones you use. A change can take a moment to show up in the share menu; close and reopen it if it doesn't.")
        com.uni404.speechkit.jobs.ShareActions.Action.entries.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.title)
                    Muted(a.description)
                }
                Switch(
                    checked = states[a] == true,
                    onCheckedChange = { on ->
                        runCatching { com.uni404.speechkit.jobs.ShareActions.set(ctx, a, on) }
                            .onSuccess { states[a] = on }
                            .onFailure { e -> android.widget.Toast.makeText(ctx, "Couldn't change that: ${e.message}", android.widget.Toast.LENGTH_LONG).show() }
                        if (on && a.background && android.os.Build.VERSION.SDK_INT >= 33 &&
                            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) !=
                            android.content.pm.PackageManager.PERMISSION_GRANTED
                        ) askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    },
                )
            }
        }
        Muted("Background actions run one at a time, up to 5 waiting. A notification shows progress with Cancel, and each result: transcripts go to History with Copy, Open and Share; MP3s go to Music/SpeechKit404, videos to Movies/SpeechKit404.")
    }
}

/** Tap to ask GitHub whether a newer build is out. Never automatic, never installs. */
@Composable
private fun UpdateRow() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("You're on build ${com.uni404.speechkit.BuildConfig.BUILD_NUMBER}.") }
    var page by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("App updates")
            Muted(status)
        }
        val url = page
        if (url != null) {
            androidx.compose.material3.TextButton(onClick = {
                runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure { status = "Couldn't open the browser." }
            }) { Text("Open release") }
        } else {
            androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                busy = true
                status = "Checking GitHub…"
                scope.launch {
                    val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { com.uni404.speechkit.jobs.UpdateCheck.check(com.uni404.speechkit.BuildConfig.BUILD_NUMBER) }
                    }
                    busy = false
                    r.onSuccess {
                        when (it) {
                            is com.uni404.speechkit.jobs.UpdateCheck.Result.UpToDate -> status = "Up to date (build ${it.build})."
                            is com.uni404.speechkit.jobs.UpdateCheck.Result.Newer -> {
                                status = "Build ${it.build} is out. Download the APK from its release page; it installs over this one."
                                page = it.url
                            }
                        }
                    }.onFailure {
                        com.uni404.speechkit.CrashLog.error(ctx, "Update check", it)
                        status = "Couldn't check: " + (if (it is java.io.IOException) "no connection to GitHub." else (it.message ?: "unknown error"))
                    }
                }
            }) { Text(if (busy) "Checking…" else "Check for updates") }
        }
    }
}

