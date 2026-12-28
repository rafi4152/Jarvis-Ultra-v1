package com.jarvis.assistant.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.live.LiveVoiceSession
import com.jarvis.assistant.tools.ToolDispatcher
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.wake.WakeWordEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Serializes mic ownership, manages FloatingOverlayManager, live transcript, active tool chip, and root detection.
 */
class JarvisController private constructor(context: Context) {

    private val appContext = context.applicationContext
    val prefs = JarvisPreferences(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val micExecutor = Executors.newSingleThreadExecutor()

    private val wakeWordEngine = WakeWordEngine(appContext)
    val floatingOverlay = FloatingOverlayManager(
        context = appContext,
        onBubbleTap = { toggleManualSession() },
        onBubbleLongPress = {
            val i = Intent(appContext, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            runCatching { appContext.startActivity(i) }
        }
    ).also {
        FloatingOverlayManager.activeInstance = it
    }

    private val toolDispatcher = ToolDispatcher(
        context = appContext,
        prefs = prefs,
        onVoiceSwitched = { activeSession?.requestVoiceReconnect() },
        onAvatarSwitched = { av -> floatingOverlay.updateAvatar(av) }
    )

    private val _orbState = MutableStateFlow(OrbState.STANDBY)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()

    private val _activeTool = MutableStateFlow<String?>(null)
    val activeTool: StateFlow<String?> = _activeTool.asStateFlow()

    private val _transientError = MutableStateFlow<String?>(null)
    val transientError: StateFlow<String?> = _transientError.asStateFlow()

    private val _phoneTaskRunning = MutableStateFlow(false)
    val phoneTaskRunning: StateFlow<Boolean> = _phoneTaskRunning.asStateFlow()

    @Volatile private var activeSession: LiveVoiceSession? = null
    private var errorClearJob: Job? = null

    init {
        micExecutor.execute { toolDispatcher.rootTools.checkCapabilities(force = true) }
    }

    fun recheckRoot() {
        micExecutor.execute { toolDispatcher.rootTools.checkCapabilities(force = true) }
    }

    fun syncFloatingOverlay() {
        if (prefs.isFloatingOverlayEnabled() && floatingOverlay.canDrawOverlays()) {
            floatingOverlay.showBubble(prefs.getAvatar(), prefs.getFloatingOpacity())
        } else {
            floatingOverlay.hideBubble()
        }
    }

    fun updateAvatar(avatar: AvatarId) {
        prefs.setAvatar(avatar)
        floatingOverlay.updateAvatar(avatar)
    }

    fun updateFloatingOpacity(alpha: Float) {
        prefs.setFloatingOpacity(alpha)
        floatingOverlay.updateOpacity(alpha)
    }

    fun syncWakeWordServiceState() {
        val shouldRun = (prefs.isWakeWordEnabled() || prefs.isFloatingOverlayEnabled()) && hasRecordAudioPermission()
        if (shouldRun) {
            val intent = Intent(appContext, JarvisForegroundService::class.java)
            ContextCompat.startForegroundService(appContext, intent)
            ensureWakeListeningIfStandby()
        } else {
            stopWakeWordOnly()
            if (activeSession == null) {
                appContext.stopService(Intent(appContext, JarvisForegroundService::class.java))
            }
        }
        syncFloatingOverlay()
    }

    fun ensureWakeListeningIfStandby() {
        micExecutor.execute {
            if (activeSession != null) return@execute
            if (!prefs.isWakeWordEnabled() || !hasRecordAudioPermission()) {
                wakeWordEngine.stopSync()
                return@execute
            }
            if (!wakeWordEngine.isRunning()) {
                wakeWordEngine.start(
                    onWakeDetected = { onWakePhraseDetected() },
                    onError = { err -> showTransientError(err) }
                )
            }
        }
    }

    fun stopWakeWordOnly() {
        micExecutor.execute { wakeWordEngine.stopSync() }
    }

    fun toggleManualSession() {
        micExecutor.execute {
            val running = activeSession
            if (running != null) {
                running.stop()
                return@execute
            }
            if (!hasRecordAudioPermission()) {
                showTransientError("মাইক পারমিশন দিন")
                return@execute
            }
            if (prefs.getApiKey().isNullOrBlank()) {
                showTransientError("সেটিংসে Gemini API Key দিন")
                return@execute
            }
            wakeWordEngine.stopSync()
            startLiveSessionInternal(null)
        }
    }

    fun sendTypedCommand(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        micExecutor.execute {
            val running = activeSession
            if (running != null) {
                running.sendTextCommand(clean)
                return@execute
            }
            if (!hasRecordAudioPermission()) {
                showTransientError("মাইক পারমিশন দিন")
                return@execute
            }
            if (prefs.getApiKey().isNullOrBlank()) {
                showTransientError("সেটিংসে Gemini API Key দিন")
                return@execute
            }
            wakeWordEngine.stopSync()
            startLiveSessionInternal(clean)
        }
    }

    fun cancelActiveTask() {
        toolDispatcher.cancel()
        _phoneTaskRunning.value = false
        _activeTool.value = null
        JarvisForegroundService.updateNotificationState(appContext, taskRunning = false)
    }

    private fun onWakePhraseDetected() {
        micExecutor.execute {
            wakeWordEngine.stopSync()
            if (prefs.getApiKey().isNullOrBlank()) {
                showTransientError("সেটিংসে Gemini API Key দিন")
                ensureWakeListeningIfStandby()
                return@execute
            }
            startLiveSessionInternal(null)
        }
    }

    private fun startLiveSessionInternal(initialText: String?) {
        if (activeSession != null) return
        _liveTranscript.value = ""
        val session = LiveVoiceSession(
            context = appContext,
            prefs = prefs,
            toolDispatcher = toolDispatcher,
            onStateChanged = { state ->
                _orbState.value = state
                floatingOverlay.updateState(state)
            },
            onAudioLevel = { level -> _audioLevel.value = level },
            onTranscript = { text -> _liveTranscript.value = text },
            onActiveTool = { tool -> _activeTool.value = tool },
            onPhoneTaskRunning = { running ->
                _phoneTaskRunning.value = running
                if (prefs.isWakeWordEnabled() || prefs.isFloatingOverlayEnabled()) {
                    JarvisForegroundService.updateNotificationState(appContext, taskRunning = running)
                }
            },
            onError = { err -> showTransientError(err) },
            onSessionFinished = { handleSessionFinished() }
        )
        activeSession = session
        session.start(initialText)
    }

    private fun handleSessionFinished() {
        micExecutor.execute {
            activeSession = null
            _orbState.value = OrbState.STANDBY
            floatingOverlay.updateState(OrbState.STANDBY)
            _audioLevel.value = 0f
            _activeTool.value = null
            _phoneTaskRunning.value = false
            if (prefs.isWakeWordEnabled() && hasRecordAudioPermission()) {
                JarvisForegroundService.updateNotificationState(appContext, taskRunning = false)
                wakeWordEngine.start(
                    onWakeDetected = { onWakePhraseDetected() },
                    onError = { err -> showTransientError(err) }
                )
            }
        }
    }

    private fun showTransientError(message: String) {
        scope.launch {
            errorClearJob?.cancel()
            _transientError.value = message
            errorClearJob = launch {
                delay(4_500L)
                _transientError.value = null
            }
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    companion object {
        @Volatile private var instance: JarvisController? = null

        fun getInstance(context: Context): JarvisController {
            return instance ?: synchronized(this) {
                instance ?: JarvisController(context.applicationContext).also { instance = it }
            }
        }
    }
}
