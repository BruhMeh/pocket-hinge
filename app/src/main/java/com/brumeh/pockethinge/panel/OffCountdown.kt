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
 * The countdown of a screen off, on the screen that stays on, when Hinge's own page is not there (off
 * from the panel, or the top off from Hinge): Keep and Undo can't be on the dark one. A small window at
 * the foot of that screen that never takes focus (the game keeps the pad); it goes when the countdown
 * ends, on Keep, or once both screens are on.
 */
class OffCountdown(private val context: Context, private val state: StateFlow<ScreenOffState>, private val keep: () -> Unit, private val undo: () -> Unit) {
    private var window: Pair<WindowManager, View>? = null
    private var text: TextView? = null
    private var job: kotlinx.coroutines.Job? = null

    /** [onTop]: the window on the top screen (the bottom is off), else on the bottom (the top is off). */
    fun show(scope: CoroutineScope, onTop: Boolean) {
        if (window != null) return
        val id = if (onTop) Display.DEFAULT_DISPLAY else PanelLogic.BOTTOM
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(id) ?: return
        val (wc, type) = com.brumeh.pockethinge.overlayWindow(context, display)
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, wc.resources.displayMetrics).toInt()
        fun shape(color: Int, edge: Int? = null) = GradientDrawable().apply {
            cornerRadius = dp(16f).toFloat()
            setColor(color)
            edge?.let { setStroke(dp(1f), it) }
        }
        val line = TextView(wc).apply {
            setTextColor(WARN)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        }
        fun button(label: Int, filled: Boolean, onClick: () -> Unit) = TextView(wc).apply {
            text = wc.getString(label)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(if (filled) DARK else TEXT)
            background = shape(if (filled) ACCENT else TILE, if (filled) null else EDGE)
            minWidth = dp(112f)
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
            // A set width (80 % of the top screen, 95 % of the narrower bottom): a wrap-content overlay is
            // first measured at a narrow preferred width, which cut Undo off.
            (wc.resources.displayMetrics.widthPixels * (if (onTop) 0.8f else 0.95f)).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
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
                text?.text = context.getString(if (onTop) R.string.scr_off_top_line else R.string.scr_off_bottom_line, left)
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
