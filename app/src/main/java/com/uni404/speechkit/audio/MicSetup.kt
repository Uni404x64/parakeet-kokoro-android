package com.uni404.speechkit.audio

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.uni404.speechkit.data.Prefs

/**
 * Opens the mic for dictation the way Settings → Engine says: which mic (Auto, phone mic only,
 * Bluetooth headset) and what happens to music and videos meanwhile (lower, pause, leave).
 * Used by Text's Start talking and by Edge Dictation.
 *
 * Bluetooth: LE Audio earbuds (Android 12+) are preferred over classic headsets. A headset mic
 * only carries sound once Android has switched its call-style link on, which can take a few
 * seconds. Until Android confirms that switch (its communication-device callback, or the SCO
 * broadcast before Android 12), the mic counts as [Mic.connecting], and silence then is not taken
 * as a dead mic: a quiet room is not a reason to give up. If Android hasn't confirmed it after
 * [BT_WAIT_MS], dictation moves to the phone mic and says so in [Mic.changeNote].
 */
object MicSetup {
    const val RATE = 16000
    const val SOURCE_AUTO = 0
    const val SOURCE_PHONE = 1
    const val SOURCE_BLUETOOTH = 2
    const val MEDIA_DUCK = 0
    const val MEDIA_PAUSE = 1
    const val MEDIA_LEAVE = 2

    /** How long to wait for Android to confirm a Bluetooth mic before using the phone mic. */
    const val BT_WAIT_MS = 4000L
    const val FELL_BACK = "The Bluetooth mic didn't connect, so it's using the phone mic."

    /** An open mic and what to undo when it closes. [note] says if the chosen mic wasn't there. */
    class Mic(val record: AudioRecord, val note: String?, private val undo: () -> Unit) {
        /** A Bluetooth mic was asked for and Android hasn't confirmed it's live yet. */
        @Volatile var connecting = false; internal set
        /** Set once if the mic changed after opening (Bluetooth fell back to the phone mic). Read with [takeChange]. */
        @Volatile private var change: String? = null
        /** Which mic is in use, for diagnostics: "Bluetooth (LE Audio)", "phone mic", … */
        @Volatile var route: String = "Android's choice"; internal set
        internal fun changed(note: String) { change = note }
        fun takeChange(): String? = change.also { change = null }

        fun close() {
            runCatching { record.stop() }
            runCatching { record.release() }
            runCatching { undo() }
        }
    }

    /** Bluetooth inputs, best first: LE Audio, then a classic headset. */
    internal fun btRank(type: Int): Int = when (type) {
        AudioDeviceInfo.TYPE_BLE_HEADSET -> 0
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 1
        else -> -1
    }

    fun isBluetooth(type: Int) = btRank(type) >= 0

    /** Opens (but doesn't start) the mic. Throws if Android won't give it. */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun open(ctx: Context): Mic {
        val prefs = Prefs(ctx)
        val am = ctx.getSystemService(AudioManager::class.java)
        val undos: MutableList<() -> Unit> = java.util.Collections.synchronizedList(ArrayList())
        var note: String? = null
        var mic: Mic? = null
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
                val bt = inputs.filter { isBluetooth(it.type) }.minByOrNull { btRank(it.type) }
                if (bt == null) {
                    note = "No Bluetooth headset mic connected; using the phone mic."
                } else {
                    mic = Mic(rec, null) { undos.toList().asReversed().forEach { runCatching { it() } } }
                    routeBluetooth(ctx, am, rec, bt, inputs, mic, undos)
                }
            }
        }
        holdMedia(am, prefs.mediaWhileDictating)?.let { undos += it }
        return mic ?: Mic(rec, note) { undos.toList().asReversed().forEach { runCatching { it() } } }.also { m ->
            if (prefs.micSource == SOURCE_PHONE && note == null) m.route = "phone mic"
        }
    }

    /**
     * Switches Android's call-style link to the headset [bt], points the recording at it, and
     * waits for Android to say the link is live. No word within [BT_WAIT_MS]: the phone mic.
     */
    private fun routeBluetooth(
        ctx: Context, am: AudioManager, rec: AudioRecord, bt: AudioDeviceInfo,
        inputs: List<AudioDeviceInfo>, mic: Mic, undos: MutableList<() -> Unit>,
    ) {
        val main = Handler(Looper.getMainLooper())
        // The headset link's own undo steps, run on close or when falling back to the phone mic.
        val link: MutableList<() -> Unit> = java.util.Collections.synchronizedList(ArrayList())
        val dropLink = { link.toList().asReversed().forEach { runCatching { it() } }; link.clear() }
        undos += { dropLink() }
        val kind = if (bt.type == AudioDeviceInfo.TYPE_BLE_HEADSET) "Bluetooth (LE Audio)" else "Bluetooth"
        mic.connecting = true
        mic.route = "$kind, connecting"
        rec.preferredDevice = bt
        var done = false
        val confirm = {
            if (!done) { done = true; mic.connecting = false; mic.route = kind }
        }
        val giveUp = Runnable {
            if (done) return@Runnable
            // Last look before giving up, in case the callback was missed.
            val routed = runCatching { rec.routedDevice?.type }.getOrNull()
            val comm = if (Build.VERSION.SDK_INT >= 31) runCatching { am.communicationDevice?.type }.getOrNull() else null
            if ((routed != null && isBluetooth(routed)) || (comm != null && isBluetooth(comm))) { confirm(); return@Runnable }
            done = true
            dropLink()
            inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }?.let { runCatching { rec.preferredDevice = it } }
            mic.connecting = false
            mic.route = "phone mic ($kind didn't connect)"
            mic.changed(FELL_BACK)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val want = am.availableCommunicationDevices.filter { isBluetooth(it.type) }
                .sortedBy { btRank(it.type) }
                .let { list -> list.firstOrNull { it.address == bt.address } ?: list.firstOrNull() }
            if (want == null) { main.post(giveUp); return }
            val listener = AudioManager.OnCommunicationDeviceChangedListener { d ->
                if (d != null && d.id == want.id) confirm()
            }
            am.addOnCommunicationDeviceChangedListener(ContextCompat.getMainExecutor(ctx), listener)
            link += { am.removeOnCommunicationDeviceChangedListener(listener) }
            if (am.setCommunicationDevice(want)) {
                link += { am.clearCommunicationDevice() }
                if (am.communicationDevice?.id == want.id) confirm()
            } else { main.post(giveUp); return }
        } else {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1) == AudioManager.SCO_AUDIO_STATE_CONNECTED) confirm()
                }
            }
            ContextCompat.registerReceiver(ctx, receiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED), ContextCompat.RECEIVER_NOT_EXPORTED)
            link += { runCatching { ctx.unregisterReceiver(receiver) } }
            @Suppress("DEPRECATION")
            run { am.startBluetoothSco(); am.isBluetoothScoOn = true }
            @Suppress("DEPRECATION")
            link += { am.isBluetoothScoOn = false; am.stopBluetoothSco() }
        }
        main.postDelayed(giveUp, BT_WAIT_MS)
        undos += { main.removeCallbacks(giveUp) } // runs before the link is dropped (undos run in reverse)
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
