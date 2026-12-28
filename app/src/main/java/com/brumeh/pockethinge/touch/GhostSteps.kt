package com.brumeh.pockethinge.touch

/** What rounds with touches can rule out, in the card's order. */
enum class GhostFactor { HANDS, CHARGER, SERVICES, MOISTURE, PROTECTOR }

/**
 * Something that may matter: gone once without it, or, with [back], gone without it and back (that many touches) with it.
 * [from]: the rounds it was read from (indexes into the rounds given), oldest first: the round with it, the one without,
 * and the one it came back in.
 */
data class GhostMaybe(val factor: GhostFactor, val back: Int? = null, val from: List<Int> = emptyList())

/** The next steps, one per line of the card (rows with the same line share a value). */
enum class GhostNext {
    ROUND_1, ROUND_2, ROUND_2_AGAIN, NOTHING_SHORT, NOTHING_LONG, TOO_FEW_SHORT, TOO_FEW_LONG, ROUND_2_NO_SERVICES,
    ONLY_WHILE_TAPPING, CHARGER_BACK_IN, SERVICES_BACK_ON, OTHER_CHARGER, FIND_THE_APP, CLEAN_GONE, PROTECTOR_GONE, QUIET,
    NO_CHARGER, ROUND_4, ROUND_4_AGAIN, CLEAN_DRY, NO_PROTECTOR, SUPPORT, AGAIN,
}

/** The table's [row] (0-24, first match wins; 0: most touches came only through Android), its step, and the numbers its line uses. */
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

/**
 * Comparing rounds and the next step. Stopped rounds count for nothing. A round is tapping (round 2) or still (every other
 * kind): touches that come only with taps on top show 0 in any still round, so the two are never compared. Pure, so tested.
 */
object GhostSteps {
    private sealed interface Change {
        data object Untested : Change
        data class Gone(val from: List<Int>) : Change
        data class CameBack(val back: Int, val from: List<Int>) : Change
        data object Neither : Change
    }

    private val GhostRound.n get() = touches.size
    private val GhostRound.tapping get() = kind == GhostKind.TOP_ONLY
    private const val ENOUGH = GhostRules.TOO_FEW_MAX + 1

    /** Over rounds of one type, read from the newest "without" round. */
    private fun change(rs: List<IndexedValue<GhostRound>>, without: (GhostRound) -> Boolean): Change {
        val i = rs.indexOfLast { without(it.value) }
        if (i < 0) return Change.Untested
        val with = rs.take(i).lastOrNull { !without(it.value) && it.value.n >= ENOUGH }
        if (rs[i].value.n != 0 || with == null) return Change.Neither
        val after = rs.drop(i + 1).filter { !without(it.value) }
        val back = after.filter { it.value.n >= 1 }.maxByOrNull { it.value.n }
        return when {
            after.isEmpty() -> Change.Gone(listOf(with.index, rs[i].index))
            back != null -> Change.CameBack(back.value.n, listOf(with.index, rs[i].index, back.index))
            else -> Change.Neither
        }
    }

    /** Still rounds first, then tapping ones; the first that is gone or came back. */
    private fun change(still: List<IndexedValue<GhostRound>>, tapping: List<IndexedValue<GhostRound>>, without: (GhostRound) -> Boolean) =
        listOf(change(still, without), change(tapping, without)).firstOrNull { it is Change.Gone || it is Change.CameBack } ?: Change.Neither

    /**
     * Over still rounds: the newest of [kind] had 0, one before it at least 4, and none after it had touches. Null when
     * not gone, else whether a 10 minute run came after it.
     */
    private fun goneAfter(still: List<IndexedValue<GhostRound>>, kind: GhostKind): Pair<Boolean, List<Int>>? {
        val i = still.indexOfLast { it.value.kind == kind }
        if (i < 0 || still[i].value.n != 0) return null
        val before = still.take(i).lastOrNull { it.value.n >= ENOUGH } ?: return null
        val after = still.drop(i + 1).map { it.value }
        return if (after.any { it.n >= 1 }) null else after.any { it.long } to listOf(before.index, still[i].index)
    }

