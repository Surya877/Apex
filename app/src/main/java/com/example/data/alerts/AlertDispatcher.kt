package com.example.data.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val TAG = "AlertDispatcher"
const val APEX_ALERT_CHANNEL_ID = "apex_trader_alerts"

/**
 * Dispatches real Android OS notifications (when POST_NOTIFICATIONS is granted on API 33+)
 * and real Telegram Bot API alerts (when configured by the user in Settings).
 */
class AlertDispatcher(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val nextId = AtomicInteger(1000)

    init {
        ensureChannel()
    }

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                APEX_ALERT_CHANNEL_ID,
                "Apex Trader Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "AI trading signals, paper trade SL/TP triggers, and macro risk-off alerts."
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun postLocalNotification(title: String, body: String): Boolean {
        if (!hasNotificationPermission()) return false
        return try {
            ensureChannel()
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, APEX_ALERT_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            NotificationManagerCompat.from(context).notify(nextId.incrementAndGet(), notif)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission denied", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post local notification", e)
            false
        }
    }

    suspend fun sendTelegramMessage(
        botToken: String?,
        chatId: String?,
        message: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (botToken.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Telegram Bot Token is not configured."))
        }
        if (chatId.isNullOrBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Telegram Chat ID is not configured."))
        }
        runCatching {
            val payload = JSONObject()
                .put("chat_id", chatId.trim())
                .put("text", message)
                .put("disable_web_page_preview", true)
                .toString()

            val request = Request.Builder()
                .url("https://api.telegram.org/bot${botToken.trim()}/sendMessage")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val desc = runCatching { JSONObject(raw).optString("description") }.getOrNull()
                    error(desc?.takeIf { it.isNotBlank() } ?: "Telegram HTTP ${resp.code}")
                }
                "Telegram alert sent."
            }
        }
    }
}
