package com.elitefftournaments.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

private object EsporTixNotificationChannels {
    const val CHANNEL_ID = "esportix_alerts_v2"

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ESPORTIX notifications",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Tournament updates, room details and wallet alerts"
                enableVibration(true)
                enableLights(true)
                setShowBadge(true)
            }
            manager.createNotificationChannel(channel)
        }
    }
}

class EsporTixMessagingService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        EsporTixNotificationChannels.ensure(this)
        Log.i("ESPORTIX_PUSH", "Firebase messaging service created")
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("esportix_fcm", Context.MODE_PRIVATE)
            .edit()
            .putString("latest_fcm_token", token)
            .apply()
        Log.i("ESPORTIX_PUSH", "FCM token refreshed")
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        Log.i(
            "ESPORTIX_PUSH",
            "FCM received: messageId=${message.messageId}, priority=${message.priority}, dataKeys=${message.data.keys}"
        )

        try {
            val title = message.data["title"]
                ?: message.notification?.title
                ?: "ESPORTIX"
            val body = message.data["body"]
                ?: message.notification?.body
                ?: "You have a new ESPORTIX update."

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                Log.w("ESPORTIX_PUSH", "Notification permission is not granted")
                return
            }

            if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) {
                Log.w("ESPORTIX_PUSH", "App notifications are disabled in Android settings")
                return
            }

            EsporTixNotificationChannels.ensure(this)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = manager.getNotificationChannel(EsporTixNotificationChannels.CHANNEL_ID)
                if (channel == null || channel.importance == NotificationManager.IMPORTANCE_NONE) {
                    Log.w("ESPORTIX_PUSH", "Notification channel is missing or blocked")
                    return
                }
            }

            val tournamentId = message.data["tournamentId"].orEmpty()
            val notificationType = message.data["type"].orEmpty()
            val openApp = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("esportix_notification_tournament_id", tournamentId)
                putExtra("esportix_notification_type", notificationType)
            }
            val pendingIntent = PendingIntent.getActivity(
                this,
                if (tournamentId.isNotBlank()) tournamentId.hashCode() else (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                openApp,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val appLogo = ContextCompat.getDrawable(this, R.drawable.ic_launcher)?.let { drawable ->
                val width = drawable.intrinsicWidth.coerceAtLeast(1)
                val height = drawable.intrinsicHeight.coerceAtLeast(1)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    val canvas = Canvas(bitmap)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                }
            }

            val notification = NotificationCompat.Builder(this, EsporTixNotificationChannels.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_esportix)
                .setLargeIcon(appLogo)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setShowWhen(true)
                .build()

            manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            Log.i("ESPORTIX_PUSH", "Android notification posted successfully on channel ${EsporTixNotificationChannels.CHANNEL_ID}")
        } catch (error: Exception) {
            Log.e("ESPORTIX_PUSH", "Unable to display Android notification", error)
        }
    }

    override fun onDeletedMessages() {
        super.onDeletedMessages()
        Log.w("ESPORTIX_PUSH", "FCM deleted pending messages; client should resync")
    }
}
