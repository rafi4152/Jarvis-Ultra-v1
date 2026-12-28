package com.jarvis.assistant.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun DebugConsoleScreen(onBack: () -> Unit) {
    val palette = LocalJarvisPalette.current
    val clipboard = LocalClipboardManager.current
    val logs by DebugLogger.logsFlow.collectAsState()
    val telemetry by DebugLogger.telemetryFlow.collectAsState()
    var copiedNote by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        SettingsTopBar(title = "ডিবাগ কনসোল", backLabel = "ফিরুন", onBack = onBack)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.surface)
                .border(1.dp, palette.divider, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Text(
                text = "Root: ${telemetry.rootStatus} | WS: ${telemetry.lastWsStatus}\n" +
                    "Keys: ${telemetry.activeKeyIndex + 1}/${telemetry.totalKeys} | VAD Saved: ${telemetry.vadSavePercent}%\n" +
                    "Tools: ${telemetry.toolCallCount} (Last ${telemetry.lastToolMs}ms) | Sessions: ${telemetry.sessionCount}",
                style = JarvisTypography.statusMono,
                color = palette.accent
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accent)
                    .clickable {
                        clipboard.setText(AnnotatedString(DebugLogger.exportText()))
                        copiedNote = true
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(if (copiedNote) "কপি হয়েছে!" else "রিপোর্ট কপি", style = JarvisTypography.labelSmall, color = androidx.compose.ui.graphics.Color(0xFF042F2E))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.divider, RoundedCornerShape(10.dp))
                    .clickable { DebugLogger.clear(); DebugLogger.clearLastCrash(); copiedNote = false }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text("লগ মুছুন", style = JarvisTypography.labelSmall, color = palette.primary)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(logs.reversed()) { entry ->
                Text(
                    text = entry.format(),
                    style = JarvisTypography.statusMono,
                    color = if (entry.level == "E") androidx.compose.ui.graphics.Color(0xFFF87171) else palette.secondary,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
            }
        }
    }
}
