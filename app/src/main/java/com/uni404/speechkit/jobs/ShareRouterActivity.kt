package com.uni404.speechkit.jobs

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.SpeechForegroundService
import com.uni404.speechkit.engine.Models

/**
 * Invisible entry point for the Share actions. It works out which action was picked (from the
 * alias it was opened as), hands background work to the foreground service, or opens the app
 * for Clip and Read aloud, and closes at once. It lives in no task of its own and leaves nothing
 * in Recents, so sharing from YouTube never pulls SpeechKit 404 to the front.
 */
class ShareRouterActivity : Activity() {
    private var routed = false

    override fun onResume() {
        super.onResume()
        // onResume, not onCreate: Android is sure we're on screen here, which it requires
        // before a foreground service may start. One shot, then gone.
        if (routed) return
        routed = true
        runCatching { route() }.onFailure {
            CrashLog.error(this, "Share action", it)
            Toast.makeText(this, "SpeechKit 404 couldn't take that: ${it.message}", Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun route() {
        val action = ShareActions.byAlias(intent.component?.className) ?: return
        val text = when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> intent.getStringExtra(Intent.EXTRA_TEXT)
        }
        @Suppress("DEPRECATION")
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra(Intent.EXTRA_STREAM)
        val url = text?.let { Links.youTubeUrl(it) }

        when (action) {
            ShareActions.Action.READ_ALOUD, ShareActions.Action.READ_SELECTION -> {
                if (text.isNullOrBlank()) return say("There's no text to read.")
                openApp(MainActivity.DIRECT_READ, text, null)
            }
            ShareActions.Action.OPEN_IN_CLIP -> {
                if (url == null && uri == null) return say("Open in Clip takes a YouTube link or an audio/video file.")
                openApp(MainActivity.DIRECT_CLIP, url, uri)
            }
            else -> {
                val kind = when (action) {
                    ShareActions.Action.TRANSCRIBE -> JobRunner.Kind.TRANSCRIBE
                    ShareActions.Action.SAVE_MP3 -> JobRunner.Kind.MP3
                    else -> JobRunner.Kind.VIDEO
                }
                val src = if (url != null) null else uri
                if (url == null && src == null) return say("That needs a YouTube link or an audio/video file.")
                if (kind == JobRunner.Kind.VIDEO && url == null) return say("Save video works with YouTube links.")
                if (kind == JobRunner.Kind.TRANSCRIBE && !(Models.isInstalled(this, Models.PARAKEET) && Models.isInstalled(this, Models.VAD))) {
                    say("Open SpeechKit 404 once to download the speech models first.")
                    return openApp(null, url, src)
                }
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    // Without notifications the job would run with no progress and no Copy at the end.
                    say("Notifications are off for SpeechKit 404, so it opened instead. Turn them on to run this in the background.")
                    return openApp(null, url, src)
                }
                val svc = Intent(this, SpeechForegroundService::class.java)
                    .setAction(JobRunner.ACTION_ENQUEUE)
                    .putExtra(JobRunner.EXTRA_KIND, kind.name)
                if (url != null) svc.putExtra(JobRunner.EXTRA_URL, url)
                if (src != null) {
                    // Pass the read grant on to the service; it copies the file at once.
                    svc.data = src
                    svc.clipData = ClipData.newRawUri("", src)
                    svc.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                ContextCompat.startForegroundService(this, svc)
                say("${kind.verb} in the background…")
            }
        }
    }

    /** Opens the app in its own task with the shared link, file or text. */
    private fun openApp(direct: String?, text: String?, uri: Uri?) {
        val i = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_SEND)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (direct != null) i.putExtra(MainActivity.EXTRA_DIRECT, direct)
        if (uri != null) {
            i.type = intent.type ?: "*/*"
            i.putExtra(Intent.EXTRA_STREAM, uri)
            i.clipData = ClipData.newRawUri("", uri)
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_TEXT, text ?: "")
        }
        startActivity(i)
    }

    private fun say(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
