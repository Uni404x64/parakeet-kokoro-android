package com.uni404.speechkit.edge

import android.content.ClipDescription

/** Clipboard rules for the paste fallback. */
object EdgeClip {
    /** ClipDescription.EXTRA_IS_SENSITIVE (Android 13+), spelled out so it compiles on any SDK level. */
    const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    /** True when the app that copied it marked it sensitive, such as a password manager. */
    fun isSensitive(d: ClipDescription?): Boolean =
        runCatching { d?.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true }.getOrDefault(false)
}
