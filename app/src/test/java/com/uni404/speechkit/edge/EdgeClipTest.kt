package com.uni404.speechkit.edge

import android.app.Application
import android.content.ClipDescription
import android.os.PersistableBundle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class EdgeClipTest {
    private fun desc(sensitive: Boolean?) = ClipDescription("x", arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)).apply {
        if (sensitive != null) extras = PersistableBundle().apply { putBoolean(EdgeClip.EXTRA_IS_SENSITIVE, sensitive) }
    }

    @Test fun aClipMarkedSensitiveIsNeverPutBack() {
        assertTrue(EdgeClip.isSensitive(desc(true)))
        assertFalse(EdgeClip.isSensitive(desc(false)))
        assertFalse(EdgeClip.isSensitive(desc(null)))
        assertFalse(EdgeClip.isSensitive(null))
    }
}
