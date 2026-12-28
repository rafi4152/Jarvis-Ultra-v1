package com.jarvis.assistant.live

import android.content.Context
import com.jarvis.assistant.audio.AudioSessionRouter
import com.jarvis.assistant.audio.PcmPlayer
import com.jarvis.assistant.data.JarvisPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Previews a chosen voice in Studio HD audio speaking a natural Bangla sample line.
 */
class VoicePreviewPlayer(
    private val context: Context,
    private val prefs: JarvisPreferences
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var currentClient: GeminiLiveClient? = null
    private var currentPlayer: PcmPlayer? = null
    private var currentRouter: AudioSessionRouter? = null
    private var timeoutJob: Job? = null

    fun playPreview(
        voiceName: String,
        onState: (playingVoice: String?) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        prefs.setVoice(voiceName)

        val apiKey = prefs.getApiKey()
        if (apiKey.isNullOrBlank()) {
            onError("আগে সেটিংসে API Key দিন")
            onState(null)
            return
        }

        val audioMode = prefs.getAudioMode()
        onState(voiceName)
        val router = AudioSessionRouter(context).also { it.acquire(audioMode) }
        val player = PcmPlayer(onLevel = {}, onPlaybackStateChanged = {}).also { it.start(audioMode) }
        val client = GeminiLiveClient()

        currentRouter = router
        currentPlayer = player
        currentClient = client

        timeoutJob = scope.launch {
            delay(12_000L)
            stop()
            onState(null)
        }

        client.connect(
            apiKey = apiKey,
            modelId = prefs.getModelId(),
            voiceName = voiceName,
            systemInstruction = "Speak only in natural Bangladeshi Bangla.",
            includeTools = false,
            listener = object : GeminiLiveClient.Listener {
                override fun onSetupComplete() {
                    client.sendClientUserText("শুধু এটা বলো: হ্যালো, আমি জার্ভিস। আমার নতুন ভয়েস কেমন লাগছে?")
                }
                override fun onAudioChunk(pcmBytes: ByteArray) { player.enqueue(pcmBytes) }
                override fun onInterrupted() {}
                override fun onTurnComplete() {
                    scope.launch {
                        player.awaitDrain(6_000L)
                        stop()
                        onState(null)
                    }
                }
                override fun onInputTranscription(text: String) {}
                override fun onToolCalls(calls: List<GeminiLiveClient.FunctionCallItem>) {}
                override fun onGoAway() {}
                override fun onClosed(code: Int, reason: String, isQuotaError: Boolean) {
                    stop()
                    onState(null)
                }
                override fun onFailure(errorSummary: String, isTransient: Boolean, isQuotaError: Boolean) {
                    onError(errorSummary)
                    stop()
                    onState(null)
                }
            }
        )
    }

    fun stop() {
        timeoutJob?.cancel()
        timeoutJob = null
        runCatching { currentClient?.close(1000, "preview_done") }
        currentClient = null
        runCatching { currentPlayer?.stop() }
        currentPlayer = null
        runCatching { currentRouter?.release() }
        currentRouter = null
    }
}
