package com.nexachat.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.json.JSONObject

class NexaFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("nexa", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
        FcmTokenSync.register(applicationContext)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        when (message.data["kind"]) {
            "CALL" -> {
                // Reuse existing call UI and answer/reject actions; no polling required.
                val i = Intent(this, NotifyService::class.java).setAction(NotifyService.ACTION_PUSH_CALL)
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            }
            "MESSAGE" -> showMessage(message.data)
        }
    }

    private fun showMessage(data: Map<String, String>) {
        val room = data["roomId"].orEmpty()
        if (room.isBlank()) return
        if (NotifyService.appVisible) return
        val title = data["title"]?.take(80)?.ifBlank { "Pesan baru" } ?: "Pesan baru"
        val body = data["body"]?.take(180)?.ifBlank { "Kamu menerima pesan baru" } ?: "Kamu menerima pesan baru"
        val intent = Intent(this, MainActivity::class.java)
            .putExtra("room", room)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, room.hashCode(), intent, PI_FLAGS)
        val n = Notification.Builder(this, Ch.MSG)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(pi)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build()
        getSystemService(NotificationManager::class.java).notify(1000 + (room.hashCode() and 0x3fffffff), n)
    }
}

object FcmTokenSync {
    fun register(c: android.content.Context) {
        val token = c.getSharedPreferences("nexa", android.content.Context.MODE_PRIVATE).getString("fcm_token", "").orEmpty()
        if (token.isBlank() || Store.token(c).isBlank() || Store.url(c).isBlank()) return
        Thread {
            val body = JSONObject().put("token", token).put("platform", "android").toString()
            Api.call(c.applicationContext, "api/push/register", "POST", body)
        }.start()
    }
}
