package com.jarvis.assistant.live

import android.content.Context
import android.os.SystemClock
import com.google.gson.JsonObject
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.ChimePlayer
import com.jarvis.assistant.audio.MicRecorder
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages one live Gemini voice & DeepDrive agent session with:
 * - Studio HD 24 kHz media audio playback
 * - Smart local VAD + speaker anti-echo gate
 * - Automatic multi-key failover on HTTP 429 / quota errors
 * - Live Bangla transcription and active tool reporting
 */
class LiveVoiceSession(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val toolDispatcher: ToolDispatcher,
    private val onStateChanged: (OrbState) -> Unit,
    private val onAudioLevel: (Float) -> Unit,
    private val onTranscript: (String) -> Unit,
    private val onActiveTool: (String?) -> Unit,
    private val onPhoneTaskRunning: (Boolean) -> Unit,
    private val onError: (String) -> Unit,
    private val onSessionFinished: () -> Unit
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioRouter = AudioSessionRouter(context)
    private val micRecorder = MicRecorder()
    private val pcmPlayer = PcmPlayer(
        onLevel = { level -> if (currentState == OrbState.SPEAKING) onAudioLevel(level) },
        onPlaybackStateChanged = { playing ->
            if (playing) {
                markActivity()
                updateState(OrbState.SPEAKING)
            } else if (currentState == OrbState.SPEAKING && !toolRunning.get()) {
                markActivity()
                updateState(OrbState.LISTENING)
            }
        }
    )

    private val active = AtomicBoolean(false)
    private val toolRunning = AtomicBoolean(false)
    private val pendingVoiceReconnect = AtomicBoolean(false)

    @Volatile private var currentState: OrbState = OrbState.LISTENING
    @Volatile private var lastActivityMs: Long = SystemClock.elapsedRealtime()
    @Volatile private var reconnectCount = 0
    @Volatile private var setupCompleted = false
    @Volatile private var pendingInitialText: String? = null

    private var client: GeminiLiveClient? = null
    private var silenceWatchJob: Job? = null

    fun start(initialTextPrompt: String? = null) {
        if (!active.compareAndSet(false, true)) return
        val apiKey = prefs.getApiKey()
        if (apiKey.isNullOrBlank()) {
            onError("সেটিংসে Gemini API Key দিন")
            stopInternal(notify = true)
            return
        }

        pendingInitialText = initialTextPrompt?.trim()?.ifBlank { null }
        val audioMode = prefs.getAudioMode()
        val smartVad = prefs.isSmartVadEnabled()

        DebugLogger.recordSessionStart()
        toolDispatcher.resetTaskState()
        audioRouter.acquire(audioMode)
        ChimePlayer.playConnectChime(audioMode)
        pcmPlayer.start(audioMode)
        updateState(OrbState.LISTENING)
        markActivity()

        val micStarted = micRecorder.start(
            audioMode = audioMode,
            smartVadEnabled = smartVad,
            isEchoGateActive = {
                audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD &&
                    !audioRouter.hasExternalOutputHeadset() &&
                    (pcmPlayer.isPlaying() || pcmPlayer.recentlyEnded(260L))
            },
            onChunk = { pcm ->
                if (active.get() && setupCompleted) {
                    client?.sendAudioChunk(pcm)
                }
            },
            onLevel = { level ->
                if (level > SPEECH_ACTIVITY_THRESHOLD) markActivity()
                if (currentState == OrbState.LISTENING) onAudioLevel(level)
            },
            onError = { err ->
                onError(err)
                stopInternal(notify = true)
            }
        )

        if (!micStarted) {
            stopInternal(notify = true)
            return
        }

        connectSocket(apiKey)
        startSilenceWatchdog()
    }

    fun sendTextCommand(text: String) {
        val clean = text.trim()
        if (clean.isEmpty() || !active.get()) return
        markActivity()
        onTranscript(clean)
        if (setupCompleted) {
            client?.sendClientUserText(clean)
            updateState(OrbState.THINKING)
        } else {
            pendingInitialText = clean
        }
    }

    fun stop() {
        toolDispatcher.cancel()
        stopInternal(notify = true)
    }

    fun requestVoiceReconnect() {
        pendingVoiceReconnect.set(true)
    }

    private fun connectSocket(apiKey: String) {
        if (!active.get()) return
        setupCompleted = false
        val newClient = GeminiLiveClient()
        client = newClient

        val rootStatus = toolDispatcher.rootTools.checkCapabilities()
        val prompt = PromptBuilder.build(
            userName = prefs.getUserName(),
            rootStatus = rootStatus
        )

        newClient.connect(
            apiKey = apiKey,
            modelId = prefs.getModelId(),
            voiceName = prefs.getVoice(),
            systemInstruction = prompt,
            includeTools = true,
            listener = object : GeminiLiveClient.Listener {
                override fun onSetupComplete() {
                    setupCompleted = true
                    reconnectCount = 0
                    markActivity()
                    val queued = pendingInitialText
                    if (!queued.isNullOrBlank()) {
                        pendingInitialText = null
                        onTranscript(queued)
                        newClient.sendClientUserText(queued)
                        updateState(OrbState.THINKING)
                    } else if (!pcmPlayer.isPlaying() && !toolRunning.get()) {
                        updateState(OrbState.LISTENING)
                    }
                }

                override fun onAudioChunk(pcmBytes: ByteArray) {
                    if (!active.get()) return
                    markActivity()
                    pcmPlayer.enqueue(pcmBytes)
                }

                override fun onInterrupted() {
                    markActivity()
                    pcmPlayer.interrupt()
                    if (pendingVoiceReconnect.getAndSet(false)) {
                        reconnectQuietly()
                        return
                    }
                    if (!toolRunning.get()) updateState(OrbState.LISTENING)
                }

                override fun onTurnComplete() {
                    markActivity()
                    if (pendingVoiceReconnect.getAndSet(false)) {
                        scope.launch {
                            pcmPlayer.awaitDrain(6_000L)
                            if (active.get()) reconnectQuietly()
                        }
                    }
                }

                override fun onInputTranscription(text: String) {
                    markActivity()
                    onTranscript(text)
                }

                override fun onToolCalls(calls: List<GeminiLiveClient.FunctionCallItem>) {
                    handleToolCalls(calls)
                }

                override fun onGoAway() {
                    if (active.get()) reconnectQuietly()
                }

                override fun onClosed(code: Int, reason: String, isQuotaError: Boolean) {
                    if (!active.get()) return
                    if (isQuotaError) {
                        val rotated = prefs.rotateKeyOnQuotaError()
                        if (rotated != null && reconnectCount < MAX_RECONNECTS) {
                            reconnectCount++
                            scope.launch {
                                delay(250L)
                                if (active.get()) connectSocket(rotated)
                            }
                            return
                        }
                    }
                    if (code != 1000 && code != 1001) {
                        val note = if (reason.isNotBlank()) "ws $code ${reason.take(24)}" else "ws $code"
                        onError(note.lowercase())
                    }
                    stopInternal(notify = true)
                }

                override fun onFailure(errorSummary: String, isTransient: Boolean, isQuotaError: Boolean) {
                    if (!active.get()) return
                    if (isQuotaError) {
                        val rotated = prefs.rotateKeyOnQuotaError()
                        if (rotated != null && reconnectCount < MAX_RECONNECTS) {
                            reconnectCount++
                            onError("কি লিমিট! পরের কি-তে সুইচ হচ্ছে...")
                            scope.launch {
                                delay(300L)
                                if (active.get()) connectSocket(rotated)
                            }
                            return
                        }
                    }
                    if (isTransient && reconnectCount < MAX_RECONNECTS) {
                        reconnectCount++
                        scope.launch {
                            delay(350L)
                            if (active.get()) reconnectQuietly()
                        }
                    } else {
                        onError(errorSummary)
                        stopInternal(notify = true)
                    }
                }
            }
        )
    }

    private fun handleToolCalls(calls: List<GeminiLiveClient.FunctionCallItem>) {
        scope.launch {
            toolRunning.set(true)
            markActivity()
            updateState(OrbState.THINKING)

            val hasPhoneTask = calls.any { toolDispatcher.isPhoneTaskTool(it.name) }
            if (hasPhoneTask) onPhoneTaskRunning(true)

            val responses = ArrayList<Pair<GeminiLiveClient.FunctionCallItem, JsonObject>>(calls.size)
            try {
                for (call in calls) {
                    if (!active.get()) break
                    onActiveTool(call.name)
                    val result = toolDispatcher.dispatch(call.name, call.args)
                    responses.add(call to result)
                    markActivity()
                }
            } finally {
                toolRunning.set(false)
                onActiveTool(null)
                if (hasPhoneTask) onPhoneTaskRunning(false)
            }

            if (active.get() && responses.isNotEmpty()) {
                client?.sendToolResponses(responses)
                if (!pcmPlayer.isPlaying()) updateState(OrbState.LISTENING)
            }
        }
    }

    private fun reconnectQuietly() {
        val apiKey = prefs.getApiKey() ?: return
        client?.close(1000, "reconnect")
        client = null
        if (active.get()) connectSocket(apiKey)
    }

    private fun startSilenceWatchdog() {
        silenceWatchJob?.cancel()
        val timeoutMs = prefs.getIdleTimeoutSec() * 1000L
        silenceWatchJob = scope.launch {
            while (isActive && active.get()) {
                delay(500L)
                val idleMs = SystemClock.elapsedRealtime() - lastActivityMs
                val busy = pcmPlayer.isPlaying() || toolRunning.get()
                if (!busy && idleMs >= timeoutMs) {
                    stopInternal(notify = true)
                    break
                }
            }
        }
    }

    private fun stopInternal(notify: Boolean) {
        if (!active.getAndSet(false)) return
        silenceWatchJob?.cancel()
        silenceWatchJob = null
        runCatching { client?.close(1000, "session_end") }
        client = null
        micRecorder.stop()
        pcmPlayer.stop()
        audioRouter.release()
        onActiveTool(null)
        onPhoneTaskRunning(false)
        onAudioLevel(0f)
        if (notify) onSessionFinished()
    }

    private fun markActivity() {
        lastActivityMs = SystemClock.elapsedRealtime()
    }

    private fun updateState(newState: OrbState) {
        currentState = newState
        onStateChanged(newState)
    }

    companion object {
        private const val SPEECH_ACTIVITY_THRESHOLD = 0.055f
        private const val MAX_RECONNECTS = 3
    }
}
