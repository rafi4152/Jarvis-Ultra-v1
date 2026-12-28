package com.jarvis.assistant.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.ui.avatar.RuralAvatarView
import com.jarvis.assistant.ui.orb.OrbState
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun HomeScreen(
    orbState: OrbState,
    audioLevel: Float,
    avatar: AvatarId,
    hasApiKey: Boolean,
    floatingOn: Boolean,
    liveTranscript: String,
    activeTool: String?,
    transientError: String?,
    telemetry: DebugLogger.TelemetrySnapshot,
    onAvatarTap: () -> Unit,
    onSelectAvatar: (AvatarId) -> Unit,
    onToggleFloating: () -> Unit,
    onSendTextCommand: (String) -> Unit,
    onStopTask: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    var commandInput by remember { mutableStateOf("") }

    val statusText = when {
        !transientError.isNullOrBlank() -> transientError
        !hasApiKey -> "সেটিংসে Gemini API Key যোগ করুন"
        activeTool != null -> "টুল চলছে: $activeTool"
        else -> orbState.statusLabelBn()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .imePadding()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top HUD Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HudPill(
                    text = if (telemetry.rootStatus.startsWith("ROOT")) "ROOT" else "SH",
                    accent = if (telemetry.rootStatus.startsWith("ROOT")) Color(0xFF10B981) else palette.secondary
                )
                HudPill(
                    text = "K${telemetry.activeKeyIndex + 1}/${telemetry.totalKeys.coerceAtLeast(1)} • ${telemetry.vadSavePercent}% সেভ",
                    accent = palette.accent
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HudButton(
                    text = if (floatingOn) "ফ্লোটিং: চালু" else "ফ্লোটিং",
                    highlighted = floatingOn,
                    onClick = onToggleFloating
                )
                HudButton(text = "লগ", highlighted = false, onClick = onOpenDebug)
                HudButton(text = "সেটিংস", highlighted = false, onClick = onOpenSettings)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // Main Animated Rural Avatar / 3D Orb
        RuralAvatarView(
            avatar = avatar,
            state = orbState,
            audioLevel = audioLevel,
            size = 240.dp,
            onClick = onAvatarTap
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = avatar.labelBn,
            style = JarvisTypography.titleBold,
            color = palette.primary
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = statusText,
            style = JarvisTypography.bodyLight,
            color = if (!transientError.isNullOrBlank() || !hasApiKey) Color(0xFFF59E0B) else palette.accent,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        if (liveTranscript.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.divider, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "“$liveTranscript”",
                    style = JarvisTypography.bodyLight,
                    color = palette.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (activeTool != null) {
            Spacer(modifier = Modifier.height(8.dp))
            HudButton(text = "কাজ থামান (Stop)", highlighted = true, onClick = onStopTask)
        }

        Spacer(modifier = Modifier.weight(1f))

        // Quick Avatar Switcher Dock (Cats, Rooster, Duck, Rural Animals)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AvatarId.entries.forEach { item ->
                val selected = item == avatar
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) palette.accent.copy(alpha = 0.22f) else palette.surface)
                        .border(
                            width = 1.dp,
                            color = if (selected) palette.accent else palette.divider,
                            shape = RoundedCornerShape(20.dp)
                        )
                        .clickable { onSelectAvatar(item) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = item.labelBn,
                        style = JarvisTypography.labelSmall,
                        color = if (selected) palette.accent else palette.secondary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Direct DeepDrive Command Input Box (Type or speak!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(palette.surface)
                .border(1.dp, palette.divider, RoundedCornerShape(24.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = commandInput,
                onValueChange = { commandInput = it },
                singleLine = true,
                textStyle = JarvisTypography.bodyLight.copy(color = palette.primary),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    if (commandInput.isEmpty()) {
                        Text(
                            text = "যেকোনো কাজ লিখুন (যেমন: ওয়েবসাইট বানাও)...",
                            style = JarvisTypography.bodyLight,
                            color = palette.secondary
                        )
                    }
                    inner()
                },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.accent)
                    .clickable {
                        val txt = commandInput.trim()
                        if (txt.isNotEmpty()) {
                            commandInput = ""
                            onSendTextCommand(txt)
                        }
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "পাঠান",
                    style = JarvisTypography.labelSmall,
                    color = Color(0xFF042F2E)
                )
            }
        }
    }
}

@Composable
private fun HudPill(text: String, accent: Color) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(text = text, style = JarvisTypography.statusMono, color = accent)
    }
}

@Composable
private fun HudButton(text: String, highlighted: Boolean, onClick: () -> Unit) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) palette.accent.copy(alpha = 0.2f) else palette.surface)
            .border(1.dp, if (highlighted) palette.accent else palette.divider, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            style = JarvisTypography.labelSmall,
            color = if (highlighted) palette.accent else palette.primary
        )
    }
}
