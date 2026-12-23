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
)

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
    private val live: (GhostLive) -> Unit,
    private val done: (GhostRound) -> Unit,
) : View(context) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density
    private val startMs = SystemClock.uptimeMillis() + GhostRules.COUNTDOWN_MS
    private val recorder = ContactRecorder(startMs)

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
    private fun elapsed() = (now() - startMs).coerceIn(0, lengthMs)
    private fun lit(el: Long) = kind == GhostKind.TOP_ONLY && el % GhostRules.CUE_EVERY_MS < GhostRules.CUE_LIT_MS

    private fun step() {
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
        val left = if (t < startMs) ((startMs - t + 999) / 1000).toInt() else null
        live(GhostLive(kind, lengthMs, left, el, recorder.count, power, taps.size, onTime, lit(el)))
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
        done(
            GhostRound(
                kind, lengthMs, startedAt, width / density, height / density, powerStart ?: ghostPower(context), ghostPower(context),
                servicesStart, ghostServices(context), touches, taps.toList(), servicesAsked = asked,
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
