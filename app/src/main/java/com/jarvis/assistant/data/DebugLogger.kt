package com.jarvis.assistant.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * In-memory structured diagnostic log + crash snapshot + live API quota/audio-saver telemetry.
 */
object DebugLogger {

    data class LogEntry(
        val timeText: String,
        val level: String,
        val tag: String,
        val message: String
    ) {
        fun format(): String = "[$timeText] [$level/$tag] $message"
    }

    data class TelemetrySnapshot(
        val activeKeyIndex: Int = 0,
        val totalKeys: Int = 0,
        val audioSentMs: Long = 0L,
        val audioSavedMs: Long = 0L,
        val toolCallCount: Int = 0,
        val sessionCount: Int = 0,
        val lastToolMs: Long = 0L,
        val rootStatus: String = "checking",
        val lastWsStatus: String = "idle"
    ) {
        val vadSavePercent: Int
            get() {
                val total = audioSentMs + audioSavedMs
                return if (total <= 0L) 0 else ((audioSavedMs * 100L) / total).toInt()
            }
    }

    private const val MAX_LOGS = 250
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val buffer = ArrayDeque<LogEntry>(MAX_LOGS)
    private var appFilesDir: File? = null

    private val _logsFlow = MutableStateFlow<List<LogEntry>>(emptyList())
    val logsFlow: StateFlow<List<LogEntry>> = _logsFlow.asStateFlow()

    private val _telemetryFlow = MutableStateFlow(TelemetrySnapshot())
    val telemetryFlow: StateFlow<TelemetrySnapshot> = _telemetryFlow.asStateFlow()

    private val audioSentMs = AtomicLong(0L)
    private val audioSavedMs = AtomicLong(0L)
    private val toolCalls = AtomicInteger(0)
    private val sessions = AtomicInteger(0)
    private var lastToolDurationMs = 0L
    private var activeKeyIdx = 0
    private var totalKeyCount = 0
    private var rootLabel = "checking"
    private var wsLabel = "idle"

    fun init(context: Context) {
        appFilesDir = context.applicationContext.filesDir
    }

    fun i(tag: String, msg: String) = append("I", tag, msg)
    fun w(tag: String, msg: String) = append("W", tag, msg)
    fun e(tag: String, msg: String) = append("E", tag, msg)

    private fun append(level: String, tag: String, msg: String) {
        val safeMsg = redactSecrets(msg).take(500)
        val ts = synchronized(fmt) { fmt.format(Date()) }
        val entry = LogEntry(ts, level, tag, safeMsg)
        synchronized(buffer) {
            if (buffer.size >= MAX_LOGS) buffer.removeFirst()
            buffer.addLast(entry)
            _logsFlow.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(buffer) {
            buffer.clear()
            _logsFlow.value = emptyList()
        }
    }

    fun addAudioSentMs(ms: Long) {
        audioSentMs.addAndGet(ms)
        pushTelemetry()
    }

    fun addAudioSavedMs(ms: Long) {
        audioSavedMs.addAndGet(ms)
        pushTelemetry()
    }

    fun recordToolCall(durationMs: Long) {
        toolCalls.incrementAndGet()
        lastToolDurationMs = durationMs
        pushTelemetry()
    }

    fun recordSessionStart() {
        sessions.incrementAndGet()
        pushTelemetry()
    }

    fun updateKeyInfo(activeIndex: Int, total: Int) {
        activeKeyIdx = activeIndex
        totalKeyCount = total
        pushTelemetry()
    }

    fun updateRootStatus(status: String) {
        rootLabel = status
        pushTelemetry()
    }

    fun updateWsStatus(status: String) {
        wsLabel = status
        pushTelemetry()
    }

    fun readLastCrash(): String {
        val f = appFilesDir?.let { File(it, "last_crash.txt") } ?: return ""
        return runCatching { if (f.exists()) f.readText() else "" }.getOrDefault("")
    }

    fun clearLastCrash() {
        val f = appFilesDir?.let { File(it, "last_crash.txt") } ?: return
        runCatching { if (f.exists()) f.delete() }
    }

    fun exportText(): String {
        val t = _telemetryFlow.value
        val sb = StringBuilder()
        sb.append("=== JARVIS ULTRA DEBUG REPORT ===\n")
        sb.append("Root: ${t.rootStatus} | WS: ${t.lastWsStatus} | Key: ${t.activeKeyIndex + 1}/${t.totalKeys}\n")
        sb.append("Sessions: ${t.sessionCount} | Tools: ${t.toolCallCount} | LastTool: ${t.lastToolMs}ms\n")
        sb.append("Audio Sent: ${t.audioSentMs / 1000}s | VAD Saved: ${t.audioSavedMs / 1000}s (${t.vadSavePercent}%)\n\n")
        val crash = readLastCrash()
        if (crash.isNotBlank()) {
            sb.append("--- LAST CRASH ---\n$crash\n\n")
        }
        sb.append("--- RECENT LOGS ---\n")
        val snapshot = synchronized(buffer) { buffer.toList() }
        for (entry in snapshot) {
            sb.append(entry.format()).append('\n')
        }
        return sb.toString()
    }

    private fun pushTelemetry() {
        _telemetryFlow.value = TelemetrySnapshot(
            activeKeyIndex = activeKeyIdx,
            totalKeys = totalKeyCount,
            audioSentMs = audioSentMs.get(),
            audioSavedMs = audioSavedMs.get(),
            toolCallCount = toolCalls.get(),
            sessionCount = sessions.get(),
            lastToolMs = lastToolDurationMs,
            rootStatus = rootLabel,
            lastWsStatus = wsLabel
        )
    }

    private fun redactSecrets(input: String): String {
        return input.replace(Regex("""AIza[0-9A-Za-z_-]{15,}"""), "[REDACTED_KEY]")
    }
}
