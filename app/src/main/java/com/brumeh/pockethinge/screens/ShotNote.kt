package com.brumeh.pockethinge.screens

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast

/**
 * A toast-like note on the top screen for 2 s. Android drops toasts from an app in the background
 * whose notifications are off, and after a screenshot Hinge is in the background, so the note is an
 * overlay window that never takes focus or touches; a toast when overlays are not allowed.
 */
fun showShotNote(context: Context, text: String) {
    Handler(Looper.getMainLooper()).post {
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            return@post
        }
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val wc = context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = wc.getSystemService(WindowManager::class.java)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, wc.resources.displayMetrics).toInt()
        val view = TextView(wc).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
            background = GradientDrawable().apply {
                cornerRadius = dp(24f).toFloat()
                setColor(0xE6202124.toInt())
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(64f)
        }
        if (runCatching { wm.addView(view, lp) }.isFailure) return@post
        view.postDelayed({ runCatching { wm.removeView(view) } }, 2_000)
    }
}
