package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.Contact
import com.brumeh.pockethinge.touch.GhostFactor
import com.brumeh.pockethinge.touch.GhostKind
import com.brumeh.pockethinge.touch.GhostKind.CLEAN_DRY
import com.brumeh.pockethinge.touch.GhostKind.NO_CHARGER
import com.brumeh.pockethinge.touch.GhostKind.NO_PROTECTOR
import com.brumeh.pockethinge.touch.GhostKind.SERVICES_OFF
import com.brumeh.pockethinge.touch.GhostKind.STILL
import com.brumeh.pockethinge.touch.GhostKind.TOP_ONLY
import com.brumeh.pockethinge.touch.GhostMaybe
import com.brumeh.pockethinge.touch.GhostNext
import com.brumeh.pockethinge.touch.GhostPower
import com.brumeh.pockethinge.touch.GhostReport
import com.brumeh.pockethinge.touch.GhostRound
import com.brumeh.pockethinge.touch.GhostStep
import com.brumeh.pockethinge.touch.GhostSteps
import com.brumeh.pockethinge.touch.GhostStop
import com.brumeh.pockethinge.touch.GhostStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class GhostStepsTest {
    /** Touches far apart in the middle of the screen: no pattern. */
    private fun spread(n: Int, from: Long = 30_001): List<Contact> =
        List(n) { i -> Contact(from + i * 7L, 100f + (i % 7) * 80f, 100f + (i / 7) * 80f, 40, group = i + 1) }

    private val cues = List(20) { it * 3_000L }

    /** Other apps' services are on in every round but round 4, unless [services] says otherwise. */
    private fun r(
        kind: GhostKind, touches: Int = 0, charging: Boolean = false, services: Int = if (kind == SERVICES_OFF) 0 else 1,
        servicesEnd: Int = services, long: Boolean = false,
        taps: List<Long> = if (kind == TOP_ONLY) cues else emptyList(), list: List<Contact> = spread(touches), stop: GhostStop? = null,
    ) = GhostRound(
        kind, if (long) 600_000 else 60_000, 0, 760f, 870f, GhostPower(charging), GhostPower(charging), services, servicesEnd, list, taps, stop,
    )

    /** Round 2 with the "after a top tap" pattern: 4 touches 0.1 s after cued taps. */
    private fun appSign(charging: Boolean = false) =
        r(TOP_ONLY, charging = charging, list = List(4) { i -> Contact(i * 3_000L + 100, 100f + i * 150f, 300f, 40, group = i + 1) })

    private val tooOften = List(60) { it * 1_000L }

    private fun row(vararg rounds: GhostRound) = GhostSteps.soFar(rounds.toList()).step.row

    @Test
    fun beforeTouchesTheFirstRoundsAndTheLongRun() {
        assertEquals(1, row())
        assertEquals(1, row(r(STILL, 9, stop = GhostStop.USER)))
        assertEquals(2, row(r(TOP_ONLY)))
        assertEquals(3, row(r(STILL)))
        assertEquals(3, row(r(STILL), r(TOP_ONLY, stop = GhostStop.LEFT)))
        assertEquals(4, row(r(STILL), r(TOP_ONLY, taps = tooOften)))
        assertEquals(GhostStep(5, GhostNext.NOTHING_SHORT, minutes = 2), GhostSteps.soFar(listOf(r(STILL), r(TOP_ONLY))).step)
        assertEquals(GhostStep(6, GhostNext.NOTHING_LONG, minutes = 12), GhostSteps.soFar(listOf(r(STILL), r(TOP_ONLY), r(STILL, long = true))).step)
        assertEquals(7, row(r(STILL, 2), r(TOP_ONLY)))
        assertEquals(8, row(r(STILL, 2), r(TOP_ONLY), r(STILL, 1, long = true)))
    }

    @Test
    fun anAppSignAsksForRoundFour() {
        assertEquals(9, row(r(STILL, 5), appSign()))
        // A round 4 with a service on at the end only is not valid.
        assertEquals(10, row(r(STILL, 5), appSign(), r(SERVICES_OFF, 5, servicesEnd = 1)))
        assertEquals(21, row(r(STILL, 5), appSign(), r(SERVICES_OFF, 5)))
    }

    @Test
    fun goneAndCameBack() {
        val chargerGone = listOf(r(STILL, 5, charging = true), r(TOP_ONLY, charging = true), r(NO_CHARGER))
        val s11 = GhostSteps.soFar(chargerGone)
        assertEquals(GhostStep(11, GhostNext.CHARGER_BACK_IN, minutes = 3), s11.step)
        assertEquals(listOf(GhostMaybe(GhostFactor.CHARGER)), s11.maybe)
        assertEquals(listOf(GhostFactor.HANDS), s11.ruledOut)

        val servicesGone = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY), r(SERVICES_OFF)))
        assertEquals(12, servicesGone.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES)), servicesGone.maybe)

        val chargerBack = GhostSteps.soFar(chargerGone + r(STILL, 7, charging = true))
        assertEquals(13, chargerBack.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.CHARGER, back = 7)), chargerBack.maybe)

        val servicesBack = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY), r(SERVICES_OFF), r(STILL, 6)))
        assertEquals(14, servicesBack.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, back = 6)), servicesBack.maybe)
        assertEquals(listOf(GhostFactor.HANDS, GhostFactor.CHARGER), servicesBack.ruledOut)

        assertEquals(15, row(r(STILL, 5), r(TOP_ONLY), r(CLEAN_DRY)))
        assertEquals(16, row(r(STILL, 5), r(TOP_ONLY), r(NO_PROTECTOR)))
        val quiet = GhostSteps.soFar(listOf(r(STILL, 9), r(TOP_ONLY), r(STILL)))
        assertEquals(GhostStep(17, GhostNext.QUIET, minutes = 3, before = 9), quiet.step)
    }

    @Test
    fun aServiceOnAtTheEndRulesNothingOutAboutServices() {
        val s = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY, 1), r(SERVICES_OFF, 3, servicesEnd = 1)))
        assertEquals(20, s.step.row)
        assertFalse(GhostFactor.SERVICES in s.ruledOut)
        // Nor can it make the services "gone".
        val zero = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY, 1), r(SERVICES_OFF, servicesEnd = 1)))
        assertTrue(zero.maybe.none { it.factor == GhostFactor.SERVICES })
    }

    @Test
    fun theChangeRoundsInTheCardsOrder() {
        assertEquals(18, row(r(STILL, 5, charging = true), r(TOP_ONLY, 1, charging = true)))
        val base = listOf(r(STILL, 5), r(TOP_ONLY, 1))
        assertEquals(19, row(*base.toTypedArray()))
        assertEquals(21, row(*(base + r(SERVICES_OFF, 2)).toTypedArray()))
        assertEquals(22, row(*(base + r(SERVICES_OFF, 2) + r(CLEAN_DRY, 3)).toTypedArray()))
        val all = GhostSteps.soFar(base + r(SERVICES_OFF, 2) + r(CLEAN_DRY, 3) + r(NO_PROTECTOR, 1))
        assertEquals(GhostStep(23, GhostNext.SUPPORT, minutes = 5), all.step)
        assertEquals(GhostFactor.entries, all.ruledOut)
        assertTrue(all.lock)
    }

    @Test
    fun whatNoOtherRowTakesLandsOnTheLast() {
        // A round 5 with 0 touches when no earlier round had 4.
        assertEquals(24, row(r(STILL, 2), r(TOP_ONLY, 1), r(SERVICES_OFF, 2), r(CLEAN_DRY), r(NO_PROTECTOR, 5)))
        // A valid round 4 with 0 touches when no earlier round had 4: services never tried with touches.
        assertEquals(24, row(r(STILL, 2), r(TOP_ONLY, 1), r(SERVICES_OFF), r(CLEAN_DRY, 1), r(NO_PROTECTOR, 5)))
    }

    @Test
    fun withNoOtherServiceEverServicesAreRuledOutAndRoundFourIsNotAsked() {
        val none = GhostSteps.soFar(listOf(r(STILL, 5, services = 0), r(TOP_ONLY, 1, services = 0)))
        assertTrue(GhostFactor.SERVICES in none.ruledOut)
        val rows = listOf(
            listOf(r(STILL, 5, services = 0), r(TOP_ONLY, 1, services = 0)),
            listOf(r(STILL, 5, services = 0), appSign().copy(servicesStart = 0, servicesEnd = 0)),
            listOf(r(STILL, 5, services = 0), r(TOP_ONLY, services = 0), r(SERVICES_OFF)),
        ).map { GhostSteps.soFar(it).step.row }
        assertTrue(rows.toString(), rows.none { it in listOf(9, 10, 12, 19, 20) })
    }

    @Test
    fun aZeroInRoundFourWithNoServiceOnBeforeIsNoMaybe() {
        val s = GhostSteps.soFar(listOf(r(STILL, 5, services = 0), r(TOP_ONLY, services = 0), r(SERVICES_OFF)))
        assertTrue(s.maybe.none { it.factor == GhostFactor.SERVICES })
        // Any round with every service off is "without": not only round 4.
        val gone = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY), r(STILL, services = 0)))
        assertEquals(12, gone.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES)), gone.maybe)
    }

    @Test
    fun goneAfterCleaningOrWithoutTheProtectorEndsWithLaterTouches() {
        for (kind in listOf(CLEAN_DRY, NO_PROTECTOR)) {
            val factor = if (kind == CLEAN_DRY) GhostFactor.MOISTURE else GhostFactor.PROTECTOR
            val back = GhostSteps.soFar(listOf(r(STILL, 9), r(TOP_ONLY), r(kind), r(STILL, 7, long = true)))
            assertTrue(back.step.row !in listOf(15, 16))
            assertTrue(back.maybe.none { it.factor == factor })
            // A 10 minute run with 0 after it: no longer rows 15 and 16, but still a maybe.
            val quiet = GhostSteps.soFar(listOf(r(STILL, 9), r(TOP_ONLY), r(kind), r(STILL, long = true)))
            assertEquals(17, quiet.step.row)
            assertEquals(listOf(GhostMaybe(factor)), quiet.maybe)
        }
    }

    @Test
    fun handsAreRuledOutOnlyByTouchesOutsideRoundTwo() {
        assertFalse(GhostFactor.HANDS in GhostSteps.soFar(listOf(r(STILL), r(TOP_ONLY, 3))).ruledOut)
        assertTrue(GhostFactor.HANDS in GhostSteps.soFar(listOf(r(STILL, 1), r(TOP_ONLY, 3))).ruledOut)
    }

    @Test
    fun twelveRoundsAreKeptAndAStoppedRoundTakesNoPlace() {
        val walk = listOf(
            r(STILL, 5, charging = true), r(STILL, 3, charging = true, long = true), r(TOP_ONLY, 1, charging = true),
            r(NO_CHARGER, 2), r(NO_CHARGER, 3), r(SERVICES_OFF, 2), r(CLEAN_DRY, stop = GhostStop.USER), r(CLEAN_DRY, 3),
            r(NO_PROTECTOR, 1),
        )
        var kept = emptyList<GhostRound>()
        walk.forEach { kept = GhostStore.add(kept, it) }
        assertEquals(8, kept.size)
        assertEquals(23, GhostSteps.soFar(kept).step.row)
        repeat(10) { kept = GhostStore.add(kept, r(STILL, 1)) }
        assertEquals(12, kept.size)
    }

    private fun describe(rs: List<GhostRound>) = rs.joinToString(" | ") {
        "${it.kind} n=${it.touches.size}${if (it.charging) " ch" else ""}${if (!it.servicesOff) " svc" else ""}${if (it.long) " 10min" else ""}" +
            if (it.kind == TOP_ONLY) " cover=${com.brumeh.pockethinge.touch.GhostRead.read(it).coverPct}" else ""
    }

    /** Random walks: kinds, touch counts, power, services, round 2's taps, up to 12 rounds. */
    private fun walks(): Sequence<List<GhostRound>> {
        val rnd = kotlin.random.Random(89)
        return generateSequence {
            List(rnd.nextInt(1, 13)) {
                val kind = GhostKind.entries.random(rnd)
                val n = listOf(0, 0, 1, 2, 4, 7).random(rnd)
                val svc = rnd.nextInt(3)
                val base = r(
                    kind, n, charging = rnd.nextBoolean(), services = if (svc == 1) 1 else 0, servicesEnd = if (svc == 2) 1 else 0,
                    long = kind == STILL && rnd.nextInt(4) == 0,
                    taps = if (kind == TOP_ONLY && rnd.nextInt(4) == 0) tooOften else if (kind == TOP_ONLY) cues else emptyList(),
                )
                if (kind == TOP_ONLY && n >= 4 && rnd.nextBoolean()) appSign(base.charging).copy(servicesStart = base.servicesStart, servicesEnd = base.servicesEnd) else base
            }
        }.take(20_000)
    }

    /** The shortest walk for each kind of finding, as text. */
    private fun shortest(find: (List<GhostRound>, com.brumeh.pockethinge.touch.GhostSoFar) -> List<String>): String {
        val found = sortedMapOf<String, List<GhostRound>>()
        walks().forEach { rounds ->
            find(rounds, GhostSteps.soFar(rounds)).forEach { found.merge(it, rounds) { a, b -> if (b.size < a.size) b else a } }
        }
        return found.entries.joinToString("\n") { (k, v) -> "$k: ${describe(v)}" }
    }

    @Test
    fun aStepNeverAsksForARoundAlreadyAnswered() {
        val found = shortest { rounds, s ->
            fun has(k: GhostKind) = rounds.any { it.kind == k }
            val again = when (s.step.row) {
                1, 2 -> has(STILL)
                3 -> has(TOP_ONLY)
                18 -> rounds.any { it.unplugged }
                19 -> rounds.any { it.servicesOff }
                21 -> has(CLEAN_DRY)
                22 -> has(NO_PROTECTOR)
                else -> false
            }
            if (again) listOf("row ${s.step.row} asks again") else emptyList()
        }
        assertEquals("", found)
    }

    @org.junit.Ignore("Open: a factor ruled out by an earlier round can also be gone in a later one; which wins is not decided")
    @Test
    fun nothingIsBothRuledOutAndAMaybe() {
        val found = shortest { _, s -> s.maybe.map { it.factor }.filter { it in s.ruledOut }.map { "$it ruled out and maybe" } }
        assertEquals("", found)
    }

    @Test
    fun theReportLines() {
        val at = java.time.Instant.parse("2026-12-22T20:14:00Z").toEpochMilli()
        val spot = List(7) { i -> Contact(1_000L + i * 1_000, 20f + i % 2, 800f, 40, group = i + 1) }
        val one = r(STILL, list = spot + spread(2), charging = true).copy(startedAt = at, powerStart = GhostPower(true, 31.2f))
        val after = List(2) { i -> Contact(i * 3_000L + 100, 100f + i * 300f, 300f, 40, group = i + 1) }
        val two = r(TOP_ONLY, list = after + spread(6, from = 31_001), charging = true).copy(startedAt = at + 120_000)
        val three = r(NO_CHARGER).copy(startedAt = at + 240_000, powerStart = GhostPower(false, 30f), servicesStart = 2)
        assertEquals(
            listOf(
                "Ghost recorder: 3 rounds, 22 Dec 20:14-20:19",
                "1 still, charging 31C: 9 touches, 7 same spot (left edge, low)",
                "2 top only, charging: 8 touches, no pattern, 2 <0.5 s after a top tap (taps covered 17%)",
                "3 no charger, battery 30C: 0 touches",
                "Other apps' accessibility services on: 2",
                "Next step shown: again with the charger (11)",
            ),
            GhostReport.lines(listOf(one, two, three), TimeZone.getTimeZone("UTC")),
        )
        assertEquals(listOf("Ghost recorder: not run."), GhostReport.lines(emptyList()))
        val six = List(6) { i -> r(STILL, i).copy(startedAt = at + i * 60_000L) }
        val lines = GhostReport.lines(six, TimeZone.getTimeZone("UTC"))
        assertEquals("Ghost recorder: 6 rounds, 22 Dec 20:14-20:20", lines[0])
        assertEquals(listOf("1 still, battery: 2 touches, too few", "1 still, battery: 3 touches, too few", "1 still, battery: 4 touches, no pattern", "1 still, battery: 5 touches, no pattern"), lines.subList(1, 5))
        assertEquals("2 top only, battery: stopped, no result", GhostReport.round(r(TOP_ONLY, stop = GhostStop.LEFT)))
        assertEquals("4 services off, battery: 0 touches (a service was on)", GhostReport.round(r(SERVICES_OFF, servicesEnd = 1)))
        assertEquals("2 top only, battery: 0 touches, tapped too often (taps covered 50%)", GhostReport.round(r(TOP_ONLY, taps = tooOften)))
    }
}
