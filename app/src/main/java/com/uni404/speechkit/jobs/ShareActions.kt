package com.uni404.speechkit.jobs

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * The optional share-sheet and text-selection entries. Each is an <activity-alias> of
 * ShareRouterActivity, disabled in the manifest, switched on from Settings → Share.
 * The alias names are permanent: renaming one would reset everyone's switch.
 */
object ShareActions {
    enum class Action(val alias: String, val title: String, val description: String) {
        TRANSCRIBE("com.uni404.speechkit.share.Transcribe", "Transcribe",
            "Share a YouTube link or an audio/video file: the transcript is made in the background and lands in History, with Copy on the notification."),
        SAVE_MP3("com.uni404.speechkit.share.SaveMp3", "Save as MP3",
            "Share a YouTube link or an audio/video file: an MP3 is saved to Music/SpeechKit404 in the background."),
        SAVE_VIDEO("com.uni404.speechkit.share.SaveVideo", "Save video",
            "Share a YouTube link: the video (up to 1080p) is saved to Movies/SpeechKit404 in the background."),
        OPEN_IN_CLIP("com.uni404.speechkit.share.OpenInClip", "Open in Clip",
            "Share a YouTube link or a file: it opens straight in Clip, ready to cut."),
        READ_ALOUD("com.uni404.speechkit.share.ReadAloud", "Read aloud",
            "Share text: Speak opens and starts reading it."),
        READ_SELECTION("com.uni404.speechkit.share.ReadSelection", "Read aloud (selected text)",
            "Adds \"Read aloud\" to the menu when you select text in other apps."),
        ;

        /** Runs without opening the app, so it needs the notification to show progress and results. */
        val background get() = this == TRANSCRIBE || this == SAVE_MP3 || this == SAVE_VIDEO
    }

    fun byAlias(name: String?): Action? = Action.entries.firstOrNull { it.alias == name }

    fun isOn(ctx: Context, a: Action): Boolean = runCatching {
        ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx.packageName, a.alias)) ==
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    }.getOrDefault(false)

    /** DONT_KILL_APP, or Android would close the app the moment the switch flips. */
    fun set(ctx: Context, a: Action, on: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            ComponentName(ctx.packageName, a.alias),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
    }
}
