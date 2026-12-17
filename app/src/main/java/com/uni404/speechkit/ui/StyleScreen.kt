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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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

private fun hex(v: Long) = "#%06X".format(v and 0xFFFFFF)

private fun parseHex(s: String): Long? {
    val t = s.trim().removePrefix("#")
    if (t.length != 6 && t.length != 8) return null
    val n = t.toLongOrNull(16) ?: return null
    return if (t.length == 6) 0xFF000000L or n else n
}

@Composable
fun StyleScreen(vm: AppViewModel) {
    val t = vm.theme
    var slot by remember { mutableStateOf(ColorSlot.ACCENT) }
    var newName by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        Text(s.name, Modifier.weight(1f).clickable { vm.applyTheme(s) })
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
                Switch(checked = t.dark, onCheckedChange = { vm.applyTheme(t.copy(dark = it, name = "Custom")) })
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
            ColorEditor(slot.label, t.get(slot)) { vm.applyTheme(t.with(slot, it).copy(name = "Custom")) }
        }

        Panel {
            SectionTitle("Text and shape")
            LabeledSlider("App text size", "%.0f%%".format(t.fontScale * 100), t.fontScale, 0.8f..1.4f) {
                vm.applyTheme(t.copy(fontScale = (it * 20).toInt() / 20f))
            }
            LabeledSlider("Transcript text size", "%.0f".format(t.transcriptFontSize), t.transcriptFontSize, 12f..30f) {
                vm.applyTheme(t.copy(transcriptFontSize = it.toInt().toFloat()))
            }
            LabeledSlider("Corner roundness", "%.0f".format(t.cornerRadius), t.cornerRadius, 0f..32f) {
                vm.applyTheme(t.copy(cornerRadius = it.toInt().toFloat()))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Monospace transcripts", Modifier.weight(1f))
                Switch(checked = t.monoTranscript, onCheckedChange = { vm.applyTheme(t.copy(monoTranscript = it)) })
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
            Muted("Everything on this tab is saved on the phone and comes back next time you open the app.")
        }

        EngineSection(vm)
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
private fun LabeledSlider(label: String, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Muted(value)
    }
    Slider(value = v.coerceIn(range), onValueChange = onChange, valueRange = range)
}

/** Hex box plus hue / saturation / brightness sliders for one color. */
@Composable
private fun ColorEditor(label: String, value: Long, onChange: (Long) -> Unit) {
    val hsv = remember(value) { FloatArray(3).also { AColor.colorToHSV(value.toInt(), it) } }
    var hexText by remember(value) { mutableStateOf(hex(value)) }
    fun emit(h: Float, s: Float, b: Float) {
        onChange(AColor.HSVToColor(floatArrayOf(h, s, b)).toLong() and 0xFFFFFFFFL)
    }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background, MaterialTheme.shapes.medium).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(value.c(), MaterialTheme.shapes.small))
            Spacer(Modifier.width(12.dp))
            Text("Editing: $label", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        }
        OutlinedTextField(
            value = hexText,
            onValueChange = { hexText = it; parseHex(it)?.let(onChange) },
            singleLine = true, label = { Text("Hex") }, modifier = Modifier.fillMaxWidth(),
        )
        Muted("Hue")
        Slider(value = hsv[0], onValueChange = { emit(it, hsv[1], hsv[2]) }, valueRange = 0f..360f)
        Muted("Saturation")
        Slider(value = hsv[1], onValueChange = { emit(hsv[0], it, hsv[2]) })
        Muted("Brightness")
        Slider(value = hsv[2], onValueChange = { emit(hsv[0], hsv[1], it) })
    }
}

@Composable
private fun EngineSection(vm: AppViewModel) {
    val eng = vm.engine
    Panel {
        SectionTitle("Engine")
        Muted("Chip: ${Models.deviceSoc()}")
        LabeledSlider("CPU threads", vm.threads.toString(), vm.threads.toFloat(), 1f..8f) {
            val n = it.toInt().coerceIn(1, 8); if (n != vm.threads) vm.setThreadCount(n)
        }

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
            Switch(checked = vm.useNpu, onCheckedChange = { vm.setNpu(it) }, enabled = qnn && sm8750)
        }
        if (vm.npuCrashed) {
            Text(
                "The NPU crashed last time, so the app switched back to the CPU. Turn the switch off and on to try it again.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        eng.npuError?.let { Text("NPU didn't start this session: $it", color = MaterialTheme.colorScheme.error) }

        if (qnn && sm8750) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NPU model pack")
                    Muted(if (vm.npuPackInstalled) "Installed" else "About ${Models.PARAKEET_NPU_SM8750.approxMb} MB download")
                }
                if (vm.npuPackInstalled) OutlinedButton(onClick = { vm.removeNpuPack() }) { Text("Remove") }
                else Button(onClick = { vm.downloadNpuPack() }, enabled = !vm.downloading) { Text("Download") }
            }
            if (vm.downloading) vm.downloadProgress.forEach { (n, f) ->
                Muted("$n  ${(f * 100).toInt()}%"); LinearProgressIndicator(progress = { f }, modifier = Modifier.fillMaxWidth())
            }
            vm.downloadError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}
