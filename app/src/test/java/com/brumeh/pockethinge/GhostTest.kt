package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.Contact
import com.brumeh.pockethinge.touch.ContactRecorder
import com.brumeh.pockethinge.touch.Edge
import com.brumeh.pockethinge.touch.GhostKind
import com.brumeh.pockethinge.touch.GhostPattern
import com.brumeh.pockethinge.touch.GhostPower
import com.brumeh.pockethinge.touch.GhostRead
import com.brumeh.pockethinge.touch.GhostRound
import com.brumeh.pockethinge.touch.GhostStop
import com.brumeh.pockethinge.touch.GhostStore
import com.brumeh.pockethinge.touch.GhostVerdict
import com.brumeh.pockethinge.touch.Spot
import com.brumeh.pockethinge.touch.Third
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class GhostTest {
    private val w = 760f
    private val h = 870f

    private fun touch(at: Long, x: Float = 380f, y: Float = 435f, group: Int = at.toInt(), fingers: Int = 1, moved: Boolean = false, dx: Float = 0f) =
        Contact(at, x, y, 40, fingers, moved, dx, group = group)

    private fun round(touches: List<Contact>, kind: GhostKind = GhostKind.STILL, taps: List<Long> = emptyList(), stop: GhostStop? = null, servicesEnd: Int = 0) =
        GhostRound(kind, 60_000, 0, w, h, GhostPower(true, 31f), GhostPower(true, 32f), 0, servicesEnd, touches, taps, stop, if (stop != null) 24_000 else null)

    /** Touches far apart in the middle: none near an edge, none in the same spot. */
    private fun spread(n: Int, from: Long = 0): List<Contact> = List(n) { i -> touch(from + i * 10L, 100f + (i % 7) * 80f, 100f + (i / 7) * 80f) }

    private fun at(n: Int, x: Float = 140f, y: Float = 140f, from: Long = 50_000) = List(n) { i -> touch(from + i * 10L, x + i % 2, y) }

    @Test
    fun aSecondFingerIsItsOwnContact() {
        val r = ContactRecorder(1_000)
        r.down(0, 1_100, 100f, 100f)
        r.down(1, 1_150, 300f, 300f)
        r.up(1, 1_200)
        r.up(0, 1_300)
        val cs = r.finish(2_000)
        assertEquals(2, cs.size)
        assertEquals(listOf(2, 2), cs.map { it.fingers })
        assertEquals(1, cs.map { it.group }.toSet().size)
        assertEquals(listOf(100L, 150L), cs.map { it.atMs })
        assertEquals(listOf(200L, 50L), cs.map { it.ms })
    }

    @Test
    fun threeFingersDownInOneFrameAreThreeContacts() {
        val r = ContactRecorder(0)
        r.down(0, 100, 100f, 300f)
        r.down(1, 100, 260f, 300f)
        r.down(2, 100, 420f, 300f)
        r.up(0, 220)
        r.up(1, 220)
        r.up(2, 220)
        val cs = r.finish(1_000)
        assertEquals(listOf(100f, 260f, 420f), cs.map { it.x })
        assertEquals(listOf(3, 3, 3), cs.map { it.fingers })
        assertEquals(1, cs.map { it.group }.toSet().size)
        // Read as one swap gesture, still counted as three touches.
        val read = GhostRead.read(round(cs + at(4)))
        assertEquals(7, read.touches)
        assertEquals(1, read.swaps)
    }

    @Test
    fun anEdgeSwipeAndroidCancelsIsABackSwipe() {
        // Cancelled before any move arrived: still the Back gesture at a side edge.
        assertTrue(GhostRead.backSwipe(Contact(0, 10f, 400f, 30, 1, false, cancelled = true), w))
        assertTrue(GhostRead.backSwipe(Contact(0, w - 10f, 400f, 30, 1, false, cancelled = true), w))
        // Cancelled in the middle, or a still tap at the edge: not.
        assertFalse(GhostRead.backSwipe(Contact(0, 300f, 400f, 30, 1, false, cancelled = true), w))
        assertFalse(GhostRead.backSwipe(Contact(0, 10f, 400f, 30, 1, false), w))
    }

    @Test
    fun hingesOwnWindowsOverTheTestEndARound() {
        val g = com.brumeh.pockethinge.touch.GhostGate
        assertTrue(g.covered(touchpad = true, keyboard = false, panel = false, recording = false))
        assertTrue(g.covered(touchpad = false, keyboard = true, panel = false, recording = true))
        // The panel steps aside a moment after the start: only still there once recording runs.
        assertFalse(g.covered(touchpad = false, keyboard = false, panel = true, recording = false))
        assertTrue(g.covered(touchpad = false, keyboard = false, panel = true, recording = true))
        assertFalse(g.covered(touchpad = false, keyboard = false, panel = false, recording = true))
    }

    @Test
    fun roundTwoReadsTooFewTaps() {
        fun taps(n: Int) = List(n) { it * 3_000L }
        assertEquals(0, GhostRead.read(round(emptyList(), GhostKind.TOP_ONLY, taps(0))).fewTaps)
        assertEquals(9, GhostRead.read(round(spread(6, from = 31_001), GhostKind.TOP_ONLY, taps(9))).fewTaps)
        assertNull(GhostRead.read(round(spread(6, from = 31_001), GhostKind.TOP_ONLY, taps(10))).fewTaps)
        // Round 1 has no taps to count.
        assertNull(GhostRead.read(round(spread(6))).fewTaps)
        // Few taps with the "after a top tap" pattern: not too few.
        val after = List(4) { i -> touch(i * 3_000L + 200, 100f + i * 150f, 300f) }
        val r = GhostRead.read(round(after, GhostKind.TOP_ONLY, taps(4)))
        assertTrue(r.pattern is GhostPattern.AfterTopTap)
        assertNull(r.fewTaps)
    }

    @Test
    fun onlyThePadsBackStopsARound() {
        // The edge swipe's Back comes from the virtual keyboard device (-1); the pad's B from the pad.
        assertFalse(com.brumeh.pockethinge.touch.GhostGate.backStops(-1))
        assertTrue(com.brumeh.pockethinge.touch.GhostGate.backStops(7))
    }

    @Test
    fun aContactHeldFromBeforeTheStartIsIgnoredUntilItLifts() {
        val r = ContactRecorder(1_000)
        r.down(0, 900, 10f, 10f)
        r.move(0, 200f, 10f)
        r.down(1, 1_100, 300f, 300f)
        r.up(0, 1_200)
        r.up(1, 1_300)
        r.down(0, 1_400, 50f, 50f)
        r.up(0, 1_450)
        val cs = r.finish(2_000)
        assertEquals(listOf(100L, 400L), cs.map { it.atMs })
        // The ignored finger was still on the screen.
        assertEquals(2, cs[0].fingers)
    }

    @Test
    fun cancelEndsTheContactAndIsKept() {
        val r = ContactRecorder(0)
        r.down(0, 100, 10f, 400f)
        r.move(0, 80f, 405f)
        r.cancel(160)
        r.down(1, 500, 300f, 300f)
        val cs = r.finish(700)
        assertTrue(cs[0].cancelled && cs[0].moved)
        assertEquals(70f, cs[0].dx, 0.01f)
        assertTrue(GhostRead.backSwipe(cs[0], w))
        // Still down at the end: ends there, not cancelled.
        assertFalse(cs[1].cancelled)
        assertEquals(200L, cs[1].ms)
    }

    @Test
    fun threeTouchesAreTooFewFourInOneSpotAPattern() {
        assertEquals(GhostVerdict.NOTHING, GhostRead.read(round(emptyList())).verdict)
        val three = GhostRead.read(round(at(3)))
        assertEquals(GhostVerdict.TOO_FEW, three.verdict)
        assertTrue(three.singles)
        val four = GhostRead.read(round(at(4)))
        assertEquals(GhostPattern.SameSpot(4, 4, Spot(null, Third.START, Third.START)), four.pattern)
        // 3 matching of 4: not enough.
        assertEquals(GhostPattern.None(4), GhostRead.read(round(at(3) + spread(1))).pattern)
    }

    @Test
    fun aPatternNeedsSixtyPercent() {
        assertEquals(GhostPattern.SameSpot(6, 10, Spot(null, Third.START, Third.START)), GhostRead.read(round(at(6) + spread(4))).pattern)
        assertEquals(GhostPattern.SameSpot(60, 100, Spot(null, Third.START, Third.START)), GhostRead.read(round(at(60) + spread(40))).pattern)
        assertEquals(GhostPattern.None(100), GhostRead.read(round(at(59) + spread(41))).pattern)
    }

    @Test
    fun nearTheEdges() {
        val left = List(3) { touch(it * 10L, 20f, 100f + it * 200f) }
        val right = List(3) { touch(1_000 + it * 10L, w - 20f, 150f + it * 200f) }
        assertEquals(GhostPattern.NearEdges(6, 8), GhostRead.read(round(left + right + spread(2))).pattern)
        assertEquals(Spot(Edge.LEFT, Third.START, Third.END), GhostRead.spot(20f, h - 100f, w, h))
    }

    private val tapsEvery2s = List(30) { it * 2_000L }

    @Test
    fun afterATopTapCountsOnlyWhileTheTapsCoverAQuarterOrLess() {
        val after = List(4) { i -> touch(i * 2_000L + 200, 100f + i * 150f, 300f) }
        // 30 taps x 0.5 s = 15 s of 60: 25 %.
        val ok = GhostRead.read(round(after, GhostKind.TOP_ONLY, tapsEvery2s))
        assertEquals(GhostPattern.AfterTopTap(4, 4, 25), ok.pattern)
        assertFalse(ok.tooOften)
        // One more tap: above 25 %.
        val over = GhostRead.read(round(after, GhostKind.TOP_ONLY, tapsEvery2s + 59_000))
        assertTrue(over.tooOften)
        assertEquals(GhostPattern.None(4), over.pattern)
        // 0.5 s after is outside the window.
        assertEquals(GhostPattern.None(4), GhostRead.read(round(after.map { it.copy(atMs = it.atMs + 300) }, GhostKind.TOP_ONLY, tapsEvery2s)).pattern)
        // Round 1 has no taps and no cover.
        assertNull(GhostRead.read(round(after)).coverPct)
    }

    @Test
    fun fastTappingNeverGivesAfterATopTap() {
        val taps = List(150) { it * 400L }
        val touches = spread(20, from = 100)
        val r = GhostRead.read(round(touches, GhostKind.TOP_ONLY, taps))
        assertTrue(r.tooOften)
        assertEquals(100, r.coverPct)
        assertFalse(r.pattern is GhostPattern.AfterTopTap)
    }

    @Test
    fun overlappingWindowsCountOnce() {
        assertEquals(700L, GhostRead.coveredMs(listOf(0L, 100L, 200L), 60_000))
        assertEquals(300L, GhostRead.coveredMs(listOf(59_700L), 60_000))
    }

    @Test
    fun gestureShapedTouchesAreListedApart() {
        val swap = List(3) { touch(1_000L + it, 200f + it * 100f, 600f, group = 99, fingers = 3) }
        val back = touch(5_000, 10f, 400f, moved = true, dx = 120f)
        val r = GhostRead.read(round(swap + back + at(4)))
        assertEquals(8, r.touches)
        assertEquals(1, r.swaps)
        assertEquals(1, r.backSwipes)
        assertEquals(GhostPattern.SameSpot(4, 4, Spot(null, Third.START, Third.START)), r.pattern)
        assertFalse(r.singles)
    }

    @Test
    fun aStoppedRoundHasNoResult() {
        val r = GhostRead.read(round(emptyList(), stop = GhostStop.LEFT))
        assertEquals(GhostVerdict.STOPPED, r.verdict)
        assertNull(r.pattern)
    }

    @Test
    fun servicesOnAtTheEndOnlyAreNotOff() {
        assertFalse(round(emptyList(), servicesEnd = 1).servicesOff)
        assertTrue(round(emptyList()).servicesOff)
        val list = "com.ayaneo.gamewindow/.Svc:com.brumeh.pockethinge/.apps.HingeHelper:com.other.app/.Taps:com.more/.A"
        assertEquals(2, GhostRead.otherServices(list, "com.brumeh.pockethinge"))
        assertEquals(0, GhostRead.otherServices(null, "com.brumeh.pockethinge"))
    }

    @Test
    fun roundsAreKeptSixAtMostAndADamagedFileIsNone() {
        val dir = Files.createTempDirectory("ghost").toFile()
        try {
            assertEquals(emptyList<GhostRound>(), GhostStore.load(dir))
            var rounds = emptyList<GhostRound>()
            repeat(13) { i -> rounds = GhostStore.add(rounds, round(at(i)).copy(startedAt = i.toLong())) }
            assertEquals((1L..12L).toList(), rounds.map { it.startedAt })
            assertTrue(GhostStore.save(dir, rounds))
            assertTrue(GhostStore.save(dir, rounds))
            assertEquals(rounds, GhostStore.load(dir))
            java.io.File(dir, GhostStore.FILE).writeText("{\"rounds\":[{\"kind\":\"STILL\",")
            assertEquals(emptyList<GhostRound>(), GhostStore.load(dir))
            java.io.File(dir, GhostStore.FILE).writeText("{\"rounds\":[{\"kind\":\"SOMETHING_NEW\"}]}")
            assertEquals(emptyList<GhostRound>(), GhostStore.load(dir))
            GhostStore.clear(dir)
            assertEquals(emptyList<GhostRound>(), GhostStore.load(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aLockedOrDarkBottomBlocksTheStartAndEndsARound() {
        fun b(kind: com.brumeh.pockethinge.touch.GhostKind? = com.brumeh.pockethinge.touch.GhostKind.STILL, locked: Boolean = false, off: Boolean = false, on: Boolean = true, charging: Boolean = false) =
            com.brumeh.pockethinge.touch.GhostGate.blocked(kind, locked, off, on, charging)
        assertEquals(null, b())
        assertEquals(com.brumeh.pockethinge.touch.GhostBlock.LOCKED, b(locked = true, off = true))
        assertEquals(com.brumeh.pockethinge.touch.GhostBlock.BOTTOM_OFF, b(off = true))
        assertEquals(com.brumeh.pockethinge.touch.GhostBlock.BOTTOM_OFF, b(on = false))
        // Charging only matters to round 3, and only to start it.
        assertEquals(null, b(charging = true))
        assertEquals(com.brumeh.pockethinge.touch.GhostBlock.CHARGING, b(com.brumeh.pockethinge.touch.GhostKind.NO_CHARGER, charging = true))
        // Copy diagnostics is never blocked.
        assertEquals(null, b(null, locked = true))
        assertTrue(com.brumeh.pockethinge.touch.GhostGate.ends(com.brumeh.pockethinge.touch.GhostBlock.LOCKED))
        assertTrue(com.brumeh.pockethinge.touch.GhostGate.ends(com.brumeh.pockethinge.touch.GhostBlock.BOTTOM_OFF))
        assertFalse(com.brumeh.pockethinge.touch.GhostGate.ends(com.brumeh.pockethinge.touch.GhostBlock.CHARGING))
        assertFalse(com.brumeh.pockethinge.touch.GhostGate.ends(null))
    }
}
