package com.uni404.speechkit.media

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.uni404.speechkit.MainActivity
import com.uni404.speechkit.Mode
import com.uni404.speechkit.R
import com.uni404.speechkit.SpeechForegroundService

/**
 * Clip's player as a media session, so it gets Android's own media notification (title,
 * play/pause, seek, Stop) in the shade and on the lock screen, and headset and Bluetooth
 * buttons work. The player stays in the app's view model; [ClipPlaybackService] only hosts
 * the session. Made when playback first starts, released on Stop, Unload and when the app closes.
 * Main thread only.
 */
object ClipMedia {
    private const val STOP_ACTION = "com.uni404.speechkit.CLIP_STOP"
    private val STOP = SessionCommand(STOP_ACTION, Bundle.EMPTY)

    @Volatile var session: MediaSession? = null
        private set
    private var controller: ListenableFuture<MediaController>? = null

    /** The notification's Stop. Set by the view model. */
    var onStop: (() -> Unit)? = null

    val attached: Boolean get() = session != null

    fun attach(ctx: Context, player: Player) {
        if (session?.player === player) return
        release()
        val app = ctx.applicationContext
        val open = PendingIntent.getActivity(
            app, 404,
            Intent(app, MainActivity::class.java).setAction(SpeechForegroundService.ACTION_OPEN)
                .putExtra(SpeechForegroundService.EXTRA_MODE, Mode.CLIP.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        @Suppress("DEPRECATION") // CommandButton.Builder() + setIconResId: the icon-constant builder has no Stop icon in every version
        val stop = CommandButton.Builder()
            .setDisplayName("Stop")
            .setIconResId(R.drawable.ic_media_stop)
            .setSessionCommand(STOP)
            .build()
        val s = MediaSession.Builder(app, player)
            .setId("clip")
            .setSessionActivity(open)
            .setCallback(Callback)
            .build()
        @Suppress("DEPRECATION")
        s.setCustomLayout(listOf(stop))
        session = s
        // Connecting a controller to the service starts it and puts the session's notification up.
        controller = MediaController.Builder(app, SessionToken(app, ComponentName(app, ClipPlaybackService::class.java))).buildAsync()
    }

    fun release() {
        controller?.let { MediaController.releaseFuture(it) }
        controller = null
        session?.release()
        session = null
    }

    private object Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(STOP).build())
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == STOP_ACTION) {
                onStop?.invoke() ?: run { session.player.pause(); release() }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }
    }
}
