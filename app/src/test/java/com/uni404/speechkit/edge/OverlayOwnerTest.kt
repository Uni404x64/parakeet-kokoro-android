package com.uni404.speechkit.edge

import android.app.Application
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.findViewTreeViewModelStoreOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Build 89 crashed on the first swipe: the drawer's root view (the frame WindowManager gets)
 * had no lifecycle owner, only the ComposeView inside it did. Every overlay root must carry
 * all three owners before it's added.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OverlayOwnerTest {
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()

    private fun assertOwned(root: View, owner: OverlayOwner) {
        assertTrue(OverlayWindows.ready(root))
        assertEquals(owner, root.findViewTreeLifecycleOwner())
        assertNotNull(root.findViewTreeSavedStateRegistryOwner())
        assertNotNull(root.findViewTreeViewModelStoreOwner())
    }

    @Test fun drawerRootCarriesAllThreeOwners() {
        val owner = OverlayOwner().also { it.start() }
        val root = OverlayWindows.drawer(ctx, owner, onClose = {}) {}
        assertOwned(root, owner)
        // ...and so does the ComposeView inside it.
        assertOwned(root.getChildAt(0), owner)
    }

    @Test fun pillRootCarriesAllThreeOwners() {
        val owner = OverlayOwner().also { it.start() }
        assertOwned(OverlayWindows.pill(ctx, owner) {}, owner)
    }

    @Test fun aBareViewIsNotReady() {
        assertFalse(OverlayWindows.ready(android.widget.FrameLayout(ctx)))
    }

    @Test fun lifecycleRunsCreateToResumeOnceAndNeverComesBack() {
        val owner = OverlayOwner()
        assertEquals(Lifecycle.State.INITIALIZED, owner.lifecycle.currentState)
        owner.start()
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)
        owner.start() // a second start is ignored
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)
        owner.stop()
        assertEquals(Lifecycle.State.DESTROYED, owner.lifecycle.currentState)
        owner.start() // a destroyed owner is never resurrected
        owner.stop()
        assertEquals(Lifecycle.State.DESTROYED, owner.lifecycle.currentState)
    }
}
