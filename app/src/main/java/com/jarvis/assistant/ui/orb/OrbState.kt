package com.jarvis.assistant.ui.orb

enum class OrbState {
    STANDBY,
    LISTENING,
    THINKING,
    SPEAKING;

    fun statusLabelBn(): String = when (this) {
        STANDBY -> "প্রস্তুত • ট্যাপ করুন বা \"Hey Jarvis\" বলুন"
        LISTENING -> "শুনছি..."
        THINKING -> "কাজ করছি..."
        SPEAKING -> "বলছি..."
    }

    fun statusLabelEn(): String = name.lowercase()
}
