package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.data.SoundboxSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

private const val TAG = "SoundboxAudioEngine"

class SoundboxAudioEngine private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var tts: TextToSpeech? = null
    private var isTtsReady = false
    private val pendingQueue = mutableListOf<PendingSpeech>()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _ttsStatus = MutableStateFlow("Initializing voice…")
    val ttsStatus: StateFlow<String> = _ttsStatus.asStateFlow()

    private val _lastSpokenLine = MutableStateFlow("")
    val lastSpokenLine: StateFlow<String> = _lastSpokenLine.asStateFlow()

    private data class PendingSpeech(
        val text: String,
        val settings: SoundboxSettings
    )

    init {
        initTts()
    }

    private fun initTts() {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    isTtsReady = true
                    _ttsStatus.value = "Voice ready"
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                            Log.w(TAG, "TTS error code: $errorCode")
                        }
                    })
                    synchronized(pendingQueue) {
                        val copy = pendingQueue.toList()
                        pendingQueue.clear()
                        copy.forEach { speakInternal(it.text, it.settings) }
                    }
                } else {
                    isTtsReady = false
                    _ttsStatus.value = "Voice engine unavailable"
                    Log.w(TAG, "TTS initialization failed with status=$status")
                }
            }
        } catch (e: Exception) {
            isTtsReady = false
            _ttsStatus.value = "Voice engine unavailable"
            Log.e(TAG, "Exception initializing TTS", e)
        }
    }

    fun announce(text: String, settings: SoundboxSettings) {
        _lastSpokenLine.value = text
        scope.launch {
            _isSpeaking.value = true
            vibratePulse()
            if (settings.chimeEnabled) {
                playPaymentChime()
                delay(180)
            }
            if (isTtsReady) {
                speakInternal(text, settings)
                if (settings.repeatAnnouncement) {
                    delay(1800)
                    speakInternal(text, settings, flush = false)
                }
            } else {
                synchronized(pendingQueue) {
                    pendingQueue.add(PendingSpeech(text, settings))
                }
                // Show visual speaking animation briefly even if TTS engine is slow/headless
                delay(1400)
                if (!isTtsReady) {
                    _isSpeaking.value = false
                }
            }
        }
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    private fun speakInternal(text: String, settings: SoundboxSettings, flush: Boolean = true) {
        val engine = tts ?: return
        val locale = Locale.forLanguageTag(settings.voiceLanguage.tag)
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.US)
        }
        engine.setSpeechRate(settings.speechRate.coerceIn(0.6f, 1.5f))
        engine.setPitch(settings.pitch.coerceIn(0.7f, 1.4f))

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val mode = if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        engine.speak(text, mode, params, UUID.randomUUID().toString())
    }

    private fun playPaymentChime() {
        try {
            val sampleRate = 22050
            val durationMs = 460
            val numSamples = (sampleRate * durationMs) / 1000
            val buffer = ShortArray(numSamples)

            // Crisp ascending two-note fintech bell chime (E5 -> B5)
            val note1Freq = 659.25
            val note2Freq = 987.77
            val splitSample = (sampleRate * 140) / 1000

            for (i in 0 until numSamples) {
                val sample = if (i < splitSample) {
                    val t = i.toDouble() / sampleRate
                    val env = exp(-t * 9.0) * (1.0 - exp(-t * 140.0))
                    (sin(2.0 * PI * note1Freq * t) + 0.25 * sin(4.0 * PI * note1Freq * t)) * env * 0.65
                } else {
                    val t = (i - splitSample).toDouble() / sampleRate
                    val env = exp(-t * 6.2) * (1.0 - exp(-t * 160.0))
                    (sin(2.0 * PI * note2Freq * t) + 0.3 * sin(4.0 * PI * note2Freq * t)) * env * 0.72
                }
                buffer[i] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(buffer.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(buffer, 0, buffer.size)
            track.play()
            Thread.sleep((durationMs + 60).toLong())
            track.stop()
            track.release()
        } catch (e: Exception) {
            Log.w(TAG, "Unable to play payment chime", e)
        }
    }

    private fun vibratePulse() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(85L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(85L)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Vibration unavailable", e)
        }
    }

    companion object {
        @Volatile
        private var instance: SoundboxAudioEngine? = null

        fun getInstance(context: Context): SoundboxAudioEngine =
            instance ?: synchronized(this) {
                instance ?: SoundboxAudioEngine(context).also { instance = it }
            }
    }
}
