package com.brumeh.pockethinge.screens

import android.view.KeyEvent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The top screen's pages driven by the pad, in the app's languages and font scales. Controls are found by what they
 * say, in the app's own strings, and judged by what a person sees: whole on screen, reachable, focused, chosen.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [33], shadows = [FakeShell::class], instrumentedPackages = ["com.brumeh.pockethinge.shell"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopScreenTest(private val lang: String, private val scale: Float) {
    @get:Rule val rule = createEmptyComposeRule()
    @get:Rule val name = org.junit.rules.TestName()

    private fun device(root: Boolean = true, prefs: Map<String, Map<String, Any>> = emptyMap(), answers: Map<String, String> = emptyMap(), test: Handheld.() -> Unit) = Handheld(rule, lang, scale, root, prefs, answers).use {
        try {
            it.test()
        } catch (e: Throwable) {
            val file = java.io.File("build/screens/${name.methodName.replace(Regex("[^A-Za-z0-9.]+"), "-")}.png")
            it.picture(file)
            throw AssertionError("${e.message}\nPicture: ${file.absolutePath}\nSteps:\n${it.path.joinToString("\n")}", e)
        }
    }

    /** The control with the focus is on the page, whole, and the only one. */
    private fun Handheld.focusOnPage(after: String) {
        val f = focused()
        assertTrue("$after: no focus, or not on the page, or cut: $f", f != null && !f.rail && f.whole)
    }

    /** Moves with the D-pad to the control that says [words]. */
    private fun Handheld.goTo(words: String) {
        walk(words)
        assertEquals("not reached: ${page()}", words, focused()?.label)
    }

    private fun Handheld.walks(vararg expected: String) {
        val w = walk()
        println("WALK ${name.methodName}: ${w.stops.size} stops, focus mark checked on ${w.ringChecks} moves")
        assertEquals(emptyList<String>(), w.problems(expected.toList()))
    }

    // --- every page: each control reached and whole, the focus never cut or lost ---

    @Test fun homeOpensWithFocusOnThePage() = device {
        focusOnPage("arrival")
        assertEquals(text("nav_home"), section())
    }

    @Test fun pageHome() = device { walks() }
    @Test fun pageInput() = device { open(1); focusOnPage("arrival"); walks() }
    @Test fun pageScreens() = device { open(2); focusOnPage("arrival"); walks() }
    @Test fun pageApps() = device { open(3); focusOnPage("arrival"); walks() }
    @Test fun pageGuides() = device { open(4); focusOnPage("arrival"); walks() }
    @Test fun pageTouch() = device { open(5); focusOnPage("arrival"); walks() }
    @Test fun pagePanel() = device { open(6); focusOnPage("arrival"); walks() }
    @Test fun pageSettings() = device { open(7); focusOnPage("arrival"); walks() }

    // --- sections: L1, R1 and B, with the focus on each page they open ---

    @Test fun shouldersWalkTheSections() = device {
        val names = Handheld.SECTIONS.map(::text)
        for (i in 1..names.size) {
            press(KeyEvent.KEYCODE_BUTTON_R1)
            assertEquals("R1 number $i", names[i % names.size], section())
            focusOnPage("R1 to ${section()}")
        }
        press(KeyEvent.KEYCODE_BUTTON_L1)
        assertEquals("L1", names.last(), section())
        focusOnPage("L1")
    }

    @Test fun bGoesHomeFromASection() = device {
        for (i in 1 until Handheld.SECTIONS.size) {
            open(i)
            press(KeyEvent.KEYCODE_BUTTON_B)
            assertEquals("B from section $i", text("nav_home"), section())
            focusOnPage("B from section $i")
        }
    }

    // --- the hint bar says what the keys do ---

    @Test fun hintBarOnASection() = device {
        open(1)
        assertEquals(text("hint_bar"), hint())
        // Its words: B goes back, L1/R1 change the section.
        press(KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals(text("nav_screens"), section())
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(text("nav_home"), section())
    }

    @Test fun hintBarOnHomeBLeaves() = device {
        assertEquals(text("hint_bar"), hint())
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertTrue("B on Home does not leave", activity.isFinishing)
    }

    // --- chips: move, select, the chosen one says so ---

    @Test fun chipsSelectAndSaySo() = device {
        open(6)
        val chips = listOf(5, 10, 30).map { activity.getString(com.brumeh.pockethinge.R.string.panel_seconds, it) }
        fun chosen() = chips.filter { c -> page().any { it.label == c && it.selected == true } }
        assertEquals("the default", listOf(chips[1]), chosen())
        goTo(chips[2])
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("after A on ${chips[2]}", listOf(chips[2]), chosen())
        assertEquals("focus stays on the chip", chips[2], focused()?.label)
        focusOnPage("A on a chip")
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("Left along the chips", chips[1], focused()?.label)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("after A on ${chips[1]}", listOf(chips[1]), chosen())
    }

    // --- the confirm: focus on the safe choice, directions keep it, B closes it ---

    @Test fun confirmStartsSafeAndBCloses() = device {
        val ask = text("act_bottom_off")
        goTo(ask)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("focus in the open confirm", text("cancel"), focused()?.label)
        focusOnPage("confirm open")
        assertEquals(text("hint_bar_confirm"), hint())
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals("B closes it, focus back on the button that asked", ask, focused()?.label)
        focusOnPage("confirm closed")
        assertEquals(text("hint_bar"), hint())
        assertTrue("B ran the action: ${FakeShell.commands}", FakeShell.commands.none { "put" in it && Device.SCREEN_MODE in it })
    }

    @Test fun confirmKeepsTheFocus() = device {
        goTo(text("act_bottom_off"))
        press(KeyEvent.KEYCODE_BUTTON_A)
        val inside = setOf(text("cancel"), text("scr_off_do"))
        for (key in Handheld.ARROWS) {
            press(key, 2)
            assertTrue("${Handheld.name(key)} leaves the confirm: ${focused()}", focused()?.label in inside)
            focusOnPage("${Handheld.name(key)} in the confirm")
        }
    }

    // --- disabled controls: shown whole with their reason ---

    @Test fun disabledWithoutAccessShowTheirReason() = device(root = false) {
        open(1)
        val reason = text("need_shell")
        val w = walk(watch = listOf(reason))
        val chips = listOf("ctl_top", "ctl_bottom", "ctl_follow").map(::text)
        assertTrue("the chips are not all disabled: ${w.seen()}", chips.all { c -> w.seen().any { it.label == c && !it.enabled } })
        assertEquals(emptyList<String>(), w.disabledCut())
        assertTrue("the reason is never whole on screen", reason in w.textsSeen)
    }

    @Test fun disabledSwapShowsItsReason() = device {
        until("the screens are read") { shows(text("swap_nothing")) }
        settle()
        val swap = page().first { it.label == text("act_swap") }
        assertTrue("Swap is enabled with nothing to swap", !swap.enabled)
        val w = walk(watch = listOf(text("swap_nothing")))
        assertEquals(emptyList<String>(), w.disabledCut())
        assertTrue("the reason is never whole on screen", text("swap_nothing") in w.textsSeen)
    }

    // --- texts that depend on a reading ---

    /** The top below 120 Hz: Touch says so, whole, with Set the top to 120 Hz reachable. */
    @Test fun touchSaysTheTopIsSlow() = device(answers = mapOf("settings get system min_refresh_rate" to "60.0,60.0")) {
        open(5)
        val slow = text("fix_refresh_slow_desc")
        val w = walk(watch = listOf(slow))
        assertTrue("the slow text is never whole on screen", slow in w.textsSeen)
        // Its own controls only: the page walk reports the rest of the page.
        val set = text("fix_refresh_set")
        assertEquals(emptyList<String>(), w.problems(listOf(set)).filter { set in it })
    }

    // --- quick presses and touch ---

    /**
     * A on a section in the rail and a second A [gaps] ms after it: the second one presses nothing on the page it opened.
     * Then one A once the page has been seen does press, so the check can fail.
     */
    @Test fun secondQuickAPressesNothing() = device {
        for (gap in listOf(50L, 100L, 200L, 300L)) {
            repeat(4) { if (focused()?.rail != true) press(KeyEvent.KEYCODE_DPAD_LEFT) }
            assertTrue("Left never reaches the rail: ${focused()}", focused()?.rail == true)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            clicked.clear()
            tap(KeyEvent.KEYCODE_BUTTON_A)
            frames(gap)
            tap(KeyEvent.KEYCODE_BUTTON_A)
            settle()
            assertEquals("the page opened", text("nav_input"), section())
            assertEquals("the second A, $gap ms after the first, pressed", emptyList<String>(), clicked)
            press(KeyEvent.KEYCODE_BUTTON_B)
        }
        open(1)
        frames(1000)
        clicked.clear()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("a later A presses once: $clicked", 1, clicked.size)
    }

    /** After a touch the first D-pad press only shows the focus, where a person can see it: it moves nothing. */
    @Test fun firstPressAfterATouchOnlyShows() = device {
        val start = focused()!!.label
        // On the page's title, which does nothing.
        val title = place(text("nav_home")).first
        touch(title.center)
        assertTrue("the touch left the window out of touch mode", inTouchMode)
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("the first Down after a touch moved the focus", start, focused()?.label)
        focusOnPage("first press after a touch")
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("the next Down does not move", focused()?.label != start)
    }

    // --- A on a control the page scrolled away from ---

    /** Without access the end of Touch is texts and disabled controls: Down scrolls on, the focus stays on the last Start above. */
    @Test fun aOnAControlOutOfViewOnlyBringsItBack() = device(root = false) {
        press(KeyEvent.KEYCODE_BUTTON_R1, 5)
        for (i in 1..20) if (focused()?.whole != false) press(KeyEvent.KEYCODE_DPAD_DOWN)
        val away = focused()!!
        assertTrue("no control is ever left out of view: $away", !away.whole)
        frames(1000)
        clicked.clear()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("A pressed a control nobody sees", emptyList<String>(), clicked)
        assertEquals("the focus moved", away.label, focused()?.label)
        focusOnPage("A on a control out of view")
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("the next A presses it", listOf(away.label), clicked)
    }

    /** On a stop that is only read, A neither presses nor scrolls, also when the page cuts it. */
    @Test fun aOnATextStopDoesNothing() = device {
        // Automation on, with its five last commands, is the longest run of text between two controls.
        val automation = (activity.application as com.brumeh.pockethinge.PocketHingeApp).automation
        automation.set(true)
        repeat(5) { automation.handle(android.os.Bundle().apply { repeat(12) { k -> putString("command_$k", "a long value") } }) }
        open(7)
        for (i in 1..40) if (focused()?.let { !it.rail && !it.clickable } != true) press(KeyEvent.KEYCODE_DPAD_DOWN)
        val stop = focused()!!
        assertTrue("no text stop on this page: ${page()}", !stop.rail && !stop.clickable)
        scrollPage(stop.full.top - pane()!!.top + 20)
        val was = focused()!!
        assertTrue("the text stop is not cut: $was", was.label == stop.label && !was.whole)
        frames(1000)
        clicked.clear()
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(emptyList<String>(), clicked)
        assertEquals("A scrolled the page", was.full, focused()?.full)
    }

    // --- the motion sensor card ---

    /** The sensor file as root reads it, turned as before firmware 20261226. */
    private val turnedSensor = mapOf(
        com.brumeh.pockethinge.input.GyroCommands.read(com.brumeh.pockethinge.input.GyroFix.FILE) to
            "b64:" + java.util.Base64.getEncoder().encodeToString(TURNED.toByteArray()) + "\nsystem:system 600 u:object_r:vendor_persist_sensors_file:s0 ${TURNED.length}",
    )

    @Test fun motionSensorCardOffersTheFixWithAConfirm() = device(answers = turnedSensor) {
        open(1)
        val fix = text("gyro_fix")
        // Its own texts and control only: the page walk reports the rest of the page.
        val w = walk(watch = listOf(text("gyro_desc"), text("gyro_fw")))
        assertTrue("the card's lines are never whole: ${w.textsSeen}", w.textsSeen.size == 2)
        assertEquals(emptyList<String>(), w.problems(listOf(fix)).filter { fix in it })
        goTo(fix)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals("focus in the open confirm", text("cancel"), focused()?.label)
        assertTrue("the warning is cut", whole(text("gyro_fix_ask")))
        press(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(fix, focused()?.label)
        assertTrue("B wrote to the sensor", FakeShell.commands.none { "base64 -d" in it })
    }

    @Test fun motionSensorNoticeOnHomeTakesTheFirstFocus() = device(prefs = mapOf("gyro" to mapOf("notice" to "NEW"))) {
        assertEquals(text("gyro_ok"), focused()?.label)
        assertTrue("the notice is cut", whole(text("gyro_fw_right_new")))
        // Past the click guard that the arrival armed.
        frames(1000)
        press(KeyEvent.KEYCODE_BUTTON_A)
        assertTrue("OK left the notice", !shows(text("gyro_fw_right_new")))
        focusOnPage("after OK")
        open(1)
        assertTrue("one OK clears it on Input too", !shows(text("gyro_fw_right_new")))
    }

    companion object {
        const val TURNED = """{"icm4x6xx_0_platform.orient":{"owner":"sns_icm4x6xx","x":{"type":"str","ver":"0","data":"-x"},"y":{"type":"str","ver":"0","data":"-y"},"z":{"type":"str","ver":"0","data":"+z"}}}"""

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} x{1}")
        fun windows(): List<Array<Any>> = matrix()
    }
}

/** One window by default (English, font 1.0); -Pscreens=all gives every language at font 1.0 and 1.3. */
fun matrix(): List<Array<Any>> =
    if (System.getProperty("screens") == "all") listOf("en", "pt-rBR", "es").flatMap { l -> listOf(1f, 1.3f).map { arrayOf<Any>(l, it) } }
    else listOf(arrayOf("en", 1f))
