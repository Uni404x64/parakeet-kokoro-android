package com.uni404.speechkit.audio

import android.Manifest
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import androidx.annotation.RequiresPermission
import com.uni404.speechkit.data.Prefs

/**
 * Opens the mic for dictation the way Settings → Engine says: which mic (Auto, phone mic only,
 * Bluetooth headset) and what happens to music and videos meanwhile (lower, pause, leave).
 * Used by Text's Start talking and by the Edge Drawer.
 */
object MicSetup {
    const val RATE = 16000
    const val SOURCE_AUTO = 0
    const val SOURCE_PHONE = 1
    const val SOURCE_BLUETOOTH = 2
    const val MEDIA_DUCK = 0
    const val MEDIA_PAUSE = 1
    const val MEDIA_LEAVE = 2

    /** An open mic and what to undo when it closes. [note] says if the chosen mic wasn't there. */
    class Mic(val record: AudioRecord, val note: String?, private val undo: () -> Unit) {
        fun close() {
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { undo() }
        }
    }

    /** Opens (but doesn't start) the mic. Throws if Android won't give it. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun open(ctx: Context): Mic {
        val prefs = Prefs(ctx)
        val am = ctx.getSystemService(AudioManager::class.java)
        val undos = ArrayList<() -> Unit>()
        var note: String? = null
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, maxOf(min, RATE * 4 * 2),
        )
        check(rec.state == AudioRecord.STATE_INITIALIZED) { "the mic couldn't be opened. Another app may be using it." }
        val inputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_INPUTS).toList() }.getOrDefault(emptyList())
        when (prefs.micSource) {
            SOURCE_PHONE -> inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { rec.preferredDevice = it }
                ?: run { note = "Phone mic not found; using Android's choice." }
            SOURCE_BLUETOOTH -> {
                val bt = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                if (bt == null) {
                    note = "No Bluetooth headset mic connected; using the phone mic."
                } else {
                    // A headset mic only carries sound while its call-style link is up.
                    if (Build.VERSION.SDK_INT >= 31) {
                        val dev = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                        if (dev != null && am.setCommunicationDevice(dev)) undos += { am.clearCommunicationDevice() }
                    } else {
                        @Suppress("DEPRECATION")
                        run { am.startBluetoothSco(); am.isBluetoothScoOn = true }
                        @Suppress("DEPRECATION")
                        undos += { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
                    }
                    rec.preferredDevice = bt
                }
            }
        }
        holdMedia(am, prefs.mediaWhileDictating)?.let { undos += it }
        return Mic(rec, note) { undos.asReversed().forEach { runCatching { it() } } }
    }

    /** Asks music and video apps to lower or pause; returns how to let them go again. */
    private fun holdMedia(am: AudioManager, mode: Int): (() -> Unit)? {
        if (mode == MEDIA_LEAVE) return null
        val req = AudioFocusRequest.Builder(
            if (mode == MEDIA_PAUSE) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        ).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
        ).setOnAudioFocusChangeListener { }.build()
        return if (runCatching { am.requestAudioFocus(req) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            ({ am.abandonAudioFocusRequest(req) }) else null
    }
}
