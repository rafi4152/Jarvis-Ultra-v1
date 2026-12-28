package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.service.JarvisAccessibilityService
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun SettingsScreen(
    maskedApiKey: String,
    selectedVoice: String,
    audioMode: String,
    smartVad: Boolean,
    wakeWordEnabled: Boolean,
    floatingOverlay: Boolean,
    floatingOpacity: Float,
    powerMode: Boolean,
    confirmDestructive: Boolean,
    isDarkTheme: Boolean,
    rootStatus: String,
    onBack: () -> Unit,
    onOpenApiKey: () -> Unit,
    onOpenVoicePicker: () -> Unit,
    onToggleAudioMode: () -> Unit,
    onToggleSmartVad: (Boolean) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onToggleFloating: (Boolean) -> Unit,
    onChangeFloatingOpacity: (Float) -> Unit,
    onTogglePowerMode: (Boolean) -> Unit,
    onToggleConfirmDestructive: (Boolean) -> Unit,
    onToggleTheme: (Boolean) -> Unit,
    onRecheckRoot: () -> Unit,
    onOpenPhoneControlExplainer: () -> Unit,
    onOpenDebugConsole: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var accessibilityOn by remember { mutableStateOf(JarvisAccessibilityService.isEnabled(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityOn = JarvisAccessibilityService.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState())
    ) {
        SettingsTopBar(title = "সেটিংস", backLabel = "সম্পন্ন", onBack = onBack)
        Spacer(modifier = Modifier.height(8.dp))

        HairlineDivider()
        ActionRow("Gemini API Key (মাল্টি-কি)", maskedApiKey, onOpenApiKey)
        HairlineDivider()
        ActionRow("ভয়েস (Voice)", selectedVoice, onOpenVoicePicker)
        HairlineDivider()
        ActionRow(
            "অডিও কোয়ালিটি",
            if (audioMode == JarvisConstants.AUDIO_MODE_STUDIO_HD) "Studio HD (সেরা)" else "Call AEC",
            onToggleAudioMode
        )
        HairlineDivider()
        ToggleRow("স্মার্ট VAD (ফ্রি কোটা সেভার)", smartVad, onToggleSmartVad)
        HairlineDivider()
        ToggleRow("অফলাইন ওয়েক-ওয়ার্ড (Hey Jarvis)", wakeWordEnabled, onToggleWakeWord)
        HairlineDivider()
        ToggleRow("ফ্লোটিং অ্যাভাটার ও মাউস পয়েন্টার", floatingOverlay, onToggleFloating)
        if (floatingOverlay) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text(
                    text = "ফ্লোটিং বাটন স্বচ্ছতা (Intensity): ${(floatingOpacity * 100).toInt()}%",
                    style = JarvisTypography.labelSmall,
                    color = palette.secondary
                )
                Slider(
                    value = floatingOpacity,
                    onValueChange = onChangeFloatingOpacity,
                    valueRange = 0.20f..1.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.divider
                    )
                )
            }
        }
        HairlineDivider()
        ToggleRow("পাওয়ার মোড (৯৮% ফ্রিডম, শুধু বিকাশ/নগদ ব্লক)", powerMode, onTogglePowerMode)
        HairlineDivider()
        ToggleRow("ভুল ডিলিট/পেমেন্ট কনফার্ম গার্ড", confirmDestructive, onToggleConfirmDestructive)
        HairlineDivider()
        ActionRow("রুট অ্যাক্সেস (su/Magisk/KSU)", rootStatus, onRecheckRoot)
        HairlineDivider()
        ActionRow("ফোন কন্ট্রোল (Accessibility)", if (accessibilityOn) "চালু" else "বন্ধ", onOpenPhoneControlExplainer)
        HairlineDivider()
        ActionRow("থিম", if (isDarkTheme) "ডার্ক অরোরা" else "লাইট", { onToggleTheme(!isDarkTheme) })
        HairlineDivider()
        ActionRow("ডিবাগ কনসোল ও ক্র্যাশ লগ", "খুলুন", onOpenDebugConsole)
        HairlineDivider()
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ActionRow(label: String, value: String, onClick: () -> Unit) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 17.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = JarvisTypography.bodyLight, color = palette.primary, modifier = Modifier.weight(1f))
        Text(text = value, style = JarvisTypography.statusMono, color = palette.accent)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalJarvisPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = JarvisTypography.bodyLight, color = palette.primary, modifier = Modifier.weight(1f))
        AuroraSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
