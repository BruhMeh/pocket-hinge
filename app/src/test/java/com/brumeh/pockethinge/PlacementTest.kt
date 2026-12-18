package com.brumeh.pockethinge

import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.apps.ScreenTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Shaped like `dumpsys activity activities` on the Pocket DS (Android 13): a game under Hinge on top, Azahar's second screen below. */
private val DUMP = """
ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)
Display #0 (activities from top to bottom):
  * Task{202b343 #393 type=standard A=10214:com.brumeh.pockethinge.debug U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
    mLastPausedActivity: ActivityRecord{d33eaf9 u0 com.brumeh.pockethinge.debug/com.brumeh.pockethinge.MainActivity} t393}
  * Task{9f7218 #391 type=standard A=10187:com.retroarch.aarch64 U=0 visible=false visibleRequested=false mode=fullscreen translucent=false sz=1}
  * Task{72bc5c2 #1 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
    * Task{c1ebacd #326 type=home A=1000:com.ayaneo.home.launcher U=0 rootTaskId=1 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
      topResumedActivity=ActivityRecord{8900693 u0 com.ayaneo.home/.ui.main.LauncherActivity} t326}
  * Task{5c7369f #3 type=undefined U=0 visible=false visibleRequested=false mode=fullscreen translucent=true sz=2}

Display #2 (activities from top to bottom):
  * Task{1a2b3c4 #400 type=standard A=10200:org.azahar_emu.azahar U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
  * Task{f29cc01 #328 type=home U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
    * Task{f37259f #329 type=home A=1000:com.ayaneo.home U=0 rootTaskId=328 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}

ActivityTaskSupervisor state:
      * Task{c1ebacd #326 type=home A=1000:com.ayaneo.home.launcher U=0 rootTaskId=1 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
""".trimIndent()

class PlacementTest {
    private val self = "com.brumeh.pockethinge.debug"

    @Test fun aTaskIsNamedByItsActivitysPackageNotItsAffinity() {
        val dump = """
            Display #0 (activities from top to bottom):
              * Task{7b74c11 #709 type=standard A=1000:com.android.settings.root U=0 visible=true visibleRequested=true mode=fullscreen translucent=false sz=1}
                topResumedActivity=ActivityRecord{68e8377 u0 com.android.settings/.homepage.SettingsHomepageActivity} t709}
                * Hist  #0: ActivityRecord{68e8377 u0 com.android.settings/.homepage.SettingsHomepageActivity} t709}
              * Task{9f7218 #391 type=standard A=10187:com.retroarch.aarch64 U=0 visible=false visibleRequested=false mode=fullscreen translucent=false sz=1}
        """.trimIndent()
        assertEquals(listOf("com.android.settings", "com.retroarch.aarch64"), Placement.parse(dump)[0]!!.map { it.pkg })
        // The installer's step left on top of Files after "Open" does not name the task.
        val installer = dump.replace(
            "                * Hist  #0: ActivityRecord{68e8377 u0 com.android.settings/.homepage.SettingsHomepageActivity} t709}",
            "                * Hist  #1: ActivityRecord{4dd9c3c u0 com.google.android.packageinstaller/com.android.packageinstaller.DeleteStagedFileOnResult} t709}\n" +
                "                * Hist  #0: ActivityRecord{68e8377 u0 com.android.settings/.homepage.SettingsHomepageActivity} t709}",
        )
        assertEquals("com.android.settings", Placement.parse(installer)[0]!!.first().pkg)
    }

    @Test fun parsesAppTasksPerDisplayTopFirstAndStopsAtTheNextSection() {
        val t = Placement.parse(DUMP)
        assertEquals(listOf(393, 391, 326), t.getValue(0).map { it.taskId })
        assertEquals(listOf(400, 329), t.getValue(2).map { it.taskId })
        // A nested task is moved through its root.
        assertEquals(1, t.getValue(0).last().rootTaskId)
        assertEquals(328, t.getValue(2).last().rootTaskId)
        assertTrue(t.getValue(2).last().home)
        assertFalse(t.getValue(0)[1].visible)
    }

    @Test fun theTopIsTheAppUnderHingeAndHomeIsNothing() {
        val s = Placement.screens(Placement.parse(DUMP), self)
        assertEquals("com.retroarch.aarch64", s.top?.pkg)
        assertEquals("org.azahar_emu.azahar", s.bottom?.pkg)
        val homeOnly = Placement.screens(Placement.parse(DUMP.lines().filterNot { "retroarch" in it || "azahar" in it }.joinToString("\n")), self)
        assertNull(homeOnly.top)
        assertNull(homeOnly.bottom)
    }

    @Test fun swapMovesAppsThatCopeAndReopensThoseThatBreak() {
        val s = Placement.screens(Placement.parse(DUMP), self)
        val plan = Placement.swap(s)
        assertEquals(listOf("org.azahar_emu.azahar" to 0), plan.moves.map { it.first.pkg to it.second })
        assertEquals(listOf("com.retroarch.aarch64" to 2), plan.reopens.map { it.first.pkg to it.second })
        assertTrue(Placement.swap(Placement.screens(emptyMap(), self)).empty)
    }

    @Test fun reopenListMatchesPackagesNotLookalikes() {
        assertTrue(Placement.reopensOnMove("com.retroarch"))
        assertTrue(Placement.reopensOnMove("com.retroarch.aarch64"))
        assertTrue(Placement.reopensOnMove("org.ppsspp.ppsspp"))
        assertTrue(Placement.reopensOnMove("me.magnum.melondualds"))
        assertFalse(Placement.reopensOnMove("com.retroarchfan.app"))
        assertFalse(Placement.reopensOnMove("com.github.stenzek.duckstation"))
        assertFalse(Placement.reopensOnMove("org.azahar_emu.azahar"))
    }

    @Test fun commandsUseTheRootTask() {
        val t = ScreenTask(taskId = 326, rootTaskId = 1, pkg = "x", home = false, visible = true)
        assertEquals("cmd activity display move-stack 1 2", Placement.moveCommand(t, 2))
        assertEquals("cmd activity stack remove 1", Placement.closeCommand(t))
        assertEquals("am start --display 0 -n 'a.b/.Main'", Placement.launchCommand("a.b/.Main", 0))
        assertEquals("am start --display 2 -n 'a.b/.Outer\$Inner'", Placement.launchCommand("a.b/.Outer\$Inner", 2))
    }
}
