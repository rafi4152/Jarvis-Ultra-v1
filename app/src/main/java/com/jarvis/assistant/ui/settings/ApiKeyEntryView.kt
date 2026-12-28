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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.live.GeminiLiveClient
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette
import kotlinx.coroutines.launch

@Composable
fun ApiKeyEntryView(
    initialPoolText: String,
    initialModelId: String,
    onSave: (poolText: String, modelId: String) -> Unit,
    onClear: () -> Unit,
    onCancel: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var poolText by remember { mutableStateOf(initialPoolText) }
    var modelId by remember { mutableStateOf(initialModelId) }
    var testStatus by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        SettingsTopBar(title = "Gemini API Key পুল", backLabel = "বাতিল", onBack = onCancel)
        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "প্রতি লাইনে একটি করে একাধিক ফ্রি Gemini API Key দিন। একটির লিমিট শেষ হলে অটোমেটিক পরের কি চালু হবে!",
            style = JarvisTypography.labelSmall,
            color = palette.secondary
        )

        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(palette.surface)
                .border(1.dp, palette.divider, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            BasicTextField(
                value = poolText,
                onValueChange = { poolText = it; testStatus = null },
                textStyle = JarvisTypography.statusMono.copy(color = palette.primary),
                cursorBrush = SolidColor(palette.accent),
                decorationBox = { inner ->
                    if (poolText.isEmpty()) {
                        Text("AIzaSy... (লাইন ১)\nAIzaSy... (লাইন ২ - অপশনাল)", style = JarvisTypography.statusMono, color = palette.secondary)
                    }
                    inner()
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text("মডেল আইডি (Model ID):", style = JarvisTypography.labelSmall, color = palette.secondary)
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.surface)
                .border(1.dp, palette.divider, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            BasicTextField(
                value = modelId,
                onValueChange = { modelId = it },
                singleLine = true,
                textStyle = JarvisTypography.statusMono.copy(color = palette.primary),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionBtn("পেস্ট") {
                val clip = clipboard.getText()?.text.orEmpty().trim()
                if (clip.isNotEmpty()) {
                    poolText = if (poolText.isBlank()) clip else "$poolText\n$clip"
                }
            }
            ActionBtn("টেস্ট") {
                val firstKey = poolText.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
                if (firstKey.isEmpty()) {
                    testStatus = "আগে কি দিন"
                } else {
                    testStatus = "চেক হচ্ছে..."
                    scope.launch {
                        val ok = GeminiLiveClient.testConnection(firstKey, modelId)
                        testStatus = if (ok) "কানেকশন সফল (OK)" else "ফেইল্ড (কি বা মডেল চেক করুন)"
                    }
                }
            }
            ActionBtn("মুছুন") {
                poolText = ""
                onClear()
                testStatus = "মুছে ফেলা হয়েছে"
            }
            ActionBtn("সেভ", primary = true) {
                onSave(poolText, modelId)
            }
        }

        if (testStatus != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Text(text = testStatus!!, style = JarvisTypography.bodyLight, color = palette.accent)
        }
    }
}

@Composable
private fun ActionBtn(text: String, primary: Boolean = false, onClick: () -> Unit) {
    val palette = LocalJarvisPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) palette.accent else palette.surface)
            .border(1.dp, if (primary) palette.accent else palette.divider, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            style = JarvisTypography.labelSmall,
            color = if (primary) androidx.compose.ui.graphics.Color(0xFF042F2E) else palette.primary
        )
    }
}
