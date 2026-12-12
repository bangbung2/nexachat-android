package com.nexachat.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

val BG = 0xFF0B141A.toInt()
val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

fun Context.has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

fun openApp(c: Context, room: String?): PendingIntent {
    val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (room != null) i.putExtra("room", room)
    return PendingIntent.getActivity(c, room?.hashCode() ?: 0, i, PI_FLAGS)
}

object Store {
    private fun p(c: Context) = c.getSharedPreferences("nexa", Context.MODE_PRIVATE)
    fun url(c: Context): String = (p(c).getString("url", null) ?: BuildConfig.DEFAULT_URL).trimEnd('/')
    fun setUrl(c: Context, v: String) = p(c).edit().putString("url", v.trim().trimEnd('/')).apply()
    fun token(c: Context) = p(c).getString("token", "") ?: ""
    fun me(c: Context) = p(c).getString("me", "") ?: ""
    fun setLogin(c: Context, t: String, m: String) {
        val e = p(c).edit()
        if (t != token(c)) e.remove("seen")
        e.putString("token", t).putString("me", m).apply()
    }
    fun clearLogin(c: Context) = p(c).edit().remove("token").remove("me").remove("seen").apply()
    fun seen(c: Context) = runCatching { JSONObject(p(c).getString("seen", "{}")!!) }.getOrElse { JSONObject() }
    fun setSeen(c: Context, j: JSONObject) = p(c).edit().putString("seen", j.toString()).apply()
    /** Mengembalikan nilai lama lalu menandai true (untuk aksi "sekali saja"). */
    fun flag(c: Context, k: String): Boolean {
        val v = p(c).getBoolean(k, false)
        if (!v) p(c).edit().putBoolean(k, true).apply()
        return v
    }
}

object Api {
    fun call(c: Context, path: String, method: String = "GET", body: String? = null): Pair<Int, JSONObject?> {
        val base = Store.url(c); val token = Store.token(c)
        if (base.isEmpty() || token.isEmpty()) return 0 to null
        return try {
            val con = URL("$base/$path").openConnection() as HttpURLConnection
            con.requestMethod = method; con.connectTimeout = 10000; con.readTimeout = 15000
            con.setRequestProperty("Authorization", "Bearer $token")
            con.setRequestProperty("Accept", "application/json")
            if (body != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json")
                con.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = con.responseCode
            val text = (if (code < 400) con.inputStream else con.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            con.disconnect()
            code to runCatching { JSONObject(text) }.getOrNull()
        } catch (e: Exception) { -1 to null }
    }

    fun rejectCall(c: Context, id: String) {
        val app = c.applicationContext
        if (id == "test") return
        Thread { call(app, "api/calls/$id/end", "POST", "{\"reason\":\"rejected\"}") }.start()
    }
}

object Ch {
    const val CALL = "calls_v1"; const val MSG = "msgs_v1"; const val SVC = "svc_v1"
    fun setup(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CALL, "Panggilan masuk", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false); lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(MSG, "Pesan", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); enableLights(true); lightColor = 0xFF00A884.toInt()
        })
        nm.createNotificationChannel(NotificationChannel(SVC, "Layanan latar", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) })
    }
}
