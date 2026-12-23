package com.brumeh.pockethinge

import android.view.KeyEvent
import com.brumeh.pockethinge.ui.ClickGuard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClickGuardTest {
    private val a = KeyEvent.KEYCODE_BUTTON_A
    private val w = ClickGuard.WINDOW_MS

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
