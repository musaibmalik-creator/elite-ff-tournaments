package com.elitefftournaments.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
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
            }
            manager.createNotificationChannel(channel)
        }
    }
}

class EsporTixMessagingService : FirebaseMessagingService() {
    override fun onCreate() {
        super.onCreate()
        EsporTixNotificationChannels.ensure(this)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("esportix_fcm", Context.MODE_PRIVATE)
            .edit()
            .putString("latest_fcm_token", token)
            .apply()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title
            ?: message.data["title"]
            ?: "ESPORTIX"
        val body = message.notification?.body
            ?: message.data["body"]
            ?: return

        EsporTixNotificationChannels.ensure(this)
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            7401,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, EsporTixNotificationChannels.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_esportix)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }
}
