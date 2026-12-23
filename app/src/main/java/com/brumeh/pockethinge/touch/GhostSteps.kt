package com.brumeh.pockethinge.touch

/** What a round with touches can rule out, in the card's order. */
enum class GhostFactor { HANDS, CHARGER, SERVICES, MOISTURE, PROTECTOR }

/** Something that may matter: gone once without it, or, with [back], gone without it and back (that many touches) with it. */
data class GhostMaybe(val factor: GhostFactor, val back: Int? = null)

/** The next steps, one per line of the card (rows with the same line share a value). */
enum class GhostNext {
    ROUND_1, ROUND_2, ROUND_2_AGAIN, NOTHING_SHORT, NOTHING_LONG, TOO_FEW_SHORT, TOO_FEW_LONG, ROUND_4, ROUND_4_AGAIN,
    CHARGER_BACK_IN, SERVICES_BACK_ON, OTHER_CHARGER, FIND_THE_APP, CLEAN_GONE, PROTECTOR_GONE, QUIET, NO_CHARGER,
    CLEAN_DRY, NO_PROTECTOR, SUPPORT, AGAIN,
}

/** The table's [row] (1-24, first match wins), its step, and the numbers its line uses. */
data class GhostStep(val row: Int, val next: GhostNext, val minutes: Int = 0, val before: Int = 0)

/**
 * "So far" over every round with a result. [seenTouches] and [seenKind]: the round with the most touches (the newest of
 * equals), null with none. [lock]: some round had touches, so Lock bottom touch is offered.
 */
data class GhostSoFar(
    val rounds: Int,
    val minutes: Int,
    val seenTouches: Int,
    val seenKind: GhostKind?,
    val ruledOut: List<GhostFactor>,
    val maybe: List<GhostMaybe>,
    val step: GhostStep,
    val lock: Boolean,
)

/** Comparing rounds and the next step. Stopped rounds count for nothing. Pure, so tested. */
object GhostSteps {
    private sealed interface Change {
        data object Untested : Change
        data object Gone : Change
        data class CameBack(val back: Int) : Change
        data object Neither : Change
    }

    private val GhostRound.n get() = touches.size
    private val ENOUGH = GhostRules.TOO_FEW_MAX + 1

    /** Read from the newest "without" round, in time order. */
    private fun change(done: List<GhostRound>, without: (GhostRound) -> Boolean): Change {
        val i = done.indexOfLast(without)
        if (i < 0) return Change.Untested
        if (done[i].n != 0 || done.take(i).none { !without(it) && it.n >= ENOUGH }) return Change.Neither
        val after = done.drop(i + 1).filter { !without(it) }
        return when {
            after.isEmpty() -> Change.Gone
            after.any { it.n >= 1 } -> Change.CameBack(after.maxOf { it.n })
            else -> Change.Neither
        }
    }

    /**
     * The newest round of [kind] had 0, a round before it at least 4, and none after it had touches: null when not gone,
     * else whether a 10 minute run came after it.
     */
    private fun goneAfter(done: List<GhostRound>, kind: GhostKind): Boolean? {
        val i = done.indexOfLast { it.kind == kind }
        if (i < 0 || done[i].n != 0 || done.take(i).none { it.n >= ENOUGH }) return null
        val after = done.drop(i + 1)
        return if (after.any { it.n >= 1 }) null else after.any { it.long }
    }

    fun soFar(rounds: List<GhostRound>): GhostSoFar {
        val done = rounds.filter { !it.stopped }
        val minutes = (done.sumOf { it.lengthMs } / 60_000).toInt()
        val noCharger: (GhostRound) -> Boolean = { it.unplugged }
        // Services are read on every round, as the charge state is.
        val noServices: (GhostRound) -> Boolean = { it.servicesOff }
        val charger = change(done, noCharger)
        val services = change(done, noServices)
        val cleanGone = goneAfter(done, GhostKind.CLEAN_DRY)
        val protectorGone = goneAfter(done, GhostKind.NO_PROTECTOR)
        fun touchedIn(p: (GhostRound) -> Boolean) = done.any { p(it) && it.n >= 1 }

        val ruledOut = buildList {
            // Not from round 2: the hands are at work on the top screen.
            if (touchedIn { it.kind != GhostKind.TOP_ONLY }) add(GhostFactor.HANDS)
            if (touchedIn(noCharger)) add(GhostFactor.CHARGER)
            if (touchedIn(noServices)) add(GhostFactor.SERVICES)
            if (touchedIn { it.kind == GhostKind.CLEAN_DRY }) add(GhostFactor.MOISTURE)
            if (touchedIn { it.kind == GhostKind.NO_PROTECTOR }) add(GhostFactor.PROTECTOR)
        }
        fun maybe(f: GhostFactor, c: Change) = when (c) {
            Change.Gone -> GhostMaybe(f)
            is Change.CameBack -> GhostMaybe(f, c.back)
            else -> null
        }
        val maybe = listOfNotNull(
            maybe(GhostFactor.CHARGER, charger),
            maybe(GhostFactor.SERVICES, services),
            GhostMaybe(GhostFactor.MOISTURE).takeIf { cleanGone != null },
            GhostMaybe(GhostFactor.PROTECTOR).takeIf { protectorGone != null },
        )
        val seen = done.lastOrNull { it.n == done.maxOfOrNull { r -> r.n } && it.n > 0 }
        return GhostSoFar(done.size, minutes, seen?.n ?: 0, seen?.kind, ruledOut, maybe, step(done, minutes, charger, services, cleanGone, protectorGone), touchedIn { true })
    }

