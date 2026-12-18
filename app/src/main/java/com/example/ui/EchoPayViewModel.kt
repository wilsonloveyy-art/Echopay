package com.example.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiParsedPayment
import com.example.ai.EchoPayAiRepository
import com.example.audio.PaymentNotificationParser
import com.example.audio.SoundboxAudioEngine
import com.example.data.AlertSource
import com.example.data.EchoPayDatabase
import com.example.data.PaymentAlert
import com.example.data.PaymentRepository
import com.example.data.SettingsRepository
import com.example.data.SoundboxSettings
import com.example.data.SupportedCurrency
import com.example.data.ThemeMode
import com.example.data.VoiceLanguage
import com.example.data.VoiceTone
import com.example.service.PaymentNotificationListenerService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "EchoPayViewModel"

enum class EchoPayTab(val label: String) {
    SOUNDBOX("Soundbox"),
    HISTORY("History"),
    INSIGHTS("Insights"),
    SETTINGS("Settings")
}

sealed interface AiInsightState {
    data object Idle : AiInsightState
    data object Loading : AiInsightState
    data class Streaming(val text: String) : AiInsightState
    data class Success(val text: String) : AiInsightState
    data class Error(val message: String) : AiInsightState
}

sealed interface AiParseState {
    data object Idle : AiParseState
    data object Loading : AiParseState
    data class Success(val result: AiParsedPayment, val savedAlertId: Long?) : AiParseState
    data class Error(val message: String) : AiParseState
}

sealed interface AiScriptState {
    data object Idle : AiScriptState
    data object Loading : AiScriptState
    data class Success(val script: String) : AiScriptState
    data class Error(val message: String) : AiScriptState
}

class EchoPayViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val paymentRepository = PaymentRepository(
        EchoPayDatabase.getInstance(appContext).paymentAlertDao()
    )
    private val settingsRepository = SettingsRepository(appContext)
    private val audioEngine = SoundboxAudioEngine.getInstance(appContext)
    private val aiRepository = EchoPayAiRepository()

    val settings: StateFlow<SoundboxSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SoundboxSettings()
        )

    val alerts: StateFlow<List<PaymentAlert>> = paymentRepository.allAlerts
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    val isSpeaking: StateFlow<Boolean> = audioEngine.isSpeaking
    val ttsStatus: StateFlow<String> = audioEngine.ttsStatus
    val lastSpokenLine: StateFlow<String> = audioEngine.lastSpokenLine

    private val _selectedTab = MutableStateFlow(EchoPayTab.SOUNDBOX)
    val selectedTab: StateFlow<EchoPayTab> = _selectedTab.asStateFlow()

    private val _notificationAccessGranted = MutableStateFlow(
        PaymentNotificationListenerService.isNotificationAccessEnabled(appContext)
    )
    val notificationAccessGranted: StateFlow<Boolean> = _notificationAccessGranted.asStateFlow()

    private val _insightState = MutableStateFlow<AiInsightState>(AiInsightState.Idle)
    val insightState: StateFlow<AiInsightState> = _insightState.asStateFlow()

    private val _parseState = MutableStateFlow<AiParseState>(AiParseState.Idle)
    val parseState: StateFlow<AiParseState> = _parseState.asStateFlow()

    private val _scriptState = MutableStateFlow<AiScriptState>(AiScriptState.Idle)
    val scriptState: StateFlow<AiScriptState> = _scriptState.asStateFlow()

    fun selectTab(tab: EchoPayTab) {
        _selectedTab.value = tab
    }

    fun refreshNotificationAccess() {
        _notificationAccessGranted.value =
            PaymentNotificationListenerService.isNotificationAccessEnabled(appContext)
    }

    fun triggerTestAlert(
        amount: Double,
        senderName: String,
        paymentApp: String,
        currencyCode: String
    ) {
        viewModelScope.launch {
            val currentSettings = settings.value
            val cleanSender = senderName.trim().ifBlank { "Customer" }
            val cleanApp = paymentApp.trim().ifBlank { "Google Pay" }
            val script = PaymentNotificationParser.buildDefaultAnnouncement(
                amount = amount,
                currencyCode = currencyCode,
                senderName = cleanSender,
                paymentApp = cleanApp,
                settings = currentSettings
            )
            val alert = PaymentAlert(
                amount = amount,
                currency = currencyCode,
                senderName = cleanSender,
                paymentApp = cleanApp,
                referenceId = "TEST${System.currentTimeMillis().toString().takeLast(8)}",
                rawText = "Simulated payment test: ${PaymentNotificationParser.formatAmount(amount, currencyCode)} received from $cleanSender via $cleanApp.",
                announcementText = script,
                source = AlertSource.TEST.name,
                timestamp = System.currentTimeMillis(),
                announced = true
            )
            paymentRepository.insert(alert)
            audioEngine.announce(script, currentSettings)
        }
    }

    fun replayAlert(alert: PaymentAlert) {
        val currentSettings = settings.value
        val script = alert.announcementText.ifBlank {
            PaymentNotificationParser.buildDefaultAnnouncement(
                amount = alert.amount,
                currencyCode = alert.currency,
                senderName = alert.senderName,
                paymentApp = alert.paymentApp,
                settings = currentSettings
            )
        }
        audioEngine.announce(script, currentSettings)
    }

    fun previewVoice() {
        val currentSettings = settings.value
        val sampleScript = PaymentNotificationParser.buildDefaultAnnouncement(
            amount = 500.0,
            currencyCode = currentSettings.currency.code,
            senderName = "Aarav",
            paymentApp = "Google Pay",
            settings = currentSettings
        )
        audioEngine.announce(sampleScript, currentSettings)
    }

    fun stopSpeaking() {
        audioEngine.stopSpeaking()
    }

    fun speakText(text: String) {
        if (text.isNotBlank()) {
            audioEngine.announce(text, settings.value)
        }
    }

    fun parseWithAi(rawText: String, autoSaveAndAnnounce: Boolean) {
        if (rawText.isBlank()) {
            _parseState.value = AiParseState.Error("Paste a payment SMS or notification first.")
            return
        }
        viewModelScope.launch {
            _parseState.value = AiParseState.Loading
            try {
                val currentSettings = settings.value
                val parsed = aiRepository.parsePaymentNotification(rawText.trim(), currentSettings)
                var savedId: Long? = null
                if (autoSaveAndAnnounce && parsed.isPaymentReceived && parsed.amount > 0.0) {
                    val script = parsed.announcementScript.ifBlank {
                        PaymentNotificationParser.buildDefaultAnnouncement(
                            amount = parsed.amount,
                            currencyCode = parsed.currency,
                            senderName = parsed.senderName,
                            paymentApp = parsed.paymentApp,
                            settings = currentSettings
                        )
                    }
                    savedId = paymentRepository.insert(
                        PaymentAlert(
                            amount = parsed.amount,
                            currency = parsed.currency,
                            senderName = parsed.senderName,
                            paymentApp = parsed.paymentApp,
                            referenceId = parsed.referenceId,
                            rawText = rawText.trim(),
                            announcementText = script,
                            source = AlertSource.AI_PARSED.name,
                            timestamp = System.currentTimeMillis(),
                            announced = true
                        )
                    )
                    audioEngine.announce(script, currentSettings)
                }
                _parseState.value = AiParseState.Success(parsed, savedId)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI notification parse timed out", e)
                _parseState.value = AiParseState.Error("AI parsing timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI notification parse failed", e)
                _parseState.value = AiParseState.Error(
                    e.localizedMessage ?: "Failed to parse notification with AI."
                )
            }
        }
    }

    fun resetParseState() {
        _parseState.value = AiParseState.Idle
    }

    fun enhanceAnnouncementWithAi(alert: PaymentAlert, speakAfter: Boolean = true) {
        viewModelScope.launch {
            _scriptState.value = AiScriptState.Loading
            try {
                val currentSettings = settings.value
                val script = aiRepository.composeAnnouncement(alert, currentSettings)
                paymentRepository.updateAnnouncement(alert.id, script, announced = true)
                _scriptState.value = AiScriptState.Success(script)
                if (speakAfter) {
                    audioEngine.announce(script, currentSettings)
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI announcement script timed out", e)
                _scriptState.value = AiScriptState.Error("Voice script generation timed out.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI announcement script failed", e)
                _scriptState.value = AiScriptState.Error(
                    e.localizedMessage ?: "Failed to generate AI announcement."
                )
            }
        }
    }

    fun resetScriptState() {
        _scriptState.value = AiScriptState.Idle
    }

    fun generateDailyInsights() {
        val currentAlerts = alerts.value
        if (currentAlerts.isEmpty()) {
            _insightState.value = AiInsightState.Error(
                "Record a payment alert or trigger a Test Alert first so EchoPay can analyze your collections."
            )
            return
        }
        viewModelScope.launch {
            _insightState.value = AiInsightState.Loading
            try {
                var finalText = ""
                aiRepository.streamEarningsInsights(currentAlerts, settings.value).collect { chunk ->
                    finalText = chunk
                    if (chunk.isNotBlank()) {
                        _insightState.value = AiInsightState.Streaming(chunk)
                    }
                }
                if (finalText.isNotBlank()) {
                    _insightState.value = AiInsightState.Success(finalText)
                } else {
                    _insightState.value = AiInsightState.Error("AI returned an empty insight report.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI insights timed out", e)
                _insightState.value = AiInsightState.Error("Insights generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI insights failed", e)
                _insightState.value = AiInsightState.Error(
                    e.localizedMessage ?: "Failed to generate AI insights."
                )
            }
        }
    }

    fun deleteAlert(id: Long) {
        viewModelScope.launch {
            paymentRepository.deleteById(id)
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            paymentRepository.clearAll()
        }
    }

    // Settings updates
    fun setListeningEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setListeningEnabled(enabled) }
    }

    fun setShopName(name: String) {
        viewModelScope.launch { settingsRepository.setShopName(name) }
    }

    fun setCurrency(currency: SupportedCurrency) {
        viewModelScope.launch { settingsRepository.setCurrency(currency) }
    }

    fun setVoiceLanguage(language: VoiceLanguage) {
        viewModelScope.launch { settingsRepository.setVoiceLanguage(language) }
    }

    fun setVoiceTone(tone: VoiceTone) {
        viewModelScope.launch { settingsRepository.setVoiceTone(tone) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { settingsRepository.setSpeechRate(rate) }
    }

    fun setPitch(pitch: Float) {
        viewModelScope.launch { settingsRepository.setPitch(pitch) }
    }

    fun setChimeEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setChimeEnabled(enabled) }
    }

    fun setRepeatAnnouncement(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setRepeatAnnouncement(enabled) }
    }

    fun setAnnounceSender(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAnnounceSender(enabled) }
    }

    fun setMinAmount(amount: Double) {
        viewModelScope.launch { settingsRepository.setMinAmount(amount) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun toggleAppPackage(packageName: String) {
        viewModelScope.launch { settingsRepository.toggleAppPackage(packageName) }
    }

    fun acceptDisclosure() {
        viewModelScope.launch { settingsRepository.setDisclosureAccepted(true) }
    }

    fun setHasSkippedLogin(skipped: Boolean) {
        viewModelScope.launch { settingsRepository.setHasSkippedLogin(skipped) }
    }
}
