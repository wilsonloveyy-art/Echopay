package com.example.ai

import android.util.Log
import com.example.audio.PaymentNotificationParser
import com.example.data.PaymentAlert
import com.example.data.SoundboxSettings
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "EchoPayAiRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiParsedPayment(
    val isPaymentReceived: Boolean,
    val amount: Double,
    val currency: String,
    val senderName: String,
    val paymentApp: String,
    val referenceId: String,
    val announcementScript: String,
    val summaryNote: String
)

class EchoPayAiRepository {
    private val parseSchema = Schema.obj(
        properties = mapOf(
            "isPaymentReceived" to Schema.boolean(description = "True only if this confirms money was received or credited, false for debits, OTPs, promos, or failures."),
            "amount" to Schema.double(description = "Numeric amount received. 0 if none."),
            "currency" to Schema.string(description = "ISO currency code like INR, USD, EUR, or GBP."),
            "senderName" to Schema.string(description = "Sender or customer name, or Customer if unknown."),
            "paymentApp" to Schema.string(description = "Payment app or bank name, e.g. Google Pay, PhonePe, Paytm, PayPal, Cash App, Bank Transfer."),
            "referenceId" to Schema.string(description = "UTR, reference ID, or transaction ID if present, otherwise empty string."),
            "announcementScript" to Schema.string(description = "Natural, concise spoken soundbox announcement in the requested language and tone."),
            "summaryNote" to Schema.string(description = "Short 1-sentence explanation of how this notification was interpreted.")
        ),
        optionalProperties = listOf("referenceId")
    )

    private fun parseConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = parseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun textConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryParseModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = parseConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackParseModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = parseConfig(ThinkingLevel.MINIMAL)
        )
    }

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = textConfig(ThinkingLevel.LOW),
            systemInstruction = content {
                text("You are EchoPay, an intelligent payment soundbox assistant for retail merchants. Give crisp, practical, encouraging responses with no markdown clutter.")
            }
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = textConfig(ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text("You are EchoPay, an intelligent payment soundbox assistant for retail merchants. Give crisp, practical, encouraging responses with no markdown clutter.")
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun parsePaymentNotification(
        rawText: String,
        settings: SoundboxSettings
    ): AiParsedPayment {
        val prompt = """
            Analyze this raw payment notification or bank SMS text for a merchant soundbox called "${settings.shopName}".
            Default currency if unspecified: ${settings.currency.code}.
            Preferred announcement language: ${settings.voiceLanguage.label} (${settings.voiceLanguage.tag}).
            Preferred voice tone: ${settings.voiceTone.label} — ${settings.voiceTone.instruction}
            Include sender name in announcement: ${settings.announceSender}.

            Raw text:
            "$rawText"
        """.trimIndent()

        val jsonString = runWithFallback(
            primary = primaryParseModel,
            fallback = fallbackParseModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response.")
        }

        val json = JSONObject(jsonString)
        return AiParsedPayment(
            isPaymentReceived = json.optBoolean("isPaymentReceived", false),
            amount = json.optDouble("amount", 0.0),
            currency = json.optString("currency", settings.currency.code).ifBlank { settings.currency.code },
            senderName = json.optString("senderName", "Customer").ifBlank { "Customer" },
            paymentApp = json.optString("paymentApp", "Payment App").ifBlank { "Payment App" },
            referenceId = json.optString("referenceId", ""),
            announcementScript = json.optString("announcementScript", ""),
            summaryNote = json.optString("summaryNote", "Parsed payment notification.")
        )
    }

    suspend fun composeAnnouncement(
        alert: PaymentAlert,
        settings: SoundboxSettings
    ): String {
        val formatted = PaymentNotificationParser.formatAmount(alert.amount, alert.currency)
        val prompt = """
            Write ONE single spoken soundbox announcement sentence (maximum 22 words, no quotes, no emojis) for a merchant store named "${settings.shopName}".
            Payment details: $formatted received from ${alert.senderName} via ${alert.paymentApp}.
            Language: ${settings.voiceLanguage.label} (${settings.voiceLanguage.tag}).
            Tone: ${settings.voiceTone.label} — ${settings.voiceTone.instruction}.
            Include sender name: ${settings.announceSender}.
        """.trimIndent()

        val reply = runWithFallback(
            primary = primaryTextModel,
            fallback = fallbackTextModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString().trim().removeSurrounding("\"")
        }

        if (reply.isBlank()) {
            throw IllegalStateException("AI returned an empty announcement script.")
        }
        return reply
    }

    fun streamEarningsInsights(
        alerts: List<PaymentAlert>,
        settings: SoundboxSettings
    ): Flow<String> = flow {
        val total = alerts.sumOf { it.amount }
        val avg = if (alerts.isNotEmpty()) total / alerts.size else 0.0
        val byApp = alerts.groupBy { it.paymentApp }
            .entries.sortedByDescending { entry -> entry.value.sumOf { it.amount } }
            .joinToString("; ") { (app, list) ->
                "$app: ${list.size} txns, ${PaymentNotificationParser.formatAmount(list.sumOf { it.amount }, settings.currency.code)}"
            }
        val topSender = alerts.groupBy { it.senderName }
            .maxByOrNull { it.value.size }
            ?.let { "${it.key} (${it.value.size}x)" }
            ?: "None yet"

        val sampleLines = alerts.take(20).joinToString("\n") {
            "- ${PaymentNotificationParser.formatAmount(it.amount, it.currency)} from ${it.senderName} via ${it.paymentApp} (${it.alertSource.label})"
        }

        val prompt = """
            Give a crisp merchant earnings briefing for "${settings.shopName}" in 3 short labeled sections (plain text, concise bullet points, no markdown asterisks):
            1. Snapshot: ${alerts.size} payments totaling ${PaymentNotificationParser.formatAmount(total, settings.currency.code)}, average ticket ${PaymentNotificationParser.formatAmount(avg, settings.currency.code)}.
            2. App Mix: $byApp. Repeat payer: $topSender.
            3. Practical Actions: 2 actionable recommendations to improve checkout speed, soundbox reliability, or repeat customer volume.

            Recent transactions:
            $sampleLines
        """.trimIndent()

        val accumulated = StringBuilder()
        runWithFallback(
            primary = primaryTextModel,
            fallback = fallbackTextModel
        ) { model ->
            accumulated.clear()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(accumulated.toString())
                }
            }
        }
        if (accumulated.isBlank()) {
            throw IllegalStateException("AI returned an empty insight report.")
        }
    }
}
