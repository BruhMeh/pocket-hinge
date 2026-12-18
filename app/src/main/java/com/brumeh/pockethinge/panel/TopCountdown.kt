package com.brumeh.pockethinge.panel

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.screens.ScreenOffState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The countdown of a bottom-off started from the panel, on the top screen: the bottom goes dark, so
 * Keep and Undo can't be there. A small window at the foot of the top screen that never takes focus
 * (the game keeps the pad); it goes when the countdown ends, on Keep, or once both screens are on.
 */
class TopCountdown(private val context: Context, private val state: StateFlow<ScreenOffState>, private val keep: () -> Unit, private val undo: () -> Unit) {
    private var window: Pair<WindowManager, View>? = null
    private var text: TextView? = null
    private var job: kotlinx.coroutines.Job? = null

    fun show(scope: CoroutineScope) {
        if (window != null) return
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val wc = context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, wc.resources.displayMetrics).toInt()
        fun shape(color: Int, edge: Int? = null) = GradientDrawable().apply {
            cornerRadius = dp(16f).toFloat()
            setColor(color)
            edge?.let { setStroke(dp(1f), it) }
        }
        val line = TextView(wc).apply {
            setTextColor(WARN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        }
        fun button(label: Int, filled: Boolean, onClick: () -> Unit) = TextView(wc).apply {
            text = wc.getString(label)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(if (filled) DARK else TEXT)
            background = shape(if (filled) ACCENT else TILE, if (filled) null else EDGE)
            minWidth = dp(160f)
            setPadding(dp(24f), 0, dp(24f), 0)
            setOnClickListener { onClick() }
        }
        val root = LinearLayout(wc).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = shape(BG, EDGE)
            setPadding(dp(24f), dp(12f), dp(12f), dp(12f))
            addView(line, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(24f) })
            addView(button(R.string.keep, filled = false, onClick = keep), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(56f)).apply { marginEnd = dp(12f) })
            // Undo is the safe choice: the filled one.
            addView(button(R.string.scr_undo, filled = true, onClick = undo), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(56f)))
        }
        val lp = WindowManager.LayoutParams(
            // A set width (70 % of the top screen): a wrap-content overlay is first measured at a narrow
            // preferred width, which cut Undo off.
            (wc.resources.displayMetrics.widthPixels * 0.7f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48f)
        }
        val wm = wc.getSystemService(WindowManager::class.java)
        if (runCatching { wm.addView(root, lp) }.isFailure) return
        window = wm to root
        text = line
        job = scope.launch {
            state.collect { s ->
                val left = s.countdown
                if (s.mode == ScreenOffMode.NONE || left == null) {
                    remove()
                    return@collect
                }
                text?.text = context.getString(R.string.scr_off_top_line, left)
            }
        }
    }

    fun remove() {
        job?.cancel()
        job = null
        window?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        window = null
        text = null
    }

    private companion object {
        val BG = 0xF0111214.toInt()
        val TILE = 0xFF17181B.toInt()
        val EDGE = 0xFF6E6F76.toInt()
        val TEXT = 0xFFE6E6E8.toInt()
        val WARN = 0xFFFFC857.toInt()
        val ACCENT = 0xFF3CCBE8.toInt()
        val DARK = 0xFF0B0C0E.toInt()
    }
}
