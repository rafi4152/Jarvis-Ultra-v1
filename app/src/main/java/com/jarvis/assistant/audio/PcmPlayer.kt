package com.jarvis.assistant.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import com.jarvis.assistant.data.JarvisConstants
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * High-fidelity 24 kHz mono 16-bit PCM player.
 * Uses USAGE_MEDIA in STUDIO_HD mode so voices sound rich, warm, and natural like Gemini app
 * instead of compressed narrowband phone-call audio. Includes jitter prebuffer & pop-free flush.
 */
class PcmPlayer(
    private val onLevel: (Float) -> Unit,
    private val onPlaybackStateChanged: (Boolean) -> Unit
) {

    private data class AudioChunk(val generation: Int, val pcm: ByteArray)

    private val generation = AtomicInteger(0)
    private val queue = LinkedBlockingQueue<AudioChunk>()
    private val running = AtomicBoolean(false)
    private val activelyWriting = AtomicBoolean(false)
    private val lastAudioEndMs = AtomicLong(0L)
    private val bufferedBytes = AtomicInteger(0)
    private var prebuffering = true

    private var track: AudioTrack? = null
    private var playThread: Thread? = null

    fun start(audioMode: String = JarvisConstants.AUDIO_MODE_STUDIO_HD) {
        if (running.get()) return
        val isStudioHd = audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 4)

        val attrs = AudioAttributes.Builder()
            .setUsage(
                if (isStudioHd) AudioAttributes.USAGE_MEDIA
                else AudioAttributes.USAGE_VOICE_COMMUNICATION
            )
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setBufferSizeInBytes(if (isStudioHd) minBuf * 3 else minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(
                if (isStudioHd) AudioTrack.PERFORMANCE_MODE_NONE
                else AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
            )
            .build()

        audioTrack.play()
        track = audioTrack
        running.set(true)
        prebuffering = isStudioHd

        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            while (running.get()) {
                // Smooth 80ms jitter prebuffer in Studio HD to prevent crackling on mobile networks.
                if (prebuffering && isStudioHd) {
                    if (bufferedBytes.get() < PREBUFFER_BYTES) {
                        val waited = queue.peek()
                        if (waited == null) {
                            Thread.sleep(10)
                            continue
                        }
                        Thread.sleep(18)
                        if (bufferedBytes.get() < PREBUFFER_BYTES) {
                            prebuffering = false
                        }
                    } else {
                        prebuffering = false
                    }
                }

                val chunk = queue.poll(50, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (activelyWriting.getAndSet(false)) {
                        lastAudioEndMs.set(System.currentTimeMillis())
                        onLevel(0f)
                        onPlaybackStateChanged(false)
                        if (isStudioHd) prebuffering = true
                    }
                    continue
                }
                bufferedBytes.addAndGet(-chunk.pcm.size).let {
                    if (it < 0) bufferedBytes.set(0)
                }
                if (chunk.generation != generation.get()) continue

                if (!activelyWriting.getAndSet(true)) {
                    onPlaybackStateChanged(true)
                }
                onLevel(computeRmsLevel(chunk.pcm))
                writeChunk(audioTrack, chunk)
            }
            onLevel(0f)
            onPlaybackStateChanged(false)
        }, "JarvisPcmPlayer")
        playThread = thread
        thread.start()
    }

    fun enqueue(pcmBytes: ByteArray) {
        if (!running.get() || pcmBytes.isEmpty()) return
        val limited = softNormalize(pcmBytes)
        queue.offer(AudioChunk(generation.get(), limited))
        bufferedBytes.addAndGet(limited.size)
    }

    fun interrupt() {
        generation.incrementAndGet()
        queue.clear()
        bufferedBytes.set(0)
        prebuffering = true
        val t = track
        if (t != null && t.state == AudioTrack.STATE_INITIALIZED) {
            runCatching {
                t.setVolume(0f)
                t.pause()
                t.flush()
                t.play()
                t.setVolume(1f)
            }
        }
        activelyWriting.set(false)
        lastAudioEndMs.set(System.currentTimeMillis())
        onLevel(0f)
        onPlaybackStateChanged(false)
    }

    fun isPlaying(): Boolean = activelyWriting.get() || queue.isNotEmpty()

    fun recentlyEnded(withinMs: Long): Boolean {
        val last = lastAudioEndMs.get()
        return last > 0L && (System.currentTimeMillis() - last) < withinMs
    }

    fun awaitDrain(timeoutMs: Long = 8_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && running.get()) {
            if (!isPlaying()) return true
            Thread.sleep(40)
        }
        return !isPlaying()
    }

    fun stop() {
        running.set(false)
        generation.incrementAndGet()
        queue.clear()
        bufferedBytes.set(0)
        runCatching { playThread?.join(500) }
        playThread = null
        val t = track
        track = null
        if (t != null) {
            runCatching {
                t.pause()
                t.flush()
                t.stop()
                t.release()
            }
        }
        activelyWriting.set(false)
        onLevel(0f)
        onPlaybackStateChanged(false)
    }

    /** Mild soft-clipping guard so loud speech never crackles on phone speakers. */
    private fun softNormalize(input: ByteArray): ByteArray {
        val out = input.copyOf()
        var i = 0
        while (i + 1 < out.size) {
            val lo = out[i].toInt() and 0xFF
            val hi = out[i + 1].toInt()
            var s = ((hi shl 8) or lo).toShort().toInt()
            if (s > 29000) s = 29000 + ((s - 29000) / 3)
            else if (s < -29000) s = -29000 + ((s + 29000) / 3)
            s = s.coerceIn(-32767, 32767)
            out[i] = (s and 0xFF).toByte()
            out[i + 1] = ((s shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    private fun writeChunk(audioTrack: AudioTrack, chunk: AudioChunk) {
        var offset = 0
        val data = chunk.pcm
        while (offset < data.size && running.get() && chunk.generation == generation.get()) {
            val written = audioTrack.write(data, offset, data.size - offset, AudioTrack.WRITE_BLOCKING)
            if (written <= 0) break
            offset += written
        }
    }

    private fun computeRmsLevel(pcm: ByteArray): Float {
        val samples = pcm.size / 2
        if (samples <= 0) return 0f
        var sumSq = 0.0
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val norm = sample / 32768.0
            sumSq += norm * norm
            i += 2
        }
        val rms = sqrt(sumSq / samples).toFloat()
        return (rms * 3.8f).coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        private const val PREBUFFER_BYTES = 3840 // ~80 ms @ 24 kHz mono 16-bit
    }
}
