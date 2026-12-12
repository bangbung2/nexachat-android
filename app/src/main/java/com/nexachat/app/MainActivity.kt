package com.nexachat.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.webkit.*
import android.widget.EditText
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var loaded = false
    private var dialogOpen = false
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var pendingPerm: PermissionRequest? = null
    private var geoCb: ((Boolean) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tokenPoll = object : Runnable {
        override fun run() { syncToken(); handler.postDelayed(this, 4000) }
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        Ch.setup(this)
        web = WebView(this).apply { setBackgroundColor(BG) }
        setContentView(web)
        setupWeb()
        if (Store.url(this).isEmpty()) askUrl() else open(intent)
        NotifyService.start(this)
        if (!Store.flag(this, "perm")) {
            val p = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) p += Manifest.permission.POST_NOTIFICATIONS
            requestPermissions(p.toTypedArray(), 1)
        }
    }

    private fun setupWeb() {
        with(web.settings) {
            javaScriptEnabled = true; domStorageEnabled = true; databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false; allowFileAccess = false
            userAgentString = "$userAgentString NexaApp/1.0"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        web.addJavascriptInterface(Bridge(), "NexaApp")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                if (r.url.host == Uri.parse(Store.url(this@MainActivity)).host) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, r.url)) }
                return true
            }
            override fun onPageFinished(v: WebView, u: String) { loaded = true; CookieManager.getInstance().flush(); syncToken() }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) { loaded = false; offline() }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(req: PermissionRequest) { runOnUiThread { handlePerm(req) } }
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null); fileCb = cb
                return try { startActivityForResult(p.createIntent(), 7); true } catch (e: Exception) { fileCb = null; false }
            }
            override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) {
                if (has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) cb.invoke(origin, true, false)
                else {
                    geoCb = { ok -> cb.invoke(origin, ok, false) }
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 10)
                }
            }
        }

        web.setDownloadListener { url, ua, cd, mime, _ ->
            runCatching {
                val name = URLUtil.guessFileName(url, cd, mime)
                val r = DownloadManager.Request(Uri.parse(url)).setMimeType(mime).setTitle(name)
                    .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                    .addRequestHeader("User-Agent", ua)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                getSystemService(DownloadManager::class.java).enqueue(r)
                toast("Mengunduh $name…")
            }
        }
    }

    /** Buka web; bawa parameter jawab-panggilan / buka-room bila ada. */
    private fun open(i: Intent?) {
        val answer = i?.getStringExtra("answer")
        val room = i?.getStringExtra("room")
        if (answer != null) {
            NotifyService.instance?.dismissCall(answer)
            if (answer == "test") { if (!loaded) web.loadUrl(Store.url(this) + "/"); return }
            if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        }
        if (loaded) {
            if (answer != null) js("window.nexaAnswer&&nexaAnswer('${safe(answer)}')")
            else if (room != null) js("window.nexaOpenRoom&&nexaOpenRoom('${safe(room)}')")
            return
        }
        val q = when {
            answer != null -> "/?answer=" + Uri.encode(answer)
            room != null -> "/?room=" + Uri.encode(room)
            else -> "/"
        }
        web.loadUrl(Store.url(this) + q)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); open(i) }

    override fun onResume() {
        super.onResume()
        NotifyService.appVisible = true
        web.onResume(); web.resumeTimers()
        handler.post(tokenPoll)
        val nm = getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.id >= 1000 }.forEach { nm.cancel(it.id) }
        systemSettings()
    }

    override fun onPause() {
        super.onPause()
        NotifyService.appVisible = false
        handler.removeCallbacks(tokenPoll); syncToken()
        CookieManager.getInstance().flush()
        if (!NotifyService.inCall) { web.onPause(); web.pauseTimers() } // hemat baterai, panggilan tetap jalan
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val path = Uri.parse(web.url ?: "/").path ?: "/"
        if (path.length > 1 && web.canGoBack()) { web.goBack(); return }
        js("(function(){var c=document.getElementById('callScreen');if(c&&!c.classList.contains('hidden')){document.getElementById('minimizeCallButton').click();return 1}" +
            "var m=document.getElementById('modalRoot');if(m&&m.innerHTML){m.innerHTML='';return 1}" +
            "var s=document.getElementById('attachmentSheet');if(s&&!s.classList.contains('hidden')){s.classList.add('hidden');return 1}" +
            "var a=document.getElementById('app');if(a&&a.classList.contains('mobile-chat-open')){a.classList.remove('mobile-chat-open');return 1}return 0})()") {
            if (it == "0") moveTaskToBack(true)
        }
    }

    private fun handlePerm(req: PermissionRequest) {
        if (req.origin.host != Uri.parse(Store.url(this)).host) { req.deny(); return }
        val need = mutableListOf<String>()
        if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in req.resources && !has(Manifest.permission.RECORD_AUDIO)) need += Manifest.permission.RECORD_AUDIO
        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in req.resources && !has(Manifest.permission.CAMERA)) need += Manifest.permission.CAMERA
        if (need.isEmpty()) req.grant(req.resources) else { pendingPerm = req; requestPermissions(need.toTypedArray(), 9) }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<String>, r: IntArray) {
        when (code) {
            9 -> pendingPerm?.let { req ->
                val ok = req.resources.filter {
                    (it != PermissionRequest.RESOURCE_AUDIO_CAPTURE || has(Manifest.permission.RECORD_AUDIO)) &&
                    (it != PermissionRequest.RESOURCE_VIDEO_CAPTURE || has(Manifest.permission.CAMERA))
                }
                if (ok.isEmpty()) req.deny() else req.grant(ok.toTypedArray())
                pendingPerm = null
            }
            10 -> { geoCb?.invoke(r.any { it == 0 }); geoCb = null }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, res: Int, data: Intent?) {
        if (code == 7) { fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data)); fileCb = null }
    }

    /** Baca token login dari web (localStorage) lalu jalankan layanan notifikasi. */
    private fun syncToken() {
        if (!loaded || Uri.parse(web.url ?: "").host != Uri.parse(Store.url(this)).host) return
        js("(function(){try{return localStorage.getItem('chat_token')||''}catch(e){return '?'}})()") { raw ->
            val t = raw.trim('"')
            when {
                t == "?" || t == "null" -> {}
                t.isNotEmpty() -> {
                    if (t != Store.token(this)) Store.setLogin(this, t, Store.me(this))
                    NotifyService.start(this); FcmTokenSync.register(this); systemSettings()
                }
                Store.token(this).isNotEmpty() -> { Store.clearLogin(this); NotifyService.stop(this) }
            }
        }
    }

    /** Minta izin penting satu per satu (masing-masing sekali) dengan penjelasan. */
    private fun systemSettings() {
        if (dialogOpen || isFinishing || Store.token(this).isEmpty()) return
        val nm = getSystemService(NotificationManager::class.java)
        val pkg = Uri.parse("package:$packageName")
        if (!nm.areNotificationsEnabled()) {
            if (Build.VERSION.SDK_INT >= 33 && !Store.flag(this, "askNotif2")) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2); return
            }
            if (!Store.flag(this, "notifSet2")) {
                explain("Notifikasi mati", "Aktifkan notifikasi NexaChat supaya pesan dan panggilan masuk bisa muncul.",
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)); return
            }
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent() && !Store.flag(this, "fsi2")) {
            explain("Izinkan notifikasi layar penuh", "Supaya panggilan masuk tampil penuh saat HP terkunci.",
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)); return
        }
        if (!Settings.canDrawOverlays(this) && !Store.flag(this, "overlay2")) {
            explain("Tampil di atas aplikasi lain", "Aktifkan izin ini agar layar panggilan langsung menutupi layar, walaupun HP sedang dipakai.",
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)); return
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName) && !Store.flag(this, "batt2")) {
            explain("Jalankan di latar", "Pilih \"Izinkan\" agar panggilan tetap masuk saat layar mati.",
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        }
    }

    private fun explain(title: String, msg: String, target: Intent) {
        dialogOpen = true
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setCancelable(false)
            .setPositiveButton("Buka pengaturan") { _, _ -> dialogOpen = false; runCatching { startActivity(target) } }
            .setNegativeButton("Nanti") { _, _ -> dialogOpen = false; systemSettings() }.show()
    }

    private fun askUrl() {
        if (dialogOpen) return; dialogOpen = true
        val et = EditText(this).apply {
            hint = "https://chat.namakamu.workers.dev"; setText(Store.url(this@MainActivity))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI; setSingleLine()
        }
        AlertDialog.Builder(this).setTitle("Alamat server NexaChat")
            .setMessage("Masukkan URL Cloudflare Worker kamu").setView(et).setCancelable(false)
            .setPositiveButton("Simpan") { _, _ ->
                dialogOpen = false
                var u = et.text.toString().trim()
                if (u.isEmpty()) { askUrl(); return@setPositiveButton }
                if (!u.startsWith("http")) u = "https://$u"
                Store.setUrl(this, u); loaded = false; open(intent)
            }.show()
    }

    private fun offline() {
        if (dialogOpen) return; dialogOpen = true
        AlertDialog.Builder(this).setTitle("Tidak bisa terhubung")
            .setMessage("Periksa internet atau alamat server.").setCancelable(false)
            .setPositiveButton("Coba lagi") { _, _ -> dialogOpen = false; web.loadUrl(Store.url(this) + "/") }
            .setNegativeButton("Ganti URL") { _, _ -> dialogOpen = false; askUrl() }.show()
    }

    private fun js(code: String, cb: ((String) -> Unit)? = null) = web.evaluateJavascript(code) { cb?.invoke(it ?: "") }
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "")
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    /** Dipanggil dari JavaScript web (window.NexaApp). */
    inner class Bridge {
        @JavascriptInterface fun onLogin(token: String, me: String) {
            Store.setLogin(this@MainActivity, token, me)
            NotifyService.start(this@MainActivity)
        }
        @JavascriptInterface fun onLogout() {
            Store.clearLogin(this@MainActivity)
            NotifyService.stop(this@MainActivity)
        }
        @JavascriptInterface fun callState(active: Boolean) {
            if (NotifyService.inCall == active) return
            NotifyService.inCall = active
            Handler(Looper.getMainLooper()).post {
                NotifyService.instance?.updateFg()
                if (!active) {
                    if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(false)
                    if (!NotifyService.appVisible) { web.onPause(); web.pauseTimers() }
                }
            }
        }
    }
}