    fun soFar(rounds: List<GhostRound>): GhostSoFar {
        val done = rounds.withIndex().filter { !it.value.stopped }
        // A round 2 with too few taps on top is no round 2: left out of the tapping side (its touches and row stay).
        val (allTapping, stillRs) = done.partition { it.value.tapping }
        val tappingRs = allTapping.filter { GhostRead.read(it.value).fewTaps == null }
        val still = stillRs.map { it.value }
        val valid2 = tappingRs.map { it.value }.filter { !GhostRead.read(it).tooOften }
        val minutes = (done.sumOf { it.value.lengthMs } / 60_000).toInt()

        // Ruled out: a still round without it with 4 touches or more; services also by the pattern in round 2 without them.
        val ruledOut = buildList {
            if (still.any { it.n >= 1 }) add(GhostFactor.HANDS)
            if (still.any { it.unplugged && it.n >= ENOUGH }) add(GhostFactor.CHARGER)
            if (still.any { it.servicesOff && it.n >= ENOUGH } || valid2.any { it.servicesOff && GhostRead.read(it).pattern is GhostPattern.AfterTopTap }) {
                add(GhostFactor.SERVICES)
            }
            if (still.any { it.kind == GhostKind.CLEAN_DRY && it.n >= ENOUGH }) add(GhostFactor.MOISTURE)
            if (still.any { it.kind == GhostKind.NO_PROTECTOR && it.n >= ENOUGH }) add(GhostFactor.PROTECTOR)
        }
        // Ruled out wins over gone and came back.
        fun unless(f: GhostFactor, c: Change) = if (f in ruledOut) Change.Neither else c
        val charger = unless(GhostFactor.CHARGER, change(stillRs, tappingRs) { it.unplugged })
        val services = unless(GhostFactor.SERVICES, change(stillRs, tappingRs) { it.servicesOff })
        val clean = goneAfter(stillRs, GhostKind.CLEAN_DRY)?.takeIf { GhostFactor.MOISTURE !in ruledOut }
        val protector = goneAfter(stillRs, GhostKind.NO_PROTECTOR)?.takeIf { GhostFactor.PROTECTOR !in ruledOut }

        fun maybe(f: GhostFactor, c: Change) = when (c) {
            is Change.Gone -> GhostMaybe(f, from = c.from)
            is Change.CameBack -> GhostMaybe(f, c.back, c.from)
            else -> null
        }
        val maybe = listOfNotNull(
            maybe(GhostFactor.CHARGER, charger),
            maybe(GhostFactor.SERVICES, services),
            clean?.let { GhostMaybe(GhostFactor.MOISTURE, from = it.second) },
            protector?.let { GhostMaybe(GhostFactor.PROTECTOR, from = it.second) },
        )
        val all = done.map { it.value }
        val seen = all.lastOrNull { it.n == all.maxOfOrNull { r -> r.n } && it.n > 0 }
        val step = step(all, still, allTapping.map { it.value }, valid2, minutes, charger, services, clean?.first, protector?.first)
        return GhostSoFar(all.size, minutes, seen?.n ?: 0, seen?.kind, ruledOut, maybe, step, all.any { it.n >= 1 })
    }

