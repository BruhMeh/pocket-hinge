package com.brumeh.pockethinge.screens

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bottom panel by touch, in the app's languages and font scales: tiles, sheets and their confirm. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [33], shadows = [FakeShell::class], instrumentedPackages = ["com.brumeh.pockethinge.shell"])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomPanelTest(private val lang: String, private val scale: Float) {
    @get:Rule val rule = createEmptyComposeRule()
    @get:Rule val name = org.junit.rules.TestName()

    private fun panel(root: Boolean = true, test: BottomPanel.() -> Unit) = BottomPanel(rule, lang, scale, root).use {
        try {
            it.test()
        } catch (e: Throwable) {
            val file = java.io.File("build/screens/panel-${name.methodName.replace(Regex("[^A-Za-z0-9.]+"), "-")}.png")
            it.picture(file)
            throw AssertionError("${e.message}\nPicture: ${file.absolutePath}\nSteps:\n${it.path.joinToString("\n")}", e)
        }
    }

    /** The first touch only wakes the panel; its controls come with it. */
    private fun BottomPanel.wake() {
        assertTrue("controls before a touch: ${page()}", page().none { it.clickable && it.enabled })
        touch(Offset(size.width / 2, size.height / 2))
        assertTrue("no controls after a touch", page().any { it.clickable })
    }

    /** Every control whole and at least [MIN_DP] each way; every text whole. */
    private fun BottomPanel.nothingCut() {
        val small = page().filter { it.clickable && (it.full.width < MIN_DP * density - 1 || it.full.height < MIN_DP * density - 1) }
        assertEquals("touch targets under $MIN_DP dp", emptyList<Spot>(), small)
        assertEquals("cut", emptyList<Spot>(), page().filter { !it.whole })
        val cutTexts = texts().filter { !whole(it) }
        assertEquals("texts cut", emptyList<String>(), cutTexts)
    }

    @Test fun tilesAfterTheFirstTouch() = panel {
        wake()
        val tiles = listOf("tile_screenshot", "tile_swap", "tile_controller", "tile_screens", "tile_touchpad", "tile_more").map(::text)
        for (t in tiles) assertTrue("no tile $t: ${page()}", page().any { it.label.startsWith(t) })
        val tabs = listOf("tab_panel", "tab_guide", "tab_perf", "tab_hide").map(::text)
        for (t in tabs) assertTrue("no tab $t: ${page()}", page().any { it.label == t })
        assertEquals("selected tab", listOf(text("tab_panel")), page().filter { it.selected == true }.map { it.label })
        nothingCut()
    }

    /** The Controller tile's word and each of its states, side by side or one under the other, never cut. */
    @Test fun controllerTileShowsEveryState() = panel {
        wake()
        val settings = org.robolectric.RuntimeEnvironment.getApplication().contentResolver
        val lock = (org.robolectric.RuntimeEnvironment.getApplication() as com.brumeh.pockethinge.PocketHingeApp).controller
        for ((value, state) in listOf("0" to "ctl_top", "2" to "ctl_bottom", "none" to "tile_follow")) {
            android.provider.Settings.Global.putString(settings, "locked_focus_display_id", value)
            FakeShell.answers["locked_focus_display_id"] = value
            lock.refresh()
            until("the tile says ${text(state)}") { page().any { it.label == "${text("tile_controller")} ${text(state)}" } }
            nothingCut()
        }
    }

    @Test fun screensSheetOpensAndCloses() = panel {
        wake()
        tap(text("tile_screens"))
        assertTrue("no sheet: ${page()}", shows(text("scr_top")) && shows(text("scr_bottom")))
        nothingCut()
        tap(text("panel_done"))
        assertTrue("the sheet stays", !shows(text("scr_top")))
        assertTrue("the tiles are not back", page().any { it.label == text("tile_screens") })
    }

    @Test fun screenOffConfirmCancels() = panel {
        wake()
        tap(text("tile_screens"))
        tap(text("tile_bottom_off"))
        assertTrue("no question", shows(text("scr_off_ask_bottom")))
        assertTrue("no Cancel", page().any { it.label == text("cancel") })
        assertTrue("no action", page().any { it.label == text("scr_off_do") })
        nothingCut()
        val before = FakeShell.commands.size
        tap(text("cancel"))
        assertTrue("Cancel left the question", !shows(text("scr_off_ask_bottom")))
        assertTrue("Cancel turned something off: ${FakeShell.commands.drop(before)}", FakeShell.commands.drop(before).none { "put" in it && Device.SCREEN_MODE in it })
    }

    @Test fun moreSheet() = panel {
        wake()
        tap(text("tile_more"))
        for (t in listOf("tile_keyboard", "tile_nuts", "tile_bolts").map(::text)) assertTrue("no $t: ${page()}", page().any { it.label == t })
        nothingCut()
        tap(text("panel_done"))
        assertTrue("the tiles are not back", page().any { it.label == text("tile_more") })
    }

    @Test fun performanceTab() = panel {
        wake()
        tap(text("tab_perf"))
        assertEquals("selected tab", listOf(text("tab_perf")), page().filter { it.selected == true && it.label in listOf("tab_panel", "tab_guide", "tab_perf").map(::text) }.map { it.label })
        nothingCut()
    }

    @Test fun guideTab() = panel {
        wake()
        tap(text("tab_guide"))
        assertEquals("selected tab", listOf(text("tab_guide")), page().filter { it.selected == true && it.label in listOf("tab_panel", "tab_guide", "tab_perf").map(::text) }.map { it.label })
        nothingCut()
    }

    companion object {
        /** The smallest a finger target may be. */
        const val MIN_DP = 48

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} x{1}")
        fun windows(): List<Array<Any>> = matrix()
    }
}
