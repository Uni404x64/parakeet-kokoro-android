package com.uni404.speechkit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.VoiceRecipe
import com.uni404.speechkit.engine.Voices
import kotlin.math.roundToInt

/**
 * Voice lab: mix up to three English voices, take the delivery from another voice, and turn
 * the Calm ↔ Animated and Delivery shift dials. Saved voices show up in the voice picker.
 * Natural pronunciation only (the classic reader can't take a style vector).
 */
@Composable
fun VoiceLabDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    var editing by remember { mutableStateOf<Voice?>(null) }
    var creating by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(16.dp).heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Voice lab", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "Close") }
                }
                if (!vm.naturalReader) Text("Turn on Natural pronunciation to use your own voices.", color = MaterialTheme.colorScheme.error)
                if (editing != null || creating) {
                    RecipeEditor(vm, editing) { editing = null; creating = false }
                } else {
                    Muted("Blend voices, borrow a delivery, make it calmer or livelier.")
                    vm.customVoices.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(v.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Muted(describe(v.recipe!!))
                            }
                            IconButton(onClick = { vm.sampleVoice(v) }) { Icon(Icons.Filled.VolumeUp, "Hear ${v.name}") }
                            IconButton(onClick = { editing = v }) { Icon(Icons.Filled.Edit, "Edit ${v.name}") }
                            IconButton(onClick = { vm.deleteCustomVoice(v.id) }) { Icon(Icons.Filled.Delete, "Delete ${v.name}") }
                        }
                        HorizontalDivider()
                    }
                    Button(onClick = { creating = true }, enabled = vm.naturalReader) { Text("New voice") }
                }
            }
        }
    }
}

private fun describe(r: VoiceRecipe): String {
    val mix = r.parts.joinToString(" + ") { (sid, w) -> "${Voices.ALL[sid].name} ${(w * 100).roundToInt()}%" }
    val extra = buildList {
        r.deliverySid?.let { add("delivery of ${Voices.ALL[it].name}") }
        if (r.animate != 0f) add(if (r.animate > 0) "livelier" else "calmer")
        if (r.shift != 0) add(if (r.shift > 0) "unhurried" else "brisk")
    }
    return if (extra.isEmpty()) mix else "$mix, ${extra.joinToString(", ")}"
}

@Composable
private fun RecipeEditor(vm: AppViewModel, editing: Voice?, onDone: () -> Unit) {
    val start = editing?.recipe
    var name by remember { mutableStateOf(start?.name ?: "My voice") }
    val parts = remember { mutableStateListOf<Pair<Int, Float>>().apply { addAll(start?.parts ?: listOf(3 to 1f)) } }
    var delivery by remember { mutableStateOf(start?.deliverySid) }
    var animate by remember { mutableStateOf(start?.animate ?: 0f) }
    var shift by remember { mutableStateOf(start?.shift ?: 0) }
    fun recipe() = VoiceRecipe(name.trim().ifEmpty { "My voice" }, parts.toList(), delivery, animate, shift)

    OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())

    SectionTitle("Mix")
    parts.forEachIndexed { i, (sid, w) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            VoicePicker(Voices.ALL[sid].name, Voices.MIXABLE, Modifier.weight(1f)) { parts[i] = it.sid to w }
            Text("${(w * 100).roundToInt()}%", Modifier.padding(horizontal = 6.dp))
            if (parts.size > 1) IconButton(onClick = { parts.removeAt(i) }) { Icon(Icons.Filled.Close, "Remove ${Voices.ALL[sid].name}") }
        }
        Slider(value = w, onValueChange = { parts[i] = sid to (it * 20).roundToInt() / 20f }, valueRange = 0.05f..1f)
    }
    if (parts.size < 3) TextButton(onClick = { parts.add((Voices.MIXABLE.firstOrNull { v -> parts.none { it.first == v.sid } }?.sid ?: 2) to 0.5f) }) {
        Text("Add a voice")
    }

    SectionTitle("Delivery")
    Muted("Delivery means pacing and pitch movement.")
    VoicePicker(delivery?.let { "From ${Voices.ALL[it].name}" } ?: "From the mix", Voices.MIXABLE, Modifier.fillMaxWidth(), noneLabel = "From the mix") {
        delivery = it.sid.takeIf { s -> s >= 0 }
    }
    Row { Text("Calm ↔ Animated", Modifier.weight(1f)); Muted(dial(animate, "Calm", "Animated")) }
    Slider(value = animate, onValueChange = { animate = (it * 10).roundToInt() / 10f }, valueRange = -1f..1f)
    Row { Text("Delivery shift", Modifier.weight(1f)); Muted(if (shift == 0) "Normal" else if (shift > 0) "Unhurried +$shift" else "Brisk $shift") }
    Slider(value = shift.toFloat(), onValueChange = { shift = ((it / 5).roundToInt() * 5) }, valueRange = -30f..150f)
    Muted("Nudges pacing and inflection, not the speed.")

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { vm.previewRecipe(recipe()) }) { Icon(Icons.Filled.VolumeUp, null); Text(" Hear it") }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onDone) { Text("Cancel") }
        Button(onClick = { vm.saveCustomVoice(recipe(), editing?.id); onDone() }) { Text("Save") }
    }
}

private fun dial(v: Float, low: String, high: String) = when {
    v == 0f -> "Natural"
    v < 0 -> "$low ${(-v * 100).roundToInt()}%"
    else -> "$high ${(v * 100).roundToInt()}%"
}

@Composable
internal fun VoicePicker(label: String, voices: List<Voice>, modifier: Modifier, noneLabel: String? = null, onPick: (Voice) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (noneLabel != null) DropdownMenuItem(text = { Text(noneLabel) }, onClick = { open = false; onPick(Voice(-1, "x_none")) })
            voices.forEach { v ->
                DropdownMenuItem(text = { Text("${v.label} · ${if (v.british) "UK" else "US"}${v.grade?.let { g -> " · $g" } ?: ""}") }, onClick = { open = false; onPick(v) })
            }
        }
    }
}
