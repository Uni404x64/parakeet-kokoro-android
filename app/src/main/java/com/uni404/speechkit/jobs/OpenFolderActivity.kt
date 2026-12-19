package com.uni404.speechkit.jobs

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import com.uni404.speechkit.CrashLog

/**
 * Invisible stop for a "Saved" notification's Open folder button: opens a file manager at
 * Movies/SpeechKit404 (or Music/SpeechKit404) and closes. An activity, not a receiver, because
 * Android 12+ doesn't let a notification button open an app from a receiver. There is no one
 * Android intent that means "open this folder", so it tries several (see [FolderTargets]).
 */
class OpenFolderActivity : Activity() {
    override fun onResume() {
        super.onResume()
        runCatching { open(this, intent.getBooleanExtra(EXTRA_VIDEO, true)) }
            .onFailure { CrashLog.error(this, "Open folder", it) }
        finish()
    }

    companion object {
        const val EXTRA_VIDEO = "video"

        /** Opens the saved-files folder in the phone's file manager. Shared with the app's own button. */
        fun open(ctx: Context, video: Boolean) {
            val base = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
            val rel = if (Build.VERSION.SDK_INT >= 29) "$base/SpeechKit404"
            else "Android/data/${ctx.packageName}/files/$base/SpeechKit404" // Android 8-9 save here
            val samsung = Build.MANUFACTURER.equals("samsung", ignoreCase = true)
            for (t in FolderTargets.targets(rel, samsung, Build.VERSION.SDK_INT)) {
                val i = if (t.filesApp) {
                    Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_FILES)
                } else Intent(t.action).apply {
                    if (t.data != null) setDataAndType(Uri.parse(t.data), t.type) else if (t.type != null) type = t.type
                    t.pkg?.let { setPackage(it) }
                    t.extras.forEach { (k, v) -> putExtra(k, v) }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    ctx.startActivity(i)
                    return
                } catch (_: ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
            }
            Toast.makeText(ctx, "Saved in $base/SpeechKit404. Open it in your Files app.", Toast.LENGTH_LONG).show()
        }
    }
}
