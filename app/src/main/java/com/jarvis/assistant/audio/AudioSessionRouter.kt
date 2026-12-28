package com.jarvis.assistant.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants

/**
 * Routes audio cleanly:
 * - STUDIO_HD (default): MODE_NORMAL + USAGE_MEDIA for crystal-clear full-band 24kHz Gemini voice
 *   without Bluetooth HFP phone-call downgrade or tinny OEM voice-call DSP filtering.
 * - CALL_AEC: legacy MODE_IN_COMMUNICATION + speakerphone hardware AEC mode.
 */
class AudioSessionRouter(context: Context) {

    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var focusRequest: AudioFocusRequest? = null
    private var previousMode: Int = AudioManager.MODE_NORMAL
    private var acquired = false
    private var currentMode: String = JarvisConstants.AUDIO_MODE_STUDIO_HD

    fun acquire(audioMode: String = JarvisConstants.AUDIO_MODE_STUDIO_HD) {
        if (acquired) return
        acquired = true
        currentMode = audioMode
        previousMode = audioManager.mode

        val isStudioHd = audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD
        val attrs = AudioAttributes.Builder()
            .setUsage(
                if (isStudioHd) AudioAttributes.USAGE_MEDIA
                else AudioAttributes.USAGE_VOICE_COMMUNICATION
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val request = AudioFocusRequest.Builder(
            if (isStudioHd) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
        )
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        focusRequest = request
        audioManager.requestAudioFocus(request)

        if (isStudioHd) {
            // Keep MODE_NORMAL so Bluetooth stays on high-quality A2DP and speaker uses full-range DSP.
            audioManager.mode = AudioManager.MODE_NORMAL
            DebugLogger.i("AUDIO", "Session acquired: STUDIO_HD (MODE_NORMAL / USAGE_MEDIA)")
        } else {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            routeSpeakerIfNoHeadset()
            DebugLogger.i("AUDIO", "Session acquired: CALL_AEC (MODE_IN_COMMUNICATION)")
        }
    }

    fun hasExternalOutputHeadset(): Boolean {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                else -> false
            }
        }
    }

    private fun routeSpeakerIfNoHeadset() {
        val hasExternalHeadset = hasExternalOutputHeadset()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (hasExternalHeadset) {
                audioManager.clearCommunicationDevice()
            } else {
                val speaker = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (speaker != null) {
                    audioManager.setCommunicationDevice(speaker)
                }
            }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = !hasExternalHeadset
        }
    }

    fun release() {
        if (!acquired) return
        acquired = false

        if (currentMode == JarvisConstants.AUDIO_MODE_CALL_AEC) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { audioManager.clearCommunicationDevice() }
            } else {
                @Suppress("DEPRECATION")
                runCatching { audioManager.isSpeakerphoneOn = false }
            }
            runCatching { audioManager.mode = previousMode }
        }

        focusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        focusRequest = null
    }
}
