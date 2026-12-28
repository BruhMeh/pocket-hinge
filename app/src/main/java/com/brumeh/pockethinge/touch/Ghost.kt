package com.brumeh.pockethinge.touch

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Every threshold of the Ghost recorder, in one place. */
object GhostRules {
    const val COUNTDOWN_MS = 5_000L
    const val ROUND_MS = 60_000L
    const val LONG_MS = 600_000L

    /** Every pattern needs at least this many matching touches and this share of the touches it looks at. */
    const val MIN_MATCH = 4
    const val MIN_SHARE_PCT = 60

    /** 1 to this many touches are too few to show a pattern. */
    const val TOO_FEW_MAX = 3

    /** Same spot: within 10 mm of each other (1 dp = 1/160 inch). */
    const val SAME_SPOT_DP = 10f * 160f / 25.4f

    /** Near an edge: within this of it. */
    const val EDGE_DP = 48f

    /** Round 2: a bottom touch inside this after a top tap is "after a top tap"... */
    const val TAP_WINDOW_MS = 500L

    /** ...which counts only while the windows cover at most this share of the round. */
    const val MAX_COVER_PCT = 25

    /** Round 2 needs this many taps on top (it cues 20 in 60 s) to tell anything, unless "after a top tap" showed anyway. */
    const val MIN_TOP_TAPS = 10

    /** Round 2's tap cue: the box lights up for [CUE_LIT_MS] every [CUE_EVERY_MS]. */
    const val CUE_EVERY_MS = 3_000L
    const val CUE_LIT_MS = 1_000L

    /** A contact that went further than this from where it began moved (Android's touch slop). */
    const val MOVE_DP = 8f

    /** This many contacts at once is AYANEO's swap-screens gesture. */
    const val SWAP_FINGERS = 3

    /** Rounds kept; the oldest goes first. Enough for every round, repeats and a long run, so round 1 stays. */
    const val MAX_ROUNDS = 12

    fun enough(matching: Int, of: Int) = matching >= MIN_MATCH && matching * 100 >= of * MIN_SHARE_PCT
}

/** One contact on the bottom screen: times in ms from the round's start, places in dp where it began. */
@Serializable
data class Contact(
    val atMs: Long,
    val x: Float,
    val y: Float,
    val ms: Long,
    /** The most contacts down at once while this one was. */
    val fingers: Int = 1,
    val moved: Boolean = false,
    /** From where it began to where it ended. */
    val dx: Float = 0f,
    val dy: Float = 0f,
    /** Ended by ACTION_CANCEL: Android took the gesture (an edge swipe for Back does this). */
    val cancelled: Boolean = false,
    val tool: Int = 0,
    val device: String = "",
    val source: Int = 0,
    val size: Float = 0f,
    val pressure: Float = 0f,
    /** Contacts down at the same time share a group. */
    val group: Int = 0,
    /** Its down's MotionEvent.eventTime (uptime ms): matched to the touchscreen's own touch-downs on that clock. */
    val downAt: Long = 0,
    /** The kind of input it came from (touchscreen, mouse or virtual), never the device's name. Empty: not known. */
    val input: String = "",
)

/**
 * Collects contacts from a window's touch events, in dp and ms. A contact that began before [startMs] is ignored until it
 * lifts; one still down at the end ends there.
 */
class ContactRecorder(private val startMs: Long) {
    private class Open(
        val at: Long, val x: Float, val y: Float, val tool: Int, val device: String, val source: Int,
        val size: Float, val pressure: Float, val group: Int, var fingers: Int, val downAt: Long, val input: String,
    ) {
        var lastX = x
        var lastY = y
        var far = 0f
    }

    private val open = LinkedHashMap<Int, Open>()
    private val ignored = mutableSetOf<Int>()
    private val done = mutableListOf<Contact>()
    private var groups = 0

    /** Contacts so far, the ones still down included. */
    val count: Int get() = done.size + open.size

    fun down(id: Int, timeMs: Long, x: Float, y: Float, tool: Int = 0, device: String = "", source: Int = 0, size: Float = 0f, pressure: Float = 0f, input: String = "") {
        if (timeMs < startMs) {
            ignored += id
            return
        }
        val group = open.values.firstOrNull()?.group ?: ++groups
        val fingers = open.size + ignored.size + 1
        open.values.forEach { it.fingers = maxOf(it.fingers, fingers) }
        open[id] = Open(timeMs - startMs, x, y, tool, device, source, size, pressure, group, fingers, timeMs, input)
    }

    fun move(id: Int, x: Float, y: Float) {
        val c = open[id] ?: return
        c.lastX = x
        c.lastY = y
        c.far = maxOf(c.far, hypot(x - c.x, y - c.y))
    }

