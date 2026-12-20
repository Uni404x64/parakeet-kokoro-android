package com.uni404.speechkit

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CrashLogTest {
    private val report89 = "SpeechKit 404 build 89 (abc1234) crashed 2026-12-19 20:00:00 -0800\nPhone: x\nThread: main\n\ntrace"

    @Test fun parsesBuildNumber() {
        assertEquals(89, CrashLog.crashBuild(report89))
        assertNull(CrashLog.crashBuild("java.lang.RuntimeException: boom"))
    }

    @Test fun olderBuildIsStale() {
        assertTrue(CrashLog.isStale(report89, 91))
        assertFalse(CrashLog.isStale(report89, 89))
        assertTrue(CrashLog.isStale("no header", 91))
        assertFalse(CrashLog.isStale(report89, 0))
    }

    @Test fun updateDropsOldCrashAndErrors() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        File(ctx.filesDir, "last-crash.txt").writeText(report89)
        File(ctx.filesDir, "errors.txt").writeText("12-19 20:00:00 Mic: boom\n")
        CrashLog.dropOldBuildLogs(ctx, 91)
        assertNull(CrashLog.read(ctx))
        assertTrue(CrashLog.recentErrors(ctx).isEmpty())
        // Same build again: this build's own crash stays.
        File(ctx.filesDir, "last-crash.txt").writeText(report89.replace("build 89", "build 91"))
        File(ctx.filesDir, "errors.txt").writeText("12-20 01:00:00 Mic: boom\n")
        CrashLog.dropOldBuildLogs(ctx, 91)
        assertEquals(91, CrashLog.crashBuild(CrashLog.read(ctx)!!))
        assertEquals(1, CrashLog.recentErrors(ctx).size)
    }
}
