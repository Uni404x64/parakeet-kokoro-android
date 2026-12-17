package com.uni404.speechkit

import android.app.Application
import com.uni404.speechkit.audio.Exporter
import com.uni404.speechkit.engine.YouTube
import kotlin.concurrent.thread

class SpeechKitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Unpacks yt-dlp's bundled runtime in the background so the YouTube tab is ready.
        thread(name = "ytdl-init", isDaemon = true) {
            runCatching { YouTube.init(this) }
            runCatching { Exporter.init(this) }
        }
    }
}