    fun up(id: Int, timeMs: Long) {
        if (ignored.remove(id)) return
        open.remove(id)?.let { done += it.end(timeMs, cancelled = false) }
    }

    /** ACTION_CANCEL ends every contact of the gesture. */
    fun cancel(timeMs: Long) {
        ignored.clear()
        open.values.forEach { done += it.end(timeMs, cancelled = true) }
        open.clear()
    }

    fun finish(timeMs: Long): List<Contact> {
        open.values.forEach { done += it.end(timeMs, cancelled = false) }
        open.clear()
        ignored.clear()
        return done.sortedBy { it.atMs }
    }

    private fun Open.end(timeMs: Long, cancelled: Boolean) = Contact(
        at, x, y, (timeMs - startMs - at).coerceAtLeast(0), fingers, far > GhostRules.MOVE_DP, lastX - x, lastY - y,
        cancelled, tool, device, source, size, pressure, group, downAt, input,
    )
}

/** The rounds, in the card's order. */
enum class GhostKind { STILL, TOP_ONLY, NO_CHARGER, SERVICES_OFF, CLEAN_DRY, NO_PROTECTOR }

/** The charge state and the battery's temperature (°C, null when not read). */
@Serializable
data class GhostPower(val charging: Boolean, val tempC: Float? = null)

/** Why a round ended early. */
enum class GhostStop { USER, LEFT }

/** One round as recorded. A stopped round keeps no touches: nothing from it counts. */
@Serializable
data class GhostRound(
    val kind: GhostKind,
    val lengthMs: Long,
    /** Wall clock, ms. */
    val startedAt: Long,
    val widthDp: Float,
    val heightDp: Float,
    val powerStart: GhostPower,
    val powerEnd: GhostPower,
    /** Other apps' accessibility services on (not Hinge's, not AYANEO's). */
    val servicesStart: Int,
    val servicesEnd: Int,
    val touches: List<Contact> = emptyList(),
    /** Round 2: the taps on top, ms from the start. */
    val topTaps: List<Long> = emptyList(),
    val stop: GhostStop? = null,
    val stoppedAtMs: Long? = null,
    /** Started from the request to turn other apps' services off (round 4, or round 2 again). */
    val servicesAsked: Boolean = false,
    /** With the touchscreen checked: for each touch, whether the touchscreen itself reported it. Null: not checked. */
    val screen: List<Boolean>? = null,
    /** Why the touchscreen was not checked, when it wasn't. */
    val notChecked: TouchSignal.Unchecked? = null,
    /** Its surroundings, for the detailed report; null in rounds from before it was read. */
    val env: GhostEnv? = null,
    /** Checked: the touchscreen's touch-downs Android never delivered to the window. */
    val undelivered: List<GhostRawPoint>? = null,
    /** Its start on the uptime clock (the kernel log's), 0 in rounds from before it was kept. */
    val startUptimeMs: Long = 0,
) {
    /** Most of its touches came only through Android, the touchscreen checked. */
    val onlyAndroid get() = screen != null && TouchSignal.onlyAndroid(null, screen)

    val stopped get() = stop != null
    val charging get() = powerStart.charging || powerEnd.charging
    val unplugged get() = !powerStart.charging && !powerEnd.charging
    val servicesOff get() = servicesStart == 0 && servicesEnd == 0
    val long get() = lengthMs >= GhostRules.LONG_MS

    /**
     * A round that asked for other apps' services off (round 4, or round 2 again) with one on at its start or end: it
     * counts, but rules nothing out about services.
     */
    val badRound4 get() = (kind == GhostKind.SERVICES_OFF || servicesAsked) && !servicesOff
}

enum class Edge { LEFT, RIGHT, TOP, BOTTOM }

/** START = left or high, END = right or low. */
enum class Third { START, MIDDLE, END }

/** Where on the screen, as a side and a height: never exact places. */
data class Spot(val edge: Edge?, val across: Third, val down: Third)

sealed interface GhostPattern {
    val matching: Int
    val of: Int

    data class SameSpot(override val matching: Int, override val of: Int, val spot: Spot) : GhostPattern
    data class AfterTopTap(override val matching: Int, override val of: Int, val coverPct: Int) : GhostPattern
    data class NearEdges(override val matching: Int, override val of: Int) : GhostPattern
    data class None(override val of: Int) : GhostPattern {
        override val matching get() = 0
    }
}

enum class GhostVerdict { STOPPED, NOTHING, TOO_FEW, SEEN }

/**
 * One round read. [backSwipes]: contacts that began at a side edge and moved inward; [swaps]: times three or more contacts
 * were down at once. Both stay in [touches] and are left out of [pattern]. [singles]: each touch one contact that never
 * moved. [coverPct], [tooOften] and [afterTaps] (touches less than 0.5 s after a top tap, when the cover allows it): round
 * 2 only.
 */