    private fun step(
        done: List<GhostRound>, minutes: Int, charger: Change, services: Change, cleanGone: Boolean?, protectorGone: Boolean?,
    ): GhostStep {
        val twos = done.filter { it.kind == GhostKind.TOP_ONLY }.map { GhostRead.read(it) }
        val r1 = done.any { it.kind == GhostKind.STILL }
        val r2 = twos.any { !it.tooOften }
        val r2Redo = twos.isNotEmpty() && !r2
        val any = done.any { it.n >= 1 }
        val enough = done.any { it.n >= ENOUGH }
        val long = done.any { it.long }
        val appSign = twos.any { !it.tooOften && it.pattern is GhostPattern.AfterTopTap }
        val r4Valid = done.any { it.servicesOff }
        val r4Bad = !r4Valid && done.any { it.kind == GhostKind.SERVICES_OFF }
        val last2 = done.takeLast(2)
        val quietBefore = if (done.size >= 3 && last2.all { it.n == 0 }) done.dropLast(2).lastOrNull { it.n >= ENOUGH }?.n else null
        val allTried = (done.any { it.unplugged && it.n >= 1 } || done.all { it.unplugged }) &&
            done.any { it.servicesOff && it.n >= 1 } &&
            done.any { it.kind == GhostKind.CLEAN_DRY && it.n >= 1 } &&
            done.any { it.kind == GhostKind.NO_PROTECTOR && it.n >= 1 }
        fun s(row: Int, next: GhostNext, before: Int = 0) = GhostStep(row, next, minutes, before)
        return when {
            done.isEmpty() -> s(1, GhostNext.ROUND_1)
            !r1 -> s(2, GhostNext.ROUND_1)
            !r2 && !r2Redo -> s(3, GhostNext.ROUND_2)
            r2Redo -> s(4, GhostNext.ROUND_2_AGAIN)
            !any && !long -> s(5, GhostNext.NOTHING_SHORT)
            !any -> s(6, GhostNext.NOTHING_LONG)
            !enough && !long -> s(7, GhostNext.TOO_FEW_SHORT)
            !enough -> s(8, GhostNext.TOO_FEW_LONG)
            appSign && !r4Valid && !r4Bad -> s(9, GhostNext.ROUND_4)
            appSign && !r4Valid -> s(10, GhostNext.ROUND_4_AGAIN)
            charger == Change.Gone -> s(11, GhostNext.CHARGER_BACK_IN)
            services == Change.Gone -> s(12, GhostNext.SERVICES_BACK_ON)
            charger is Change.CameBack -> s(13, GhostNext.OTHER_CHARGER)
            services is Change.CameBack -> s(14, GhostNext.FIND_THE_APP)
            // Until a 10 minute run came after it.
            cleanGone == false -> s(15, GhostNext.CLEAN_GONE)
            protectorGone == false -> s(16, GhostNext.PROTECTOR_GONE)
            quietBefore != null -> s(17, GhostNext.QUIET, quietBefore)
            charger == Change.Untested && done.any { it.charging } -> s(18, GhostNext.NO_CHARGER)
            !r4Valid && !r4Bad -> s(19, GhostNext.ROUND_4)
            !r4Valid -> s(20, GhostNext.ROUND_4_AGAIN)
            done.none { it.kind == GhostKind.CLEAN_DRY } -> s(21, GhostNext.CLEAN_DRY)
            done.none { it.kind == GhostKind.NO_PROTECTOR } -> s(22, GhostNext.NO_PROTECTOR)
            allTried -> s(23, GhostNext.SUPPORT)
            else -> s(24, GhostNext.AGAIN)
        }
    }
}

