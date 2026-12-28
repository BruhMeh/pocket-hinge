package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.TouchSignal
import com.brumeh.pockethinge.touch.TouchSignal.Line
import com.brumeh.pockethinge.touch.TouchSignal.Reading
import com.brumeh.pockethinge.touch.TouchSignal.Unchecked
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchSignalTest {
    /** `getevent -lt` on the touch device: two fingers down, one lifts, a third comes. */
    private val raw = """
        add device 7: /dev/input/event4
          name:     "goodix-ts"
        [   12345.678901] EV_ABS       ABS_MT_SLOT          00000000
        [   12345.678901] EV_ABS       ABS_MT_TRACKING_ID   0000001c
        [   12345.678901] EV_ABS       ABS_MT_POSITION_X    000001f4
        [   12345.678901] EV_KEY       BTN_TOUCH            DOWN
        [   12345.678901] EV_SYN       SYN_REPORT           00000000
        [   12345.712000] EV_ABS       ABS_MT_SLOT          00000001
        [   12345.712000] EV_ABS       ABS_MT_TRACKING_ID   0000001d
        [   12345.900500] EV_ABS       ABS_MT_TRACKING_ID   ffffffff
        [   12346.001999] /dev/input/event4: EV_ABS       ABS_MT_TRACKING_ID   0000001e
    """.trimIndent()

    @Test fun eachNewContactIsATouchDown() {
        assertEquals(listOf(12345678L, 12345712L, 12346001L), TouchSignal.downs(raw).map { it.atMs })
        assertEquals(emptyList<TouchSignal.RawDown>(), TouchSignal.downs("could not open /dev/input/event4, Permission denied"))
    }

    /** A contact that never lifts and jitters for a whole round: thousands of moves, one down kept. */
    @Test fun movesLeaveOnlyTheDowns() {
        val d = TouchSignal.Downs()
        d.feed("[     10.000000] EV_ABS       ABS_MT_TRACKING_ID   00000007")
        d.feed("[     10.000000] EV_SYN       SYN_REPORT           00000000")
        repeat(20_000) { i ->
            d.feed("[     %d.%06d] EV_ABS       ABS_MT_POSITION_X    %08x".format(10 + i / 1000, i % 1000 * 1000, 100 + i % 3))
            d.feed("[     %d.%06d] EV_SYN       SYN_REPORT           00000000".format(10 + i / 1000, i % 1000 * 1000))
        }
        assertEquals(listOf(10_000L), d.list().map { it.atMs })
    }

    /** The kernel drops repeated values: a new contact in a slot may come without X or Y, so the slot's last place is carried. */
    @Test fun aNewContactKeepsItsSlotsLastPlace() {
        val events = """
            [     100.000000] EV_ABS       ABS_MT_SLOT          00000000
            [     100.000000] EV_ABS       ABS_MT_TRACKING_ID   00000001
            [     100.000000] EV_ABS       ABS_MT_POSITION_X    00000064
            [     100.000000] EV_ABS       ABS_MT_POSITION_Y    000000c8
            [     100.000000] EV_SYN       SYN_REPORT           00000000
            [     100.050000] EV_ABS       ABS_MT_TRACKING_ID   ffffffff
            [     100.050000] EV_SYN       SYN_REPORT           00000000
            [     101.000000] EV_ABS       ABS_MT_TRACKING_ID   00000002
            [     101.000000] EV_SYN       SYN_REPORT           00000000
            [     102.000000] EV_ABS       ABS_MT_SLOT          00000001
            [     102.000000] EV_ABS       ABS_MT_TRACKING_ID   00000003
            [     102.000000] EV_ABS       ABS_MT_POSITION_X    0000012c
            [     102.000000] EV_SYN       SYN_REPORT           00000000
        """.trimIndent()
        assertEquals(
            listOf(TouchSignal.RawDown(100_000, 100, 200), TouchSignal.RawDown(101_000, 100, 200), TouchSignal.RawDown(102_000, 300, null)),
            TouchSignal.downs(events),
        )
    }

    @Test fun windowTouchesMatchTheNearestRawDownOnce() {
        val downs = listOf(1_000L, 1_030L, 5_000L)
        // Raw ms + offset = window ms.
        assertEquals(listOf(true, true, false, true), TouchSignal.match(listOf(1_002L, 1_031L, 3_000L, 5_090L), downs))
        // A burst with a steady delay: each touch takes the earliest free raw down in its window, so none steals the next one's.
        assertEquals(listOf(true, true), TouchSignal.match(listOf(1_045L, 1_125L), listOf(1_000L, 1_080L)))
        // The answer comes back in the window list's own order.
        assertEquals(listOf(true, true), TouchSignal.match(listOf(1_125L, 1_045L), listOf(1_080L, 1_000L)))
        // One raw down never matches two window touches.
        assertEquals(listOf(true, false), TouchSignal.match(listOf(5_000L, 5_010L), listOf(5_005L)))
        // On another clock: the offset puts them together.
        assertEquals(listOf(true), TouchSignal.match(listOf(200L), listOf(10_200L), offset = -10_000L))
        assertEquals(listOf(false), TouchSignal.match(listOf(200L), listOf(10_200L)))
    }

    private val good = Reading(TouchSignal.DEVICE, openedAt = 0, closedAt = 60_000)

    /** Both conditions, and each way it isn't checked. */
    @Test fun whenARoundCountsAsChecked() {
        assertNull(TouchSignal.check(true, good, countdownEnd = 3_000, roundEnd = 60_000, proved = true, skipped = false))
        assertEquals(Unchecked.NO_ROOT, TouchSignal.check(false, good, 3_000, 60_000, proved = true, skipped = false))
        assertEquals(Unchecked.SKIPPED, TouchSignal.check(true, good, 3_000, 60_000, proved = false, skipped = true))
        assertEquals(Unchecked.NO_PROOF, TouchSignal.check(true, good, 3_000, 60_000, proved = false, skipped = false))
        for (r in listOf(
            null,
            good.copy(device = "fts_ts"),
            good.copy(openedAt = 4_000),
            good.copy(closedAt = 59_000),
            good.copy(closedAt = null),
            good.copy(failed = true),
            good.copy(restarted = true),
        )) assertEquals("$r", Unchecked.NOT_READ, TouchSignal.check(true, r, 3_000, 60_000, proved = true, skipped = false))
    }

    /** Each touch keeps its down's event time as it came, not one rebuilt from the round's start. */
    @Test fun aTouchKeepsItsEventTime() {
        val r = com.brumeh.pockethinge.touch.ContactRecorder(1_000)
        r.down(1, 1_537, 10f, 10f)
        r.up(1, 1_600)
        assertEquals(1_537L, r.finish(2_000).single().downAt)
    }

    @Test fun theProofTap() {
        assertTrue(TouchSignal.proofTap(10_000, listOf(10_030)))
        assertFalse("its signal didn't come through", TouchSignal.proofTap(10_000, listOf(10_600)))
        assertFalse(TouchSignal.proofTap(10_000, emptyList()))
    }

    /** A checked round with no touches: no line, a dash in the column. */
    @Test fun aCheckedRoundWithNoTouches() {
        assertEquals(null, TouchSignal.line(null, emptyList()))
        assertEquals("–", TouchSignal.screen(emptyList()))
    }

    @Test fun theResultLine() {
        assertEquals(Line.ALL_SEEN, TouchSignal.line(null, List(9) { true }))
        assertEquals(Line.NONE_SEEN, TouchSignal.line(null, List(8) { false }))
        assertEquals(Line.MIXED, TouchSignal.line(null, listOf(true, true, false)))
        assertEquals(Line.NO_ROOT, TouchSignal.line(Unchecked.NO_ROOT, listOf(false)))
        // Never "seen only by Android" in a round that isn't checked.
        assertEquals(Line.NOT_READ, TouchSignal.line(Unchecked.NOT_READ, listOf(false, false)))
        assertEquals(Line.NOT_READ, TouchSignal.line(Unchecked.NO_PROOF, listOf(false)))
        assertEquals(Line.SKIPPED, TouchSignal.line(Unchecked.SKIPPED, listOf(false)))
    }

    /** A filled dot when the touchscreen saw it, a ring when only Android did, today's mark when not checked. */
    @Test fun mapMarksAndTheScreenColumn() {
        assertEquals(listOf(TouchSignal.Mark.SEEN, TouchSignal.Mark.ONLY_ANDROID), TouchSignal.marks(listOf(true, false), 2))
        assertEquals(List(3) { TouchSignal.Mark.PLAIN }, TouchSignal.marks(null, 3))
        assertEquals("5/7", TouchSignal.screen(listOf(true, true, true, true, true, false, false)))
        assertEquals("0/8", TouchSignal.screen(List(8) { false }))
        assertEquals("–", TouchSignal.screen(null))
    }

    @Test fun onlyAndroidPointsToTheServicesRound() {
        assertTrue(TouchSignal.onlyAndroid(null, listOf(false, false, false, true, true).let { it + false }))
        assertTrue(TouchSignal.onlyAndroid(null, List(4) { false }))
        assertFalse("too few", TouchSignal.onlyAndroid(null, List(3) { false }))
        assertFalse("under 60 %", TouchSignal.onlyAndroid(null, listOf(false, false, true, true, true)))
        assertFalse("not checked", TouchSignal.onlyAndroid(Unchecked.NOT_READ, List(8) { false }))
    }
}
