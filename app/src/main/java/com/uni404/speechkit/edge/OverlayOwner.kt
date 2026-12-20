package com.uni404.speechkit.edge

import android.annotation.SuppressLint
import android.content.Context
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * What Compose needs to run in a window that no activity owns (the Edge Drawer's overlays).
 * One per service connection: started when the service connects, destroyed when it goes, never
 * restarted once destroyed (the service makes a new one on the next connection).
 */
class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    fun start() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) return
        saved.performAttach()
        saved.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        if (registry.currentState == Lifecycle.State.DESTROYED || registry.currentState == Lifecycle.State.INITIALIZED) return
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }

    /**
     * Puts all three owners on [root], the view handed to WindowManager. Compose looks them up
     * from the window's root view, not from the ComposeView: build 89 set them only on the
     * ComposeView inside the drawer's frame and crashed on the first swipe.
     */
    fun host(root: View) {
        root.setViewTreeLifecycleOwner(this)
        root.setViewTreeSavedStateRegistryOwner(this)
        root.setViewTreeViewModelStoreOwner(this)
    }
}

/** The views handed to WindowManager for the Edge Drawer's Compose windows. */
object OverlayWindows {
    /** True when [root] carries all three owners, so attaching it can't crash. */
    fun ready(root: View): Boolean =
        root.findViewTreeLifecycleOwner() != null &&
            root.findViewTreeSavedStateRegistryOwner() != null &&
            root.findViewTreeViewModelStoreOwner() != null

    private fun compose(ctx: Context, owner: OverlayOwner, content: @Composable () -> Unit) =
        ComposeView(ctx).apply {
            owner.host(this)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent(content)
        }

    /**
     * The drawer: a frame that closes on Back, a tap outside, or a swipe back toward its edge
     * ([right] = anchored on the right), around the Compose content.
     */
    fun drawer(ctx: Context, owner: OverlayOwner, onClose: () -> Unit, right: Boolean = true, content: @Composable () -> Unit): OverlayFrame =
        OverlayFrame(ctx, onClose, right).also { f ->
            owner.host(f)
            f.addView(compose(ctx, owner, content))
        }
}

/** Swipe-to-close rule for the Edge Drawer, free of Android state so it can be tested. */
object EdgeSwipe {
    /** A drag of [dx], [dy] px closes the drawer: clearly sideways, toward its edge, past [minPx]. */
    fun closes(dx: Float, dy: Float, right: Boolean, minPx: Float): Boolean {
        val toward = if (right) dx else -dx
        return toward > minPx && toward > kotlin.math.abs(dy) * 1.5f
    }
}

/** A root that closes the drawer on Back, on a tap outside it, and on a swipe back toward its edge. */
class OverlayFrame(ctx: Context, private val onClose: () -> Unit, private val right: Boolean = true) : FrameLayout(ctx) {
    private val minSwipe = 64 * ctx.resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var closing = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { onClose(); return true }
        return super.dispatchKeyEvent(event)
    }

    // Caught before the content sees it: an outside tap carries no position, so it could land on the cards.
    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) { onClose(); return true }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; tracking = true; closing = false }
            MotionEvent.ACTION_POINTER_DOWN -> tracking = false // pinch or two fingers: not a swipe
            MotionEvent.ACTION_MOVE -> if (tracking && !closing &&
                EdgeSwipe.closes(event.rawX - downX, event.rawY - downY, right, minSwipe)
            ) {
                closing = true
                // Let the content know its touch ended, then close.
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
                onClose()
                return true
            }
        }
        if (closing) return true
        return super.dispatchTouchEvent(event)
    }
}
