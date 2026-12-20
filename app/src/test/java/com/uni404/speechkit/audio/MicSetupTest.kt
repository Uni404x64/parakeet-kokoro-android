package com.uni404.speechkit.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MicSetupTest {
    @Test fun leAudioComesBeforeAClassicHeadset() {
        val types = listOf(AudioDeviceInfo.TYPE_BUILTIN_MIC, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
        val best = types.filter { MicSetup.isBluetooth(it) }.minByOrNull { MicSetup.btRank(it) }
        assertEquals(AudioDeviceInfo.TYPE_BLE_HEADSET, best)
    }

    @Test fun onlyHeadsetMicsCountAsBluetooth() {
        assertTrue(MicSetup.isBluetooth(AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertTrue(MicSetup.isBluetooth(AudioDeviceInfo.TYPE_BLE_HEADSET))
        // A2DP is playback only: it has no mic.
        assertFalse(MicSetup.isBluetooth(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertFalse(MicSetup.isBluetooth(AudioDeviceInfo.TYPE_BUILTIN_MIC))
    }
}
