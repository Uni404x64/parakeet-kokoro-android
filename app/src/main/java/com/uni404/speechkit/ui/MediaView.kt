package com.uni404.speechkit.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.uni404.speechkit.AppViewModel
import com.uni404.speechkit.clip.ClipTools
import com.uni404.speechkit.data.MediaLibrary
import com.uni404.speechkit.engine.YouTube
import com.uni404.speechkit.jobs.OpenFolderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * History → Media: saved videos, MP3s and clips (read live from Movies/SpeechKit404 and
 * Music/SpeechKit404), Clip-cache videos, and cleared ones that can be downloaded again.
 * Tap opens in Clip; the row's icons transcribe, share or delete.
 */
@Composable
fun ColumnScope.MediaView(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.refreshMedia() }
    // Follow changes made in the gallery or a file manager while the sheet is open.
    DisposableEffect(Unit) {
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { vm.refreshMedia() }
        }
        val cr = ctx.contentResolver
        runCatching {
            cr.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, obs)
            cr.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, obs)
        }
        onDispose { runCatching { cr.unregisterContentObserver(obs) } }
    }
    val askDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        vm.mediaDeleteAnswered(r.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(vm.mediaDeleteAsk) {
        val ask = vm.mediaDeleteAsk ?: return@LaunchedEffect
        runCatching { askDelete.launch(IntentSenderRequest.Builder(ask).build()) }.onFailure { vm.mediaDeleteAnswered(false) }
    }
    var access by remember { mutableStateOf(MediaLibrary.hasAccess(ctx)) }
    val askAccess = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaLibrary.hasAccess(ctx)
        vm.refreshMedia()
    }
    var confirm by remember { mutableStateOf<MediaLibrary.Item?>(null) }
    val items = vm.mediaItems

    Row(verticalAlignment = Alignment.CenterVertically) {
        val saved = items.count { it.state == MediaLibrary.State.SAVED }
        val cached = items.count { it.state == MediaLibrary.State.CACHED }
        Muted(
            buildString {
                append("$saved saved")
                if (cached > 0) append(" · $cached in the Clip cache")
            }
        )
        Spacer(Modifier.weight(1f))
        OpenFolderButton(items)
    }
    LazyColumn(
        Modifier.weight(1f).fillMaxWidth().nestedScroll(SheetEdgeGuard),
        contentPadding = PaddingValues(top = 8.dp, bottom = sheetBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        overscrollEffect = null,
    ) {
        if (!vm.mediaLoaded) item(key = "loading") { Muted("Loading…") }
        else if (items.isEmpty()) item(key = "empty") { Muted("Saved files show up here.") }
        items(items, key = { it.key }) { m ->
            MediaRow(
                m,
                onOpen = { vm.openMedia(m); onClose() },
                onWatch = { vm.openMedia(m, watch = true); onClose() },
                onTranscribe = { vm.transcribeMedia(m); onClose() },
                onShare = { shareMedia(ctx, m) },
                onAgain = { vm.downloadMediaAgain(m); onClose() },
                onDelete = { confirm = m },
            )
        }
        if (!access) item(key = "access") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Muted("Files saved before a reinstall don't show here.") }
                TextButton(onClick = { askAccess.launch(MediaLibrary.accessPermissions()) }) { Text("Allow access") }
            }
        }
    }

    confirm?.let { m ->
        val folder = if (m.video) "Movies/SpeechKit404" else "Music/SpeechKit404"
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete ${m.title}?") },
            text = {
                Text(
                    when (m.state) {
                        MediaLibrary.State.SAVED -> "Delete from $folder? Can't be undone."
                        MediaLibrary.State.CACHED -> "Remove the cached copy?"
                        MediaLibrary.State.GONE -> "Remove from the list?"
                    }
                )
            },
            confirmButton = { TextButton(onClick = { vm.deleteMedia(m); confirm = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun OpenFolderButton(items: List<MediaLibrary.Item>) {
    val ctx = LocalContext.current
    val saved = items.filter { it.state == MediaLibrary.State.SAVED }
    val both = saved.any { it.video } && saved.any { !it.video }
    var menu by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = {
            if (both) menu = true
            else OpenFolderActivity.open(ctx, video = saved.isEmpty() || saved.any { it.video })
        }) {
            Icon(Icons.Filled.FolderOpen, null)
            Spacer(Modifier.width(6.dp))
            Text("Open folder")
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Videos (Movies)") }, onClick = { menu = false; OpenFolderActivity.open(ctx, true) })
            DropdownMenuItem(text = { Text("Audio (Music)") }, onClick = { menu = false; OpenFolderActivity.open(ctx, false) })
        }
    }
}

@Composable
private fun MediaRow(
    m: MediaLibrary.Item,
    onOpen: () -> Unit,
    onWatch: () -> Unit,
    onTranscribe: () -> Unit,
    onShare: () -> Unit,
    onAgain: () -> Unit,
    onDelete: () -> Unit,
) {
    Panel(Modifier.clickable { onOpen() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Thumb(m)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(m.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Muted(subtitle(m))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (m.state == MediaLibrary.State.GONE) {
                IconButton(onClick = onAgain) { Icon(Icons.Filled.CloudDownload, "Download again") }
            } else {
                // Straight to the full-screen player, for watching or listening.
                IconButton(onClick = onWatch) { Icon(Icons.Filled.PlayCircle, if (m.video) "Watch" else "Listen") }
                IconButton(onClick = onTranscribe) { Icon(Icons.Filled.Subtitles, "Transcribe") }
                IconButton(onClick = onShare) { Icon(Icons.Filled.Share, "Share") }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete") }
        }
    }
}

private fun subtitle(m: MediaLibrary.Item): String {
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    val q = m.quality?.let { q -> runCatching { YouTube.Quality.valueOf(q).label }.getOrNull() }
    val parts = ArrayList<String>()
    when (m.state) {
        MediaLibrary.State.SAVED -> {
            parts += if (m.video) "Video" else "Audio"
            if (m.durationMs > 0) parts += ClipTools.clock(m.durationMs, false)
            if (m.bytes > 0) parts += formatBytes(m.bytes)
            q?.let { parts += it }
            when (m.origin) { "share" -> parts += "from Share"; "clip" -> parts += "from Clip" }
            parts += date.format(Date(m.time))
        }
        MediaLibrary.State.CACHED -> {
            parts += "In the Clip cache"
            if (m.bytes > 0) parts += formatBytes(m.bytes)
            q?.let { parts += it }
            parts += m.expiresAt?.let { "until " + date.format(Date(it)) } ?: "until the cache is full"
        }
        MediaLibrary.State.GONE -> {
            parts += "Cleared from the Clip cache"
            q?.let { parts += it }
            parts += "tap to download again"
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun Thumb(m: MediaLibrary.Item) {
    val ctx = LocalContext.current
    var bmp by remember(m.key) { mutableStateOf(Thumbs.get(m.key)) }
    LaunchedEffect(m.key) {
        if (bmp == null && m.uri != null && m.video) bmp = withContext(Dispatchers.IO) { Thumbs.load(ctx, m) }
    }
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.size(72.dp, 40.dp).background(Color.Black, shape), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(shape))
        else Icon(
            when {
                m.state == MediaLibrary.State.GONE -> Icons.Filled.CloudDownload
                m.video -> Icons.Filled.Movie
                else -> Icons.Filled.MusicNote
            },
            null, tint = Color.White.copy(alpha = 0.7f),
        )
    }
}

/** Small first-frame pictures for the Media list, kept in memory. */
private object Thumbs {
    private val lru = LruCache<String, ImageBitmap>(80)

    fun get(key: String): ImageBitmap? = lru.get(key)

    fun load(ctx: Context, m: MediaLibrary.Item): ImageBitmap? = runCatching {
        val uri = m.uri ?: return null
        val b: Bitmap? = if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
            ctx.contentResolver.loadThumbnail(uri, Size(192, 108), null)
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(ctx, uri)
                r.getFrameAtTime(1_000_000)?.let { f ->
                    val h = (192f * f.height / f.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(f, 192, h, true).also { if (it != f) f.recycle() }
                }
            } finally {
                runCatching { r.release() }
            }
        }
        b?.asImageBitmap()?.also { lru.put(m.key, it) }
    }.getOrNull()
}

/** Android's share sheet with the file; a cached file is shared through the app's file provider. */
private fun shareMedia(ctx: Context, m: MediaLibrary.Item) {
    val uri = m.uri ?: return
    val shareUri = if (uri.scheme == "file") {
        runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(uri.path!!)) }.getOrNull() ?: return
    } else uri
    val send = Intent(Intent.ACTION_SEND).setType(m.mime).putExtra(Intent.EXTRA_STREAM, shareUri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri("", shareUri)
    runCatching { ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
