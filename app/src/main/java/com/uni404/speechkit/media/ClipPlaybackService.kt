package com.uni404.speechkit.media

import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.uni404.speechkit.R

/**
 * Hosts Clip's media session ([ClipMedia]) so Media3 shows the media notification and keeps
 * playback in the foreground while it plays. It owns no player of its own.
 */
class ClipPlaybackService : MediaSessionService() {
    @UnstableApi
    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider.Builder(this).build().also { it.setSmallIcon(R.drawable.ic_stat_session) })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = ClipMedia.session
}