    private fun step(
        all: List<GhostRound>, still: List<GhostRound>, tapping: List<GhostRound>, valid2: List<GhostRound>, minutes: Int,
        charger: Change, services: Change, cleanLong: Boolean?, protectorLong: Boolean?,
    ): GhostStep {
        val r1 = all.any { it.kind == GhostKind.STILL }
        val r2 = valid2.isNotEmpty()
        val r2Redo = tapping.isNotEmpty() && !r2
        val any = all.any { it.n >= 1 }
        val enough = all.any { it.n >= ENOUGH }
        val long = all.any { it.long }
        val appSign = valid2.any { GhostRead.read(it).pattern is GhostPattern.AfterTopTap }
        val stillTouched = still.any { it.n >= 1 }
        val r4Valid = still.any { it.servicesOff }
        val r4Bad = !r4Valid && all.any { it.kind == GhostKind.SERVICES_OFF }
        val quietBefore = still.takeLast(2).takeIf { it.size == 2 && it.all { r -> r.n == 0 } }
            ?.let { still.dropLast(2).lastOrNull { it.n >= ENOUGH }?.n }
        val allTried = (still.any { it.unplugged && it.n >= 1 } || still.all { it.unplugged }) &&
            still.any { it.servicesOff && it.n >= 1 } &&
            still.any { it.kind == GhostKind.CLEAN_DRY && it.n >= 1 } &&
            still.any { it.kind == GhostKind.NO_PROTECTOR && it.n >= 1 }
        fun s(row: Int, next: GhostNext, before: Int = 0) = GhostStep(row, next, minutes, before)
        // The touchscreen itself reported few of a round's touches: the services round first, only while it is still to do
        // (round 2 without services for touches while tapping, a valid round 4 otherwise). Once done, the table goes on.
        val onlyAndroid = all.lastOrNull { it.onlyAndroid }
        val servicesRoundToDo = onlyAndroid != null && if (onlyAndroid.tapping) valid2.none { it.servicesOff } else !r4Valid
        return when {
            onlyAndroid != null && servicesRoundToDo -> s(0, when {
                // Touches while tapping on top: round 2 again, services off (row 9's step); else round 4 (rows 19, 20).
                onlyAndroid.tapping -> GhostNext.ROUND_2_NO_SERVICES
                r4Bad -> GhostNext.ROUND_4_AGAIN
                else -> GhostNext.ROUND_4
            })
            all.isEmpty() -> s(1, GhostNext.ROUND_1)
            !r1 -> s(2, GhostNext.ROUND_1)
            !r2 && !r2Redo -> s(3, GhostNext.ROUND_2)
            r2Redo -> s(4, GhostNext.ROUND_2_AGAIN)
            !any && !long -> s(5, GhostNext.NOTHING_SHORT)
            !any -> s(6, GhostNext.NOTHING_LONG)
            !enough && !long -> s(7, GhostNext.TOO_FEW_SHORT)
            !enough -> s(8, GhostNext.TOO_FEW_LONG)
            appSign && valid2.none { it.servicesOff } -> s(9, GhostNext.ROUND_2_NO_SERVICES)
            valid2.any { it.n >= ENOUGH } && !stillTouched && valid2.size == 1 -> s(10, GhostNext.ONLY_WHILE_TAPPING)
            charger is Change.Gone -> s(11, GhostNext.CHARGER_BACK_IN)
            services is Change.Gone -> s(12, GhostNext.SERVICES_BACK_ON)
            charger is Change.CameBack -> s(13, GhostNext.OTHER_CHARGER)
            services is Change.CameBack -> s(14, GhostNext.FIND_THE_APP)
            // Until a 10 minute run came after it.
            cleanLong == false -> s(15, GhostNext.CLEAN_GONE)
            protectorLong == false -> s(16, GhostNext.PROTECTOR_GONE)
            quietBefore != null -> s(17, GhostNext.QUIET, quietBefore)
            // Rows 18 to 22 change one thing in a still round: only once a still round had touches.
            !stillTouched -> s(24, GhostNext.AGAIN)
            still.none { it.unplugged } && still.any { it.charging } -> s(18, GhostNext.NO_CHARGER)
            !r4Valid && !r4Bad -> s(19, GhostNext.ROUND_4)
            !r4Valid -> s(20, GhostNext.ROUND_4_AGAIN)
            all.none { it.kind == GhostKind.CLEAN_DRY } -> s(21, GhostNext.CLEAN_DRY)
            all.none { it.kind == GhostKind.NO_PROTECTOR } -> s(22, GhostNext.NO_PROTECTOR)
            allTried -> s(23, GhostNext.SUPPORT)
            else -> s(24, GhostNext.AGAIN)
        }
    }
}

/**
 * What the card's filled button starts: a round of [kind], 10 minutes with [long], after the list of services to turn off
 * with [asked] ([again]: that round repeated). No [kind]: the step is to send the report, so the button copies it.
 */
data class GhostNextRound(val kind: GhostKind?, val long: Boolean = false, val asked: Boolean = false, val again: Boolean = false)

