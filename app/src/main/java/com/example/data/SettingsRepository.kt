package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "echopay_settings"
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val LISTENING_ENABLED = booleanPreferencesKey("listening_enabled")
        val SHOP_NAME = stringPreferencesKey("shop_name")
        val CURRENCY = stringPreferencesKey("currency")
        val VOICE_LANGUAGE = stringPreferencesKey("voice_language")
        val VOICE_TONE = stringPreferencesKey("voice_tone")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val PITCH = floatPreferencesKey("pitch")
        val CHIME_ENABLED = booleanPreferencesKey("chime_enabled")
        val REPEAT_ANNOUNCEMENT = booleanPreferencesKey("repeat_announcement")
        val ANNOUNCE_SENDER = booleanPreferencesKey("announce_sender")
        val MIN_AMOUNT = doublePreferencesKey("min_amount")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ENABLED_APPS = stringSetPreferencesKey("enabled_apps")
        val DISCLOSURE_ACCEPTED = booleanPreferencesKey("disclosure_accepted")
        val HAS_SKIPPED_LOGIN = booleanPreferencesKey("has_skipped_login")
    }

    private val defaultAppSet = DEFAULT_PAYMENT_APPS.map { it.packageName }.toSet()

    val settingsFlow: Flow<SoundboxSettings> = context.settingsDataStore.data.map { prefs ->
        SoundboxSettings(
            isListeningEnabled = prefs[Keys.LISTENING_ENABLED] ?: true,
            shopName = prefs[Keys.SHOP_NAME] ?: "My Counter",
            currency = SupportedCurrency.fromCode(prefs[Keys.CURRENCY] ?: SupportedCurrency.INR.code),
            voiceLanguage = VoiceLanguage.fromTag(prefs[Keys.VOICE_LANGUAGE] ?: VoiceLanguage.EN_IN.tag),
            voiceTone = runCatching {
                VoiceTone.valueOf(prefs[Keys.VOICE_TONE] ?: VoiceTone.CLEAR.name)
            }.getOrDefault(VoiceTone.CLEAR),
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
            pitch = prefs[Keys.PITCH] ?: 1.0f,
            chimeEnabled = prefs[Keys.CHIME_ENABLED] ?: true,
            repeatAnnouncement = prefs[Keys.REPEAT_ANNOUNCEMENT] ?: false,
            announceSender = prefs[Keys.ANNOUNCE_SENDER] ?: true,
            minAmountToAnnounce = prefs[Keys.MIN_AMOUNT] ?: 0.0,
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name)
            }.getOrDefault(ThemeMode.SYSTEM),
            enabledAppPackages = prefs[Keys.ENABLED_APPS] ?: defaultAppSet,
            disclosureAccepted = prefs[Keys.DISCLOSURE_ACCEPTED] ?: false,
            hasSkippedLogin = prefs[Keys.HAS_SKIPPED_LOGIN] ?: false
        )
    }

    suspend fun setListeningEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.LISTENING_ENABLED] = enabled }
    }

    suspend fun setShopName(name: String) {
        context.settingsDataStore.edit { it[Keys.SHOP_NAME] = name.trim().ifBlank { "My Counter" } }
    }

    suspend fun setCurrency(currency: SupportedCurrency) {
        context.settingsDataStore.edit { it[Keys.CURRENCY] = currency.code }
    }

    suspend fun setVoiceLanguage(language: VoiceLanguage) {
        context.settingsDataStore.edit { it[Keys.VOICE_LANGUAGE] = language.tag }
    }

    suspend fun setVoiceTone(tone: VoiceTone) {
        context.settingsDataStore.edit { it[Keys.VOICE_TONE] = tone.name }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.settingsDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.5f) }
    }

    suspend fun setPitch(pitch: Float) {
        context.settingsDataStore.edit { it[Keys.PITCH] = pitch.coerceIn(0.7f, 1.4f) }
    }

    suspend fun setChimeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.CHIME_ENABLED] = enabled }
    }

    suspend fun setRepeatAnnouncement(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.REPEAT_ANNOUNCEMENT] = enabled }
    }

    suspend fun setAnnounceSender(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.ANNOUNCE_SENDER] = enabled }
    }

    suspend fun setMinAmount(amount: Double) {
        context.settingsDataStore.edit { it[Keys.MIN_AMOUNT] = amount.coerceAtLeast(0.0) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun toggleAppPackage(packageName: String) {
        context.settingsDataStore.edit { prefs ->
            val current = (prefs[Keys.ENABLED_APPS] ?: defaultAppSet).toMutableSet()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.ENABLED_APPS] = current
        }
    }

    suspend fun setDisclosureAccepted(accepted: Boolean) {
        context.settingsDataStore.edit { it[Keys.DISCLOSURE_ACCEPTED] = accepted }
    }

    suspend fun setHasSkippedLogin(skipped: Boolean) {
        context.settingsDataStore.edit { it[Keys.HAS_SKIPPED_LOGIN] = skipped }
    }
}
