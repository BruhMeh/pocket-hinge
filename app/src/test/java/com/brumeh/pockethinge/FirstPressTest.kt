package com.brumeh.pockethinge

import android.view.KeyEvent
import com.brumeh.pockethinge.ui.FirstPress
import com.brumeh.pockethinge.ui.FirstPress.Do
import org.junit.Assert.assertEquals
import org.junit.Test

class FirstPressTest {
    private val a = KeyEvent.KEYCODE_BUTTON_A
    private val down = KeyEvent.KEYCODE_DPAD_DOWN

    @Test
    fun theFirstPressAfterATouchOnlyShowsTheFocusRepeatsAndUpIncluded() {
        val f = FirstPress()
        f.touch(1_000)
        assertEquals(Do.SHOW, f.key(down, downTime = 2_000, down = true, timed = false))
        // Its held repeats and its up belong to it.
        assertEquals(Do.DROP, f.key(down, downTime = 2_000, down = false, timed = false))
        // The next press acts.
        assertEquals(Do.PASS, f.key(down, downTime = 2_500, down = true, timed = false))
    }

    @Test
    fun aAndStartShowTooAndBDoesNotCount() {
        val f = FirstPress()
        f.touch(1_000)
        // B acts at once and the next press is still the first one.
        assertEquals(Do.PASS, f.key(KeyEvent.KEYCODE_BACK, downTime = 1_500, down = true, timed = false))
        assertEquals(Do.PASS, f.key(KeyEvent.KEYCODE_BUTTON_R1, downTime = 1_600, down = true, timed = false))
        assertEquals(Do.SHOW, f.key(KeyEvent.KEYCODE_BUTTON_START, downTime = 2_000, down = true, timed = false))
        f.touch(3_000)
        assertEquals(Do.SHOW, f.key(a, downTime = 3_500, down = true, timed = false))
        // The fallback DPAD_CENTER of that same A goes nowhere either.
        assertEquals(Do.DROP, f.key(KeyEvent.KEYCODE_DPAD_CENTER, downTime = 3_500, down = true, timed = false))
    }

    @Test
    fun withoutATouchEveryPressActs() {
        val f = FirstPress()
        assertEquals(Do.PASS, f.key(down, downTime = 2_000, down = true, timed = false))
        assertEquals(Do.PASS, f.key(a, downTime = 2_100, down = true, timed = false))
    }

    @Test
    fun duringARoundAStopsItButADpadPressOnlyShowsStop() {
        val f = FirstPress()
        f.touch(1_000)
        assertEquals(Do.STOP, f.key(a, downTime = 2_000, down = true, timed = true))
        assertEquals(Do.DROP, f.key(a, downTime = 2_000, down = false, timed = true))
        f.touch(3_000)
        assertEquals(Do.SHOW, f.key(down, downTime = 3_500, down = true, timed = true))
    }

    @Test
    fun aDpadKeyThatLeftTouchModeFirstIsThatPress() {
        val f = FirstPress()
        f.touch(1_000)
        // The view left touch mode for the key's down before the activity saw it.
        assertEquals(true, f.leftTouch(at = 2_010))
        assertEquals(Do.DROP, f.key(down, downTime = 2_000, down = true, timed = false))
        assertEquals(Do.DROP, f.key(down, downTime = 2_000, down = false, timed = false))
        assertEquals(Do.PASS, f.key(down, downTime = 2_400, down = true, timed = false))
        // Leaving touch mode with no touch before (the app's own start) is not a first press.
        assertEquals(false, f.leftTouch(at = 3_000))
    }
}
