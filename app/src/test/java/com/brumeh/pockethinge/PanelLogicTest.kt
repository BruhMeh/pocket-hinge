package com.brumeh.pockethinge

import com.brumeh.pockethinge.nuts.NutsLive
import com.brumeh.pockethinge.nuts.NutsProfile
import com.brumeh.pockethinge.panel.PanelLogic
import com.brumeh.pockethinge.panel.PanelLogic.Word
import com.brumeh.pockethinge.panel.PanelTab
import com.brumeh.pockethinge.panel.Screensnap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLogicTest {
    private val self = "com.brumeh.pockethinge"

    private val tasks = """
        Display #0 (activities from top to bottom):
          * Task{dd145c9 #422 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
          * Task{72bc5c2 #1 type=home U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
        Display #2 (activities from top to bottom):
          * Task{f29cc01 #328 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            * Task{f37259f #329 type=home A=1000:com.ayaneo.home U=0 rootTaskId=328 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
    """.trimIndent()

    private fun windows(vararg w: Pair<String, Int>) = w.joinToString("\n") { (name, d) ->
        "  Window #1 Window{abc u0 $name}:\n    mDisplayId=$d rootTaskId=1\n    isVisible=true"
    }

    @Test
    fun gameOnTopLauncherBelowShowsThePanel() {
        val s = PanelLogic.snap(tasks, windows("com.ayaneo.home" to 2, "EdgeBackGestureHandler2" to 2, "$self.debug" to 2, "com.retroarch.aarch64/x.Y" to 0), "$self.debug")
        assertEquals(Screensnap("com.retroarch.aarch64", bottomTaken = false), s)
        assertTrue(PanelLogic.shows(true, true, s, null, screenOff = false, keysShowing = false))
    }

    @Test
    fun theBottomIsThePanelsExceptForAnAppThatKeepsItOrTheLauncherOnTop() {
        val dual = com.brumeh.pockethinge.apps.ProfileRules::dualScreen
        // An emulator's second window on the bottom without a task of its own (dual-screen games): kept.
        assertTrue(PanelLogic.snap(tasks, windows("me.magnum.melondualds" to 2), self, dual).bottomTaken)
        // Any other app on the bottom: the panel shows over it, and it is noted as there.
        val bottomTask = tasks.replace("type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}\n    * Task{f37259f", "type=standard A=10153:com.github.stenzek.duckstation U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}\n    * Task{f37259f")
        assertEquals(Screensnap("com.retroarch.aarch64", bottomTaken = false, bottomApp = true), PanelLogic.snap(bottomTask, "", self, dual))
        // The user lets it keep the bottom.
        assertTrue(PanelLogic.snap(bottomTask, "", self, keeps = { it == "com.github.stenzek.duckstation" }).bottomTaken)
        val home = PanelLogic.snap(tasks.replace("type=standard A=10159:com.retroarch.aarch64", "type=home A=1000:com.ayaneo.home.launcher"), "", self)
        assertNull(home.topApp)
        assertFalse(PanelLogic.shows(true, true, home, null, false, false))
    }

    @Test
    fun theTopAppIsTheTopActivitysPackageNotTheTaskAffinity() {
        val dump = """
            Display #0 (activities from top to bottom):
              * Task{7b74c11 #709 type=standard A=1000:com.android.settings.root U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{68e8377 u0 com.android.settings/.homepage.SettingsHomepageActivity} t709}
              * Task{3bfaefc #708 type=standard A=10224:com.brumeh.pockethinge.debug U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
                * Hist  #0: ActivityRecord{3673da u0 com.brumeh.pockethinge.debug/com.brumeh.pockethinge.MainActivity} t708}
        """.trimIndent()
        assertEquals("com.android.settings", PanelLogic.snap(dump, "", self).topApp)
        // Without an activity line (an older dump) the affinity is still used, and a later task's activity never is.
        assertEquals("com.android.settings.root", PanelLogic.snap(dump.lines().filterIndexed { i, _ -> i != 2 }.joinToString("\n"), "", self).topApp)
    }

    @Test
    fun aFrontendOnEitherScreenIsCoveredUnlessItMayKeepTheBottom() {
        // As on the Pocket DS: a game started from RetroHRAI, whose second-screen task stays on the bottom.
        val dump = """
            Display #2 (activities from top to bottom):
              * Task{faafc0f #717 type=standard A=10180:com.retrohrai.launcher.secondary U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{c1c7ea5 u0 com.retrohrai.launcher/.SecondaryDisplayActivity} t717}
              * Task{93d6b99 #669 type=home U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
            Display #0 (activities from top to bottom):
              * Task{a3a9a0f #718 type=standard A=10168:org.mupen64plusae.v3.fzurita.pro U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{1 u0 org.mupen64plusae.v3.fzurita.pro/paulscode.android.mupen64plusae.game.GameActivity} t718}
        """.trimIndent()
        val win = windows("com.retrohrai.launcher/com.retrohrai.launcher.SecondaryDisplayActivity" to 2)
        assertEquals(Screensnap("org.mupen64plusae.v3.fzurita.pro", bottomTaken = false, bottomApp = true), PanelLogic.snap(dump, win, self))
        // RetroHRAI itself on top, browsing: the panel shows over its bottom view too.
        val browsing = dump.replace("A=10168:org.mupen64plusae.v3.fzurita.pro", "A=10180:com.retrohrai.launcher")
            .replace("org.mupen64plusae.v3.fzurita.pro/paulscode.android.mupen64plusae.game.GameActivity", "com.retrohrai.launcher/.MainActivity")
        assertFalse(PanelLogic.snap(browsing, win, self).bottomTaken)
        // Let keep the bottom: left alone with a game on top, and while it is on top even with its view sent behind.
        val keeps = { p: String -> p == "com.retrohrai.launcher" }
        assertTrue(PanelLogic.snap(dump, win, self, keeps).bottomTaken)
        val hidden = browsing.replace("com.retrohrai.launcher.secondary U=0 visible=true", "com.retrohrai.launcher.secondary U=0 visible=false")
        assertTrue(PanelLogic.snap(hidden, "", self, keeps).bottomTaken)
        // A frontend (it declares HOME or SECONDARY_HOME) keeps the bottom while browsing, its view shown or not, and
        // gives it to the panel once the game it started is on top.
        val frontend = { p: String -> p == "com.retrohrai.launcher" }
        assertTrue(PanelLogic.snap(browsing, win, self, keeps, frontend).bottomTaken)
        assertTrue(PanelLogic.snap(hidden, "", self, keeps, frontend).bottomTaken)
        assertEquals(Screensnap("org.mupen64plusae.v3.fzurita.pro", bottomTaken = false, bottomApp = true), PanelLogic.snap(dump, win, self, keeps, frontend))
        // Its page behind the panel while the pad is on the game: still covered.
        assertFalse(PanelLogic.snap(dump, "$win\n  mTopFocusedDisplayId=0", self, keeps, frontend).bottomTaken)
        // The game gone to home with an app's view on the bottom: the panel leaves without calling AYANEO's page over it.
        val home = dump.replace("type=standard A=10168:org.mupen64plusae.v3.fzurita.pro", "type=home A=1000:com.ayaneo.home.launcher")
        val gone = PanelLogic.snap(home, win, self)
        assertNull(gone.topApp)
        assertFalse(PanelLogic.freesBottom(gone, keysShowing = false))
    }

    @Test
    fun onlyAnExplicitOffOfTheOldOptInCarriesOver() {
        val (set, remove) = com.brumeh.pockethinge.apps.GameRules.migrate(
            mapOf("panel_over.a" to false, "panel_over.b" to true, "rule.a" to "TOP"), "panel_over.", "keeps_bottom.",
        )
        assertEquals(mapOf("keeps_bottom.a" to true), set)
        assertEquals(setOf("panel_over.a", "panel_over.b"), remove.toSet())
    }

    /** A game in picture-in-picture over another app: the full-screen app is the game; over the home screen alone it stays the game. */
    @Test
    fun aFullScreenAppOnTopWinsOverAPictureInPictureOne() {
        fun top(vararg tasks: String) = PanelLogic.snap(
            "Display #0 (activities from top to bottom):\n" + tasks.joinToString("\n") +
                "\nDisplay #2 (activities from top to bottom):\n  * Task{f29cc01 #328 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}",
            "", self,
        ).game
        val pip = "  * Task{aa1 #430 type=standard A=10160:org.ppsspp.ppsspp U=0 visible=true visibleRequested=true mode=pinned translucent=false sz=1}"
        val full = "  * Task{dd145c9 #422 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}"
        val home = "  * Task{72bc5c2 #1 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=true sz=1}"
        assertEquals("com.retroarch.aarch64", top(pip, full, home))
        assertEquals("org.ppsspp.ppsspp", top(pip, home))
        // Its activity names it, as for a full-screen task.
        assertEquals(
            "org.ppsspp.ppsspp",
            top(pip.replace("A=10160:org.ppsspp.ppsspp", "A=10160:org.ppsspp.root"), "      * Hist  #0: ActivityRecord{1 u0 org.ppsspp.ppsspp/.PpssppActivity t430}", home),
        )
        assertEquals("com.retroarch.aarch64", top(full, home))
        assertEquals("org.ppsspp.ppsspp", top(pip))
    }

    /**
     * A frontend that takes the pad on the bottom over a game (Jump's switcher, as in its dump: Jump's LibraryActivity on
     * display 2 with the top focused display 2): the panel leaves, and comes back once the focus is on the top again.
     */
    @Test
    fun aFrontendWithThePadOnTheBottomTakesItFromThePanel() {
        val tasks = """
            Display #0 (activities from top to bottom):
              * Task{1 #2043 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            Display #2 (activities from top to bottom):
              * Task{2 #2041 type=standard A=10227:com.ryanretro.jump U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{3 u0 com.ryanretro.jump/.LibraryActivity t2041}
              * Task{4 #6 type=home U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
        """.trimIndent()
        val jumpWindow = windows("com.ryanretro.jump/com.ryanretro.jump.LibraryActivity" to 2)
        val jump = { p: String -> p == "com.ryanretro.jump" }
        fun snap(focus: Int, padOnBottom: Boolean = false) =
            PanelLogic.snap(tasks, "$jumpWindow\n  mTopFocusedDisplayId=$focus", self, frontend = jump, padOnBottom = padOnBottom)
        val taken = snap(focus = 2)
        assertEquals("com.retroarch.aarch64", taken.game)
        assertTrue("the panel stays over the switcher that has the pad", taken.bottomTaken)
        // Taken, not free: AYANEO's page is never called for it.
        assertFalse(PanelLogic.freesBottom(taken, keysShowing = false))
        assertFalse(PanelLogic.owesBottom(taken, keysShowing = false, awake = true))
        // The focus back on the top: the panel comes back.
        assertFalse(snap(focus = 0).bottomTaken)
        // The pad locked to the bottom keeps the focus there with no switcher: the panel stays.
        assertFalse(snap(focus = 2, padOnBottom = true).bottomTaken)
        // Not a frontend: an app on the bottom with the focus stays covered, as before.
        assertFalse(PanelLogic.snap(tasks, "$jumpWindow\n  mTopFocusedDisplayId=2", self).bottomTaken)
        // The command reads the focused display.
        assertTrue(PanelLogic.SNAP_COMMAND.contains("mTopFocusedDisplayId="))
    }

    @Test
    fun aGameOnTheBottomWithTheHomeScreenOnTopGetsThePanelOnTop() {
        val dump = """
            Display #0 (activities from top to bottom):
              * Task{1 #1 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Task{2 #2 type=home A=1000:com.ayaneo.home.launcher U=0 rootTaskId=1 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
            Display #2 (activities from top to bottom):
              * Task{3 #3 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{3 u0 com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture} t3}
        """.trimIndent()
        val s = PanelLogic.snap(dump, "", self)
        assertEquals("com.retroarch.aarch64", s.bottomGame)
        assertEquals("com.retroarch.aarch64", s.game)
        assertEquals(PanelLogic.TOP, s.panelDisplay)
        assertTrue(PanelLogic.shows(true, true, s, null, false, false))
        assertFalse(PanelLogic.freesBottom(s, false))
        // Mirrored: a dual-screen emulator or a frontend browsing on the bottom keeps the top; an app set to open on the
        // bottom (it keeps the bottom under a game on top) is itself the game here and gets the panel.
        val ra = { p: String -> p == "com.retroarch.aarch64" }
        assertTrue(PanelLogic.snap(dump, "", self, keeps = ra, keepsAsGame = ra).bottomTaken)
        assertTrue(PanelLogic.snap(dump, "", self, keeps = ra, frontend = ra, keepsAsGame = ra).bottomTaken)
        assertFalse(PanelLogic.snap(dump, "", self, keeps = ra, keepsAsGame = { false }).bottomTaken)
        // Its window on the top screen (a dual-screen emulator's second screen) keeps the top too.
        val dual = { p: String -> p == "me.magnum.melondualds" }
        val melon = dump.replace("com.retroarch.aarch64", "me.magnum.melondualds")
        assertTrue(PanelLogic.snap(melon, windows("me.magnum.melondualds/x.Y" to 0), self, dual, keepsAsGame = dual).bottomTaken)
        // Hinge's own pages on top: no panel on either screen.
        val hinge = dump.replace("type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}\n    * Task{2 #2 type=home A=1000:com.ayaneo.home.launcher",
            "type=standard A=10224:$self U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}\n    * Task{2 #2 type=home A=1000:com.ayaneo.home.launcher")
        assertNull(PanelLogic.snap(hinge, "", self).game)
    }

    @Test
    fun hingeOnTopIsNoGameAndPassingSystemStepsNeverNameATask() {
        val dump = """
            Display #0 (activities from top to bottom):
              * Task{1 #1 type=standard A=10224:$self U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Hist  #0: ActivityRecord{1 u0 $self/.MainActivity} t1}
        """.trimIndent()
        assertNull(PanelLogic.snap(dump, "", self).topApp)
        assertTrue(PanelLogic.snap(dump, "", self).selfOnTop)
        val installer = """
            Display #0 (activities from top to bottom):
              * Task{4c2e072 #724 type=standard A=10043:com.android.documentsui U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=2}
                * Hist  #1: ActivityRecord{4dd9c3c u0 com.google.android.packageinstaller/com.android.packageinstaller.DeleteStagedFileOnResult} t724}
                * Hist  #0: ActivityRecord{ef2b940 u0 com.android.documentsui/.files.FilesActivity} t724}
        """.trimIndent()
        assertEquals("com.android.documentsui", PanelLogic.snap(installer, "", self).topApp)
        assertFalse(PanelLogic.snap(installer, "", self).selfOnTop)
    }

    @Test
    fun hideLastsForThatAppAndEveryOtherRuleHolds() {
        val s = Screensnap("com.retroarch.aarch64", false)
        assertFalse(PanelLogic.shows(true, true, s, "com.retroarch.aarch64", false, false))
        assertTrue(PanelLogic.shows(true, true, s, "org.ppsspp.ppsspp", false, false))
        assertFalse(PanelLogic.shows(false, true, s, null, false, false))
        assertFalse(PanelLogic.shows(true, false, s, null, false, false))
        assertFalse(PanelLogic.shows(true, true, s, null, screenOff = true, keysShowing = false))
        assertFalse(PanelLogic.shows(true, true, s, null, screenOff = false, keysShowing = true))
    }

    private fun live(action: String? = "holding", auto: Boolean = true, limit: String? = null) =
        NutsLive(1, true, 100, null, null, auto, 60, "balanced", action, limit, 60.0, 9.0, 61.0)

    @Test
    fun wordFollowsNutsAndLimitWins() {
        assertEquals(Word.HOLDING, PanelLogic.word(live()))
        assertEquals(Word.CUT, PanelLogic.word(live("cut")))
        assertEquals(Word.WAITING, PanelLogic.word(live(null)))
        assertEquals(Word.OFF, PanelLogic.word(live("cut", auto = false)))
        assertEquals(Word.LIMIT_SYSTEM, PanelLogic.word(live("cut", limit = "system")))
        assertEquals(Word.LIMIT_REACH, PanelLogic.word(live(limit = "reach")))
    }

    @Test
    fun cutStaysFourSecondsHoldAndWaitSwapAtOnce() {
        assertEquals(Word.CUT to 0L, PanelLogic.dwell(Word.CUT, 0, Word.HOLDING, 2_000))
        assertEquals(Word.HOLDING to 4_000L, PanelLogic.dwell(Word.CUT, 0, Word.HOLDING, 4_000))
        assertEquals(Word.WAITING to 2_000L, PanelLogic.dwell(Word.HOLDING, 0, Word.WAITING, 2_000))
        assertEquals(Word.HOLDING to 0L, PanelLogic.dwell(Word.HOLDING, 0, Word.HOLDING, 9_000))
    }

    @Test
    fun alertNeedsFiveSecondsEachWay() {
        var (on, since) = false to 0L
        PanelLogic.alert(on, true, since, 1_000).let { on = it.first; since = it.second }
        assertFalse(on)
        PanelLogic.alert(on, true, since, 5_000).let { on = it.first; since = it.second }
        assertTrue(on)
        PanelLogic.alert(on, false, since, 7_000).let { on = it.first; since = it.second }
        assertTrue(on)
        assertFalse(PanelLogic.alert(on, false, since, 12_000).first)
    }

    @Test
    fun timeLeftReads() {
        assertEquals("1 h 05", PanelLogic.timeLeft(65))
        assertEquals("42 min", PanelLogic.timeLeft(42))
        assertNull(PanelLogic.timeLeft(null))
    }

    @Test
    fun nestedRepeatOfTheTasksAndAHomeOnTopAreReadRight() {
        // As the DS prints it: the tasks again, nested under the last display, after the real listing.
        val dump = """
            Display #0 (activities from top to bottom):
              * Task{4ab6355 #459 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
              * Task{72bc5c2 #1 type=home U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=1}
            Display #2 (activities from top to bottom):
              * Task{6de8ce0 #443 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                * Task{711bde6 #444 type=home A=1000:com.ayaneo.home U=0 rootTaskId=443 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                  * Task{4ab6355 #459 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
        """.trimIndent()
        assertEquals(Screensnap("com.retroarch.aarch64", bottomTaken = false), PanelLogic.snap(dump, "", self))
        val homeOnTop = dump.replaceFirst("  * Task{4ab6355 #459 type=standard A=10159:com.retroarch.aarch64 U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}\n", "")
            .replaceFirst("type=home U=0 visible=false", "type=home U=0 visible=true")
        assertNull(PanelLogic.snap(homeOnTop, "", self).topApp)
    }

    @Test
    fun dimHalvesButNeverBelowEight() {
        assertEquals(23, PanelLogic.dimLevel(46))
        assertEquals(8, PanelLogic.dimLevel(12))
        assertNull(PanelLogic.dimLevel(8))
        assertEquals("echo 23 > /sys/class/backlight/panel1-backlight/brightness", PanelLogic.backlight(23))
    }

    @Test
    fun ownFpsFromTheFlipCount() {
        assertEquals(0x1234L, PanelLogic.flips("Result: Parcel(00001234   '4...')"))
        assertNull(PanelLogic.flips("service: not found"))
        assertEquals(60, PanelLogic.fps(120, 2_000))
        assertNull(PanelLogic.fps(-5, 2_000))
        assertNull(PanelLogic.fps(10, 100))
    }

    private fun fpsLive(game: String?, ts: Long?, fps: Double?) =
        NutsLive(1, true, 100, game, null, true, 60, "balanced", "holding", null, fps, 9.0, 61.0, ts = ts)

    /** The FPS shown after each read in [reads], starting not connected with Hinge's own [own] count; [top]: the panel's game, by default Nuts' own. */
    private fun fpsAfter(vararg reads: NutsLive?, own: String = "60", top: (NutsLive?) -> String? = { it?.game }): List<String> {
        var run: PanelLogic.FpsRun? = null
        return reads.map { live -> PanelLogic.fpsRun(run, live, top(live)).let { next -> PanelLogic.shownFps(run, next, own).also { run = next } } }
    }

    @Test
    fun fpsFromAToBNeverShowsAsNumberUnderBsName() {
        // B is on top; Nuts' first sample still names A, with A's number: the dash, then B's own number.
        val tops = listOf("com.a", "com.b", "com.b")
        var i = 0
        assertEquals(listOf("58", "–", "60"),
            fpsAfter(fpsLive("com.a", 1, 58.0), fpsLive("com.a", 2, 358.0), fpsLive("com.b", 3, 60.0), top = { tops[i++] }))
    }

    @Test
    fun fpsTopChangesThenTheSample() {
        // The panel saw B on top first: its run starts over (null) and shows the dash. Nuts' next sample still names A,
        // with A's number: still the dash under B's name. Then B's own sample: B's number.
        val afterSwitch = PanelLogic.fpsRun(null, fpsLive("com.a", 2, 59.0), "com.b")
        assertEquals(PanelLogic.NO_FPS, PanelLogic.shownFps(null, afterSwitch, PanelLogic.NO_FPS))
        val b = PanelLogic.fpsRun(afterSwitch, fpsLive("com.b", 3, 60.0), "com.b")
        assertEquals("60", PanelLogic.shownFps(afterSwitch, b, PanelLogic.NO_FPS))
        // Not connected: the state's own dash stays until Hinge's own count reads for B.
        assertEquals(PanelLogic.NO_FPS, PanelLogic.shownFps(null, null, PanelLogic.NO_FPS))
    }

    @Test
    fun fpsOfAPcGameInsideTheAppOnTopCounts() {
        val pc = "com.winlator/game.exe"
        assertEquals(listOf("45", "45"), fpsAfter(fpsLive(pc, 1, 45.0), fpsLive(pc, 2, null), top = { "com.winlator" }))
    }

    @Test
    fun fpsOfAPictureInPictureGameWithHomeOnTopCounts() {
        // No game on top (home), Nuts still measuring A in picture-in-picture: its number, no dash.
        assertEquals(listOf("59", "60"), fpsAfter(fpsLive("com.a", 1, 59.0), fpsLive("com.a", 2, 60.0), top = { null }))
    }

    @Test
    fun fpsKeepsTheNumberForOneEmptySampleThenDashes() {
        val g = "com.game"
        assertEquals(listOf("58", "58", "–"), fpsAfter(fpsLive(g, 1, 58.7), fpsLive(g, 2, null), fpsLive(g, 3, null)))
    }

    @Test
    fun fpsCountsSamplesByTsNotReads() {
        val g = "com.game"
        // The same ts read three times is one sample: the number stays.
        assertEquals(listOf("58", "58", "58", "58"), fpsAfter(fpsLive(g, 1, 58.0), fpsLive(g, 2, null), fpsLive(g, 2, null), fpsLive(g, 2, null)))
        // Without a ts each read counts.
        assertEquals(listOf("58", "58", "–"), fpsAfter(fpsLive(g, 1, 58.0), fpsLive(g, null, null), fpsLive(g, null, null)))
    }

    @Test
    fun fpsSampleWithANumberStartsTheCountOver() {
        val g = "com.game"
        assertEquals(listOf("58", "58", "30", "30", "–"),
            fpsAfter(fpsLive(g, 1, 58.0), fpsLive(g, 2, null), fpsLive(g, 3, 30.0), fpsLive(g, 4, null), fpsLive(g, 5, null)))
    }

    @Test
    fun fpsNewGameNeverShowsTheOldGamesNumber() {
        assertEquals(listOf("58", "–", "40"), fpsAfter(fpsLive("com.a", 1, 58.0), fpsLive("com.b", 2, null), fpsLive("com.b", 3, 40.0)))
        // First sample after connecting without a number: the dash, not Hinge's own count.
        assertEquals(listOf("–"), fpsAfter(fpsLive("com.a", 1, null), own = "60"))
    }

    @Test
    fun fpsDisconnectDropsNutsNumberUntilOwnCountReads() {
        val g = "com.game"
        // Disconnected: the dash right away, then Hinge's own count; connecting again starts a new run.
        assertEquals(listOf("58", "–", "60", "–"), fpsAfter(fpsLive(g, 1, 58.0), null, null, fpsLive(g, 2, null)))
        // Never connected: Hinge's own count stays.
        assertEquals(listOf("60", "60"), fpsAfter(null, null))
    }

    @Test
    fun nutsLiveReadsTs() {
        assertEquals(1_700L, NutsLive.from(mapOf("ts" to 1_700L)).ts)
        assertNull(NutsLive.from(emptyMap()).ts)
    }

    @Test fun guideKeyPickThenFoundThenApp() {
        val crash = com.brumeh.pockethinge.companion.EmuGame("rom:Crash.chd", "duck", 1)
        assertEquals(null, PanelLogic.guideKey(null, crash, null))
        assertEquals("rom:Crash.chd", PanelLogic.guideKey("duck", crash, null))
        assertEquals("app:ra", PanelLogic.guideKey("ra", crash, null))
        assertEquals("rom:Mine.gbc", PanelLogic.guideKey("ra", crash, "ra" to "rom:Mine.gbc"))
        // A pick lasts only while its app is on top.
        assertEquals("rom:Crash.chd", PanelLogic.guideKey("duck", crash, "ra" to "rom:Mine.gbc"))
    }

    @Test fun panelOnAsksForTheHelperOnlyWhenItIsOff() {
        assertTrue(PanelLogic.askHelper(turningOn = true, helperOn = false))
        assertFalse(PanelLogic.askHelper(turningOn = true, helperOn = true))
        // Turning the panel off leaves the helper alone: other features use it.
        assertFalse(PanelLogic.askHelper(turningOn = false, helperOn = true))
        assertFalse(PanelLogic.askHelper(turningOn = false, helperOn = false))
    }

    @Test
    fun performanceWaitsThirtySecondsBeforeGlance() {
        assertEquals(10_000L, PanelLogic.quietMs(PanelTab.PANEL, 10))
        assertEquals(30_000L, PanelLogic.quietMs(PanelTab.PERFORMANCE, 10))
        assertEquals(30_000L, PanelLogic.quietMs(PanelTab.PERFORMANCE, 5))
    }

    @Test
    fun performanceRowsReadTheTopAppsOwnProfile() {
        val default = NutsProfile("", "Default", 0, "balanced", "auto")
        val game = NutsProfile("com.game", "Game", 60, "smooth", "quiet")
        assertEquals(game, PanelLogic.profileFor(listOf(default, game), "com.game"))
        assertEquals(default, PanelLogic.profileFor(listOf(default, game), "com.other"))
        assertEquals(default, PanelLogic.profileFor(listOf(default, game), null))
        assertNull(PanelLogic.profileFor(emptyList(), "com.game"))
    }

    private val pc = "com.pc.app"

    private fun seen(game: String?, profile: String?, fresh: Boolean = true) =
        NutsLive(1, true, if (fresh) 100 else 7_000, game, profile, true, 60, "balanced", "holding", null, 60.0, 9.0, 61.0)

    private fun key(live: NutsLive?, remembered: String? = null, game: String? = pc) = PanelLogic.nutsKey(game, live, remembered)

    @Test
    fun aPcGameWritesToItsOwnProfileOrThePackages() {
        // The exe has its own profile.
        assertEquals(PanelLogic.NutsKey("$pc/game.exe", "$pc/game.exe"), key(seen("$pc/game.exe", "$pc/game.exe")))
        // Only the package has one: the package, remembered for the app.
        assertEquals(PanelLogic.NutsKey(pc, pc), key(seen("$pc/game.exe", pc)))
        // Neither has one (Nuts uses the default): the exe's key.
        assertEquals(PanelLogic.NutsKey("$pc/game.exe", "$pc/game.exe"), key(seen("$pc/game.exe", null)))
        // A second game in the same app replaces the remembered key.
        assertEquals(PanelLogic.NutsKey("$pc/two.exe", "$pc/two.exe"), key(seen("$pc/two.exe", null), remembered = "$pc/game.exe"))
    }

    @Test
    fun theRememberedKeyHoldsWhileFocusIsOnTheOtherScreen() {
        // Nuts then reports the other app, or the package without the exe.
        assertEquals(PanelLogic.NutsKey("$pc/game.exe", "$pc/game.exe"), key(seen("com.other", "com.other"), remembered = "$pc/game.exe"))
        assertEquals(PanelLogic.NutsKey("$pc/game.exe", "$pc/game.exe"), key(seen(pc, pc), remembered = "$pc/game.exe"))
        assertEquals(PanelLogic.NutsKey("$pc/game.exe", "$pc/game.exe"), key(seen("$pc/game.exe", null, fresh = false), remembered = "$pc/game.exe"))
        // A key remembered for another app is not used (the service also forgets it when the app changes).
        assertEquals(PanelLogic.NutsKey(pc, null), key(seen("com.other", "com.other"), remembered = "com.other/x.exe"))
    }

    @Test
    fun withOnlyAPackageProfileThePackageIsRememberedNotTheExe() {
        val first = key(seen("$pc/game.exe", pc))!!
        assertEquals(PanelLogic.NutsKey(pc, pc), first)
        // Focus on the other screen: still the package, so no exe profile is made.
        assertEquals(PanelLogic.NutsKey(pc, pc), key(seen("com.other", "com.other"), remembered = first.remember))
        assertEquals(PanelLogic.NutsKey(pc, pc), key(seen(pc, null), remembered = first.remember))
    }

    @Test
    fun anotherAppsOrAStaleRowIsNotUsed() {
        assertEquals(PanelLogic.NutsKey(pc, null), key(seen("com.other", "com.other")))
        assertEquals(PanelLogic.NutsKey(pc, null), key(seen("$pc/game.exe", "$pc/game.exe", fresh = false)))
        assertEquals(PanelLogic.NutsKey(pc, null), key(null))
        // A package that only starts like the game's is another app.
        assertEquals(PanelLogic.NutsKey(pc, null), key(seen("$pc.plus/game.exe", "$pc.plus")))
    }

    @Test
    fun aPlainAppKeepsItsPackageAndNoGameSendsNothing() {
        assertEquals(PanelLogic.NutsKey("com.emu", null), key(seen("com.emu", "com.emu"), game = "com.emu"))
        assertEquals(PanelLogic.NutsKey("com.emu", null), key(seen("com.emu", null), game = "com.emu"))
        assertNull(key(seen("com.emu", "com.emu"), game = null))
    }

    @Test
    fun ayaneosPageComesBackOnlyWhenTheTopWentHome() {
        assertTrue(PanelLogic.freesBottom(Screensnap(null, false), keysShowing = false))
        assertFalse(PanelLogic.freesBottom(Screensnap("com.game", false), keysShowing = false))
        assertFalse(PanelLogic.freesBottom(Screensnap(null, true), keysShowing = false))
        assertFalse(PanelLogic.freesBottom(Screensnap(null, false), keysShowing = true))
        assertFalse(PanelLogic.freesBottom(null, keysShowing = false))
        // Hinge's own page on top: owed, not freed.
        val self = Screensnap(null, false, selfOnTop = true)
        assertFalse(PanelLogic.freesBottom(self, keysShowing = false))
        assertTrue(PanelLogic.owesBottom(self, keysShowing = false, awake = true))
        assertFalse(PanelLogic.owesBottom(Screensnap(null, false), keysShowing = false, awake = true))
        assertFalse(PanelLogic.owesBottom(Screensnap(null, false, bottomApp = true, selfOnTop = true), keysShowing = false, awake = true))
        // A failed reading with the screens on keeps it owed; the screens off drop it.
        assertTrue(PanelLogic.owesBottom(null, keysShowing = false, awake = true))
        assertFalse(PanelLogic.owesBottom(null, keysShowing = false, awake = false))
    }

    /** Readings (ms, screens) after the panel was up on the bottom, the panel off the bottom in each: the call made in each. */
    private fun frees(vararg readings: Pair<Long, Screensnap?>, keysAt: Long = -1, unreadAt: Long = -1): List<PanelLogic.Free> {
        var leftAt: Long? = null
        var owed = true
        return readings.map { (t, snap) ->
            val keys = t == keysAt
            // A null reading is the screens off, or at [unreadAt] a reading that failed with them on.
            val awake = snap != null || t == unreadAt
            PanelLogic.free(leftAt, owed, PanelLogic.freesBottom(snap, keys), PanelLogic.owesBottom(snap, keys, awake), t).also {
                leftAt = if (it == PanelLogic.Free.WAIT) leftAt ?: t else null
                owed = it == PanelLogic.Free.OWE
            }
        }
    }

    @Test
    fun ayaneosPageIsCalledOnlyAfterHomeHeldForTheWait() {
        val home = Screensnap(null, false)
        val w = PanelLogic.FREE_WAIT_MS
        val (none, wait, send) = Triple(PanelLogic.Free.NONE, PanelLogic.Free.WAIT, PanelLogic.Free.SEND)
        assertEquals(listOf(wait, send, none), frees(0L to home, w to home, w + 2000 to home))
        // A poke reads again after 0.1-0.2 s: still waiting, sent once the wait is over.
        assertEquals(listOf(wait, wait, wait, send), frees(0L to home, 200L to home, w - 1 to home, w to home))
        // A frontend or a game on top, the keys, or the screens off during the wait: no call, not later either.
        val dropped = listOf(wait, none, none)
        assertEquals(dropped, frees(0L to home, 200L to Screensnap("com.retrohrai.launcher", false), w to home))
        assertEquals(dropped, frees(0L to home, w to Screensnap(null, false, bottomGame = "com.retroarch.aarch64"), 2 * w to home))
        assertEquals(dropped, frees(0L to home, 300L to home, w to home, keysAt = 300L))
        assertEquals(dropped, frees(0L to home, w to null, 2 * w to home))
        // The keys on as the panel left: nothing waits.
        assertEquals(listOf(none, none), frees(0L to home, w to home, keysAt = 0L))
        // Without the panel having been up on the bottom: nothing.
        assertEquals(none, PanelLogic.free(leftAt = null, owed = false, frees = true, owes = false, now = 0L))
        assertEquals(none, PanelLogic.free(leftAt = null, owed = false, frees = false, owes = true, now = 0L))
    }

    @Test
    fun hingesOwnPageOnTopNeverCallsAyaneosPageButKeepsItOwed() {
        val home = Screensnap(null, false)
        val hinge = Screensnap(null, false, selfOnTop = true)
        val w = PanelLogic.FREE_WAIT_MS
        val (none, owe) = PanelLogic.Free.NONE to PanelLogic.Free.OWE
        val (wait, send) = PanelLogic.Free.WAIT to PanelLogic.Free.SEND
        // Hinge on top for a long time: no call.
        assertEquals(List(6) { owe }, frees(*Array(6) { it * 2000L to hinge }))
        // Then home: the wait starts at the first home reading, one call after it.
        assertEquals(listOf(owe, owe, wait, wait, send, none),
            frees(0L to hinge, 5000L to hinge, 9000L to home, 9200L to home, 9000L + w to home, 12000L to home))
        // Hinge goes home and comes back inside the wait: owed again, the wait starts over.
        assertEquals(listOf(owe, wait, owe, wait, wait, send),
            frees(0L to hinge, 2000L to home, 2500L to hinge, 4000L to home, 4000L + w - 1 to home, 4000L + w to home))
        // Then a game (the panel came back up, so this reading has none owed) or a frontend: nothing.
        assertEquals(listOf(owe, none, none), frees(0L to hinge, 2000L to Screensnap("com.game", false), 4000L to home))
        assertEquals(listOf(owe, none, none),
            frees(0L to hinge, 2000L to Screensnap("com.retrohrai.launcher", false), 4000L to home))
        // A reading that failed with the screens on: still owed, the wait starts again at the next home reading.
        assertEquals(listOf(wait, owe, wait, send), frees(0L to home, 500L to null, 2000L to home, 2000L + w to home, unreadAt = 500L))
        assertEquals(listOf(owe, owe, wait, send), frees(0L to hinge, 2000L to null, 4000L to home, 4000L + w to home, unreadAt = 2000L))
        // An app shows on the bottom under Hinge's page: nothing owed.
        assertEquals(listOf(owe, none, none),
            frees(0L to hinge, 2000L to Screensnap(null, false, bottomApp = true, selfOnTop = true), 4000L to home))
    }

    @Test
    fun ayaneosPageCommandChecksTheTopInTheSameShell() {
        val c = PanelLogic.freeBottomIfHome("com.brumeh.pockethinge")
        val home = PanelLogic.HOME_ON_TOP
        assertTrue(home.startsWith("h() { dumpsys activity activities"))
        assertTrue(home.endsWith("grep -A1 '^Display #0' | grep -q 'type=home'; }"))
        // Home checked before the call; the focus step on the top only after the call went out, the dispatcher's
        // state allows it and home is still on top, checked last.
        assertEquals(
            home + "; h && " + PanelLogic.FREE_BOTTOM_COMMAND + " && { " + PanelLogic.FOCUS_ON_BOTTOM + "; } && h && " +
                PanelLogic.focusTop("com.brumeh.pockethinge"),
            c,
        )
        val check = PanelLogic.FOCUS_ON_BOTTOM
        // The current state only, not the one at the last ANR, which the dump prints after it.
        assertTrue(check.startsWith("s=\$(dumpsys input | sed -n '/^Input Dispatcher State:/,/^  Display: /p'); "))
        assertTrue(check.contains("grep -qx '  FocusedDisplayId: 2' && "))
        assertTrue(check.contains("grep -qx '  LockedGamepadDisplayId: -1' && "))
        assertTrue(check.contains("grep -qx '  TouchStates: <no displays touched>' || "))
        assertTrue(check.contains("! echo \"\$s\" | grep -qE '^    0: '"))
        // xsu takes about 800 characters inline.
        assertTrue(c.length < 800)
        // No injected touch (before the first real touch after a restart it stops the home app), no home intent (a
        // frontend set as home resets its page): Hinge's invisible activity by its full component, no action.
        assertFalse(c.contains("motionevent") || c.contains("input -d") || c.contains("input tap"))
        assertFalse(c.contains("category.HOME"))
        assertEquals("am start --display 0 -n com.brumeh.pockethinge/com.brumeh.pockethinge.automation.AutomationActivity",
            PanelLogic.focusTop("com.brumeh.pockethinge"))
        // The debug build's own package, with the class name unchanged (a short ".automation…" would resolve under it).
        assertEquals("am start --display 0 -n com.brumeh.pockethinge.debug/com.brumeh.pockethinge.automation.AutomationActivity",
            PanelLogic.focusTop("com.brumeh.pockethinge.debug"))
    }

    @Test
    fun overlayRefusedForThePermissionShowsTheHintUntilOneWorks() {
        val refused = com.brumeh.pockethinge.nuts.NutsClient.Reply(false, PanelLogic.OVERLAY_NOT_ALLOWED)
        val ok = com.brumeh.pockethinge.nuts.NutsClient.Reply(true)
        assertTrue(PanelLogic.overlayBlocked(false, "overlay", refused))
        assertTrue(PanelLogic.overlayBlocked(true, "fps", ok))
        assertFalse(PanelLogic.overlayBlocked(true, "overlay", ok))
        assertFalse(PanelLogic.overlayBlocked(false, "overlay", com.brumeh.pockethinge.nuts.NutsClient.Reply(false, "no answer")))
    }

    @Test
    fun panelWindowIsMadeAgainWhenTheHelperReconnects() {
        assertFalse(PanelLogic.newWindow(2032, 2032, sameHelper = true))
        assertTrue(PanelLogic.newWindow(2032, 2032, sameHelper = false))
        assertTrue(PanelLogic.newWindow(2032, 2038, sameHelper = true))
    }
}
