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

    /** The touchscreen checked: [seen] of each touch, true when it reported it. */
    private fun GhostRound.screen(seen: Int) = copy(screen = List(touches.size) { it < seen })

    /** Checked, 4 touches or more, 60 % or more seen only by Android: the services round comes first. */
    @Test
    fun mostTouchesOnlyThroughAndroidPointToTheServices() {
        val first = GhostSteps.soFar(listOf(r(STILL, 8).screen(0))).step
        assertEquals(0, first.row)
        assertEquals(GhostNext.ROUND_4, first.next)
        assertEquals(GhostNext.ROUND_4, GhostSteps.soFar(listOf(r(STILL, 5).screen(2))).step.next)
        // The touches came while tapping on top: round 2 again with services off.
        assertEquals(GhostNext.ROUND_2_NO_SERVICES, GhostSteps.soFar(listOf(r(STILL, 0), appSign().screen(0))).step.next)
        // A round 4 with a service still on: round 4 again.
        assertEquals(GhostNext.ROUND_4_AGAIN, GhostSteps.soFar(listOf(r(STILL, 8).screen(0), r(SERVICES_OFF, 3, services = 1))).step.next)
        // Not checked, too few, or mostly seen by the touchscreen: the table as before.
        assertEquals(3, row(r(STILL, 8)))
        assertEquals(3, row(r(STILL, 3).screen(0)))
        assertEquals(3, row(r(STILL, 8).screen(4)))
        // Services already ruled out by a still round without them: the table as before.
        assertTrue(row(r(STILL, 8).screen(0), appSign(), r(SERVICES_OFF, 6)) > 0)
    }

    /** Row 0 lets go once its own round is done: round 4 with 0 touches is the answer, and the table goes on to row 12. */
    @Test
    fun rowZeroLetsGoOnceItsRoundIsDone() {
        assertEquals(12, row(r(STILL, 8).screen(0), r(TOP_ONLY, 0), r(SERVICES_OFF, 0)))
        // Tapping: round 2 again without services, 0 touches.
        assertEquals(12, row(r(STILL, 0), appSign().screen(0), r(TOP_ONLY, 0, services = 0)))
    }

    @Test
    fun roundTwoWithTooFewTapsOnTopIsNoRoundTwo() {
        val few = { n: Int -> List(n) { it * 3_000L } }
        // 0 or 9 taps: round 2 again; 10: a round 2.
        assertEquals(4, row(r(STILL, 9), r(TOP_ONLY, 6, taps = few(0))))
        assertEquals(4, row(r(STILL, 9), r(TOP_ONLY, 6, taps = few(9))))
        assertEquals(9, GhostSteps.soFar(listOf(r(STILL, 9), appSign())).step.row)
        assertTrue(row(r(STILL, 9), r(TOP_ONLY, 6, taps = few(10))) > 4)
        // Few taps, but the "after a top tap" pattern: that is evidence, so it counts.
        val sign = r(TOP_ONLY, list = List(4) { i -> Contact(i * 3_000L + 100, 100f + i * 150f, 300f, 40, group = i + 1) }, taps = few(4))
        assertEquals(9, row(r(STILL, 9), sign))
        // Its touches and row stay; the report says why it tells nothing.
        assertEquals(6, GhostSteps.soFar(listOf(r(STILL, 0), r(TOP_ONLY, 6, taps = few(3)))).seenTouches)
        assertTrue(GhostReport.round(r(TOP_ONLY, 6, taps = few(3))).contains("too few taps on top (3)"))
    }

    @Test
    fun aRoundTwoWithoutTapsGivesNoGone() {
        // 5 with the charger in round 2, then round 2 without it and 0 taps: 0 touches there says nothing.
        val f = GhostSteps.soFar(listOf(r(STILL, 5, charging = true), r(TOP_ONLY, 5, charging = true), r(TOP_ONLY, 0, taps = emptyList())))
        assertTrue(f.maybe.none { it.factor == GhostFactor.CHARGER })
        assertTrue(f.step.next != GhostNext.CHARGER_BACK_IN)
    }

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
    fun anAppSignAsksForRoundTwoAgainWithServicesOff() {
        assertEquals(GhostNext.ROUND_2_NO_SERVICES, GhostSteps.soFar(listOf(r(STILL, 5), appSign())).step.next)
        // Still rounds don't answer it, with or without services.
        assertEquals(9, row(r(STILL, 5), appSign(), r(SERVICES_OFF, 5, servicesEnd = 1)))
        assertEquals(9, row(r(STILL, 5), appSign(), r(SERVICES_OFF, 5)))
    }

    /** Round 2 with 8 touches, each 0.1 s after a cue: the "after a top tap" pattern. */
    private fun pattern8(services: Int) = r(TOP_ONLY, services = services, list = List(8) { i -> Contact(i * 3_000L + 100, 100f + (i % 4) * 150f, 200f + (i / 4) * 150f, 40, group = i + 1) })

    /** Round 2 with touches clear of every tap window: no pattern. */
    private fun tapping(n: Int, services: Int) = r(TOP_ONLY, services = services, list = spread(n, from = 31_001))

    @Test
    fun servicesAfterATopTapAreComparedOnlyBetweenTappingRounds() {
        val start = listOf(r(STILL), pattern8(services = 1))
        assertEquals(9, GhostSteps.soFar(start).step.row)
        // A still round with services off and 0: not gone, no maybe, same step.
        val still = GhostSteps.soFar(start + r(STILL, services = 0))
        assertTrue(still.maybe.isEmpty())
        assertEquals(9, still.step.row)
        // Round 2 again with them off and 0: gone; then with them on and 6: came back.
        val gone = GhostSteps.soFar(start + tapping(0, services = 0))
        assertEquals(GhostStep(12, GhostNext.SERVICES_BACK_ON, minutes = 3), gone.step)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, from = listOf(1, 2))), gone.maybe)
        val back = GhostSteps.soFar(start + tapping(0, services = 0) + tapping(6, services = 1))
        assertEquals(14, back.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, back = 6, from = listOf(1, 2, 3))), back.maybe)
        // Round 2 again with them off and the pattern again: services ruled out.
        val ruled = GhostSteps.soFar(start + pattern8(services = 0))
        assertTrue(GhostFactor.SERVICES in ruled.ruledOut)
        assertTrue(ruled.maybe.isEmpty())
    }

    @Test
    fun touchesOnlyWhileTappingAskOnceForRoundTwoAgain() {
        val once = GhostSteps.soFar(listOf(r(STILL), tapping(8, services = 1)))
        assertEquals(GhostStep(10, GhostNext.ONLY_WHILE_TAPPING, minutes = 2), once.step)
        assertTrue(row(r(STILL), tapping(8, services = 1), tapping(2, services = 1)) != 10)
        // A tapping round never rules out hands or the charger.
        assertTrue(once.ruledOut.isEmpty())
    }

    @Test
    fun theChargerIsRuledOutByFourTouchesOnBatteryAndThatBeatsALaterZero() {
        val few = GhostSteps.soFar(listOf(r(STILL, 5, charging = true), r(TOP_ONLY, charging = true), r(NO_CHARGER, 1)))
        assertFalse(GhostFactor.CHARGER in few.ruledOut)
        val four = GhostSteps.soFar(listOf(r(STILL, 5, charging = true), r(TOP_ONLY, charging = true), r(NO_CHARGER, 4), r(STILL, 6, charging = true), r(NO_CHARGER)))
        assertTrue(GhostFactor.CHARGER in four.ruledOut)
        assertTrue(four.maybe.isEmpty())
        assertTrue(four.step.row !in listOf(11, 13))
    }

    @Test
    fun goneAndCameBack() {
        val chargerGone = listOf(r(STILL, 5, charging = true), r(TOP_ONLY, charging = true), r(NO_CHARGER))
        val s11 = GhostSteps.soFar(chargerGone)
        assertEquals(GhostStep(11, GhostNext.CHARGER_BACK_IN, minutes = 3), s11.step)
        assertEquals(listOf(GhostMaybe(GhostFactor.CHARGER, from = listOf(0, 2))), s11.maybe)
        assertEquals(listOf(GhostFactor.HANDS), s11.ruledOut)

        val servicesGone = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY), r(SERVICES_OFF)))
        assertEquals(12, servicesGone.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, from = listOf(0, 2))), servicesGone.maybe)

        val chargerBack = GhostSteps.soFar(chargerGone + r(STILL, 7, charging = true))
        assertEquals(13, chargerBack.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.CHARGER, back = 7, from = listOf(0, 2, 3))), chargerBack.maybe)

        val servicesBack = GhostSteps.soFar(listOf(r(STILL, 5), r(TOP_ONLY), r(SERVICES_OFF), r(STILL, 6)))
        assertEquals(14, servicesBack.step.row)
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, back = 6, from = listOf(0, 2, 3))), servicesBack.maybe)
        assertEquals(listOf(GhostFactor.HANDS, GhostFactor.CHARGER), servicesBack.ruledOut)

        assertEquals(15, row(r(STILL, 5), r(TOP_ONLY), r(CLEAN_DRY)))
        assertEquals(16, row(r(STILL, 5), r(TOP_ONLY), r(NO_PROTECTOR)))
        // Quiet reads still rounds only: round 2's 0 is not one of the last two.
        assertEquals(19, row(r(STILL, 9), r(TOP_ONLY), r(STILL)))
        val quiet = GhostSteps.soFar(listOf(r(STILL, 9), r(TOP_ONLY), r(STILL), r(STILL)))
        assertEquals(GhostStep(17, GhostNext.QUIET, minutes = 4, before = 9), quiet.step)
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
        val all = GhostSteps.soFar(base + r(SERVICES_OFF, 4) + r(CLEAN_DRY, 4) + r(NO_PROTECTOR, 4))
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
        assertEquals(listOf(GhostMaybe(GhostFactor.SERVICES, from = listOf(0, 2))), gone.maybe)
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
            assertEquals(listOf(GhostMaybe(factor, from = listOf(0, 2))), quiet.maybe)
        }
    }

    @Test
    fun handsAreRuledOutOnlyByTouchesOutsideRoundTwo() {
        assertFalse(GhostFactor.HANDS in GhostSteps.soFar(listOf(r(STILL), r(TOP_ONLY, 3))).ruledOut)
        assertTrue(GhostFactor.HANDS in GhostSteps.soFar(listOf(r(STILL, 1), r(TOP_ONLY, 3))).ruledOut)
        assertFalse(GhostFactor.CHARGER in GhostSteps.soFar(listOf(r(STILL, 1), r(TOP_ONLY, 8))).ruledOut)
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
                9 -> rounds.any { it.kind == TOP_ONLY && it.servicesOff && !com.brumeh.pockethinge.touch.GhostRead.read(it).tooOften }
                18 -> rounds.any { it.kind != TOP_ONLY && it.unplugged }
                19 -> rounds.any { it.kind != TOP_ONLY && it.servicesOff }
                21 -> has(CLEAN_DRY)
                22 -> has(NO_PROTECTOR)
                else -> false
            }
            if (again) listOf("row ${s.step.row} asks again") else emptyList()
        }
        assertEquals("", found)
    }

    @Test
    fun nothingIsBothRuledOutAndAMaybeAndAMaybeComparesOneTypeOfRound() {
        val found = shortest { rounds, s ->
            s.maybe.map { it.factor }.filter { it in s.ruledOut }.map { "$it ruled out and maybe" } +
                s.maybe.filter { m -> m.from.map { rounds[it].kind == TOP_ONLY }.toSet().size > 1 }.map { "${it.factor} from mixed rounds" }
        }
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
                "1 still, charging 31C: 9 touches, 7 same spot (left edge, low), 1 service on",
                "2 top only, charging: 8 touches, no pattern, 2 <0.5 s after a top tap (taps covered 17%), 1 service on",
                "3 no charger, battery 30C: 0 touches, 2 services on",
                "Next step shown: again with the charger",
            ),
            GhostReport.lines(listOf(one, two, three), TimeZone.getTimeZone("UTC")),
        )
        assertEquals(listOf("Ghost recorder: not run."), GhostReport.lines(emptyList()))
        val six = List(6) { i -> r(STILL, i).copy(startedAt = at + i * 60_000L) }
        val lines = GhostReport.lines(six, TimeZone.getTimeZone("UTC"))
        assertEquals("Ghost recorder: 6 rounds, 22 Dec 20:14-20:20", lines[0])
        assertEquals(6, lines.size)
        assertEquals(listOf(2, 3, 4, 5).map { "1 still, battery: $it touches, ${if (it < 4) "too few" else "no pattern"}, 1 service on" }, lines.subList(1, 5))
        assertEquals("2 top only, battery: stopped, no result, 1 service on", GhostReport.round(r(TOP_ONLY, stop = GhostStop.LEFT)))
        assertEquals("4 services off, battery: 0 touches, 1 service on", GhostReport.round(r(SERVICES_OFF, servicesEnd = 1)))
        assertEquals("4 services off, battery: 0 touches, 0 services on", GhostReport.round(r(SERVICES_OFF)))
        // The touchscreen checked: what it saw; not checked: nothing added.
        assertEquals("1 still, battery: 7 touches, no pattern, screen 5/7, 1 service on", GhostReport.round(r(STILL, 7).screen(5)))
        assertEquals("1 still, battery: 0 touches, 1 service on", GhostReport.round(r(STILL, 0).screen(0)))
        assertEquals("2 top only, battery: 0 touches, tapped too often (taps covered 50%), 1 service on", GhostReport.round(r(TOP_ONLY, taps = tooOften)))
    }

    @Test
    fun theFilledButtonRepeatsTheKindOfRoundWhereTheTouchesWentAway() {
        fun next(vararg rs: GhostRound) = GhostSteps.soFar(rs.toList()).let { com.brumeh.pockethinge.touch.GhostNextRounds.of(rs.toList(), it) }
        // Gone between tapping rounds: round 2 again, with the charger.
        val tapping = next(r(STILL, 0, charging = true), r(TOP_ONLY, charging = true, list = spread(6, from = 31_001)), r(TOP_ONLY, 0))
        assertEquals(com.brumeh.pockethinge.touch.GhostNextRound(TOP_ONLY), tapping)
        // Gone between still rounds: a still round, with the charger.
        assertEquals(com.brumeh.pockethinge.touch.GhostNextRound(STILL), next(r(STILL, 6, charging = true), r(TOP_ONLY, 0, charging = true), r(NO_CHARGER, 0)))
        assertEquals(com.brumeh.pockethinge.touch.GhostNextRound(STILL), next())
        assertEquals(com.brumeh.pockethinge.touch.GhostNextRound(STILL, long = true), next(r(STILL), r(TOP_ONLY)))
        assertEquals(com.brumeh.pockethinge.touch.GhostNextRound(TOP_ONLY, asked = true, again = true), next(r(STILL, 9), appSign()))
    }

    @Test
    fun roundTwoStartedWithTheServicesOffIsNamedSo() {
        val asked = r(TOP_ONLY, services = 0).copy(servicesAsked = true)
        assertEquals("2 top only, services off, battery: 0 touches, 0 services on", GhostReport.round(asked))
        // A plain round 2 of someone with no other app's service keeps its plain name.
        assertEquals("2 top only, battery: 0 touches, 0 services on", GhostReport.round(r(TOP_ONLY, services = 0)))
        // Asked for, but a service stayed on: it counts and rules nothing out, like a round 4 with one on.
        assertTrue(asked.copy(servicesEnd = 1).badRound4)
        assertFalse(asked.badRound4)
        assertFalse(r(TOP_ONLY, services = 1).badRound4)
    }
}
