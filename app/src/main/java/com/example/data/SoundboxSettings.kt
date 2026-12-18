package com.example.data

enum class VoiceTone(val label: String, val instruction: String) {
    CLEAR("Clear & Brief", "Keep it concise, crystal clear, and professional like a retail payment soundbox."),
    WARM("Warm Merchant", "Use a friendly, appreciative tone welcoming the customer payment."),
    ENERGETIC("Upbeat", "Sound enthusiastic and crisp with positive energy.")
}

enum class SupportedCurrency(val code: String, val symbol: String, val spokenPlural: String) {
    INR("INR", "₹", "rupees"),
    USD("USD", "$", "dollars"),
    EUR("EUR", "€", "euros"),
    GBP("GBP", "£", "pounds");

    companion object {
        fun fromCode(code: String): SupportedCurrency =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: INR
    }
}

enum class VoiceLanguage(val tag: String, val label: String) {
    EN_IN("en-IN", "English (India)"),
    EN_US("en-US", "English (US)"),
    HI_IN("hi-IN", "Hindi"),
    ES_ES("es-ES", "Spanish"),
    FR_FR("fr-FR", "French");

    companion object {
        fun fromTag(tag: String): VoiceLanguage =
            entries.firstOrNull { it.tag == tag } ?: EN_IN
    }
}

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

data class SupportedPaymentApp(
    val packageName: String,
    val displayName: String,
    val shortBadge: String
)

val DEFAULT_PAYMENT_APPS = listOf(
    SupportedPaymentApp("com.google.android.apps.nbu.paisa.user", "Google Pay", "GP"),
    SupportedPaymentApp("com.phonepe.app", "PhonePe", "PP"),
    SupportedPaymentApp("net.one97.paytm", "Paytm", "PM"),
    SupportedPaymentApp("in.org.npci.upiapp", "BHIM UPI", "BH"),
    SupportedPaymentApp("com.paypal.android.p2pmobile", "PayPal", "PY"),
    SupportedPaymentApp("com.squareup.cash", "Cash App", "CA"),
    SupportedPaymentApp("com.venmo", "Venmo", "VN"),
    SupportedPaymentApp("com.amazon.mShop.android.shopping", "Amazon Pay", "AP")
)

data class SoundboxSettings(
    val isListeningEnabled: Boolean = true,
    val shopName: String = "My Counter",
    val currency: SupportedCurrency = SupportedCurrency.INR,
    val voiceLanguage: VoiceLanguage = VoiceLanguage.EN_IN,
    val voiceTone: VoiceTone = VoiceTone.CLEAR,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val chimeEnabled: Boolean = true,
    val repeatAnnouncement: Boolean = false,
    val announceSender: Boolean = true,
    val minAmountToAnnounce: Double = 0.0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val enabledAppPackages: Set<String> = DEFAULT_PAYMENT_APPS.map { it.packageName }.toSet(),
    val disclosureAccepted: Boolean = false,
    val hasSkippedLogin: Boolean = false
)