data class GhostResult(
    val verdict: GhostVerdict,
    val touches: Int,
    val backSwipes: Int = 0,
    val swaps: Int = 0,
    val pattern: GhostPattern? = null,
    val singles: Boolean = false,
    val coverPct: Int? = null,
    val tooOften: Boolean = false,
    val afterTaps: Int? = null,
    /** Round 2 with too few taps on top to tell anything: how many there were. */
    val fewTaps: Int? = null,
) {
    /** Touches left out of the pattern as gesture-shaped. */
    val gestures get() = touches - (pattern?.of ?: touches)
}

/** The rules over one round. Pure, so tested. */
object GhostRead {
    fun spot(x: Float, y: Float, w: Float, h: Float): Spot {
        val gaps = listOf(Edge.LEFT to x, Edge.RIGHT to w - x, Edge.TOP to y, Edge.BOTTOM to h - y)
        val edge = gaps.minByOrNull { it.second }?.takeIf { it.second <= GhostRules.EDGE_DP }?.first
        fun third(v: Float, of: Float) = when {
            v < of / 3 -> Third.START
            v < of * 2 / 3 -> Third.MIDDLE
            else -> Third.END
        }
        return Spot(edge, third(x, w), third(y, h))
    }

    fun nearEdge(c: Contact, w: Float, h: Float) = spot(c.x, c.y, w, h).edge != null

    /**
     * Began within the edge strip of a side and moved inward, like Android's Back gesture, or was cancelled there: once
     * Android takes the swipe as its gesture, the window gets a cancel, often before the move shows.
     */
    fun backSwipe(c: Contact, w: Float): Boolean {
        val left = c.x <= GhostRules.EDGE_DP
        val right = c.x >= w - GhostRules.EDGE_DP
        if (c.cancelled && (left || right)) return true
        return c.moved && abs(c.dx) >= abs(c.dy) && when {
            left -> c.dx >= GhostRules.MOVE_DP
            right -> -c.dx >= GhostRules.MOVE_DP
            else -> false
        }
    }

    /** The share of [lengthMs] inside any window after a tap, overlaps counted once: covered ms. */
    fun coveredMs(taps: List<Long>, lengthMs: Long): Long {
        var covered = 0L
        var end = 0L
        taps.sorted().forEach { t ->
            val from = maxOf(t, end).coerceIn(0, lengthMs)
            val to = (t + GhostRules.TAP_WINDOW_MS).coerceIn(0, lengthMs)
            if (to > from) covered += to - from
            end = maxOf(end, t + GhostRules.TAP_WINDOW_MS)
        }
        return covered
    }

    fun afterTap(c: Contact, taps: List<Long>) = taps.any { c.atMs - it in 0 until GhostRules.TAP_WINDOW_MS }

    /** The most touches within [GhostRules.SAME_SPOT_DP] of each other (all within half of it of one of them), and that one. */
    private fun sameSpot(cs: List<Contact>): Pair<Int, Contact?> = cs.map { c ->
        cs.count { hypot(it.x - c.x, it.y - c.y) <= GhostRules.SAME_SPOT_DP / 2 } to c
    }.maxByOrNull { it.first } ?: (0 to null)

    fun read(r: GhostRound): GhostResult {
        if (r.stopped) return GhostResult(GhostVerdict.STOPPED, 0)
        val all = r.touches
        val cover = if (r.kind == GhostKind.TOP_ONLY) coveredMs(r.topTaps, r.lengthMs) else null
        val coverPct = cover?.let { if (r.lengthMs > 0) (it * 100.0 / r.lengthMs).roundToInt() else 0 }
        val tooOften = cover != null && cover * 100 > r.lengthMs * GhostRules.MAX_COVER_PCT
        val counted = cover != null && !tooOften
        val base = GhostResult(GhostVerdict.NOTHING, all.size, coverPct = coverPct, tooOften = tooOften, afterTaps = if (counted) all.count { afterTap(it, r.topTaps) } else null)
        // The "after a top tap" pattern is evidence even with few taps; without it, too few taps tell nothing about tapping.
        val fewTaps = r.topTaps.size.takeIf { r.kind == GhostKind.TOP_ONLY && it < GhostRules.MIN_TOP_TAPS }
        if (all.isEmpty()) return base.copy(fewTaps = fewTaps)
        val singles = all.all { it.fingers == 1 && !it.moved }
        if (all.size <= GhostRules.TOO_FEW_MAX) return base.copy(verdict = GhostVerdict.TOO_FEW, singles = singles, fewTaps = fewTaps)
        val swapGroups = all.filter { it.fingers >= GhostRules.SWAP_FINGERS }.map { it.group }.toSet()
        val (backs, others) = all.filter { it.group !in swapGroups }.partition { backSwipe(it, r.widthDp) }
        val n = others.size
        val (spotCount, centre) = sameSpot(others)
        val afterTaps = if (counted) others.count { afterTap(it, r.topTaps) } else 0
        val edges = others.count { nearEdge(it, r.widthDp, r.heightDp) }
        val pattern = when {
            centre != null && GhostRules.enough(spotCount, n) -> GhostPattern.SameSpot(spotCount, n, spot(centre.x, centre.y, r.widthDp, r.heightDp))
            GhostRules.enough(afterTaps, n) -> GhostPattern.AfterTopTap(afterTaps, n, coverPct ?: 0)
            GhostRules.enough(edges, n) -> GhostPattern.NearEdges(edges, n)
            else -> GhostPattern.None(n)
        }
        return base.copy(
            verdict = GhostVerdict.SEEN, backSwipes = backs.size, swaps = swapGroups.size, pattern = pattern, singles = singles,
            afterTaps = if (counted) afterTaps else null, fewTaps = fewTaps.takeIf { pattern !is GhostPattern.AfterTopTap },
        )
    }

