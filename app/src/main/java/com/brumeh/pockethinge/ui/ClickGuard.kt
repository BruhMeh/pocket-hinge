package com.brumeh.pockethinge.ui

import android.view.KeyEvent

/**
 * Focus placed for the user (a section opened, a notice or confirm opened in place) lands about a frame after the A
 * that asked for it, so the second A of a quick double press would click a control nobody has seen yet. For
 * [WINDOW_MS] after [arm], a new press of a click key does nothing, its down and its up; a press already down when
 * the guard was armed still gets its up. Other keys and touch act at once. Times are [KeyEvent] uptime ms.
 */
class ClickGuard {
    private var armedAt = Long.MIN_VALUE / 2
    private val dropped = mutableSetOf<Int>()

    fun arm(at: Long) { armedAt = at }

    /** True: the event goes nowhere. */
    fun drops(keyCode: Int, down: Boolean, repeat: Int, at: Long): Boolean {
        if (keyCode !in CLICK_KEYS) return false
        if (!down) return dropped.remove(keyCode)
        if (repeat > 0) return keyCode in dropped
        if (at - armedAt < WINDOW_MS) { dropped += keyCode; return true }
        dropped -= keyCode
        return false
    }

    companion object {
        const val WINDOW_MS = 350L
        val CLICK_KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE,
        )
    }
}

/** The app's one guard: armed where focus is placed for the user, read in MainActivity.dispatchKeyEvent. */
val clickGuard = ClickGuard()

/** Arms [clickGuard] now. */
fun armClickGuard() = clickGuard.arm(android.os.SystemClock.uptimeMillis())
