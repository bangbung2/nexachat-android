package com.nexachat.app

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Layar panggilan masuk penuh (muncul di atas lock screen). Tanpa XML agar APK kecil. */
class CallActivity : Activity() {
    companion object { @Volatile var current: CallActivity? = null }
    private var callId = ""
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        callId = intent.getStringExtra("id") ?: run { finish(); return }
        current = this
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = 0xFF16372F.toInt(); window.navigationBarColor = 0xFF020706.toInt()

        val name = intent.getStringExtra("name") ?: "Seseorang"
        val video = intent.getBooleanExtra("video", false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(56), dp(24), dp(64))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF16372F.toInt(), 0xFF091712.toInt(), 0xFF020706.toInt()))
        }
        root.addView(text(if (video) "PANGGILAN VIDEO NEXACHAT" else "PANGGILAN SUARA NEXACHAT", 12f, 0xB3FFFFFF.toInt(), true))
        val avatar = TextView(this).apply {
            text = name.take(1).uppercase(); textSize = 48f; setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF00A884.toInt(), 0xFF34C759.toInt()))
                .apply { shape = GradientDrawable.OVAL }
        }
        root.addView(avatar, LinearLayout.LayoutParams(dp(124), dp(124)).apply { topMargin = dp(64) })
        ObjectAnimator.ofPropertyValuesHolder(avatar,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.07f), PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.07f)
        ).apply { duration = 900; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start() }
        root.addView(text(name, 30f, Color.WHITE, true), lp(24))
        root.addView(text(if (video) "Panggilan video masuk…" else "Panggilan suara masuk…", 16f, 0xBFFFFFFF.toInt(), false), lp(6))
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        row.addView(button("Tolak", 0xFFFF3B30.toInt(), 135f) { reject() })
        row.addView(View(this), LinearLayout.LayoutParams(dp(96), 1))
        row.addView(button("Terima", 0xFF34C759.toInt(), 0f) { accept() })
        root.addView(row)
        setContentView(root)
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); gravity = Gravity.CENTER; maxLines = 1
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private fun lp(top: Int) = LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(top) }

    private fun button(label: String, color: Int, rot: Float, onClick: () -> Unit): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val b = ImageView(this).apply {
            setImageResource(R.drawable.ic_call); rotation = rot; setColorFilter(Color.WHITE)
            setPadding(dp(21), dp(21), dp(21), dp(21)); elevation = dp(6).toFloat()
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            setOnClickListener { onClick() }
        }
        col.addView(b, LinearLayout.LayoutParams(dp(76), dp(76)))
        col.addView(text(label, 14f, Color.WHITE, false), lp(10))
        return col
    }

    private fun accept() {
        NotifyService.instance?.dismissCall(callId)
        if (callId == "test") { finish(); return }
        startActivity(Intent(this, MainActivity::class.java).putExtra("answer", callId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    private fun reject() {
        NotifyService.instance?.dismissCall(callId)
        Api.rejectCall(this, callId)
        finish()
    }

    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }
}
