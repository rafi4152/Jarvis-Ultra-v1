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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import com.jarvis.assistant.live.VoicePreviewPlayer
import com.jarvis.assistant.ui.theme.JarvisTypography
import com.jarvis.assistant.ui.theme.LocalJarvisPalette

@Composable
fun VoicePickerScreen(
    prefs: JarvisPreferences,
    selectedVoice: String,
    onSelectVoice: (String) -> Unit,
    onBack: () -> Unit
) {
    val palette = LocalJarvisPalette.current
    val context = LocalContext.current
    val player = remember { VoicePreviewPlayer(context, prefs) }
    var playingVoice by remember { mutableStateOf<String?>(null) }
    var errorNote by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { player.stop() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        SettingsTopBar(title = "ভয়েস বেছে নিন", backLabel = "ফিরুন", onBack = onBack)
        if (errorNote != null) {
            Text(text = errorNote!!, style = JarvisTypography.labelSmall, color = palette.accent)
            Spacer(modifier = Modifier.height(6.dp))
        }

        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(JarvisConstants.ALL_VOICES) { voice ->
                val isSelected = voice == selectedVoice
                val isPlaying = playingVoice == voice
                val genderTag = if (voice in JarvisConstants.FEMALE_VOICES) "নারী" else "পুরুষ"

                HairlineDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectVoice(voice) }
                        .padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$voice ($genderTag)" + if (isSelected) " ✓" else "",
                        style = JarvisTypography.bodyLight,
                        color = if (isSelected) palette.accent else palette.primary
                    )
                    Text(
                        text = if (isPlaying) "বাজছে..." else "শুনুন",
                        style = JarvisTypography.statusMono,
                        color = palette.accent,
                        modifier = Modifier
                            .clickable {
                                errorNote = null
                                onSelectVoice(voice)
                                player.playPreview(
                                    voiceName = voice,
                                    onState = { playingVoice = it },
                                    onError = { errorNote = it }
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
