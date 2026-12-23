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
    fun aNewClickJustAfterFocusWasPlacedGoesNowhereDownAndUp() {
        val g = ClickGuard()
        g.arm(1_000)
        assertTrue(g.drops(a, down = true, repeat = 0, at = 1_100))
        assertTrue(g.drops(a, down = true, repeat = 1, at = 1_150))
        // Its up too, even after the window.
        assertTrue(g.drops(a, down = false, repeat = 0, at = 1_000 + w + 50))
        // Every click key.
        for (k in ClickGuard.CLICK_KEYS) {
            g.arm(2_000)
            assertTrue(g.drops(k, true, 0, 2_000 + w - 1))
            assertTrue(g.drops(k, false, 0, 2_000 + w + 10))
        }
    }

    @Test
    fun aPressAlreadyDownGetsItsUpAndLaterPressesAct() {
        val g = ClickGuard()
        // The A that opened the section: down before the guard, its up inside it.
        assertFalse(g.drops(a, down = true, repeat = 0, at = 990))
        g.arm(1_000)
        assertFalse(g.drops(a, down = false, repeat = 0, at = 1_020))
        // Once the window is over, a press acts.
        assertFalse(g.drops(a, down = true, repeat = 0, at = 1_000 + w))
        assertFalse(g.drops(a, down = false, repeat = 0, at = 1_000 + w + 80))
    }

    @Test
    fun otherKeysActAtOnce() {
        val g = ClickGuard()
        g.arm(1_000)
        for (k in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1)) {
            assertFalse(g.drops(k, true, 0, 1_010))
            assertFalse(g.drops(k, false, 0, 1_050))
        }
    }

    @Test
    fun neverArmedNothingIsDropped() {
        val g = ClickGuard()
        assertFalse(g.drops(a, true, 0, 0))
        assertFalse(g.drops(a, false, 0, 50))
    }
}