    /** Other apps' services in `enabled_accessibility_services`: not Hinge's ([self]), not AYANEO's own. */
    fun otherServices(list: String?, self: String): Int = list.orEmpty().split(':').map { it.substringBefore('/') }
        .count { it.isNotEmpty() && it != self && !it.startsWith("com.ayaneo.") }
}

/** The rounds in Hinge's own files, kept until cleared. A missing or damaged file is no rounds, never a crash. */
object GhostStore {
    const val FILE = "ghost_rounds.json"

    @Serializable
    private data class Saved(val rounds: List<GhostRound>)

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** A stopped round is not kept: the card shows it until the next start. */
    fun add(rounds: List<GhostRound>, round: GhostRound) = if (round.stopped) rounds else (rounds + round).takeLast(GhostRules.MAX_ROUNDS)

    fun encode(rounds: List<GhostRound>): String = json.encodeToString(Saved.serializer(), Saved(rounds.takeLast(GhostRules.MAX_ROUNDS)))

    fun decode(text: String?): List<GhostRound> =
        text?.let { runCatching { json.decodeFromString(Saved.serializer(), it).rounds.takeLast(GhostRules.MAX_ROUNDS) }.getOrNull() }.orEmpty()

    fun load(dir: java.io.File): List<GhostRound> = decode(runCatching { java.io.File(dir, FILE).takeIf { it.exists() }?.readText() }.getOrNull())

    /** Written to a side file first, so a failed write leaves the last good one. */
    fun save(dir: java.io.File, rounds: List<GhostRound>): Boolean = runCatching {
        val file = java.io.File(dir, FILE)
        val tmp = java.io.File(dir, "$FILE.tmp")
        tmp.writeText(encode(rounds))
        // Android replaces the file in one step; a JVM on Windows will not rename over it.
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file))
        }
    }.isSuccess

    fun clear(dir: java.io.File) {
        java.io.File(dir, FILE).delete()
    }
}

/** Why a round can't run now. */
enum class GhostBlock { LOCKED, BOTTOM_OFF, CHARGING }

object GhostGate {
    /**
     * Why a round of [kind] can't start, or must end if it runs: a locked bottom touch or a bottom screen that is off
     * ([screenOff]: turned off by Hinge, [displayOn]: as Android reports it) would read as 0 touches. Round 3 needs the
     * charger out to start; plugging it in later doesn't end it (the round records it).
     */
    fun blocked(kind: GhostKind?, locked: Boolean, screenOff: Boolean, displayOn: Boolean, charging: Boolean): GhostBlock? = when {
        kind == null -> null
        locked -> GhostBlock.LOCKED
        screenOff || !displayOn -> GhostBlock.BOTTOM_OFF
        kind == GhostKind.NO_CHARGER && charging -> GhostBlock.CHARGING
        else -> null
    }

    /** A running round ends without a result: what it would record says nothing. */
    fun ends(block: GhostBlock?) = block == GhostBlock.LOCKED || block == GhostBlock.BOTTOM_OFF

    /**
     * Whether a Back key stops a running round. The pad's B does: its Back comes from the pad. Android's edge swipe on the
     * bottom screen sends its Back from the virtual keyboard device: that one is a touch to record, not a stop.
     */
    fun backStops(deviceId: Int) = deviceId != android.view.KeyCharacterMap.VIRTUAL_KEYBOARD

    /**
     * Something of Hinge's lies over the round's window on the bottom and takes the touches, so the round would read 0:
     * the touchpad or the keyboard at any time, the panel once the countdown is over (it steps aside when a test starts,
     * a moment later).
     */
    fun covered(touchpad: Boolean, keyboard: Boolean, panel: Boolean, recording: Boolean) = touchpad || keyboard || (panel && recording)
}
