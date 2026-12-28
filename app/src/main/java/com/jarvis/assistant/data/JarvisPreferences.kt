package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages encrypted multi-API-key pool (with auto-rotation) and all Jarvis Ultra settings.
 */
class JarvisPreferences(context: Context) {

    private val appContext = context.applicationContext

    private val securePrefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            SECURE_PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var activeKeyIndex: Int = prefs.getInt(KEY_ACTIVE_IDX, 0)

    private val keyCooldownUntil = HashMap<Int, Long>()

    private val _maskedApiKeyFlow = MutableStateFlow(computeMaskedSummary())
    val maskedApiKeyFlow: StateFlow<String> = _maskedApiKeyFlow.asStateFlow()

    private val _hasApiKeyFlow = MutableStateFlow(getApiKeys().isNotEmpty())
    val hasApiKeyFlow: StateFlow<Boolean> = _hasApiKeyFlow.asStateFlow()

    private val _voiceFlow = MutableStateFlow(getVoice())
    val voiceFlow: StateFlow<String> = _voiceFlow.asStateFlow()

    private val _avatarFlow = MutableStateFlow(getAvatar())
    val avatarFlow: StateFlow<AvatarId> = _avatarFlow.asStateFlow()

    private val _modelFlow = MutableStateFlow(getModelId())
    val modelFlow: StateFlow<String> = _modelFlow.asStateFlow()

    private val _audioModeFlow = MutableStateFlow(getAudioMode())
    val audioModeFlow: StateFlow<String> = _audioModeFlow.asStateFlow()

    private val _smartVadFlow = MutableStateFlow(isSmartVadEnabled())
    val smartVadFlow: StateFlow<Boolean> = _smartVadFlow.asStateFlow()

    private val _wakeWordEnabledFlow = MutableStateFlow(isWakeWordEnabled())
    val wakeWordEnabledFlow: StateFlow<Boolean> = _wakeWordEnabledFlow.asStateFlow()

    private val _powerModeFlow = MutableStateFlow(isPowerModeEnabled())
    val powerModeFlow: StateFlow<Boolean> = _powerModeFlow.asStateFlow()

    private val _confirmDestructiveFlow = MutableStateFlow(isConfirmDestructiveEnabled())
    val confirmDestructiveFlow: StateFlow<Boolean> = _confirmDestructiveFlow.asStateFlow()

    private val _isDarkThemeFlow = MutableStateFlow(isDarkTheme())
    val isDarkThemeFlow: StateFlow<Boolean> = _isDarkThemeFlow.asStateFlow()

    private val _banglaUiFlow = MutableStateFlow(isBanglaUi())
    val banglaUiFlow: StateFlow<Boolean> = _banglaUiFlow.asStateFlow()

    private val _floatingOverlayFlow = MutableStateFlow(isFloatingOverlayEnabled())
    val floatingOverlayFlow: StateFlow<Boolean> = _floatingOverlayFlow.asStateFlow()

    private val _floatingOpacityFlow = MutableStateFlow(getFloatingOpacity())
    val floatingOpacityFlow: StateFlow<Float> = _floatingOpacityFlow.asStateFlow()

    private val _idleTimeoutFlow = MutableStateFlow(getIdleTimeoutSec())
    val idleTimeoutFlow: StateFlow<Int> = _idleTimeoutFlow.asStateFlow()

    init {
        val keys = getApiKeys()
        if (activeKeyIndex >= keys.size) activeKeyIndex = 0
        DebugLogger.updateKeyInfo(activeKeyIndex, keys.size)
    }

    /** Returns all saved non-blank Gemini API keys (one per line in encrypted storage). */
    fun getApiKeys(): List<String> {
        val pool = securePrefs.getString(KEY_API_POOL, null).orEmpty()
        val legacySingle = securePrefs.getString(KEY_API_KEY, null).orEmpty()
        val raw = if (pool.isNotBlank()) pool else legacySingle
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
    }

    fun getRawApiPoolText(): String = getApiKeys().joinToString("\n")

    fun getApiKey(): String? {
        val keys = getApiKeys()
        if (keys.isEmpty()) return null
        val now = System.currentTimeMillis()
        val safeIdx = activeKeyIndex.coerceIn(0, keys.lastIndex)
        if ((keyCooldownUntil[safeIdx] ?: 0L) <= now) {
            return keys[safeIdx]
        }
        // Try to pick a non-cooldown key
        for (i in keys.indices) {
            val idx = (safeIdx + i) % keys.size
            if ((keyCooldownUntil[idx] ?: 0L) <= now) {
                activeKeyIndex = idx
                prefs.edit().putInt(KEY_ACTIVE_IDX, idx).apply()
                DebugLogger.updateKeyInfo(idx, keys.size)
                return keys[idx]
            }
        }
        return keys[safeIdx]
    }

