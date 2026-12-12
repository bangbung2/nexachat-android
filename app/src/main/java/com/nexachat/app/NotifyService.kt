package com.nexachat.app

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.Manifest
import org.json.JSONObject
import java.util.Collections

/** Layanan latar: cek panggilan masuk (~3 dtk) & pesan baru (~12 dtk), tetap jalan saat layar mati. */
class NotifyService : Service() {
    companion object {
        @Volatile var appVisible = false
        @Volatile var inCall = false
        @Volatile var instance: NotifyService? = null
        val ignored: MutableSet<String> = Collections.synchronizedSet(HashSet())
        const val FG_ID = 1
        const val CALL_ID = 2
        const val ACTION_TEST = "com.nexachat.app.TEST_CALL"
        const val ACTION_PUSH_CALL = "com.nexachat.app.PUSH_CALL"
        fun start(c: Context) {
            if (Store.token(c).isNotEmpty()) runCatching { c.startForegroundService(Intent(c, NotifyService::class.java)) }
        }
        fun stop(c: Context) { c.stopService(Intent(c, NotifyService::class.java)) }
    }

    @Volatile private var running = false
    @Volatile private var ringingId: String? = null
    private var ringStarted = 0L
    private var player: MediaPlayer? = null
    private var ringtone: Ringtone? = null
    private var wake: PowerManager.WakeLock? = null
    private val nm by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(i: Intent?) = null

    override fun onCreate() {
        super.onCreate(); instance = this; Ch.setup(this); updateFg()
        // Tanpa wakelock CPU tidur saat layar mati dan polling berhenti total.
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nexachat:poll").apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        updateFg()
        if (i?.action == ACTION_PUSH_CALL) Thread { checkCall() }.start()
        if (i?.action == ACTION_TEST) Thread {
            showCall(JSONObject().put("id", "test").put("type", "audio")
                .put("peer", JSONObject().put("username", "Tes NexaChat")))
        }.start()
        if (!running) { running = true; Thread { loop() }.apply { isDaemon = true }.start() }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false; dismissCall(); instance = null
        runCatching { wake?.release() }
        super.onDestroy()
    }

