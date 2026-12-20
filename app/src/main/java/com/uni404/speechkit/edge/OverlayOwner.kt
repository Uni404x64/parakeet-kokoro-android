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

    /** A plain Compose window (the pill): the ComposeView is the root. */
    fun pill(ctx: Context, owner: OverlayOwner, content: @Composable () -> Unit): View = compose(ctx, owner, content)

    /** The drawer: a frame that closes on Back or a tap outside, around the Compose content. */
    fun drawer(ctx: Context, owner: OverlayOwner, onClose: () -> Unit, content: @Composable () -> Unit): OverlayFrame =
        OverlayFrame(ctx, onClose).also { f ->
            owner.host(f)
            f.addView(compose(ctx, owner, content))
        }
}

/** A root that closes the drawer on Back and on a tap outside it. */
class OverlayFrame(ctx: Context, private val onClose: () -> Unit) : FrameLayout(ctx) {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { onClose(); return true }
        return super.dispatchKeyEvent(event)
    }

    // Caught before the content sees it: an outside tap carries no position, so it could land on the cards.
    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) { onClose(); return true }
        return super.dispatchTouchEvent(event)
    }
}
