package com.brumeh.pockethinge

import android.view.KeyEvent
import com.brumeh.pockethinge.ui.ClickGuard
import com.brumeh.pockethinge.ui.tapTooSoon
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickGuardTest {
    private val a = KeyEvent.KEYCODE_BUTTON_A
    private val w = ClickGuard.WINDOW_MS

    @Test
    fun aConfirmsActionIgnoresATapInItsFirstWindow() {
        // The second tap of a double tap, on the block that opened under the finger: ignored.
        assertTrue(tapTooSoon(openedAt = 1_000, now = 1_200))
        assertTrue(tapTooSoon(openedAt = 1_000, now = 1_000 + w - 1))
        // A tap once the window is over confirms.
        assertFalse(tapTooSoon(openedAt = 1_000, now = 1_000 + w))
    }

    @Test
    fun aClickBegunJustAfterFocusWasPlacedGoesNowhere() {
        val g = ClickGuard()
        g.arm(1_000)
        // Down, repeats and up carry the press's own down time: all of it goes nowhere, the up also after the window.
        assertTrue(g.drops(a, downTime = 1_100))
        // Every click key, up to the last ms of the window.
        for (k in ClickGuard.CLICK_KEYS) assertTrue(g.drops(k, downTime = 1_000 + w - 1))
    }

    @Test
    fun aPressDownBeforeTheArmIsDroppedWholeAlsoWhenItArrivesAfter() {
        val g = ClickGuard()
        // Down reached the old control before the arm, its up comes after focus was placed: the up would click the
        // new control on its own, so it goes nowhere.
        g.arm(1_000)
        assertTrue(g.drops(a, downTime = 960))
        // A down begun before the arm but delivered after it: the same.
        assertTrue(g.drops(a, downTime = 999))
    }

    @Test
    fun aPressBegunAfterTheWindowActs() {
        val g = ClickGuard()
        g.arm(1_000)
        assertFalse(g.drops(a, downTime = 1_000 + w))
        assertFalse(g.drops(a, downTime = 1_000 + w + 500))
    }

    @Test
    fun thePressThatAskedForTheFocusIsJudgedBeforeTheArm() {
        val g = ClickGuard()
        // Its down and up go through while the guard is still unarmed; its click then arms.
        assertFalse(g.drops(a, downTime = 990))
        g.arm(1_010)
        // A second press 100 ms after the first began.
        assertTrue(g.drops(a, downTime = 1_090))
    }

    @Test
    fun anArmingTakenBackLeavesThePreviousWindow() {
        val g = ClickGuard()
        g.arm(1_000)
        // Placed again on the same control at 1 300: taken back, the window still ends at 1 350.
        val previous = g.arm(1_300)
        g.takeBack(previous, 1_300)
        assertTrue(g.drops(a, downTime = 1_000 + w - 1))
        assertFalse(g.drops(a, downTime = 1_000 + w))
        // Not when something armed since: that arming stays.
        val p2 = g.arm(2_000)
        g.arm(2_100)
        g.takeBack(p2, 2_000)
        assertTrue(g.drops(a, downTime = 2_100 + w - 1))
    }

    @Test
    fun otherKeysActAtOnce() {
        val g = ClickGuard()
        g.arm(1_000)
        for (k in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1)) {
            assertFalse(g.drops(k, downTime = 1_010))
        }
    }

    @Test
    fun neverArmedNothingIsDropped() {
        val g = ClickGuard()
        assertFalse(g.drops(a, downTime = 0))
        assertFalse(g.drops(a, downTime = 50))
    }
}
