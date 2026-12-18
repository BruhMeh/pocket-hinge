package com.brumeh.pockethinge

import com.brumeh.pockethinge.apps.Games
import com.brumeh.pockethinge.apps.OpensOn
import com.brumeh.pockethinge.apps.Profile
import com.brumeh.pockethinge.companion.Check
import com.brumeh.pockethinge.companion.EmuGame
import com.brumeh.pockethinge.companion.GameNotes
import com.brumeh.pockethinge.companion.Link
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.ui.Catalog
import com.brumeh.pockethinge.ui.Catalog.Group
import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogTest {
    private val crash = EmuGame("rom:Crash.cue", "duck", 30)
    private val emerald = EmuGame("rom:Emerald.gba", "ra", 50)
    private val apps = listOf(Games.Entry("duck", 30, null), Games.Entry("ra", 50, null), Games.Entry("cells", 10, OpensOn.TOP), Games.Entry("tetris", 40, null))

    private fun guides(playing: EmuGame?, front: String?, isGame: (String) -> Boolean = { true }) =
        Catalog.guides(listOf(crash, emerald), apps, playing, front, isGame) { it.uppercase() }.map { it.key to it.group }

    @Test fun appsThatAreNotGamesStayOutOfAndroidGames() {
        assertEquals(listOf("rom:Emerald.gba", "rom:Crash.cue", "app:tetris"), guides(null, null) { it != "cells" }.map { it.first })
        // A tool on top is not pinned either.
        assertEquals("rom:Emerald.gba" to Group.EMULATOR, guides(null, "cells") { it != "cells" }.first())
    }

    @Test fun thePlayingGameIsPinnedThenEmulatorGamesThenAndroidGames() {
        assertEquals(
            listOf("rom:Crash.cue" to Group.PLAYING, "rom:Emerald.gba" to Group.EMULATOR, "app:tetris" to Group.ANDROID, "app:cells" to Group.ANDROID),
            guides(crash, "duck"),
        )
    }

    @Test fun anAndroidGameOnTopIsPinned() {
        assertEquals("app:cells" to Group.PLAYING, guides(null, "cells").first())
    }

    @Test fun nothingPinnedWhenNothingIsOnTopOrTheEmulatorsGameIsUnknown() {
        assertEquals("rom:Emerald.gba" to Group.EMULATOR, guides(null, null).first())
        assertEquals("rom:Emerald.gba" to Group.EMULATOR, guides(null, "duck").first())
    }

    @Test fun theAppOnTopComesFirstInApps() {
        assertEquals(listOf("duck", "ra", "tetris", "cells"), Catalog.apps(apps, "duck").map { it.pkg })
        assertEquals(listOf("ra", "tetris", "duck", "cells"), Catalog.apps(apps, null).map { it.pkg })
    }

    @Test fun aGamesThingsAreCounted() {
        val n = GameNotes(links = listOf(Link("a", "b")), text = "x", checks = listOf(Check("a", true), Check("b", false)))
        assertEquals(Catalog.Things(guides = 3, note = true, done = 1, checks = 2, files = 0), Catalog.things(n, saved = 2))
        assertEquals(true, Catalog.things(GameNotes(), 0).none)
    }

    @Test fun anAppsRowSaysWhatIsSet() {
        assertEquals(emptyList<Catalog.Set>(), Catalog.set(null, Profile()))
        assertEquals(
            listOf(Catalog.Set.OPENS_TOP, Catalog.Set.CONTROLLER_TOP, Catalog.Set.TOP_BRIGHTNESS, Catalog.Set.BOTTOM_OFF),
            Catalog.set(OpensOn.TOP, Profile(PadScreen.TOP, 60, true)),
        )
    }

    @Test fun daysCountCalendarDays() {
        val z = java.time.ZoneId.of("UTC")
        val noon = java.time.Instant.parse("2026-12-18T12:00:00Z").toEpochMilli()
        assertEquals(0L, Catalog.daysAgo(java.time.Instant.parse("2026-12-18T00:05:00Z").toEpochMilli(), noon, z))
        assertEquals(1L, Catalog.daysAgo(java.time.Instant.parse("2026-12-17T23:55:00Z").toEpochMilli(), noon, z))
        assertEquals(3L, Catalog.daysAgo(java.time.Instant.parse("2026-12-15T08:00:00Z").toEpochMilli(), noon, z))
    }
}
