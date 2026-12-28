package com.brumeh.pockethinge.touch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlin.math.hypot
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Hinge may show windows over other apps, granting it through the shell when it can. */
suspend fun ensureOverlay(context: Context, shell: ShellManager): Boolean {
    if (Settings.canDrawOverlays(context)) return true
    if (shell.status.value.hasShell) {
        runCatching { shell.exec(Privilege.SHELL, "appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow") }
    }
    return Settings.canDrawOverlays(context)
}

enum class TouchTest { CHECK, ACCURACY, GHOST }

/** A finished test's raw numbers; [TouchStats] turns them into results. */
sealed interface TestOutcome {
    data class Check(val latencies: List<Long>, val missed: Int, val total: Int) : TestOutcome
    data class Accuracy(val errorsPx: List<Float>, val missed: Int, val total: Int) : TestOutcome
}

/**
 * Runs a touch test in a window on the bottom screen that never takes focus, so the pad stays on the
 * top screen, where Stop is. One test at a time; [stop] removes the window without a result.
 */
class TouchTests(private val context: Context) {
    private var window: Pair<WindowManager, View>? = null

    /** A test window is up: the bottom panel steps aside so it never covers the targets. */
    val active = kotlinx.coroutines.flow.MutableStateFlow(false)

    fun start(test: TouchTest, onDone: (TestOutcome) -> Unit): Boolean {
        // The Ghost recorder runs through [startGhost].
        if (test == TouchTest.GHOST) return false
        stop()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(BOTTOM) ?: return false
        val wc = com.brumeh.pockethinge.windowContext(context, display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        val wm = wc.getSystemService(WindowManager::class.java)
        val view = TestView(wc, test) { outcome ->
            stop()
            onDone(outcome)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        return runCatching { wm.addView(view, lp) }.isSuccess.also {
            if (it) window = wm to view
            active.value = it
        }
    }

    /** The round's touchscreen reader, from the round's start to its end. */
    private var reader: TouchReader? = null
    private val signalPrefs by lazy { context.getSharedPreferences("touch_signal", Context.MODE_PRIVATE) }
    private val readerScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)

    private fun bootCount() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    /** A reading has delivered a real touch since the DS last started. */
    private fun proved() = signalPrefs.getInt(PROVED_BOOT, -2) == bootCount()

    /** The round's touchscreen check with root: the reader runs from the round's start (proof tap included) to its end. */
    private fun check(root: Boolean): GhostCheck {
        val r = if (root) TouchReader({ (context.applicationContext as com.brumeh.pockethinge.PocketHingeApp).shell.spawn(it) }).also { it.start() } else null
        reader = r
        return GhostCheck(
            proofNeeded = r != null && !proved(),
            proofTap = { tapAt, answer ->
                readerScope.launch {
                    // Until the raw touch-down's time has passed: matched, the reading is proven for this boot.
                    var ok = false
                    while (!ok && SystemClock.uptimeMillis() <= tapAt + TouchSignal.PROOF_MS + PROOF_SLACK_MS) {
                        ok = r != null && TouchSignal.proofTap(tapAt, r.downs().map { it.atMs })
                        if (!ok) kotlinx.coroutines.delay(25)
                    }
                    if (ok) signalPrefs.edit().putInt(PROVED_BOOT, bootCount()).apply()
                    answer(ok)
                }
            },
            judge = { startMs, endMs, skipped, touches ->
                val reading = r?.stop()
                val unchecked = TouchSignal.check(root, reading, startMs, endMs, proved(), skipped)
                if (unchecked != null) ScreenVerdict(null, unchecked) else {
                    // The round's own raw touch-downs: from its start to its end.
                    val raw = r!!.downs().filter { it.atMs in (startMs - TouchSignal.MATCH_MS)..(endMs + TouchSignal.MATCH_MS) }
                    val at = touches.map { it.downAt }
                    ScreenVerdict(TouchSignal.match(at, raw.map { it.atMs }), null, TouchSignal.undelivered(at, raw, startMs, endMs - TouchSignal.MATCH_MS).map { GhostRawPoint(it.x, it.y) })
                }
            },
        )
    }

    /** "Start without the check", while the proof tap waits. */
    fun ghostSkipCheck() {
        (window?.second as? GhostView)?.skipCheck()
    }

    /**
     * A Ghost recorder round of [kind], [lengthMs] long after its countdown; [live] follows it, [onDone] gets its result.
     * With [root] the touchscreen's own signal is read for the round.
     */
    fun startGhost(kind: GhostKind, lengthMs: Long, asked: Boolean, root: Boolean, live: (GhostLive) -> Unit, onDone: (GhostRound) -> Unit): Boolean {
        stop()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(BOTTOM) ?: return false
        val wc = com.brumeh.pockethinge.windowContext(context, display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        val wm = wc.getSystemService(WindowManager::class.java)
        val view = GhostView(wc, kind, lengthMs, asked, check(root), live) { round ->
            stop()
            onDone(round)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // A 10 minute round must not end with the screen timing out.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.OPAQUE,
        )
        return runCatching { wm.addView(view, lp) }.isSuccess.also {
            if (it) window = wm to view
            else {
                // No window: nothing would ever end the round, so its reader stops here.
                view.cancel()
                reader?.stop()
                reader = null
            }
            active.value = it
        }
    }

    /** A tap in round 2's box on the top screen. */
    fun ghostTap() {
        (window?.second as? GhostView)?.topTap()
    }

    fun stop() {
        // Stop, B, a closed page or the round's end: the reader never outlives the round.
        reader?.stop()
        reader = null
        window?.let { (wm, v) ->
            (v as? TestView)?.cancel()
            (v as? GhostView)?.cancel()
            runCatching { wm.removeView(v) }
        }
        window = null
        active.value = false
    }

    private companion object {
        const val BOTTOM = 2
        const val PROVED_BOOT = "proved_boot"
        /** The reader's line can trail the tap's raw event by a moment. */
        const val PROOF_SLACK_MS = 200L
    }
}

/** Check and Accuracy: draws the targets, takes the touches and reports when the test ends. */
@SuppressLint("ViewConstructor")
private class TestView(context: Context, private val test: TouchTest, private val done: (TestOutcome) -> Unit) : View(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val radius = 28 * density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3CCBE8.toInt(); style = Paint.Style.STROKE; strokeWidth = 4 * density }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3CCBE8.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E6E8.toInt(); textSize = 20 * density; textAlign = Paint.Align.CENTER }

