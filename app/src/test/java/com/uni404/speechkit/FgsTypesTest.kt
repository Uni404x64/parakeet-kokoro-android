package com.uni404.speechkit

import android.content.pm.ServiceInfo
import com.uni404.speechkit.jobs.JobRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FgsTypesTest {
    // androidx ServiceCompat's Android 14+ allow-list (core 1.15 and main). Anything outside it becomes 0.
    private val compatAllowedSinceU = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING or ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED or
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE

    @Test fun enqueueBeforeWorkerStartsIsDataSyncAndNonZero() {
        // What JobRunner publishes the moment a share lands, before its worker picks the item up.
        SessionWork.updateJobs(1, "Starting…", -1, true)
        val w = SessionWork.state.value
        for (sdk in 29..36) {
            val t = FgsTypes.forWork(sdk, w)
            assertNotEquals("sdk $sdk", 0, t)
            assertTrue("sdk $sdk", t and ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC != 0)
            assertEquals("sdk $sdk: survives ServiceCompat's mask", t, t and compatAllowedSinceU)
        }
        SessionWork.updateJobs(0, null, -1, false)
    }

    @Test fun processingJobsAreDataSyncNotMediaProcessing() {
        for (sdk in 29..36) {
            val t = FgsTypes.forWork(sdk, mic = false, play = false, jobs = 3, download = false)
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, t)
            assertEquals(0, t and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        }
    }

    @Test fun neverZeroOnAndroid10PlusForAnyMix() {
        for (sdk in 29..36) for (bits in 0 until 16) {
            val t = FgsTypes.forWork(sdk, bits and 1 != 0, bits and 2 != 0, bits shr 2 and 1, bits and 8 != 0)
            assertNotEquals("sdk $sdk bits $bits", 0, t)
            assertEquals("sdk $sdk bits $bits", t, t and compatAllowedSinceU)
        }
        // The last guard catches a stray 0 or a stripped type from anywhere.
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, FgsTypes.nonZero(35, 0))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, FgsTypes.nonZero(35, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING))
        assertEquals(0, FgsTypes.nonZero(28, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
    }

    @Test fun recordingAndPlaybackKeepTheirOwnTypes() {
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, FgsTypes.forWork(35, true, false, 1, false))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, FgsTypes.forWork(35, false, true, 0, true))
        // Android 10 has no microphone type: a valid non-zero type instead of 0.
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, FgsTypes.forWork(29, true, false, 0, false))
        assertEquals(0, FgsTypes.forWork(28, false, false, 1, false))
    }

    @Test fun startFailureCopyOnlyBlamesBackgroundRulesWhenThatsTheCause() {
        val bug = JobRunner.startFailureMessage("InvalidForegroundServiceTypeException: Starting FGS with type none")
        assertFalse(bug.contains("Open the app once"))
        assertTrue(bug.contains("bug in the app"))
        val bg = JobRunner.startFailureMessage("ForegroundServiceStartNotAllowedException: startForegroundService() not allowed")
        assertTrue(bg.contains("Open the app once"))
        assertFalse(JobRunner.startFailureMessage(null).contains("Open the app once"))
    }
}
