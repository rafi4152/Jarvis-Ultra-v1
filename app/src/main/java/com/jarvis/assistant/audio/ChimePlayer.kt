package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.jarvis.assistant.data.JarvisConstants
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a gentle warm two-tone chime without triggering narrowband phone-call audio routing.
 */
object ChimePlayer {

    private const val SAMPLE_RATE = 24_000

    fun playConnectChime(audioMode: String = JarvisConstants.AUDIO_MODE_STUDIO_HD) {
        Thread({
            val firstTone = renderTone(freqHz = 523.25, durationMs = 65, gain = 0.12)
            val gap = ByteArray((SAMPLE_RATE * 0.025).toInt() * 2)
            val secondTone = renderTone(freqHz = 783.99, durationMs = 95, gain = 0.12)
            val pcm = firstTone + gap + secondTone

            val isStudioHd = audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD
            val attrs = AudioAttributes.Builder()
                .setUsage(
                    if (isStudioHd) AudioAttributes.USAGE_MEDIA
                    else AudioAttributes.USAGE_VOICE_COMMUNICATION
                )
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val format = AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull() ?: return@Thread

            runCatching {
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(220)
                track.stop()
                track.release()
            }
        }, "JarvisChime").start()
    }

    private fun renderTone(freqHz: Double, durationMs: Int, gain: Double): ByteArray {
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val out = ByteArray(sampleCount * 2)
        val fadeSamples = (sampleCount * 0.25).toInt().coerceAtLeast(1)

        for (i in 0 until sampleCount) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > sampleCount - fadeSamples -> (sampleCount - i).toDouble() / fadeSamples
                else -> 1.0
            }
            val value = sin(2.0 * PI * freqHz * i / SAMPLE_RATE) * gain * env
            val s = (value * 32767.0).toInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }
}