    private var targets: List<Pair<Float, Float>> = emptyList()
    private var index = 0
    private val latencies = mutableListOf<Long>()
    private val errors = mutableListOf<Float>()
    private var missed = 0
    private var finished = false

    private val timeout = Runnable { miss() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Clear of the edge-Back strips (48 dp) and AYANEO's pill at the top centre.
        val m = 64 * density
        val area = Rect(m.toInt(), m.toInt(), (w - m).toInt(), (h - m).toInt())
        targets = when (test) {
            TouchTest.CHECK -> Random(SEED).let { r -> List(CHECK_TARGETS) { area.left + r.nextFloat() * area.width() to area.top + r.nextFloat() * area.height() } }
            TouchTest.ACCURACY -> (0..2).flatMap { row -> (0..2).map { col -> area.left + area.width() * col / 2f to area.top + area.height() * row / 2f } }
            TouchTest.GHOST -> emptyList()
        }
        // Edge Back would take swipes near the sides: the whole window is excluded (Android caps it per edge).
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
        if (index == 0 && !finished) next()
    }

    private fun next() {
        handler.removeCallbacks(timeout)
        if (index >= targets.size) {
            finish(
                if (test == TouchTest.CHECK) TestOutcome.Check(latencies.toList(), missed, targets.size)
                else TestOutcome.Accuracy(errors.toList(), missed, targets.size),
            )
            return
        }
        val (x, y) = targets[index]
        // For checks with injected taps: where the target is, in this window's pixels.
        Log.i(TAG, "target $index ${x.toInt()} ${y.toInt()}")
        handler.postDelayed(timeout, TARGET_MS)
        invalidate()
    }

    private fun miss() {
        missed++
        index++
        next()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN || finished) return true
        val (x, y) = targets.getOrNull(index) ?: return true
        latencies += SystemClock.uptimeMillis() - e.eventTime
        errors += hypot(e.x - x, e.y - y)
        index++
        next()
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF111214.toInt())
        val prompt = context.getString(R.string.test_tap_bottom, (index + 1).coerceAtMost(targets.size), targets.size)
        c.drawText(prompt, width / 2f, height / 2f + height * 0.4f, text)
        targets.getOrNull(index)?.let { (x, y) ->
            c.drawCircle(x, y, radius, ring)
            c.drawCircle(x, y, 4 * density, dot)
        }
    }

    private fun finish(o: TestOutcome) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        done(o)
    }

    fun cancel() {
        finished = true
        handler.removeCallbacksAndMessages(null)
    }

    private companion object {
        const val TAG = "HingeTouchTest"
        const val CHECK_TARGETS = 20
        const val TARGET_MS = 4_000L
        const val SEED = 7
    }
}
