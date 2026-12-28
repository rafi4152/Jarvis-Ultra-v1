package com.jarvis.assistant.data

/**
 * Core app-wide constants for wake phrases, Gemini Live models, voices, audio modes, and rural avatars.
 */
object JarvisConstants {
    val WAKE_PHRASES: List<String> = listOf("hey jarvis", "ok jarvis", "jarvis")

    const val DEFAULT_GEMINI_MODEL = "models/gemini-3.1-flash-live-preview"
    const val GEMINI_WS_ENDPOINT =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

    const val DEFAULT_VOICE = "Kore"
    val FEMALE_VOICES: Set<String> = setOf("Kore", "Aoede", "Leda", "Zephyr")
    val ALL_VOICES: List<String> = listOf(
        "Kore",
        "Aoede",
        "Leda",
        "Zephyr",
        "Puck",
        "Charon",
        "Fenrir",
        "Orus"
    )

    const val AUDIO_MODE_STUDIO_HD = "studio_hd"
    const val AUDIO_MODE_CALL_AEC = "call_aec"
}

enum class AvatarId(val id: String, val labelBn: String, val labelEn: String, val group: String) {
    GINGER_CAT("ginger_cat", "কমলা বিড়াল", "Ginger Cat", "cat"),
    WHITE_CAT("white_cat", "সাদা বিড়াল", "White Cat", "cat"),
    TUXEDO_CAT("tuxedo_cat", "কালো বিড়াল", "Tuxedo Cat", "cat"),
    CALICO_CAT("calico_cat", "রঙিন বিড়াল", "Calico Cat", "cat"),
    ROOSTER("rooster", "মোরগ", "Rooster", "bird"),
    DUCK("duck", "হাঁস", "Duck", "bird"),
    PARROT("parrot", "টিয়া পাখি", "Parrot", "bird"),
    COW("cow", "গরু", "Cow", "rural"),
    GOAT("goat", "ছাগল", "Goat", "rural"),
    RABBIT("rabbit", "খরগোশ", "Rabbit", "rural"),
    DOG("dog", "কুকুর", "Dog", "rural"),
    ORB("orb", "অরব (3D)", "3D Orb", "classic");

    companion object {
        fun fromId(id: String?): AvatarId {
            return entries.firstOrNull { it.id == id } ?: GINGER_CAT
        }
    }
}
