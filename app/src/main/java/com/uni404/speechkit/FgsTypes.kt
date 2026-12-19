package com.uni404.speechkit

import android.content.pm.ServiceInfo

/**
 * Which foreground service type to hand Android, as a pure function so it can be unit tested.
 *
 * Build 78's "Couldn't start" (InvalidForegroundServiceTypeException: type none) came from here:
 * share jobs asked for mediaProcessing on Android 15+, and androidx's ServiceCompat.startForeground
 * ANDs the type with an allow-list that doesn't include mediaProcessing, so Android got 0.
 * Rules now:
 *  - share jobs and downloads are always dataSync;
 *  - only types in [COMPAT_ALLOWED] are ever returned, so no wrapper can strip them;
 *  - on Android 10+ the answer is never 0 (Android 14+ rejects 0 for a targetSdk 34+ app).
 */
object FgsTypes {
    const val NONE = 0
    const val DATA_SYNC = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
    const val MEDIA_PLAYBACK = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
    const val MICROPHONE = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

    /** The types that androidx ServiceCompat passes through unchanged (its Q and U allow-lists share these). */
    const val COMPAT_ALLOWED = DATA_SYNC or MEDIA_PLAYBACK or MICROPHONE

    /** Before Android 10 there are no types: the two-argument startForeground() is used. */
    fun forWork(sdk: Int, mic: Boolean, play: Boolean, jobs: Int, download: Boolean): Int {
        if (sdk < 29) return NONE
        var t = NONE
        // The microphone type exists from Android 11; on 10 the mic needs no type.
        if (mic && sdk >= 30) t = t or MICROPHONE
        if (play) t = t or MEDIA_PLAYBACK
        // dataSync is never mixed in with recording or playback (its time limit would apply to them).
        if (t == NONE && (jobs > 0 || download)) t = DATA_SYNC
        return nonZero(sdk, t)
    }

    fun forWork(sdk: Int, w: SessionWork.Work): Int = forWork(sdk, w.mic, w.play, w.jobs, w.download)

    /** The last guard before startForeground(): only allowed types, and never 0 on Android 10+. */
    fun nonZero(sdk: Int, t: Int): Int {
        if (sdk < 29) return NONE
        val kept = t and COMPAT_ALLOWED
        return if (kept == NONE) DATA_SYNC else kept
    }
}