    fun getActiveKeySlot(): Int = activeKeyIndex

    /** Marks current key as rate-limited (cooldown 65s) and rotates to next key if available. */
    fun rotateKeyOnQuotaError(): String? {
        val keys = getApiKeys()
        if (keys.isEmpty()) return null
        keyCooldownUntil[activeKeyIndex] = System.currentTimeMillis() + 65_000L
        if (keys.size == 1) return null
        val next = (activeKeyIndex + 1) % keys.size
        activeKeyIndex = next
        prefs.edit().putInt(KEY_ACTIVE_IDX, next).apply()
        refreshKeyFlows()
        DebugLogger.w("KEYPOOL", "Rotated to API key ${next + 1}/${keys.size} due to quota/429")
        return keys[next]
    }

    fun setApiKeysFromMultiline(rawText: String) {
        val cleaned = rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        if (cleaned.isEmpty()) {
            clearApiKey()
            return
        }
        securePrefs.edit()
            .putString(KEY_API_POOL, cleaned.joinToString("\n"))
            .putString(KEY_API_KEY, cleaned.first())
            .apply()
        activeKeyIndex = 0
        keyCooldownUntil.clear()
        prefs.edit().putInt(KEY_ACTIVE_IDX, 0).apply()
        refreshKeyFlows()
    }

    fun clearApiKey() {
        securePrefs.edit()
            .remove(KEY_API_POOL)
            .remove(KEY_API_KEY)
            .apply()
        activeKeyIndex = 0
        keyCooldownUntil.clear()
        refreshKeyFlows()
    }

    fun getVoice(): String {
        val saved = prefs.getString(KEY_VOICE, JarvisConstants.DEFAULT_VOICE)
        return if (saved != null && saved in JarvisConstants.ALL_VOICES) saved else JarvisConstants.DEFAULT_VOICE
    }

    fun setVoice(voiceName: String) {
        if (voiceName !in JarvisConstants.ALL_VOICES) return
        prefs.edit().putString(KEY_VOICE, voiceName).apply()
        _voiceFlow.value = voiceName
    }

    fun getAvatar(): AvatarId = AvatarId.fromId(prefs.getString(KEY_AVATAR, AvatarId.GINGER_CAT.id))

    fun setAvatar(avatar: AvatarId) {
        prefs.edit().putString(KEY_AVATAR, avatar.id).apply()
        _avatarFlow.value = avatar
    }

    fun getModelId(): String {
        val saved = prefs.getString(KEY_MODEL, JarvisConstants.DEFAULT_GEMINI_MODEL)?.trim().orEmpty()
        return saved.ifBlank { JarvisConstants.DEFAULT_GEMINI_MODEL }
    }

    fun setModelId(model: String) {
        val clean = model.trim().ifBlank { JarvisConstants.DEFAULT_GEMINI_MODEL }
        prefs.edit().putString(KEY_MODEL, clean).apply()
        _modelFlow.value = clean
    }

    fun getAudioMode(): String = prefs.getString(KEY_AUDIO_MODE, JarvisConstants.AUDIO_MODE_STUDIO_HD)
        ?: JarvisConstants.AUDIO_MODE_STUDIO_HD

    fun setAudioMode(mode: String) {
        val valid = if (mode == JarvisConstants.AUDIO_MODE_CALL_AEC) {
            JarvisConstants.AUDIO_MODE_CALL_AEC
        } else {
            JarvisConstants.AUDIO_MODE_STUDIO_HD
        }
        prefs.edit().putString(KEY_AUDIO_MODE, valid).apply()
        _audioModeFlow.value = valid
    }

    fun isSmartVadEnabled(): Boolean = prefs.getBoolean(KEY_SMART_VAD, true)

