package com.jarvis.assistant.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import android.os.SystemClock
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono 16-bit PCM audio in 20 ms chunks (640 bytes) with:
 * - Smart local VAD + 300 ms pre-roll ring buffer (cuts API quota burn during silence!)
 * - Anti-echo suppression when speaker is playing in Studio HD mode without headphones.
 */
class MicRecorder {

    private val running = AtomicBoolean(false)
    private var recordThread: Thread? = null
    private var audioRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    @SuppressLint("MissingPermission")
    fun start(
        audioMode: String,
        smartVadEnabled: Boolean,
        isEchoGateActive: () -> Boolean,
        onChunk: (pcmBytes: ByteArray) -> Unit,
        onLevel: (Float) -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (running.get()) return true

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            onError("mic unavailable")
            return false
        }
        val bufferSize = maxOf(minBuf, CHUNK_BYTES * 6)

        val preferredSource = if (audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD) {
            MediaRecorder.AudioSource.VOICE_RECOGNITION
        } else {
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        }

        val record = openAndStartRecord(preferredSource, bufferSize)
            ?: openAndStartRecord(MediaRecorder.AudioSource.MIC, bufferSize)

        if (record == null) {
            onError("mic failed")
            return false
        }

        audioRecord = record
        enableAudioEffects(record.audioSessionId, enableAec = audioMode == JarvisConstants.AUDIO_MODE_CALL_AEC || AcousticEchoCanceler.isAvailable())
        running.set(true)

        val startedAtMs = SystemClock.elapsedRealtime()
        val preRoll = ArrayDeque<ByteArray>(PRE_ROLL_CHUNKS)
        var noiseFloor = 0.015f
        var speechHangUntilMs = 0L

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val buffer = ByteArray(CHUNK_BYTES)
            while (running.get()) {
                val read = readFullChunk(record, buffer)
                if (read <= 0) {
                    if (running.get()) Thread.sleep(5)
                    continue
                }

                val now = SystemClock.elapsedRealtime()
                val rawLevel = computeRmsLevel(buffer, read)
                val echoBlocked = isEchoGateActive()
                onLevel(if (echoBlocked) rawLevel * 0.1f else rawLevel)

                // Mute sending for the first 200 ms so the connect chime does not trigger self-speech.
                if (now - startedAtMs < MUTE_INITIAL_MS) continue

                if (echoBlocked) {
                    preRoll.clear()
                    DebugLogger.addAudioSavedMs(CHUNK_MS)
                    continue
                }

                val chunk = if (read == buffer.size) buffer.copyOf() else buffer.copyOf(read)

                if (!smartVadEnabled) {
                    onChunk(chunk)
                    DebugLogger.addAudioSentMs(CHUNK_MS)
                    continue
                }

                // Adaptive noise floor (updates slowly while quiet)
                val threshold = (noiseFloor * 2.6f).coerceIn(MIN_VAD_THRESHOLD, MAX_VAD_THRESHOLD)
                val isVoice = rawLevel >= threshold

                if (isVoice) {
                    speechHangUntilMs = now + HANG_TIME_MS
                    // Flush pre-roll so the opening syllable is never clipped
                    while (preRoll.isNotEmpty()) {
                        val pre = preRoll.removeFirst()
                        onChunk(pre)
                        DebugLogger.addAudioSentMs(CHUNK_MS)
                    }
                    onChunk(chunk)
                    DebugLogger.addAudioSentMs(CHUNK_MS)
                } else if (now <= speechHangUntilMs) {
                    onChunk(chunk)
                    DebugLogger.addAudioSentMs(CHUNK_MS)
                } else {
                    noiseFloor = noiseFloor * 0.96f + rawLevel * 0.04f
                    if (preRoll.size >= PRE_ROLL_CHUNKS) preRoll.removeFirst()
                    preRoll.addLast(chunk)
                    DebugLogger.addAudioSavedMs(CHUNK_MS)
                }
            }
            onLevel(0f)
        }, "JarvisMicRecorder")
        recordThread = thread
        thread.start()
        return true
    }

    fun stop() {
        running.set(false)
        runCatching { audioRecord?.stop() }
        runCatching { recordThread?.join(500) }
        recordThread = null
        runCatching { aec?.release() }; aec = null
        runCatching { ns?.release() }; ns = null
        runCatching { agc?.release() }; agc = null
        runCatching { audioRecord?.release() }; audioRecord = null
    }

    @SuppressLint("MissingPermission")
    private fun openAndStartRecord(source: Int, bufferSize: Int): AudioRecord? {
        val candidate = runCatching {
            AudioRecord(
                source,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )
        }.getOrNull() ?: return null

        if (candidate.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { candidate.release() }
            return null
        }

        val started = runCatching {
            candidate.startRecording()
            candidate.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)

        if (!started) {
            runCatching { candidate.stop() }
            runCatching { candidate.release() }
            return null
        }
        return candidate
    }

    private fun enableAudioEffects(sessionId: Int, enableAec: Boolean) {
        if (enableAec && AcousticEchoCanceler.isAvailable()) {
            runCatching { aec = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }
        }
        if (NoiseSuppressor.isAvailable()) {
            runCatching { ns = NoiseSuppressor.create(sessionId)?.apply { enabled = true } }
        }
        if (AutomaticGainControl.isAvailable()) {
            runCatching { agc = AutomaticGainControl.create(sessionId)?.apply { enabled = true } }
        }
    }

    private fun readFullChunk(record: AudioRecord, buffer: ByteArray): Int {
        var offset = 0
        while (offset < buffer.size && running.get()) {
            val n = record.read(buffer, offset, buffer.size - offset)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    private fun computeRmsLevel(pcm: ByteArray, length: Int): Float {
        val samples = length / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < length) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 4.2f).coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_BYTES = 640 // 20 ms @ 16 kHz mono 16-bit
        private const val CHUNK_MS = 20L
        private const val MUTE_INITIAL_MS = 200L
        private const val PRE_ROLL_CHUNKS = 15 // 300 ms pre-roll
        private const val HANG_TIME_MS = 850L
        private const val MIN_VAD_THRESHOLD = 0.048f
        private const val MAX_VAD_THRESHOLD = 0.19f
    }
}
