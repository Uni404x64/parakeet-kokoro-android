package com.uni404.speechkit

import android.app.Application

class SpeechKitApp : Application() {
    // yt-dlp and ffmpeg are unpacked the first time they're needed (YouTube tab or
    // saving MP3/M4A), not at startup, so the app opens fast and people who never
    // use YouTube never pay for it.
}