    fun setSmartVadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMART_VAD, enabled).apply()
        _smartVadFlow.value = enabled
    }

    fun isWakeWordEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_WORD, true)

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
        _wakeWordEnabledFlow.value = enabled
    }

    fun isPowerModeEnabled(): Boolean = prefs.getBoolean(KEY_POWER_MODE, true)

    fun setPowerModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_POWER_MODE, enabled).apply()
        _powerModeFlow.value = enabled
    }

    fun isConfirmDestructiveEnabled(): Boolean = prefs.getBoolean(KEY_CONFIRM_DESTRUCTIVE, true)

    fun setConfirmDestructiveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONFIRM_DESTRUCTIVE, enabled).apply()
        _confirmDestructiveFlow.value = enabled
    }

    fun isDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)

    fun setDarkTheme(isDark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, isDark).apply()
        _isDarkThemeFlow.value = isDark
    }

    fun isBanglaUi(): Boolean = prefs.getBoolean(KEY_BANGLA_UI, true)

    fun setBanglaUi(bangla: Boolean) {
        prefs.edit().putBoolean(KEY_BANGLA_UI, bangla).apply()
        _banglaUiFlow.value = bangla
    }

    fun isFloatingOverlayEnabled(): Boolean = prefs.getBoolean(KEY_FLOATING_OVERLAY, false)

    fun setFloatingOverlayEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_FLOATING_OVERLAY, enabled).apply()
        _floatingOverlayFlow.value = enabled
    }

    fun getFloatingOpacity(): Float = prefs.getFloat(KEY_FLOATING_OPACITY, 0.88f).coerceIn(0.20f, 1.0f)

    fun setFloatingOpacity(alpha: Float) {
        val clamped = alpha.coerceIn(0.20f, 1.0f)
        prefs.edit().putFloat(KEY_FLOATING_OPACITY, clamped).apply()
        _floatingOpacityFlow.value = clamped
    }

    fun getIdleTimeoutSec(): Int = prefs.getInt(KEY_IDLE_TIMEOUT_SEC, 14).coerceIn(8, 60)

    fun setIdleTimeoutSec(seconds: Int) {
        val clamped = seconds.coerceIn(8, 60)
        prefs.edit().putInt(KEY_IDLE_TIMEOUT_SEC, clamped).apply()
        _idleTimeoutFlow.value = clamped
    }

    fun getUserName(): String = prefs.getString(KEY_USER_NAME, "")?.trim().orEmpty()

    fun setUserName(name: String) {
        prefs.edit().putString(KEY_USER_NAME, name.trim()).apply()
    }

    fun getLanguage(): String = prefs.getString(KEY_LANGUAGE, "auto")?.trim().orEmpty().ifBlank { "auto" }

    fun hasShownBatteryPrompt(): Boolean = prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)

    fun markBatteryPromptShown() {
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    private fun refreshKeyFlows() {
        val keys = getApiKeys()
        _maskedApiKeyFlow.value = computeMaskedSummary()
        _hasApiKeyFlow.value = keys.isNotEmpty()
        DebugLogger.updateKeyInfo(activeKeyIndex.coerceIn(0, (keys.size - 1).coerceAtLeast(0)), keys.size)
    }

    private fun computeMaskedSummary(): String {
        val keys = getApiKeys()
        if (keys.isEmpty()) return "not set"
        val cur = keys[activeKeyIndex.coerceIn(0, keys.lastIndex)]
        val tail = if (cur.length <= 4) "****" else "••••${cur.takeLast(4)}"
        return if (keys.size == 1) tail else "$tail (${keys.size} keys)"
    }

    companion object {
        private const val SECURE_PREFS_NAME = "jarvis_secure_prefs"
        private const val SETTINGS_PREFS_NAME = "jarvis_ultra_settings"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_API_POOL = "gemini_api_pool"
        private const val KEY_ACTIVE_IDX = "active_key_idx"
        private const val KEY_VOICE = "selected_voice"
        private const val KEY_AVATAR = "selected_avatar"
        private const val KEY_MODEL = "gemini_model_id"
        private const val KEY_AUDIO_MODE = "audio_mode"
        private const val KEY_SMART_VAD = "smart_vad_enabled"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
        private const val KEY_POWER_MODE = "power_mode_enabled"
        private const val KEY_CONFIRM_DESTRUCTIVE = "confirm_destructive"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_BANGLA_UI = "bangla_ui"
        private const val KEY_FLOATING_OVERLAY = "floating_overlay_enabled"
        private const val KEY_FLOATING_OPACITY = "floating_opacity"
        private const val KEY_IDLE_TIMEOUT_SEC = "idle_timeout_sec"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_BATTERY_PROMPT_SHOWN = "battery_prompt_shown"
    }
}
