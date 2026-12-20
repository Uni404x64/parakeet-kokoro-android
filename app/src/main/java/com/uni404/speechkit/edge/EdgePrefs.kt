package com.uni404.speechkit.edge

import android.content.Context
import android.content.SharedPreferences

/** The Edge Drawer's own settings (Settings → Share → Edge Drawer), kept in their own file. */
class EdgePrefs(ctx: Context) {
    val sp: SharedPreferences = ctx.applicationContext.getSharedPreferences("edge", Context.MODE_PRIVATE)

    /** true = right edge (the default), false = left. */
    var right: Boolean
        get() = sp.getBoolean("right", true)
        set(v) = sp.edit().putBoolean("right", v).apply()

    /** 0 small, 1 medium (default), 2 large. */
    var size: Int
        get() = sp.getInt("size", 1)
        set(v) = sp.edit().putInt("size", v.coerceIn(0, 2)).apply()

    /** How visible the tab is while nothing is focused: 0 faint, 1 normal (default), 2 strong. */
    var opacity: Int
        get() = sp.getInt("opacity", 1)
        set(v) = sp.edit().putInt("opacity", v.coerceIn(0, 2)).apply()

    /** Where the tab sits, as a fraction of the screen height (dragged up and down). */
    var y: Float
        get() = sp.getFloat("y", 0.42f)
        set(v) = sp.edit().putFloat("y", v.coerceIn(0.05f, 0.9f)).apply()

    var talkMode: Int
        get() = sp.getInt("talk_mode", MODE_TAP)
        set(v) = sp.edit().putInt("talk_mode", v.coerceIn(0, 2)).apply()

    /** The Edge Tab's own size; the window around it is a little bigger for the glow. */
    val heightDp: Int get() = when (size) { 0 -> 48; 2 -> 76; else -> 60 }
    val widthDp: Int get() = when (size) { 0 -> 20; 2 -> 30; else -> 24 }
    val idleAlpha: Float get() = when (opacity) { 0 -> 0.2f; 2 -> 0.65f; else -> 0.4f }

    companion object {
        /** Tap to start, tap to stop; the text goes in (or is copied) when you stop. Pauses never end it. */
        const val MODE_TAP = 0
        /** Talk while holding the tab; text goes in when you let go. */
        const val MODE_HOLD = 1
        /** Tap to start, tap to stop; text goes in at each pause. */
        const val MODE_CONTINUOUS = 2
    }
}
