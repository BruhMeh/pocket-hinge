package com.brumeh.pockethinge.touch

import kotlin.math.roundToInt

/** What the Check found, worst first: the first cause the user can act on. */
enum class CheckVerdict { MISSED, SLOW_TOP, SLOW_DELIVERY, GOOD }

data class CheckResult(val medianMs: Long, val maxMs: Long, val missed: Int, val total: Int, val verdict: CheckVerdict)

/** How well the panel sees one tool. */
enum class ToolVerdict { GOOD, MISSES, IMPRECISE }

data class AccuracyResult(val meanMm: Float, val missed: Int, val total: Int, val verdict: ToolVerdict)

/** The touch tests' numbers. Pure, so they are checked in tests. */
object TouchStats {
    /** The bottom panel: 227 dpi. */
    const val PX_PER_MM = 227f / 25.4f

    /** Above this, delivery (kernel → app) is slow; it measured 1.7-2.8 ms median on the Pocket DS. */
    const val SLOW_DELIVERY_MS = 8L

    /** Every tool that registered measured 1.1-1.7 mm on the Pocket DS; past 2.5 mm taps land beside small targets. */
    const val IMPRECISE_MM = 2.5f

    fun median(v: List<Long>): Long = v.sorted().let { if (it.isEmpty()) 0 else it[it.size / 2] }

    /**
     * [latencies]: ms from the touch's kernel time to the app, one per tap that arrived; [missed]:
     * targets with no tap in time. [topFast]: the top runs at 120 Hz or more (the bottom is composed
     * on its vsync, so a slower top shows every bottom touch a frame later).
     */
    fun check(latencies: List<Long>, missed: Int, total: Int, topFast: Boolean): CheckResult {
        val median = median(latencies)
        val verdict = when {
            missed > 0 -> CheckVerdict.MISSED
            !topFast -> CheckVerdict.SLOW_TOP
            median > SLOW_DELIVERY_MS -> CheckVerdict.SLOW_DELIVERY
            else -> CheckVerdict.GOOD
        }
        return CheckResult(median, latencies.maxOrNull() ?: 0, missed, total, verdict)
    }

    /** [errorsPx]: distance from each target's centre to the tap, for taps that arrived. */
    fun accuracy(errorsPx: List<Float>, missed: Int, total: Int): AccuracyResult {
        val mean = if (errorsPx.isEmpty()) 0f else errorsPx.average().toFloat() / PX_PER_MM
        val verdict = when {
            missed > 0 -> ToolVerdict.MISSES
            mean > IMPRECISE_MM -> ToolVerdict.IMPRECISE
            else -> ToolVerdict.GOOD
        }
        return AccuracyResult((mean * 10).roundToInt() / 10f, missed, total, verdict)
    }
}