object GhostNextRounds {
    /** For [f]'s step over [rounds]. Rows 11 to 14 repeat the kind of round where the touches went away or came back. */
    fun of(rounds: List<GhostRound>, f: GhostSoFar): GhostNextRound {
        fun sameKind(factor: GhostFactor) = f.maybe.firstOrNull { it.factor == factor }?.from?.getOrNull(1)
            ?.let { rounds.getOrNull(it)?.kind }?.takeIf { it == GhostKind.TOP_ONLY } ?: GhostKind.STILL
        return when (f.step.next) {
            GhostNext.ROUND_1 -> GhostNextRound(GhostKind.STILL)
            GhostNext.ROUND_2, GhostNext.ROUND_2_AGAIN, GhostNext.ONLY_WHILE_TAPPING -> GhostNextRound(GhostKind.TOP_ONLY)
            GhostNext.ROUND_2_NO_SERVICES -> GhostNextRound(GhostKind.TOP_ONLY, asked = true, again = true)
            GhostNext.ROUND_4 -> GhostNextRound(GhostKind.SERVICES_OFF, asked = true)
            GhostNext.ROUND_4_AGAIN -> GhostNextRound(GhostKind.SERVICES_OFF, asked = true, again = true)
            GhostNext.NO_CHARGER -> GhostNextRound(GhostKind.NO_CHARGER)
            GhostNext.CLEAN_DRY -> GhostNextRound(GhostKind.CLEAN_DRY)
            GhostNext.NO_PROTECTOR -> GhostNextRound(GhostKind.NO_PROTECTOR)
            GhostNext.CHARGER_BACK_IN, GhostNext.OTHER_CHARGER -> GhostNextRound(sameKind(GhostFactor.CHARGER))
            GhostNext.SERVICES_BACK_ON, GhostNext.FIND_THE_APP -> GhostNextRound(sameKind(GhostFactor.SERVICES))
            GhostNext.SUPPORT -> GhostNextRound(null)
            GhostNext.NOTHING_SHORT, GhostNext.NOTHING_LONG, GhostNext.TOO_FEW_SHORT, GhostNext.TOO_FEW_LONG, GhostNext.CLEAN_GONE,
            GhostNext.PROTECTOR_GONE, GhostNext.QUIET, GhostNext.AGAIN -> GhostNextRound(GhostKind.STILL, long = true)
        }
    }
}

/** The Ghost recorder's lines for Copy diagnostics and Report on GitHub: English, no app names, places as a side and height. */
object GhostReport {
    private val NAMES = listOf("still", "top only", "no charger", "services off", "clean and dry", "no protector")

    /** A place in words, for the report's touches table. */
    fun place(s: Spot) = spot(s)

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
        val asked = if (r.servicesAsked && r.kind == GhostKind.TOP_ONLY) ", services off" else ""
        val head = "${r.kind.ordinal + 1} ${NAMES[r.kind.ordinal]}${if (r.long) " 10 min" else ""}$asked, ${power(r.powerStart)}: "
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
                if (res.fewTaps != null) add("too few taps on top (${res.fewTaps})")
                else if (res.tooOften) add("tapped too often (taps covered ${res.coverPct}%)")
                else res.afterTaps?.takeIf { it > 0 }?.let { add("$it <0.5 s after a top tap (taps covered ${res.coverPct}%)") }
            }
            // How many the touchscreen itself reported, when it was checked.
            if (res.verdict != GhostVerdict.STOPPED && !r.screen.isNullOrEmpty()) add("screen ${TouchSignal.screen(r.screen)}")
        }.joinToString(", ")
        val services = maxOf(r.servicesStart, r.servicesEnd)
        return "$head$body, $services service${if (services == 1) "" else "s"} on"
    }

    /** What the next step's button says, for the report. */
    private fun next(n: GhostNext) = when (n) {
        GhostNext.ROUND_1 -> "round 1: still"
        GhostNext.ROUND_2 -> "touch only the top"
        GhostNext.ROUND_2_AGAIN -> "round 2 again"
        GhostNext.ROUND_2_NO_SERVICES -> "round 2 again, services off"
        GhostNext.ONLY_WHILE_TAPPING -> "round 2 again"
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

    /** Up to 6 lines: the span, the last 4 rounds (each with its services count), the next step shown. */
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
            "Next step shown: ${next(step.next)}"
    }
}
