package com.uni404.speechkit.edge

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uni404.speechkit.edge.fetch.FetchText
import com.uni404.speechkit.edge.fetch.FetchUi

/** What the Fetch view's buttons do; the service does the work. */
interface FetchActions {
    fun copyPrompt()
    fun edit()
    fun paste()
    fun extract()
    fun clearPlan()
    fun start()
    fun cancel()
    fun show()
    fun skip()
    fun pasteAll()
    fun copyPart(part: Int)
    fun clearBundle()

    companion object {
        /** Up to this many characters go in one paste; more go in [CHUNK]-sized pieces. */
        const val ONE_GO = 250_000
        const val CHUNK = 50_000
        /** Copy hands over the bundle whole up to [ONE_GO]; past that in parts no bigger. */
        fun copyParts(bundle: String): List<String> =
            if (bundle.length <= ONE_GO) listOf(bundle) else FetchText.chunks(bundle, ONE_GO - 10_000)
    }
}

/**
 * Edge Drawer → Fetch: paste what an AI asked for, look over every link, Fetch, then Paste All
 * back into the text box. Nothing loads before Fetch, and links found on pages are only listed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FetchPanel(f: FetchUi, canPaste: Boolean, a: FetchActions, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = a::copyPrompt) { Text("Copy AI prompt") }
            OutlinedButton(onClick = a::paste, enabled = !f.running) { Text("Paste") }
        }
        if (f.editing) {
            val fr = remember { FocusRequester() }
            OutlinedTextField(
                value = f.input, onValueChange = { f.input = it },
                placeholder = { Text("Fetch request or links") },
                modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).focusRequester(fr),
            )
            LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
        } else Surface(
            shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().clickable(enabled = !f.running, onClick = a::edit),
        ) {
            Text(
                f.input.ifBlank { "Paste an AI's fetch request, or links. Tap to type." },
                maxLines = 4, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp),
            )
        }
        if (f.input.isNotBlank() && !f.running) TextButton(onClick = a::extract) { Text("Extract") }

        f.note?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = if (f.pasteStuck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }

        if (f.running) {
            f.progress?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            f.needsYou?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (f.needsYou != null) Button(onClick = a::show) { Text("Show") } else OutlinedButton(onClick = a::show) { Text("Show") }
                if (f.needsYou != null) OutlinedButton(onClick = a::skip) { Text("Skip") }
                OutlinedButton(onClick = a::cancel) { Text("Cancel") }
            }
        } else if (f.plan.isNotEmpty()) {
            Text("Check every link, then tap Fetch:", style = MaterialTheme.typography.labelLarge)
            f.plan.forEach { item ->
                Column {
                    Text(
                        item.what.key + (if (item.from > 0) " from ${item.from}" else "") + "  " + item.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.allowed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                    )
                    item.problem?.let { Text("Blocked: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = a::start, enabled = f.plan.any { it.allowed }) { Text("Fetch") }
                OutlinedButton(onClick = a::clearPlan) { Text("Clear list") }
            }
        }
        f.log.forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }

        val b = f.bundle
        if (b != null) {
            Text("Ready: ${b.length} characters from ${f.bundleItems} item(s).", style = MaterialTheme.typography.labelLarge)
            val parts = FetchActions.copyParts(b)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!f.pasteStuck) Button(onClick = a::pasteAll, enabled = canPaste && !f.pasting && !f.running) { Text(if (f.pasting) "Pasting…" else "Paste All") }
                parts.indices.forEach { i ->
                    val label = if (parts.size == 1) "Copy" else "Copy ${i + 1}/${parts.size}"
                    if (f.pasteStuck && i == 0) Button(onClick = { a.copyPart(i) }) { Text(label) } else OutlinedButton(onClick = { a.copyPart(i) }) { Text(label) }
                }
                TextButton(onClick = a::clearBundle) { Text("Clear") }
            }
            if (!canPaste) Text("Open the drawer from a text box to paste into it.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
