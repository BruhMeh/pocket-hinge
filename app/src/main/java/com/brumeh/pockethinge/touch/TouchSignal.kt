package com.brumeh.pockethinge.touch

/**
 * The touchscreen's own signal during a recorder round: its raw touch-downs, read with root, matched to the touches the
 * recorder's window got. A window touch with a raw touch-down beside it was seen by the touchscreen; one without was seen
 * only by Android (an app with special access can add touches of its own). Pure, so tested.
 */
object TouchSignal {
    /** The touch device, found by its name. */
    const val DEVICE = "goodix-ts"

    /** A window touch and a raw touch-down this far apart (ms, on one clock) are the same touch. */
    const val MATCH_MS = 100L

    /** The proof tap's raw touch-down must come within this long of the tap. */
    const val PROOF_MS = 500L

    /** A round with this many touches or more, this share of them seen only by Android, points to the services round. */
    const val ONLY_ANDROID_MIN = 4
    const val ONLY_ANDROID_SHARE = 0.6

    private val LINE = Regex("""^\[\s*(\d+)\.(\d{6})\]\s+(?:\S+:\s+)?(\S+)\s+(\S+)\s+(\S+)\s*$""")

    /** A raw touch-down: its time (ms on the kernel's monotonic clock, as uptime) and its slot's place, when known. */
    data class RawDown(val atMs: Long, val x: Int?, val y: Int?)

    /**
     * Reads `getevent -lt` output one line at a time and keeps only the touch-downs: each new contact (a tracking id other
     * than ffffffff, which lifts one). The kernel drops repeated values, so a new contact may come without X or Y: each
     * slot's last place is carried and the contact takes its slot's place at the end of its report. Moves cost nothing
     * kept, so a contact that jitters for a whole round leaves only its down.
     */
    class Downs {
        private val x = HashMap<Int, Int>()
        private val y = HashMap<Int, Int>()
        private var slot = 0
        private val pending = mutableListOf<Pair<Int, Long>>()
        private val found = mutableListOf<RawDown>()

        @Synchronized fun feed(line: String) {
            val m = LINE.find(line.trim()) ?: return
            val (sec, us, type, code, value) = m.destructured
            if (type == "EV_SYN" && code == "SYN_REPORT") { flush(); return }
            if (type != "EV_ABS") return
            val v = value.toLongOrNull(16) ?: return
            when (code) {
                "ABS_MT_SLOT" -> slot = v.toInt()
                "ABS_MT_TRACKING_ID" -> if (value.lowercase() != "ffffffff") pending += slot to (sec.toLong() * 1000 + us.toLong() / 1000)
                "ABS_MT_POSITION_X" -> x[slot] = v.toInt()
                "ABS_MT_POSITION_Y" -> y[slot] = v.toInt()
            }
        }

        private fun flush() {
            pending.forEach { (s, at) -> found += RawDown(at, x[s], y[s]) }
            pending.clear()
        }

        /** The downs so far, a report still open included. */
        @Synchronized fun list(): List<RawDown> = found + pending.map { (s, at) -> RawDown(at, x[s], y[s]) }
    }

    /** The touch-downs in a whole `getevent -lt` output. */
    fun downs(getevent: String): List<RawDown> = Downs().apply { getevent.lineSequence().forEach(::feed) }.list()

    /**
     * For each window touch, whether a raw touch-down matches it: going through the touches in time order, each takes the
     * earliest raw down not yet taken within [MATCH_MS], so with a steady delay in a burst none takes the next one's. After
     * [offset] (raw ms + offset = window ms) both are on one clock. The answer is in [window]'s own order.
     */
    fun match(window: List<Long>, raw: List<Long>, offset: Long = 0): List<Boolean> {
        val free = raw.map { it + offset }.sorted().toMutableList()
        val seen = BooleanArray(window.size)
        for (i in window.indices.sortedBy { window[it] }) {
            val at = free.indexOfFirst { kotlin.math.abs(it - window[i]) <= MATCH_MS }
            if (at >= 0) { free.removeAt(at); seen[i] = true }
        }
        return seen.toList()
    }

