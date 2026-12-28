package com.jarvis.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.service.JarvisController
import com.jarvis.assistant.ui.home.HomeScreen
import com.jarvis.assistant.ui.settings.AccessibilityExplainerView
import com.jarvis.assistant.ui.settings.ApiKeyEntryView
import com.jarvis.assistant.ui.settings.DebugConsoleScreen
import com.jarvis.assistant.ui.settings.SettingsScreen
import com.jarvis.assistant.ui.settings.VoicePickerScreen
import com.jarvis.assistant.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {

    private enum class Route {
        HOME,
        SETTINGS,
        API_KEY,
        VOICE_PICKER,
        ACCESSIBILITY_EXPLAINER,
        DEBUG_CONSOLE
    }

    private lateinit var controller: JarvisController

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        controller.syncWakeWordServiceState()
        maybePromptBatteryExemption()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = JarvisController.getInstance(applicationContext)
        requestStartupPermissions()

        setContent {
            val isDark by controller.prefs.isDarkThemeFlow.collectAsState()
            val orbState by controller.orbState.collectAsState()
            val audioLevel by controller.audioLevel.collectAsState()
            val avatar by controller.prefs.avatarFlow.collectAsState()
            val hasApiKey by controller.prefs.hasApiKeyFlow.collectAsState()
            val maskedKey by controller.prefs.maskedApiKeyFlow.collectAsState()
            val selectedVoice by controller.prefs.voiceFlow.collectAsState()
            val audioMode by controller.prefs.audioModeFlow.collectAsState()
            val smartVad by controller.prefs.smartVadFlow.collectAsState()
            val wakeWordEnabled by controller.prefs.wakeWordEnabledFlow.collectAsState()
            val floatingOn by controller.prefs.floatingOverlayFlow.collectAsState()
            val floatingOpacity by controller.prefs.floatingOpacityFlow.collectAsState()
            val powerMode by controller.prefs.powerModeFlow.collectAsState()
            val confirmDestructive by controller.prefs.confirmDestructiveFlow.collectAsState()
            val liveTranscript by controller.liveTranscript.collectAsState()
            val activeTool by controller.activeTool.collectAsState()
            val transientError by controller.transientError.collectAsState()
            val telemetry by DebugLogger.telemetryFlow.collectAsState()

            var route by remember { mutableStateOf(Route.HOME) }

            BackHandler(enabled = route != Route.HOME) {
                route = when (route) {
                    Route.API_KEY, Route.VOICE_PICKER, Route.ACCESSIBILITY_EXPLAINER, Route.DEBUG_CONSOLE -> Route.SETTINGS
                    Route.SETTINGS -> Route.HOME
                    Route.HOME -> Route.HOME
                }
            }

            JarvisTheme(isDark = isDark) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = route,
                        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(160)) },
                        label = "jarvis_ultra_nav"
                    ) { currentRoute ->
                        when (currentRoute) {
                            Route.HOME -> HomeScreen(
                                orbState = orbState,
                                audioLevel = audioLevel,
                                avatar = avatar,
                                hasApiKey = hasApiKey,
                                floatingOn = floatingOn,
                                liveTranscript = liveTranscript,
                                activeTool = activeTool,
                                transientError = transientError,
                                telemetry = telemetry,
                                onAvatarTap = { controller.toggleManualSession() },
                                onSelectAvatar = { controller.updateAvatar(it) },
                                onToggleFloating = { toggleFloatingOverlay(!floatingOn) },
                                onSendTextCommand = { controller.sendTypedCommand(it) },
                                onStopTask = { controller.cancelActiveTask() },
                                onOpenDebug = { route = Route.DEBUG_CONSOLE },
                                onOpenSettings = { route = Route.SETTINGS }
                            )

                            Route.SETTINGS -> SettingsScreen(
                                maskedApiKey = maskedKey,
                                selectedVoice = selectedVoice,
                                audioMode = audioMode,
                                smartVad = smartVad,
                                wakeWordEnabled = wakeWordEnabled,
                                floatingOverlay = floatingOn,
                                floatingOpacity = floatingOpacity,
                                powerMode = powerMode,
                                confirmDestructive = confirmDestructive,
                                isDarkTheme = isDark,
                                rootStatus = telemetry.rootStatus,
                                onBack = { route = Route.HOME },
                                onOpenApiKey = { route = Route.API_KEY },
                                onOpenVoicePicker = { route = Route.VOICE_PICKER },
                                onToggleAudioMode = {
                                    val next = if (audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD) {
                                        JarvisConstants.AUDIO_MODE_CALL_AEC
                                    } else {
                                        JarvisConstants.AUDIO_MODE_STUDIO_HD
                                    }
                                    controller.prefs.setAudioMode(next)
                                },
                                onToggleSmartVad = { controller.prefs.setSmartVadEnabled(it) },
                                onToggleWakeWord = {
                                    controller.prefs.setWakeWordEnabled(it)
                                    controller.syncWakeWordServiceState()
                                },
                                onToggleFloating = { toggleFloatingOverlay(it) },
                                onChangeFloatingOpacity = { controller.updateFloatingOpacity(it) },
                                onTogglePowerMode = { controller.prefs.setPowerModeEnabled(it) },
                                onToggleConfirmDestructive = { controller.prefs.setConfirmDestructiveEnabled(it) },
                                onToggleTheme = { controller.prefs.setDarkTheme(it) },
                                onRecheckRoot = { controller.recheckRoot() },
                                onOpenPhoneControlExplainer = { route = Route.ACCESSIBILITY_EXPLAINER },
                                onOpenDebugConsole = { route = Route.DEBUG_CONSOLE }
                            )

                            Route.API_KEY -> ApiKeyEntryView(
                                initialPoolText = controller.prefs.getRawApiPoolText(),
                                initialModelId = controller.prefs.getModelId(),
                                onSave = { pool, model ->
                                    controller.prefs.setApiKeysFromMultiline(pool)
                                    controller.prefs.setModelId(model)
                                    route = Route.SETTINGS
                                },
                                onClear = { controller.prefs.clearApiKey() },
                                onCancel = { route = Route.SETTINGS }
                            )

                            Route.VOICE_PICKER -> VoicePickerScreen(
                                prefs = controller.prefs,
                                selectedVoice = selectedVoice,
                                onSelectVoice = { controller.prefs.setVoice(it) },
                                onBack = { route = Route.SETTINGS }
                            )

                            Route.ACCESSIBILITY_EXPLAINER -> AccessibilityExplainerView(
                                onBack = { route = Route.SETTINGS }
                            )

                            Route.DEBUG_CONSOLE -> DebugConsoleScreen(
                                onBack = { route = Route.SETTINGS }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        controller.syncWakeWordServiceState()
    }

    private fun toggleFloatingOverlay(enable: Boolean) {
        if (enable && !Settings.canDrawOverlays(this)) {
            controller.prefs.setFloatingOverlayEnabled(true)
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            runCatching { startActivity(intent) }
            return
        }
        controller.prefs.setFloatingOverlayEnabled(enable)
        controller.syncWakeWordServiceState()
    }

    private fun requestStartupPermissions() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            controller.syncWakeWordServiceState()
            maybePromptBatteryExemption()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    @SuppressLint("BatteryLife")
    private fun maybePromptBatteryExemption() {
        if (controller.prefs.hasShownBatteryPrompt()) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            controller.prefs.markBatteryPromptShown()
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            runCatching { startActivity(intent) }
        } else {
            controller.prefs.markBatteryPromptShown()
        }
    }
}
