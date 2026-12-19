package com.uni404.speechkit.jobs

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.uni404.speechkit.CrashLog
import com.uni404.speechkit.SessionWork
import com.uni404.speechkit.SpeechForegroundService

/**
 * The progress notification's Cancel. A broadcast, not a service start: Android allows it even
 * when the app is in the background, so Cancel always works, and it also clears a progress
 * notification that nothing owns any more (build 71's dead Cancel).
 */
class JobCancelReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION) return
        runCatching { JobRunner.cancelAll("You cancelled it.") }.onFailure { CrashLog.error(ctx, "Cancel share action", it) }
        // If the service is running it tears its own notification down when the queue empties;
        // otherwise any progress notification left is a leftover.
        if (!SpeechForegroundService.foregroundNow || !SessionWork.state.value.any) {
            runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(SpeechForegroundService.NOTIF_ID) }
        }
    }

    companion object {
        const val ACTION = "com.uni404.speechkit.CANCEL_SHARE_JOBS"
    }
}
