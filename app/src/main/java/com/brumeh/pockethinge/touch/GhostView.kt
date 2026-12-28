package com.brumeh.pockethinge.touch

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.brumeh.pockethinge.R
import java.util.Locale
import kotlin.math.hypot

/**
 * A round as the top screen shows it. [countdown]: whole seconds before it records, null once it records. [taps],
 * [onTime] and [lit] (the tap box is lit now): round 2 only.
 */
data class GhostLive(
    val kind: GhostKind,
    val lengthMs: Long,
    val countdown: Int?,
    val elapsedMs: Long = 0,
    val touches: Int = 0,
    val power: GhostPower? = null,
    val taps: Int = 0,
    val onTime: Int = 0,
    val lit: Boolean = false,
    /** Waiting for the proof tap, before the countdown. */
    val check: Boolean = false,
    /** The proof tap came, but the touchscreen's signal didn't come with it: this round won't be checked. */
    val checkFailed: Boolean = false,
)

/**
 * The touchscreen check of one round, from the reader. [proofNeeded]: the round starts with the proof tap. [proofTap]
 * answers whether a tap at that time (uptime ms) came with a raw touch-down. [judge] gives, at the round's end, each
 * touch's verdict (null when not checked) and why it isn't checked.
 */
class GhostCheck(
    val proofNeeded: Boolean,
    val proofTap: (tapAt: Long, answer: (Boolean) -> Unit) -> Unit,
    val judge: (startMs: Long, endMs: Long, skipped: Boolean, touches: List<Contact>) -> ScreenVerdict,
)

/** A round's touchscreen verdict: each touch seen or not (null: not checked), why not, and the touch-downs never delivered. */
data class ScreenVerdict(val screen: List<Boolean>?, val notChecked: TouchSignal.Unchecked?, val undelivered: List<GhostRawPoint>? = null)

/** "0:38" */
fun clock(ms: Long): String = (ms / 1000).let { "%d:%02d".format(Locale.ROOT, it / 60, it % 60) }

/**
 * One Ghost recorder round on the bottom screen: the countdown, then the map, where each touch shows where it landed.
 * Every touch event goes to a [ContactRecorder] that starts at the countdown's end, so a touch made before then counts
 * only once it has lifted and come back.
 */
