package com.brumeh.pockethinge.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.brumeh.pockethinge.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One touchpad session: the pad over the whole bottom screen and the cursor on the top one, both
 * accessibility overlays that never take focus (the game keeps the pad). One finger moves the
 * cursor, a short tap clicks where it is, two fingers scroll; Done ends the session.
 *
 * With a shell ([spawn] not null) the pad drives a virtual mouse instead: real relative motion, so a
 * game that grabs the pointer moves its own cursor, and Android draws its pointer for the rest; a
 * two-finger tap right-clicks. If the mouse can't start, the ring and gestures take over.
 */
class PadSession(
    private val service: AccessibilityService,
    private val pad: Touchpad,
    private val spawn: (suspend () -> Process?)?,
    /** Mouse can run (a shell exists): the pad shows its Mouse | Touch switch. */
    private val canSwitch: Boolean,
    /** True when the game in front ignores a mouse (DOSBox Pure in Touchpad mode): the pad says so. */
    private val dosbox: (suspend () -> Boolean)? = null,
    private val onEnd: () -> Unit,
) {
    private var bottom: Pair<WindowManager, View>? = null
    private var top: Pair<WindowManager, CursorView>? = null
    private var topDisplay: Display? = null
    private var w = 1920
    private var h = 1080
    private var x = 0f
    private var y = 0f
    @Volatile private var mouse: VirtualMouse? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stopped = false
    private val wheel = Steps(WHEEL_PX)

    fun start(): Boolean {
        val dm = service.getSystemService(DisplayManager::class.java)
        val topDisplay = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return false
        val bottomDisplay = dm.getDisplay(BOTTOM) ?: return false
        this.topDisplay = topDisplay
        DisplayMetrics().also { topDisplay.getRealMetrics(it); w = it.widthPixels; h = it.heightPixels }
        x = w / 2f
        y = h / 2f
        if (spawn == null) {
            if (!addCursor(topDisplay)) return false
        } else {
            scope.launch {
                val p = withContext(Dispatchers.IO) { spawn.invoke() }
                if (stopped) p?.destroy() else if (p != null) mouse = VirtualMouse(p) else addCursor(topDisplay)
            }
        }

        val bc = com.brumeh.pockethinge.windowContext(service, bottomDisplay, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        val surface = padView(bc)
        val blp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        val bwm = bc.getSystemService(WindowManager::class.java)
        if (runCatching { bwm.addView(surface, blp) }.isFailure) {
            stop()
            return false
        }
        bottom = bwm to surface
        return true
    }

    /** The ring on the top screen, for the gesture pointer. */
    private fun addCursor(topDisplay: Display): Boolean {
        val tc = com.brumeh.pockethinge.windowContext(service, topDisplay, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        val cursor = CursorView(tc)
        val tlp = WindowManager.LayoutParams(
            cursor.size, cursor.size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        val twm = tc.getSystemService(WindowManager::class.java)
        if (runCatching { twm.addView(cursor, tlp) }.isFailure) return false
        top = twm to cursor
        place()
        return true
    }

    fun stop() {
        stopped = true
        scope.cancel()
        mouse?.close()
        mouse = null
        bottom?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        top?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        bottom = null
        top = null
    }

    private fun place() {
        val (wm, v) = top ?: return
        val lp = v.layoutParams as WindowManager.LayoutParams
        // The ring's centre is the click point.
        lp.x = (x - v.size / 2f).toInt()
        lp.y = (y - v.size / 2f).toInt()
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun padView(c: Context): View {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics).toInt()
        val root = FrameLayout(c).apply { setBackgroundColor(0xFF0B0C0E.toInt()) }
        dosbox?.let { check ->
            val note = TextView(c).apply {
                text = c.getString(R.string.pad_dosbox_touchpad)
                setTextColor(0xFFFFC857.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            root.addView(note, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(dp(48f), dp(48f), dp(48f), 0) })
            scope.launch { if (withContext(Dispatchers.IO) { check() }) note.visibility = View.VISIBLE }
        }
        root.addView(
            TextView(c).apply {
                text = c.getString(if (spawn != null) R.string.pad_hint_mouse else R.string.pad_hint)
                setTextColor(0xFF7F8082.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
            },
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        // Done: bottom right, inside the 48 dp edge-Back inset.
        root.addView(
            TextView(c).apply {
                text = c.getString(R.string.panel_done)
                setTextColor(0xFFE6E6E8.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    cornerRadius = dp(16f).toFloat()
                    setColor(0xFF17181B.toInt())
                    setStroke(dp(1f), 0xFF6E6F76.toInt())
                }
                setOnClickListener { onEnd() }
            },
            FrameLayout.LayoutParams(dp(160f), dp(64f), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(48f), dp(16f)) },
        )
        if (canSwitch) root.addView(modeSwitch(c, ::dp), FrameLayout.LayoutParams(dp(240f), dp(64f), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(48f), 0, 0, dp(16f)) })
        root.setOnTouchListener(Tracker())
        return root
    }

    /** Mouse | Touch, the one in use filled; a tap on the other starts the pad again in that mode. */
    private fun modeSwitch(c: Context, dp: (Float) -> Int): View {
        val now = if (spawn != null) PadMode.MOUSE else PadMode.TOUCH
        return android.widget.LinearLayout(c).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat()
                setColor(0xFF17181B.toInt())
                setStroke(dp(1f), 0xFF6E6F76.toInt())
            }
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            listOf(PadMode.MOUSE to R.string.tp_mode_mouse, PadMode.TOUCH to R.string.tp_mode_touch).forEach { (m, label) ->
                val on = m == now
                addView(
                    TextView(c).apply {
                        text = c.getString(label)
                        setTextColor(if (on) 0xFFD4F4FA.toInt() else 0xFFE6E6E8.toInt())
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                        gravity = Gravity.CENTER
                        if (on) background = GradientDrawable().apply { cornerRadius = dp(12f).toFloat(); setColor(0xFF1B3E47.toInt()) }
                        isSelected = on
                        // After this tap is done: switching tears this view down.
                        if (!on) setOnClickListener { v -> v.post { pad.setMode(m) } }
                    },
                    android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 1f),
                )
            }
        }
    }

    /** Reads the fingers on the pad: moves, taps, two-finger scrolls. */
    private inner class Tracker : View.OnTouchListener {
        private var downAt = 0L
        private var lastX = 0f
        private var lastY = 0f
        private var travel = 0f
        private var multi = false
        private var scrollX = 0f
        private var scrollY = 0f
        private var multiAt = 0L

        /** The fingers' centre, leaving out [skip] (the finger lifting in a POINTER_UP). */
        private fun avg(e: MotionEvent, skip: Int = -1): Pair<Float, Float> {
            var sx = 0f
            var sy = 0f
            var n = 0
            for (i in 0 until e.pointerCount) {
                if (i == skip) continue
                sx += e.getX(i)
                sy += e.getY(i)
                n++
            }
            return sx / n to sy / n
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val gain = pad.speed.value.gain
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Every sample of this gesture (second finger included) as it arrives, not batched and resampled for the next
                    // frame; only on a fast top. The mode is the top's physical rate now, read at each down since it can change.
                    if ((topDisplay?.mode?.refreshRate ?: 0f) > UNBUFFERED_ABOVE_HZ) v.requestUnbufferedDispatch(e)
                    downAt = SystemClock.uptimeMillis()
                    lastX = e.x
                    lastY = e.y
                    travel = 0f
                    multi = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multi = true
                    multiAt = SystemClock.uptimeMillis()
                    avg(e).let { (ax, ay) -> lastX = ax; lastY = ay }
                    scrollX = 0f
                    scrollY = 0f
                }
                MotionEvent.ACTION_MOVE -> {
                    val (ax, ay) = if (multi) avg(e) else e.x to e.y
                    val dx = ax - lastX
                    val dy = ay - lastY
                    lastX = ax
                    lastY = ay
                    val m = mouse
                    if (multi) {
                        scrollX += dx
                        scrollY += dy
                        // Fingers down pull the page down, as on a phone: the wheel turns up.
                        m?.wheel(wheel.take(dy))
                    } else if (m != null) {
                        travel += kotlin.math.hypot(dx, dy)
                        m.move(dx * gain, dy * gain)
                    } else {
                        travel += kotlin.math.hypot(dx, dy)
                        PadMath.move(x, y, dx, dy, gain, w, h).let { (nx, ny) -> x = nx; y = ny }
                        place()
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> if (multi) {
                    val m = mouse
                    if (m != null) {
                        if (PadMath.isTap(SystemClock.uptimeMillis() - multiAt, kotlin.math.hypot(scrollX, scrollY))) m.click(UinputJson.BTN_RIGHT)
                        multiAt = 0L
                    } else PadMath.scroll(x, y, scrollX, scrollY, gain, w, h)?.let { (ex, ey) -> stroke(x, y, ex, ey, SCROLL_MS) }
                    scrollX = 0f
                    scrollY = 0f
                    // The next move starts from the fingers that stay, so the centre doesn't jump to them.
                    avg(e, e.actionIndex).let { (ax, ay) -> lastX = ax; lastY = ay }
                }
                MotionEvent.ACTION_UP -> if (!multi && PadMath.isTap(SystemClock.uptimeMillis() - downAt, travel)) {
                    mouse?.click(UinputJson.BTN_LEFT) ?: stroke(x, y, x, y, TAP_MS)
                }
            }
            return true
        }
    }

    /** A touch on the top screen, as a finger would make it (taps and scrolls are what apps understand). */
    private fun stroke(fx: Float, fy: Float, tx: Float, ty: Float, ms: Long) {
        val path = Path().apply {
            moveTo(fx, fy)
            lineTo(tx, ty)
        }
        val g = GestureDescription.Builder().setDisplayId(Display.DEFAULT_DISPLAY).addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        service.dispatchGesture(g, null, null)
    }

    /** A ring with a dot at its centre: the click point, easy to see over a game. */
    private class CursorView(c: Context) : View(c) {
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 32f, c.resources.displayMetrics).toInt()
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = size / 10f
            color = 0xFFFFFFFF.toInt()
            setShadowLayer(size / 8f, 0f, 0f, 0xFF000000.toInt())
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3CCBE8.toInt() }

        override fun onDraw(canvas: Canvas) {
            val c = size / 2f
            canvas.drawCircle(c, c, size / 2.8f, ring)
            canvas.drawCircle(c, c, size / 12f, dot)
        }
    }

    private companion object {
        const val BOTTOM = 2
        const val TAP_MS = 40L
        const val SCROLL_MS = 200L
        /** Finger travel on the pad for one wheel notch. */
        const val WHEEL_PX = 40f
        /**
         * The bottom panel reports 100 times a second. A top at or below that gets one report or more per frame, and
         * Android's resampling moves the cursor more evenly for less work; above it, unbatched moves arrive sooner.
         */
        const val UNBUFFERED_ABOVE_HZ = 100f
    }
}