    /**
     * The raw touch-downs no window touch took in [match]: sent by the touchscreen, never delivered by Android. Only
     * those from [from] to [to]: one just outside the round can belong to a touch the recorder ignores.
     */
    fun undelivered(window: List<Long>, raw: List<RawDown>, from: Long = Long.MIN_VALUE, to: Long = Long.MAX_VALUE): List<RawDown> {
        val free = raw.sortedBy { it.atMs }.toMutableList()
        for (w in window.sorted()) {
            val at = free.indexOfFirst { kotlin.math.abs(it.atMs - w) <= MATCH_MS }
            if (at >= 0) free.removeAt(at)
        }
        return free.filter { it.atMs in from..to }
    }

    /** Why a round is not checked; null in [Check] means it is. */
    enum class Unchecked { NO_ROOT, NOT_READ, NO_PROOF, SKIPPED }

    /**
     * The reader during a round: on which device, opened and closed when (ms, the round's clock), and whether it failed
     * or started again in between.
     */
    data class Reading(val device: String?, val openedAt: Long?, val closedAt: Long?, val failed: Boolean = false, val restarted: Boolean = false)

    /**
     * Whether a round counts as checked: the reader was open on [DEVICE] from before the countdown ended ([countdownEnd])
     * to the round's end, with no failure or restart; and since the DS last started a reading has delivered a real touch
     * ([proved]). Started without the proof tap ([skipped]) it is not checked; nothing is ever called "seen only by
     * Android" in a round that isn't.
     */
    fun check(root: Boolean, reading: Reading?, countdownEnd: Long, roundEnd: Long, proved: Boolean, skipped: Boolean): Unchecked? = when {
        !root -> Unchecked.NO_ROOT
        skipped -> Unchecked.SKIPPED
        reading == null || reading.device != DEVICE || reading.failed || reading.restarted ||
            reading.openedAt == null || reading.openedAt > countdownEnd || reading.closedAt == null || reading.closedAt < roundEnd -> Unchecked.NOT_READ
        !proved -> Unchecked.NO_PROOF
        else -> null
    }

    /** The proof tap at [tapAt] (window ms) counts when a raw touch-down came within [PROOF_MS] of it. */
    fun proofTap(tapAt: Long, raw: List<Long>, offset: Long = 0): Boolean = raw.any { kotlin.math.abs(it + offset - tapAt) <= PROOF_MS }

    /** The result line under the headline. */
    enum class Line { ALL_SEEN, NONE_SEEN, MIXED, NO_ROOT, NOT_READ, SKIPPED }

    /** The line, or null for a checked round with no touches (nothing to say). */
    fun line(unchecked: Unchecked?, seen: List<Boolean>): Line? = when (unchecked) {
        Unchecked.NO_ROOT -> Line.NO_ROOT
        Unchecked.SKIPPED -> Line.SKIPPED
        Unchecked.NOT_READ, Unchecked.NO_PROOF -> Line.NOT_READ
        null -> when {
            seen.isEmpty() -> null
            seen.all { it } -> Line.ALL_SEEN
            seen.none { it } -> Line.NONE_SEEN
            else -> Line.MIXED
        }
    }

    /** A touch's mark on the round's map: by shape, so it reads without colour. */
    enum class Mark { PLAIN, SEEN, ONLY_ANDROID }

    /** The marks of a round's [count] touches; [seen] null: not checked, today's mark. */
    fun marks(seen: List<Boolean>?, count: Int): List<Mark> =
        List(count) { i -> when (seen?.getOrNull(i)) { true -> Mark.SEEN; false -> Mark.ONLY_ANDROID; null -> Mark.PLAIN } }

    /** The table's Screen column and the diagnostics' "screen 9/9": seen of all, or a dash when not checked or with no touches. */
    fun screen(seen: List<Boolean>?): String = seen?.takeIf { it.isNotEmpty() }?.let { "${it.count { s -> s }}/${it.size}" } ?: "–"

    /** The next step's new first match: checked, [ONLY_ANDROID_MIN] touches or more, and that share seen only by Android. */
    fun onlyAndroid(unchecked: Unchecked?, seen: List<Boolean>): Boolean =
        unchecked == null && seen.size >= ONLY_ANDROID_MIN && seen.count { !it } >= ONLY_ANDROID_SHARE * seen.size
}
