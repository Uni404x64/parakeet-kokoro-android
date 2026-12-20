package com.uni404.speechkit.edge

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * A brief line next to the Edge Tab ("Copied: hey can you grab…", or why it couldn't listen).
 * It can't be touched, so it never gets in the way, and it fades out by itself. Plain views
 * with fixed colours: light text on the dark card, whatever the phone's theme.
 */
class EdgeFlash(private val ctx: Context, private val wm: WindowManager) {
    private val main = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private val hide = Runnable { dismiss() }

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** Shows [text] beside the tab at [y] (px from the top) on the [right] or left edge, [x] px in from it. */
    fun show(text: String, error: Boolean, right: Boolean, x: Int, y: Int) {
        main.removeCallbacks(hide)
        val v = view ?: TextView(ctx).also { tv ->
            tv.setTextColor(0xFFF1F5F9.toInt())
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            tv.maxWidth = dp(260)
            tv.maxLines = 3
            tv.ellipsize = TextUtils.TruncateAt.END
            tv.setPadding(dp(12), dp(8), dp(12), dp(8))
            tv.alpha = 0f
        }
        v.text = text
        v.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0xF01A1F26.toInt())
            setStroke(dp(1), if (error) EdgeTab.AMBER else EdgeTab.CYAN)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = (if (right) Gravity.END else Gravity.START) or Gravity.TOP
            this.x = x
            this.y = y
        }
        if (view == null) {
            wm.addView(v, lp)
            view = v
        } else runCatching { wm.updateViewLayout(v, lp) }
        v.animate().cancel()
        v.animate().alpha(1f).setDuration(120).start()
        main.postDelayed(hide, if (error) 5000L else 2200L)
    }

    fun dismiss() {
        main.removeCallbacks(hide)
        val v = view ?: return
        view = null
        v.animate().cancel()
        v.animate().alpha(0f).setDuration(180).withEndAction { runCatching { wm.removeView(v) } }.start()
    }

    /** Removes it at once (the service is stopping). */
    fun remove() {
        main.removeCallbacks(hide)
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }
}
