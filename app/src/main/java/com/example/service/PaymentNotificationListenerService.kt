package com.example.service

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.audio.PaymentNotificationParser
import com.example.audio.SoundboxAudioEngine
import com.example.data.AlertSource
import com.example.data.EchoPayDatabase
import com.example.data.PaymentAlert
import com.example.data.PaymentRepository
import com.example.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "PaymentListenerSvc"
private const val DEDUP_WINDOW_MS = 12_000L

class PaymentNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastSignature: String = ""
    private var lastTimestamp: Long = 0L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val statusBarNotification = sbn ?: return
        val pkg = statusBarNotification.packageName ?: return
        if (pkg == packageName) return

        val extras = statusBarNotification.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = bigText.ifBlank { text }

        if (title.isBlank() && body.isBlank()) return

        serviceScope.launch {
            try {
                val settings = SettingsRepository(applicationContext).settingsFlow.first()
                if (!settings.isListeningEnabled) return@launch
                if (settings.enabledAppPackages.isNotEmpty() && pkg !in settings.enabledAppPackages) {
                    // Still allow common bank/payment notifications if text strongly matches received credit
                    val lower = "$title $body".lowercase()
                    val strongCredit = "credited" in lower || "received" in lower || "paid you" in lower
                    if (!strongCredit) return@launch
                }

                val parsed = PaymentNotificationParser.parseNotification(
                    packageName = pkg,
                    title = title,
                    text = body,
                    fallbackCurrency = settings.currency
                ) ?: return@launch

                if (parsed.amount < settings.minAmountToAnnounce) return@launch

                val signature = "$pkg|${parsed.amount}|${parsed.senderName}|${parsed.referenceId}"
                val now = System.currentTimeMillis()
                if (signature == lastSignature && now - lastTimestamp < DEDUP_WINDOW_MS) {
                    return@launch
                }
                lastSignature = signature
                lastTimestamp = now

                val script = PaymentNotificationParser.buildDefaultAnnouncement(
                    amount = parsed.amount,
                    currencyCode = parsed.currency,
                    senderName = parsed.senderName,
                    paymentApp = parsed.paymentApp,
                    settings = settings
                )

                val alert = PaymentAlert(
                    amount = parsed.amount,
                    currency = parsed.currency,
                    senderName = parsed.senderName,
                    paymentApp = parsed.paymentApp,
                    referenceId = parsed.referenceId,
                    rawText = "$title — $body".trim(),
                    announcementText = script,
                    source = AlertSource.NOTIFICATION.name,
                    timestamp = now,
                    announced = true
                )

                val repo = PaymentRepository(EchoPayDatabase.getInstance(applicationContext).paymentAlertDao())
                repo.insert(alert)
                SoundboxAudioEngine.getInstance(applicationContext).announce(script, settings)
                Log.d(TAG, "Captured & announced payment alert from $pkg: ${parsed.currency} ${parsed.amount}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling posted notification", e)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }

    companion object {
        fun isNotificationAccessEnabled(context: Context): Boolean {
            return try {
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ).orEmpty()
                val cn = ComponentName(context, PaymentNotificationListenerService::class.java)
                flat.contains(cn.flattenToString()) || flat.contains(cn.flattenToShortString())
            } catch (e: Exception) {
                Log.w(TAG, "Error checking notification listener access", e)
                false
            }
        }
    }
}
