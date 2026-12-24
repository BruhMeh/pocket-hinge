package com.brumeh.pockethinge.ui

import android.view.KeyEvent

/**
 * Focus placed for the user (a section opened, a notice or confirm opened in place) lands about a frame after the A
 * that asked for it, so the second A of a quick double press would click a control nobody has seen yet. A click key
 * press that began less than [WINDOW_MS] after [arm], or before it, does nothing: its down, repeats and up are all
 * judged by when the press began, because a click fires on the release alone, on whatever has the focus by then.
 * The press that asked for the focus has ended before anything arms. Other keys and touch act at once. Times are
 * [KeyEvent] uptime ms.
 */
class ClickGuard {
    private var armedAt = Long.MIN_VALUE / 2

    /** Arms at [at]; returns the arming it replaced, for [takeBack]. */
    fun arm(at: Long): Long = armedAt.also { armedAt = at }

    /** The arming made at [at] was not needed: [previous] again, unless something armed since. */
    fun takeBack(previous: Long, at: Long) {
        if (armedAt == at) armedAt = previous
    }

    /** True: the event goes nowhere. [downTime] is when its press began ([KeyEvent.getDownTime]). */
    fun drops(keyCode: Int, downTime: Long): Boolean = keyCode in CLICK_KEYS && downTime - armedAt < WINDOW_MS

    companion object {
        const val WINDOW_MS = 350L
        val CLICK_KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE,
        )
    }
}

/**
 * A click that took its own control away (a button swapped, a card closed): Compose clears the focus and Android
 * puts it back on the page's first control at once, where a quick second A would press it unseen. True from
 * [pageFocus] when the page got the focus back after losing it while the last key pressed was a click key; any
 * other key (a D-pad move) clears that, so focus it moves never arms.
 */
class RefocusWatch {
    private var clickKey = false
    private var lost = false

    /** Every key down. */
    fun key(keyCode: Int) {
        clickKey = keyCode in ClickGuard.CLICK_KEYS
        if (!clickKey) lost = false
    }

    /** The page's focus changed; true: arm the guard now. */
    fun pageFocus(has: Boolean): Boolean {
        if (!has) { lost = clickKey; return false }
        return lost.also { lost = false }
    }
}

/**
 * A confirm's action button ignores a tap until [ClickGuard.WINDOW_MS] after the confirm opened at [openedAt]: the
 * block can open under the finger that opened it, and the second tap of a double tap would confirm. Keys in that
 * time are already dropped by [clickGuard], armed as the confirm opens.
 */
fun tapTooSoon(openedAt: Long, now: Long): Boolean = now - openedAt < ClickGuard.WINDOW_MS

/**
 * The first D-pad, A or Start press after a touch only shows the focus: it moves and presses nothing, and its repeats
 * and up belong to it. While a timed check or a recorder round runs, A on that press stops it at once instead. B, L1,
 * R1 and Select act at once and leave the next press the first one. Times are [KeyEvent] uptime ms.
 */
class FirstPress {
    enum class Do { PASS, SHOW, STOP, DROP }

    private var touched = false
    private var touchedAt = Long.MIN_VALUE / 2
    /** The press (or presses) that showed the focus: by when it began. */
    private var from = Long.MIN_VALUE / 2
    private var to = Long.MIN_VALUE / 2

    /** A touch on the page at [at]. */
    fun touch(at: Long) { touched = true; touchedAt = at }

    /**
     * A key event; [down] is its first down (not a repeat). SHOW: place the focus, the event goes nowhere. STOP: stop
     * the running round. DROP: part of that press, it goes nowhere.
     */
    fun key(keyCode: Int, downTime: Long, down: Boolean, timed: Boolean): Do {
        if (keyCode !in KEYS) return Do.PASS
        if (downTime in from..to) return Do.DROP
        if (!touched || !down) return Do.PASS
        touched = false
        from = downTime
        to = downTime
        return if (timed && keyCode in ClickGuard.CLICK_KEYS) Do.STOP else Do.SHOW
    }

    /**
     * The view left touch mode at [at] for a navigation key, before the activity saw that key: true when that was the
     * first press after a touch, which then only shows the focus (place it now); its events, begun by [at], go nowhere.
     */
    fun leftTouch(at: Long): Boolean {
        if (!touched) return false
        touched = false
        from = touchedAt
        to = at
        return true
    }

    companion object {
        val KEYS = ClickGuard.CLICK_KEYS + setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_START,
        )
    }
}

val firstPress = FirstPress()

/** Shows the focus for the first key after a touch; set by what is shown (the sections, setup). */
var showFocusAfterTouch: (() -> Unit)? = null

/** The Stop of the timed check or recorder round that runs now: its control and its action. */
class Stop(val focus: androidx.compose.ui.focus.FocusRequester, val stop: () -> Unit)

/** Set by the running round's Stop button while it is shown. */
val runningStop = androidx.compose.runtime.mutableStateOf<Stop?>(null)

val refocusWatch = RefocusWatch()

/** The app's one guard: armed where focus is placed for the user, read in MainActivity.dispatchKeyEvent. */
val clickGuard = ClickGuard()

/** Arms [clickGuard] now. */
fun armClickGuard() { clickGuard.arm(android.os.SystemClock.uptimeMillis()) }