/** The Ghost recorder's lines for Copy diagnostics and Report on GitHub: English, no app names, places as a side and height. */
object GhostReport {
    private val NAMES = listOf("still", "top only", "no charger", "services off", "clean and dry", "no protector")

    private fun spot(s: Spot): String {
        val across = listOf("left", "centre", "right")[s.across.ordinal]
        val down = listOf("high", "middle", "low")[s.down.ordinal]
        return when (s.edge) {
            Edge.LEFT, Edge.RIGHT -> "${s.edge.name.lowercase()} edge, $down"
            Edge.TOP, Edge.BOTTOM -> "${s.edge.name.lowercase()} edge, $across"
            null -> "$down, $across"
        }
    }

    private fun power(p: GhostPower) = (if (p.charging) "charging" else "battery") + (p.tempC?.let { " ${Math.round(it)}C" } ?: "")

    fun round(r: GhostRound): String {
        val head = "${r.kind.ordinal + 1} ${NAMES[r.kind.ordinal]}${if (r.long) " 10 min" else ""}, ${power(r.powerStart)}: "
        val res = GhostRead.read(r)
        val body = buildList {
            when (res.verdict) {
                GhostVerdict.STOPPED -> add("stopped, no result")
                GhostVerdict.NOTHING -> add("0 touches")
                GhostVerdict.TOO_FEW -> add("${res.touches} touches, too few")
                GhostVerdict.SEEN -> {
                    add("${res.touches} touches")
                    if (res.gestures > 0) add("${res.gestures} gesture-shaped")
                    when (val p = res.pattern) {
                        is GhostPattern.SameSpot -> add("${p.matching} same spot (${spot(p.spot)})")
                        is GhostPattern.NearEdges -> add("${p.matching} near the edges")
                        is GhostPattern.AfterTopTap, null -> Unit
                        is GhostPattern.None -> add("no pattern")
                    }
                }
            }
            if (res.verdict != GhostVerdict.STOPPED) {
                if (res.tooOften) add("tapped too often (taps covered ${res.coverPct}%)")
                else res.afterTaps?.takeIf { it > 0 }?.let { add("$it <0.5 s after a top tap (taps covered ${res.coverPct}%)") }
            }
        }.joinToString(", ")
        return head + body + if (r.badRound4) " (a service was on)" else ""
    }

    /** What the next step's button says, for the report. */
    private fun next(n: GhostNext) = when (n) {
        GhostNext.ROUND_1 -> "round 1: still"
        GhostNext.ROUND_2 -> "touch only the top"
        GhostNext.ROUND_2_AGAIN -> "round 2 again"
        GhostNext.ROUND_4 -> "other apps' services off"
        GhostNext.ROUND_4_AGAIN -> "round 4 again"
        GhostNext.CHARGER_BACK_IN -> "again with the charger"
        GhostNext.SERVICES_BACK_ON -> "again with the services on"
        GhostNext.OTHER_CHARGER -> "with another charger"
        GhostNext.FIND_THE_APP -> "one service back on"
        GhostNext.NO_CHARGER -> "without the charger"
        GhostNext.CLEAN_DRY -> "clean and dry"
        GhostNext.NO_PROTECTOR -> "without the protector"
        GhostNext.SUPPORT -> "contact AYANEO support"
        else -> "record 10 min"
    }

    /** Up to 7 lines: the span, the last 4 rounds, the services count of the newest round, the next step shown. */
    fun lines(rounds: List<GhostRound>, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): List<String> {
        if (rounds.isEmpty()) return listOf("Ghost recorder: not run.")
        fun fmt(p: String) = java.text.SimpleDateFormat(p, java.util.Locale.ENGLISH).apply { timeZone = zone }
        val from = rounds.first().startedAt
        val last = rounds.last()
        val to = last.startedAt + (last.stoppedAtMs ?: last.lengthMs)
        val day = fmt("d MMM")
        val span = fmt("d MMM HH:mm").format(from) + "-" +
            (if (day.format(from) == day.format(to)) fmt("HH:mm") else fmt("d MMM HH:mm")).format(to)
        val step = GhostSteps.soFar(rounds).step
        return listOf("Ghost recorder: ${rounds.size} round${if (rounds.size == 1) "" else "s"}, $span") +
            rounds.takeLast(4).map(::round) +
            "Other apps' accessibility services on: ${maxOf(last.servicesStart, last.servicesEnd)}" +
            "Next step shown: ${next(step.next)} (${step.row})"
    }
}
