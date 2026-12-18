package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class AlertSource(val label: String) {
    NOTIFICATION("Live Alert"),
    AI_PARSED("AI Parsed"),
    TEST("Test Alert")
}

@Entity(tableName = "payment_alerts")
data class PaymentAlert(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amount: Double,
    val currency: String,
    val senderName: String,
    val paymentApp: String,
    val referenceId: String = "",
    val rawText: String = "",
    val announcementText: String = "",
    val source: String = AlertSource.NOTIFICATION.name,
    val timestamp: Long = System.currentTimeMillis(),
    val announced: Boolean = true
) {
    val alertSource: AlertSource
        get() = runCatching { AlertSource.valueOf(source) }.getOrDefault(AlertSource.NOTIFICATION)
}