@SuppressLint("ViewConstructor")
internal class GhostView(
    context: Context,
    private val kind: GhostKind,
    private val lengthMs: Long,
    private val asked: Boolean,
    private val check: GhostCheck?,
    private val live: (GhostLive) -> Unit,
    private val done: (GhostRound) -> Unit,
) : View(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    /** Waiting for the proof tap: the countdown starts after it. */
    private var proving = check?.proofNeeded == true
    private var proofTapped = false
    private var skipped = false
    private var checkFailed = false
    private var startMs = if (proving) Long.MAX_VALUE else SystemClock.uptimeMillis() + GhostRules.COUNTDOWN_MS
    private var recorder = ContactRecorder(startMs)

    /** Where each touch began, px, and when, ms from the start: for the map only. */
    private class Mark(val atMs: Long, val x: Float, val y: Float)
    private val marks = mutableListOf<Mark>()
    private val taps = mutableListOf<Long>()
    private var onTime = 0
    private var startedAt = 0L
    private var powerStart: GhostPower? = null
    private var power: GhostPower? = null
    private var powerReadAt = 0L
    private var servicesStart = 0
    private var finished = false

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun paint(color: Long, size: Float, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toInt()
        textSize = sp(size)
        textAlign = Paint.Align.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private val number = paint(ON, 96f, bold = true)
    private val big = paint(ON, 22f)
    private val line = paint(MUTED, 18f)
    private val small = paint(MUTED, 16f)
    private val label = paint(MUTED, 14f).apply { textAlign = Paint.Align.LEFT }
    private val dotText = paint(0xFF111111, 14f, bold = true)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ON.toInt() }
    private val strip = Paint().apply { color = 0xFF16171A.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MUTED.toInt(); style = Paint.Style.STROKE; strokeWidth = 2 * density }

    private val tick = object : Runnable {
        override fun run() {
            step()
            if (!finished) handler.postDelayed(this, TICK_MS)
        }
    }

    init {
        handler.post(tick)
    }

    private fun now() = SystemClock.uptimeMillis()
    private fun elapsed() = if (proving) 0 else (now() - startMs).coerceIn(0, lengthMs)

    /** The proof tap is over (or skipped): the countdown starts now. */
    private fun counting() {
        if (!proving || finished) return
        proving = false
        startMs = now() + GhostRules.COUNTDOWN_MS
        recorder = ContactRecorder(startMs)
        publish()
        invalidate()
    }

    /** "Start without the check": the round runs, not checked. */
    fun skipCheck() {
        if (!proving) return
        skipped = true
        counting()
    }
    private fun lit(el: Long) = kind == GhostKind.TOP_ONLY && el % GhostRules.CUE_EVERY_MS < GhostRules.CUE_LIT_MS

    private fun step() {
        // Waiting for the proof tap: no start yet (and no end to reach).
        if (proving) { publish(); invalidate(); return }
        val t = now()
        if (t >= startMs && powerStart == null) {
            startedAt = System.currentTimeMillis()
            powerStart = ghostPower(context)
            power = powerStart
            powerReadAt = t
            servicesStart = ghostServices(context)
        } else if (powerStart != null && t - powerReadAt >= POWER_EVERY_MS) {
            power = ghostPower(context)
            powerReadAt = t
        }
        if (t >= startMs + lengthMs) finish() else {
            publish()
            invalidate()
        }
    }

    private fun publish() {
        val t = now()
        val el = elapsed()
        val left = if (proving) (GhostRules.COUNTDOWN_MS / 1000).toInt() else if (t < startMs) ((startMs - t + 999) / 1000).toInt() else null
        live(GhostLive(kind, lengthMs, left, el, recorder.count, power, taps.size, onTime, lit(el), check = proving, checkFailed = checkFailed))
    }

    /** A tap in round 2's box on the top screen; before the start it counts for nothing. */
    fun topTap() {
        if (finished || now() < startMs) return
        val el = elapsed()
        taps += el
        if (lit(el)) onTime++
        publish()
        invalidate()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (finished) return true
        if (proving) {
            // One tap, not counted: the countdown starts once it is judged.
            if (e.actionMasked == MotionEvent.ACTION_DOWN && !proofTapped) {
                proofTapped = true
                check?.proofTap?.invoke(e.eventTime) { ok -> handler.post { checkFailed = !ok; counting() } }
            }
            return true
        }
        recorder.feed(e, density)
        val a = e.actionMasked
        if ((a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_POINTER_DOWN) && e.eventTime >= startMs) {
            marks += Mark(e.eventTime - startMs, e.getX(e.actionIndex), e.getY(e.actionIndex))
        }
        publish()
        invalidate()
        return true
    }

    private fun finish() {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        val touches = recorder.finish(startMs + lengthMs).filter { it.atMs < lengthMs }
        val v = check?.judge?.invoke(startMs, startMs + lengthMs, skipped, touches) ?: ScreenVerdict(null, null)
        done(
            GhostRound(
                kind, lengthMs, startedAt, width / density, height / density, powerStart ?: ghostPower(context), ghostPower(context),
                servicesStart, ghostServices(context), touches, taps.toList(), servicesAsked = asked, screen = v.screen, notChecked = v.notChecked, undelivered = v.undelivered, startUptimeMs = startMs,
            ),
        )
    }

    /** Ends the round without a result. */
    fun cancel() {
        finished = true
        handler.removeCallbacksAndMessages(null)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(BG.toInt())
        val w = width.toFloat()
        val h = height.toFloat()
        val t = now()
        if (proving) {
            // A 120 dp target with a dot in it and the words under it: one tap anywhere does, the target says where.
            c.drawCircle(w / 2, h * 0.45f, 60 * density, ring)
            c.drawCircle(w / 2, h * 0.45f, 8 * density, dot)
            c.drawText(context.getString(R.string.ghost_check_target), w / 2, h * 0.45f + 100 * density, big)
            c.drawText(context.getString(R.string.ghost_check_target_sub), w / 2, h * 0.45f + 130 * density, small)
            return
        }
        if (t < startMs) {
            val n = ((startMs - t + 999) / 1000).toInt()
            c.drawText(n.toString(), w / 2, h * 0.46f, number)
            c.drawText(context.getString(R.string.ghost_b_letgo), w / 2, h * 0.595f, big)
            c.drawText(context.getString(R.string.ghost_b_starts, n), w / 2, h * 0.66f, small)
            return
        }
        // The edge strips, where Back takes swipes: "near an edge" starts there.
        val e = GhostRules.EDGE_DP * density
        c.drawRect(0f, 0f, e, h, strip)
        c.drawRect(w - e, 0f, w, h, strip)
        val left = clock(lengthMs - elapsed())
        if (kind == GhostKind.TOP_ONLY) {
            c.drawText(context.getString(R.string.ghost_b_r2, left), w / 2, 53 * density, small)
            c.drawText(context.getString(R.string.ghost_b_dont), w / 2, h * 0.5f, line)
        } else {
            c.drawText(context.getString(R.string.ghost_b_dont_left, left), w / 2, h * 0.5f, line)
        }
        drawMarks(c, w)
    }

    /** Touches closer than a dot to an earlier one share its dot, which then reads "×N": a cluster never hides a touch. */
    private fun drawMarks(c: Canvas, w: Float) {
        val r = 14 * density
        val clusters = mutableListOf<MutableList<Int>>()
        marks.forEachIndexed { i, m ->
            clusters.firstOrNull { hypot(marks[it[0]].x - m.x, marks[it[0]].y - m.y) < 2 * r }?.add(i) ?: clusters.add(mutableListOf(i))
        }
        var firstAfter = true
        clusters.forEach { cl ->
            val m = marks[cl[0]]
            val before = taps.lastOrNull { it <= m.atMs }?.let { m.atMs - it }?.takeIf { it < GhostRules.TAP_WINDOW_MS }
            if (kind == GhostKind.TOP_ONLY && before != null) c.drawCircle(m.x, m.y, 22 * density, ring)
            c.drawCircle(m.x, m.y, r, dot)
            c.drawText((cl[0] + 1).toString(), m.x, m.y - (dotText.descent() + dotText.ascent()) / 2, dotText)
            val text = when {
                cl.size > 1 -> "×${cl.size}"
                kind != GhostKind.TOP_ONLY -> clock(m.atMs)
                before == null -> context.getString(R.string.ghost_b_no_tap)
                else -> {
                    val s = String.format(Locale.getDefault(), "%.1f", before / 1000f)
                    context.getString(if (firstAfter) R.string.ghost_b_after else R.string.ghost_b_after_short, s).also { firstAfter = false }
                }
            }
            val tw = label.measureText(text)
            val x = if (m.x + 26 * density + tw <= w - 8 * density) m.x + 26 * density else m.x - 26 * density - tw
            c.drawText(text, x, m.y - (label.descent() + label.ascent()) / 2, label)
        }
    }

    private companion object {
        const val TICK_MS = 200L
        const val POWER_EVERY_MS = 5_000L
        const val BG = 0xFF111214
        const val ON = 0xFFE6E6E8
        const val MUTED = 0xFFB4B5BC
    }
}
