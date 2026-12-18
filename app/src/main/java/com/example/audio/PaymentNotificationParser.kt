package com.example.audio

import com.example.data.DEFAULT_PAYMENT_APPS
import com.example.data.SoundboxSettings
import com.example.data.SupportedCurrency
import java.text.NumberFormat
import java.util.Locale

data class FastParsedPayment(
    val amount: Double,
    val currency: String,
    val senderName: String,
    val paymentApp: String,
    val referenceId: String
)

object PaymentNotificationParser {
    private val RECEIVED_KEYWORDS = listOf(
        "received", "credited", "paid you", "sent you", "deposited",
        "transferred to", "payment from", "got paid", "added to"
    )

    private val DEBIT_KEYWORDS = listOf(
        "debited", "sent to", "paid to", "withdrawn", "failed", "declined", "otp", "request"
    )

    private val AMOUNT_REGEX = Regex(
        """(₹|Rs\.?|INR|\$|USD|€|EUR|£|GBP)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    private val FROM_REGEX = Regex(
        """(?:from|by)\s+([A-Za-z][A-Za-z0-9 .&'_-]{1,30})(?:\s+(?:on|via|ref|utr|upi|to|for|using|in)|[.!,]|$)""",
        RegexOption.IGNORE_CASE
    )

    private val REF_REGEX = Regex(
        """(?:utr|ref(?:erence)?|txn|id)[:#\s]+([A-Za-z0-9]{6,22})""",
        RegexOption.IGNORE_CASE
    )

    private val SENT_YOU_SENDER_REGEX = Regex(
        """^([A-Za-z][A-Za-z0-9 .&'_-]{1,28})\s+(?:paid|sent)\s+you""",
        RegexOption.IGNORE_CASE
    )

    fun parseNotification(
        packageName: String,
        title: String,
        text: String,
        fallbackCurrency: SupportedCurrency
    ): FastParsedPayment? {
        val combined = "$title. $text".trim()
        val lower = combined.lowercase(Locale.ROOT)

        val isReceived = RECEIVED_KEYWORDS.any { it in lower }
        val isDebit = DEBIT_KEYWORDS.any { it in lower } && !isReceived
        if (!isReceived || isDebit) return null

        val amountMatch = AMOUNT_REGEX.find(combined) ?: return null
        val currencyToken = amountMatch.groupValues[1].uppercase(Locale.ROOT)
        val rawNumber = amountMatch.groupValues[2].replace(",", "")
        val amount = rawNumber.toDoubleOrNull() ?: return null
        if (amount <= 0.0) return null

        val currencyCode = when {
            currencyToken.contains("₹") || currencyToken.contains("RS") || currencyToken.contains("INR") -> "INR"
            currencyToken.contains("$") || currencyToken.contains("USD") -> "USD"
            currencyToken.contains("€") || currencyToken.contains("EUR") -> "EUR"
            currencyToken.contains("£") || currencyToken.contains("GBP") -> "GBP"
            else -> fallbackCurrency.code
        }

        val sender = SENT_YOU_SENDER_REGEX.find(title.trim())?.groupValues?.get(1)?.trim()
            ?: FROM_REGEX.find(combined)?.groupValues?.get(1)?.trim()
            ?: "Customer"

        val appName = DEFAULT_PAYMENT_APPS
            .firstOrNull { it.packageName == packageName }?.displayName
            ?: inferAppName(packageName, combined)

        val refId = REF_REGEX.find(combined)?.groupValues?.get(1)?.trim().orEmpty()

        return FastParsedPayment(
            amount = amount,
            currency = currencyCode,
            senderName = sender.replace(Regex("\\s+"), " ").take(32),
            paymentApp = appName,
            referenceId = refId
        )
    }

    private fun inferAppName(packageName: String, text: String): String {
        val lower = "$packageName $text".lowercase(Locale.ROOT)
        return when {
            "gpay" in lower || "google pay" in lower || "paisa" in lower -> "Google Pay"
            "phonepe" in lower -> "PhonePe"
            "paytm" in lower -> "Paytm"
            "bhim" in lower -> "BHIM UPI"
            "paypal" in lower -> "PayPal"
            "cash app" in lower || "cashapp" in lower -> "Cash App"
            "venmo" in lower -> "Venmo"
            "zelle" in lower -> "Zelle"
            "amazon" in lower -> "Amazon Pay"
            else -> "Payment App"
        }
    }

    fun formatAmount(amount: Double, currencyCode: String): String {
        val currency = SupportedCurrency.fromCode(currencyCode)
        val locale = if (currency == SupportedCurrency.INR) {
            Locale.Builder().setLanguage("en").setRegion("IN").build()
        } else {
            Locale.US
        }
        val formatter = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
            maximumFractionDigits = 2
        }
        return "${currency.symbol}${formatter.format(amount)}"
    }

    fun buildDefaultAnnouncement(
        amount: Double,
        currencyCode: String,
        senderName: String,
        paymentApp: String,
        settings: SoundboxSettings
    ): String {
        val currency = SupportedCurrency.fromCode(currencyCode)
        val formattedNumber = if (amount % 1.0 == 0.0) {
            amount.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", amount)
        }
        val senderPart = if (settings.announceSender && senderName.isNotBlank() && senderName != "Customer") {
            " from $senderName"
        } else {
            ""
        }
        return when (settings.voiceLanguage.tag) {
            "hi-IN" -> {
                val base = "${settings.shopName} पर $formattedNumber ${currency.spokenPlural} प्राप्त हुए"
                if (settings.announceSender && senderName.isNotBlank() && senderName != "Customer") {
                    "$base, $senderName द्वारा $paymentApp से।"
                } else {
                    "$base, $paymentApp पर।"
                }
            }
            "es-ES" -> "Recibido $formattedNumber ${currency.spokenPlural}$senderPart en $paymentApp."
            "fr-FR" -> "Reçu $formattedNumber ${currency.spokenPlural}$senderPart via $paymentApp."
            else -> "Received $formattedNumber ${currency.spokenPlural}$senderPart on $paymentApp."
        }
    }
}
