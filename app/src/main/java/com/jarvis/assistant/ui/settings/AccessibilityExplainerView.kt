package com.jarvis.assistant.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun AccessibilityExplainerView(onBack: () -> Unit) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        SettingsTopBar(title = "ফোন কন্ট্রোল সেটআপ", backLabel = "ফিরুন", onBack = onBack)
        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "১. Android 13+ ফোনে আগে নিচের 'অ্যাপ ইনফো' বাটনে চাপুন -> উপরে ডানে ৩ ডট (⋮) -> Allow restricted settings চালু করুন।\n\n২. এরপর 'Accessibility খুলুন' বাটনে চাপুন -> Installed Apps -> Jarvis Ultra চালু করে দিন।",
            style = JarvisTypography.bodyLight,
            color = palette.primary
        )

        Spacer(modifier = Modifier.height(24.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.divider, RoundedCornerShape(12.dp))
                    .clickable {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        runCatching { context.startActivity(intent) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text("অ্যাপ ইনফো", style = JarvisTypography.labelSmall, color = palette.primary)
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.accent)
                    .clickable {
                        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text("Accessibility খুলুন", style = JarvisTypography.labelSmall, color = androidx.compose.ui.graphics.Color(0xFF042F2E))
            }
        }
    }
}
