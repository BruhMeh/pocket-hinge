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
@Config(sdk = [33], shadows = [FakeShell::class, NoResizeFrame::class], instrumentedPackages = ["com.brumeh.pockethinge.shell"])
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
            assertEquals("the section the rail says is open", listOf(names[i % names.size]), spots().filter { it.rail && it.selected == true }.map { it.label })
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

    // --- the recorder's touchscreen check ---

    /** One still round of [n] touches, kept on the device before the app starts; [screen] its verdict, [notChecked] why not. */
    private fun keepRound(n: Int, screen: List<Boolean>?, notChecked: com.brumeh.pockethinge.touch.TouchSignal.Unchecked? = null) {
        val touches = List(n) { i -> com.brumeh.pockethinge.touch.Contact(1_000L + i * 4_000, 120f + i * 90f, 200f + (i % 3) * 120f, 40, group = i + 1) }
        val power = com.brumeh.pockethinge.touch.GhostPower(false, 30f)
        val round = com.brumeh.pockethinge.touch.GhostRound(
            com.brumeh.pockethinge.touch.GhostKind.STILL, 60_000, 0, 722f, 541f, power, power, 1, 1, touches,
            screen = screen, notChecked = notChecked,
        )
        com.brumeh.pockethinge.touch.GhostStore.save(org.robolectric.RuntimeEnvironment.getApplication().filesDir, listOf(round))
    }

    private fun Handheld.panelLine(head: String, tail: String? = null) = if (tail == null) head else "$head $tail"

    @Test fun recorderSaysWhatTheTouchscreenSaw() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            open(5)
            val line = panelLine(activity.getString(com.brumeh.pockethinge.R.string.ghost_panel_mixed, 3, 5), activity.getString(com.brumeh.pockethinge.R.string.ghost_panel_mixed_tail, 2))
            val legend = "● " + text("ghost_legend_panel") + "   ○ " + text("ghost_legend_android")
            val w = walk(watch = listOf(line, text("ghost_panel_explain"), legend, "3/5"))
            assertEquals("never whole on screen", setOf(line, text("ghost_panel_explain"), legend, "3/5"), w.textsSeen)
        }
    }

    @Test fun recorderSaysTheTouchscreenWasNotChecked() {
        keepRound(4, null, com.brumeh.pockethinge.touch.TouchSignal.Unchecked.NO_ROOT)
        device {
            open(5)
            val line = panelLine(text("ghost_panel_noroot"), text("ghost_panel_noroot_tail"))
            val w = walk(watch = listOf(line))
            assertTrue("never whole on screen: $line", line in w.textsSeen)
            assertTrue("a not-checked round claims a verdict", !shows(text("ghost_legend_android")))
        }
    }

    /** Puts the card in a round's live state, as the bottom screen's window would report it, without the window itself. */
    private fun Handheld.live(g: com.brumeh.pockethinge.touch.GhostLive) {
        val vm = androidx.lifecycle.ViewModelProvider(activity)[com.brumeh.pockethinge.ui.HomeViewModel::class.java]
        @Suppress("UNCHECKED_CAST")
        val state = org.robolectric.util.ReflectionHelpers.getField<kotlinx.coroutines.flow.MutableStateFlow<com.brumeh.pockethinge.ui.HomeState>>(vm, "_state")
        state.value = state.value.copy(testing = com.brumeh.pockethinge.touch.TouchTest.GHOST, ghostLive = g)
        settle()
    }

    private val checking = com.brumeh.pockethinge.touch.GhostLive(com.brumeh.pockethinge.touch.GhostKind.STILL, 60_000, 3, check = true)

    /** The check page: Stop focused, its text whole, its two controls reached whole, the focus never leaving them. */
    private fun Handheld.checkPage() {
        open(5)
        live(checking)
        until("the check page") { shows(text("ghost_check_body")) }
        settle()
        assertEquals("focus on the check page", text("test_stop"), focused()?.label)
        val mine = listOf(text("test_stop"), text("ghost_check_skip"))
        val w = walk(watch = listOf(text("ghost_check_body")))
        assertTrue("the check's text is never whole", text("ghost_check_body") in w.textsSeen)
        assertEquals(emptyList<String>(), w.problems(mine).filter { p -> mine.any { it in p } })
        assertTrue("the focus left the check: ${w.stops}", w.stops.all { it in mine })
        repeat(3) { if (focused()?.label != text("test_stop")) press(KeyEvent.KEYCODE_DPAD_LEFT) }
        assertEquals("Left doesn't go back to Stop", text("test_stop"), focused()?.label)
    }

    /** Started by a finger, with the card low on the page and the page's scroll held: each part of the round shows its buttons whole. */
    @Test fun aRoundStartedByTouchShowsItsButtons() = device {
        open(5)
        val title = text("ghost_title")
        for (i in 1..40) if (!runCatching { whole(title) }.getOrDefault(false)) scrollPage(60f)
        assertTrue("the card's title never came into view", whole(title))
        touch(place(title).first.center)
        assertTrue("not in touch mode", inTouchMode)
        fun cut(vararg names: String) = names.map(::text).filter { b -> page().none { it.label == b && it.whole } }
        live(checking)
        assertEquals("cut on the check page", emptyList<String>(), cut("test_stop", "ghost_check_skip"))
        live(checking.copy(check = false))
        assertEquals("cut in the countdown", emptyList<String>(), cut("test_stop"))
        live(checking.copy(check = false, countdown = null))
        assertEquals("cut in the recording", emptyList<String>(), cut("test_stop"))
    }

    @Test fun afterStartWithoutTheCheckStopKeepsTheFocus() = device {
        checkPage()
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(text("ghost_check_skip"), focused()?.label)
        // What the window reports once the check is skipped: the countdown.
        live(checking.copy(check = false))
        until("the countdown") { !shows(text("ghost_check_body")) }
        settle()
        assertEquals("Stop lost the focus after Start without the check", text("test_stop"), focused()?.label)
    }

    @Test fun afterTheCheckTapStopKeepsTheFocus() = device {
        checkPage()
        // What the window reports after the tap when the touchscreen's signal didn't come: the countdown and the warning.
        live(checking.copy(check = false, checkFailed = true))
        until("the countdown") { !shows(text("ghost_check_body")) }
        settle()
        assertEquals("Stop lost the focus after the check tap", text("test_stop"), focused()?.label)
        assertTrue("no warning for the failed check", shows(text("ghost_check_failed")))
    }

    @Test fun mostlyOnlyAndroidOffersTheServicesRound() {
        keepRound(8, List(8) { false })
        device {
            open(5)
            val next = text("ghost_btn_services_off")
            // The round's own button, whole on screen; it may wait behind the services' settings while one is on.
            val w = walk(watch = listOf(next))
            assertTrue("no button for the services round: ${w.seen().map { it.label }}", w.seen().any { it.label == next })
            assertTrue("its label is never whole", next in w.textsSeen)
        }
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

    // --- Send report ---

    /** Opens the report's preview from the card and waits for its text. */
    private fun Handheld.openReport() {
        open(5)
        goTo(text("ghost_send"))
        frames(1000)
        press(KeyEvent.KEYCODE_BUTTON_A)
        until("the report is made") { page().any { it.label == text("ghost_rep_share") && it.enabled } }
        settle()
    }

    /** Opened by a finger from the foot of the page: the preview comes into view by itself. */
    @Test fun thePreviewOpenedByTouchIsInView() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            open(5)
            val send = text("ghost_send")
            for (i in 1..60) if (!runCatching { whole(send) }.getOrDefault(false)) scrollPage(60f)
            touch(place(send).first.center)
            until("the report is made") { page().any { it.label == text("ghost_rep_share") && it.enabled } }
            settle()
            assertTrue("not in touch mode", inTouchMode)
            assertTrue("the title is out of view", whole(text("ghost_rep_title")))
            assertTrue("Read is out of view", page().any { it.label == text("ghost_rep_read") && it.whole })
            // The whole report takes the page's place: back from it, the page starts at its top again.
            touch(place(text("ghost_rep_read")).first.center)
            until("the whole report") { shows(text("ghost_rep_whole_title")) }
            settle()
            // Nothing has the focus after a touch: R1 pages at once all the same.
            val sub = activity.getString(com.brumeh.pockethinge.R.string.ghost_rep_whole_sub, 0, 0, 0).substringBefore("0")
            fun lines() = texts().first { it.startsWith(sub) }
            val at = lines()
            press(KeyEvent.KEYCODE_BUTTON_R1)
            frames(1000)
            assertTrue("R1 after a touch left $at", inTouchMode && lines() != at)
            // The first D-pad press only gives the page the focus: the place read stays.
            val read = lines()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            frames(1000)
            assertEquals("the first Down after a touch moved the text", read, lines())
            assertTrue("the focus went to Refresh", focused()?.label != text("refresh"))
            press(KeyEvent.KEYCODE_DPAD_UP)
            frames(1000)
            assertTrue("the next press left $read", lines() != read)
            // A leaves touch mode another way than the D-pad does.
            val again = lines()
            touch(place(text("ghost_rep_whole_title")).first.center)
            press(KeyEvent.KEYCODE_BUTTON_A)
            frames(1000)
            assertEquals("A after a touch moved the text", again, lines())
            assertTrue("A put the focus on Refresh", focused()?.label != text("refresh"))
            assertTrue("A left touch mode on", !inTouchMode)
            press(KeyEvent.KEYCODE_DPAD_UP)
            frames(1000)
            assertTrue("after A, the next press left $again", lines() != again)
            press(KeyEvent.KEYCODE_BUTTON_B)
            assertTrue("back, the title is out of view", whole(text("ghost_rep_title")))
            assertTrue("back, Read is out of view", page().any { it.label == text("ghost_rep_read") && it.whole })
        }
    }

    private val Handheld.vm get() = androidx.lifecycle.ViewModelProvider(activity)[com.brumeh.pockethinge.ui.HomeViewModel::class.java]

    /** The root reads take a moment on the DS: Read takes the focus while the text is made, and A waits for it. */
    @Test fun readTakesTheFocusBeforeTheTextIsThere() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            vm.reportMaker = { _, _ -> gate.await(); "Pocket Hinge ghost touch report\nslow" }
            open(5)
            goTo(text("ghost_send"))
            frames(1000)
            press(KeyEvent.KEYCODE_BUTTON_A)
            settle()
            assertEquals("focus on open, before the text", text("ghost_rep_read"), focused()?.label)
            press(KeyEvent.KEYCODE_BUTTON_A)
            assertTrue("A opened the whole report without a text", shows(text("ghost_rep_title")) && !shows(text("ghost_rep_whole_title")))
            gate.complete(Unit)
            until("the text") { vm.state.value.reportText != null }
            settle()
            press(KeyEvent.KEYCODE_BUTTON_A)
            until("the whole report") { shows(text("ghost_rep_whole_title")) }
        }
    }

    /** Turning the names switch off drops the text with the names at once: nothing can send it while the new one is made. */
    @Test fun theNamesSwitchDropsTheOldTextAtOnce() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
            vm.reportMaker = { _, names -> if (slow && !names) gate.await(); if (names) "with Example Mapper" else "without names" }
            openReport()
            repeat(6) { if (focused()?.label?.contains(text("ghost_rep_names")) != true) press(KeyEvent.KEYCODE_DPAD_DOWN) }
            assertTrue("the names switch not reached: ${focused()?.label}", focused()?.label?.contains(text("ghost_rep_names")) == true)
            press(KeyEvent.KEYCODE_BUTTON_A)
            until("the text with names") { vm.state.value.reportText == "with Example Mapper" }
            slow = true
            press(KeyEvent.KEYCODE_BUTTON_A)
            settle()
            assertEquals("the old text stayed after the switch went off", null, vm.state.value.reportText)
            assertTrue("Share is pressable without a text", page().none { it.label == text("ghost_rep_share") && it.enabled })
            gate.complete(Unit)
            until("the new text") { vm.state.value.reportText == "without names" }
        }
    }

    private var slow = false

    @Test fun reportPreviewStartsOnReadAndBCloses() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            openReport()
            assertEquals("focus on open", text("ghost_rep_read"), focused()?.label)
            focusOnPage("preview open")
            assertEquals(activity.getString(com.brumeh.pockethinge.R.string.hint_bar_page, text("ghost_rep_close")), hint())
            assertTrue("the first lines are not shown", shows("Pocket Hinge ghost touch report"))
            press(KeyEvent.KEYCODE_BUTTON_B)
            assertTrue("B left the preview open", !shows(text("ghost_rep_title")))
            focusOnPage("preview closed")
        }
    }

    /** Down the preview: each of its controls reached, whole and above the hint bar, the focus never leaving it. */
    @Test fun thePreviewsControlsAreReachedWhole() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            openReport()
            val mine = listOf("ghost_rep_read", "ghost_rep_names", "ghost_rep_share", "ghost_rep_close").map(::text)
            val w = walk()
            val problems = w.problems(emptyList()).filter { p -> mine.any { it in p } || p.startsWith("focus lost") || p.startsWith("text cut") && "Configura" !in p }
            assertEquals(emptyList<String>(), problems)
            assertTrue("the focus left the preview: ${w.stops}", w.stops.all { stop -> mine.any { it in stop } || stop.contains(text("ghost_rep_github")) })
        }
    }

    @Test fun theWholeReportPagesAndGoesBack() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            openReport()
            frames(1000)
            press(KeyEvent.KEYCODE_BUTTON_A)
            until("the whole report") { shows(text("ghost_rep_whole_title")) }
            settle()
            assertEquals(text("ghost_rep_whole_hint"), hint())
            assertTrue(shows("Pocket Hinge ghost touch report"))
            // L1 and R1 page the text: the section stays.
            press(KeyEvent.KEYCODE_BUTTON_R1)
            assertTrue("R1 left the page", shows(text("ghost_rep_whole_title")))
            press(KeyEvent.KEYCODE_BUTTON_B)
            assertTrue("B didn't go back to the preview", shows(text("ghost_rep_title")) && !shows(text("ghost_rep_whole_title")))
            assertEquals("focus back on Read the whole report", text("ghost_rep_read"), focused()?.label)
        }
    }

    @Test fun theWholeReportSaysWhichLinesShow() {
        keepRound(5, listOf(true, true, true, false, false))
        device {
            // Longer than the page, with lines too wide for it: each of those takes more than one on screen.
            vm.reportMaker = { _, _ -> List(80) { "a long line of the report ".repeat(12) }.joinToString("\n") }
            openReport()
            frames(1000)
            press(KeyEvent.KEYCODE_BUTTON_A)
            until("the whole report") { shows(text("ghost_rep_whole_title")) }
            settle()
            val sub = activity.getString(com.brumeh.pockethinge.R.string.ghost_rep_whole_sub, 0, 0, 0).substringBefore("0")
            fun lines(): List<Int> {
                val shown = texts().firstOrNull { it.startsWith(sub) } ?: error("which lines show isn't on screen: ${texts().map { it.take(60) }}")
                return Regex("(\\d+)-(\\d+)\\D+(\\d+)").find(shown)!!.destructured.toList().map(String::toInt)
            }
            val (first, last, all) = lines()
            assertEquals("opens at the first line", 1, first)
            assertTrue("$first-$last of $all", last in 2 until all && all > 80)
            press(KeyEvent.KEYCODE_BUTTON_R1)
            settle()
            frames(1000)
            val (first2, last2) = lines()
            assertTrue("R1 went from $first-$last to $first2-$last2", first2 in 10..last + 1 && last2 in last + 1..all)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            frames(1000)
            assertEquals("Down moves one line", first2 + 1, lines()[0])
            press(KeyEvent.KEYCODE_BUTTON_L1)
            frames(1000)
            assertTrue("L1 went to ${lines()}", lines()[0] in 1..2)
        }
    }

    @Test fun noSendReportWithoutATouch() {
        keepRound(0, emptyList())
        device {
            open(5)
            val w = walk()
            assertTrue("Send report… without a touch", w.seen().none { it.label == text("ghost_send") })
        }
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