    fun updateFg() {
        val test = PendingIntent.getForegroundService(this, 20,
            Intent(this, NotifyService::class.java).setAction(ACTION_TEST), PI_FLAGS)
        val n = Notification.Builder(this, Ch.SVC).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (inCall) "Panggilan berlangsung" else "NexaChat aktif")
            .setContentText(if (inCall) "Ketuk untuk kembali ke panggilan" else "Siap menerima pesan & panggilan")
            .setColor(0xFF00A884.toInt()).setContentIntent(openApp(this, null)).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Tes panggilan", test).build())
            .build()
        if (Build.VERSION.SDK_INT < 29) { startForeground(FG_ID, n); return }
        val base = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                   else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        var extra = 0
        if (inCall && Build.VERSION.SDK_INT >= 30) {
            if (has(Manifest.permission.RECORD_AUDIO)) extra = extra or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (has(Manifest.permission.CAMERA)) extra = extra or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        }
        try { startForeground(FG_ID, n, base or extra) }
        catch (e: Exception) { runCatching { startForeground(FG_ID, n, base) } }
    }

    private fun loop() {
        var tick = 0
        while (running) {
            if (Store.token(this).isEmpty()) { stopSelf(); return }
            try {
                checkCall()
                if (tick % 4 == 0) checkRooms()
            } catch (_: Exception) {}
            tick++
            val wait = if (ringingId != null) 1500L else 3000L
            try { Thread.sleep(wait) } catch (_: InterruptedException) { return }
        }
    }

    private fun checkCall() {
        val rid = ringingId
        if (rid != null && System.currentTimeMillis() - ringStarted > 60_000) { dismissCall(); return }
        if (rid == "test") return
        val (code, j) = Api.call(this, "api/calls/incoming")
        if (code == 401) { Store.clearLogin(this); stopSelf(); return }
        if (j == null) return
        val call = j.optJSONObject("call")
        if (call != null && call.optString("status") == "ringing" && call.optString("id") !in ignored) {
            if (call.optString("id") != rid) showCall(call)
        } else if (rid != null) dismissCall()   // dijawab, ditolak, atau dibatalkan
    }

    private fun showCall(call: JSONObject) {
        val id = call.getString("id")
        val video = call.optString("type") == "video"
        val name = call.optJSONObject("peer")?.optString("username")?.ifEmpty { null } ?: "Seseorang"
        ringingId = id
        startRinging()
        if (appVisible && id != "test") return   // app sedang dibuka: web yang menampilkan layar panggilan

        val full = Intent(this, CallActivity::class.java).putExtra("id", id).putExtra("name", name).putExtra("video", video)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val fullPi = PendingIntent.getActivity(this, 10, full, PI_FLAGS)
        val answerPi = PendingIntent.getActivity(this, 11,
            Intent(this, MainActivity::class.java).putExtra("answer", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PI_FLAGS)
        val rejectPi = PendingIntent.getBroadcast(this, 12, Intent(this, CallActionReceiver::class.java).putExtra("id", id), PI_FLAGS)
        val label = if (video) "Panggilan video masuk" else "Panggilan suara masuk"
        val b = Notification.Builder(this, Ch.CALL).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(name).setContentText(label).setColor(0xFF00A884.toInt())
            .setCategory(Notification.CATEGORY_CALL).setOngoing(true).setAutoCancel(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setTimeoutAfter(60_000)
            .setFullScreenIntent(fullPi, true).setContentIntent(fullPi)
        if (Build.VERSION.SDK_INT >= 31) {
            val person = Person.Builder().setName(name).setImportant(true).build()
            b.setStyle(Notification.CallStyle.forIncomingCall(person, rejectPi, answerPi).setIsVideo(video))
        } else {
            b.addAction(Notification.Action.Builder(null, "Tolak", rejectPi).build())
            b.addAction(Notification.Action.Builder(null, "Jawab", answerPi).build())
        }
        runCatching { nm.notify(CALL_ID, b.build()) }
        // Dengan izin "tampil di atas aplikasi lain", layar panggilan langsung menutup layar walau HP sedang dipakai.
        if (Settings.canDrawOverlays(this)) runCatching { startActivity(full) }
    }

    private fun startRinging() {
        stopRinging(); ringStarted = System.currentTimeMillis()
        val am = getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        if (am.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
                ?: Settings.System.DEFAULT_RINGTONE_URI
            val ok = runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(attrs); setDataSource(this@NotifyService, uri)
                    isLooping = true; prepare(); start()
                }
            }.isSuccess
            if (!ok) runCatching {
                ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
                    audioAttributes = attrs
                    if (Build.VERSION.SDK_INT >= 28) isLooping = true
                    play()
                }
            }
        }
        if (am.ringerMode != AudioManager.RINGER_MODE_SILENT)
            runCatching { vibrator()?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 700), 0), attrs) }
    }

    private fun stopRinging() {
        runCatching { player?.stop(); player?.release() }; player = null
        runCatching { ringtone?.stop() }; ringtone = null
        runCatching { vibrator()?.cancel() }
    }

    @Suppress("DEPRECATION")
    private fun vibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else getSystemService(Vibrator::class.java)

    /** Hentikan dering & tutup layar panggilan. [ignore] = id yang sudah dijawab/ditolak. */
    fun dismissCall(ignore: String? = null) {
        if (ignore != null) ignored.add(ignore)
        ringingId = null; stopRinging(); runCatching { nm.cancel(CALL_ID) }
        CallActivity.current?.let { a -> a.runOnUiThread { a.finish() } }
    }

    private fun checkRooms() {
        val (_, j) = Api.call(this, "api/rooms")
        val rooms = j?.optJSONArray("rooms") ?: return
        val seen = Store.seen(this); val first = seen.length() == 0; val me = Store.me(this)
        for (i in 0 until rooms.length()) {
            val r = rooms.getJSONObject(i)
            val id = r.optString("id"); val at = r.optLong("updatedAt")
            if (at <= seen.optLong(id)) continue
            seen.put(id, at)
            if (first || appVisible || !r.optBoolean("unread")) continue
            if (me.isNotEmpty() && r.optString("lastSender") == me) continue
            notifyMsg(id, r.optString("name", "NexaChat"), r.optString("lastMessage").ifEmpty { "Pesan baru" }, at)
        }
        if (seen.length() == 0) seen.put("_", 1)
        Store.setSeen(this, seen)
    }

    private fun notifyMsg(room: String, title: String, text: String, at: Long) {
        val n = Notification.Builder(this, Ch.MSG).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text))
            .setWhen(at).setShowWhen(true).setAutoCancel(true).setColor(0xFF00A884.toInt())
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openApp(this, room)).build()
        runCatching { nm.notify(1000 + (room.hashCode() and 0xFFFF), n) }
    }
}
