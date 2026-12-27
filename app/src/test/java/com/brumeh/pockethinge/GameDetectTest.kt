package com.brumeh.pockethinge

import com.brumeh.pockethinge.companion.GameDetect
import com.brumeh.pockethinge.companion.Launch
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameDetectTest {
    private val zone = ZoneOffset.UTC
    private fun t(s: String) = LocalDateTime.parse(s).toInstant(zone).toEpochMilli()
    private val now = t("2026-12-18T10:00:00")

    private val esdeLog = """
        Dec 18 03:10:01 Info:   Launching game "Old" from system "NES (nes)"...
        Dec 18 03:10:01 Info:   Package: com.retroarch.aarch64
        Dec 18 03:10:01 Info:   %ROM% expanded: /storage/1A2B-3C4D/ROMs/nes/Old.nes
        --
        Dec 18 03:16:51 Info:   Launching game "Maze Runner" from system "Atari 2600 (atari2600)"...
        Dec 18 03:16:51 Info:   Expanded emulator launch arguments:
        Dec 18 03:16:51 Info:   Package: com.retroarch.aarch64
        Dec 18 03:16:51 Info:   Activity: com.retroarch.browser.retroactivity.RetroActivityFuture
        Dec 18 03:16:51 Info:   Extra name: ROM
        Dec 18 03:16:51 Info:   Extra value: %ROM%
        Dec 18 03:16:51 Info:   %ROM% expanded: /storage/1A2B-3C4D/ROMs/atari2600/Maze Runner (World).a26
    """.trimIndent()

    private val cocoonLog = """
        [2026-04-14 10:12:32.174] [----] ══════ Launch: Sample, The - Hop & Skip ══════
        [2026-04-14 10:12:32.175] [INFO] Game: Sample, The - Hop & Skip | File: Sample, The - Hop & Skip (World).rvz
        [2026-04-14 10:12:32.177] [INFO] Player: Dolphin Emulator (org.dolphinemu.dolphinemu/.ui.main.MainActivity)
        [2026-04-14 10:12:32.181] [INFO] Resolved file: /storage/1A2B-3C4D/ROMs/gc/Sample, The - Hop & Skip (World).rvz (exists=true, hasRealPath=true)
        [2026-04-14 10:12:32.183] [INFO] {file.path} → /storage/1A2B-3C4D/ROMs/gc/Sample, The - Hop & Skip (World).rvz
        [2026-04-14 10:12:32.212] [INFO] Launch SUCCESS — taskId=null
    """.trimIndent()

    private val history = """
        {
          "version": "1.5",
          "items": [
            {
              "path": "/storage/1A2B-3C4D/ROMs/gbc/Lantern (World).gbc",
              "label": "",
              "core_path": "/data/user/0/com.retroarch.aarch64/cores/gambatte_libretro_android.so",
              "core_name": "Nintendo - Game Boy / Color (Gambatte)"
            },
            { "path": "/storage/1A2B-3C4D/ROMs/gbc/Older.gbc" }
    """.trimIndent()

    @Test fun esdeTakesTheLastLaunch() {
        val l = GameDetect.esde(esdeLog, now, zone)!!
        assertEquals("Maze Runner", l.name)
        assertEquals("com.retroarch.aarch64", l.pkg)
        assertEquals("/storage/1A2B-3C4D/ROMs/atari2600/Maze Runner (World).a26", l.rom)
        assertEquals(t("2026-12-18T03:16:51"), l.at)
    }

    @Test fun esdeDateInTheFutureIsLastYear() {
        val jan = t("2027-01-02T10:00:00")
        assertEquals(t("2026-12-18T03:16:51"), GameDetect.esde(esdeLog, jan, zone)!!.at)
    }

    @Test fun esdeWithoutALaunchIsNothing() = assertNull(GameDetect.esde("Dec 11 22:57:12 Info:   Total game count: 949", now, zone))

    @Test fun cocoonBlock() {
        val l = GameDetect.cocoon(cocoonLog, zone)!!
        assertEquals("Sample, The - Hop & Skip", l.name)
        assertEquals("org.dolphinemu.dolphinemu", l.pkg)
        assertEquals("Sample, The - Hop & Skip (World).rvz", l.key)
        assertEquals(t("2026-04-14T10:12:32.174"), l.at)
    }

    @Test fun retroArchFirstItemAndPackageFromCore() {
        val l = GameDetect.retroArch(history, 5_000)!!
        assertEquals("Lantern", l.name)
        assertEquals("com.retroarch.aarch64", l.pkg)
        assertEquals("Lantern (World).gbc", l.key)
        assertEquals(5_000, l.at)
    }

    @Test fun sectionsSplit() {
        val out = "@@ESDE\n$esdeLog\n@@COCOON\n$cocoonLog\n@@RA 1700000000\n$history\n"
        val all = GameDetect.parseAll(out, now, zone)
        assertEquals(listOf("Maze Runner", "Sample, The - Hop & Skip", "Lantern"), all.map { it.name })
        assertEquals(1_700_000_000_000, all[2].at)
    }

    @Test fun pickFreshElseKept() {
        val front = t("2026-12-18T03:17:00")
        val a = Launch("A", "ra", "/r/A.gbc", front - 30_000)
        val old = Launch("Old", "ra", "/r/Old.gbc", front - 3_600_000)
        val other = Launch("D", "duck", "/r/D.chd", front)
        assertEquals(a, GameDetect.pick("ra", front, listOf(old, a, other), null))
        // Nothing fresh and nothing kept (RetroArch left its history alone, Hinge restarted): its last launch.
        assertEquals(old, GameDetect.pick("ra", front, listOf(old, other), null))
        assertEquals(old, GameDetect.pick("ra", front, listOf(old, other), old))
        assertNull(GameDetect.pick("duck", front + GameDetect.FRESH + 1, listOf(old), a))
    }

    @Test fun openRomFromFdList() {
        val fds = """
            lrwx------ 1 u0_a153 u0_a153 64 2026-12-18 03:11 10 -> /dev/null
            lr-x------ 1 u0_a153 u0_a153 64 2026-12-18 03:11 31 -> /data/app/~~x/base.apk
            lr-x------ 1 u0_a153 u0_a153 64 2026-12-18 03:11 40 -> /storage/emulated/0/Android/data/x/cache/a.bin
            lr-x------ 1 u0_a153 u0_a153 64 2026-12-18 03:11 41 -> /mnt/user/0/1A2B-3C4D/ROMs/psx/Bandit Run (World).chd
        """.trimIndent()
        assertEquals("/storage/1A2B-3C4D/ROMs/psx/Bandit Run (World).chd", GameDetect.openRom(fds))
        assertEquals("/storage/emulated/0/Games/x.iso", GameDetect.openRom("a -> /mnt/user/0/emulated/0/Games/x.iso"))
        assertNull(GameDetect.openRom("a -> /storage/1A2B-3C4D/saves/log/azahar_log.txt"))
    }

    /** Peanuts Native runs a game in its own ":game" process, which holds the game's converted .nup file; the app's main process holds the update file. */
    @Test fun aGamesOwnProcessNamesIt() {
        val cmd = GameDetect.fdCommand("dev.nxnative.android.peanuts")
        // Only the game's process: the main one holds the update file, so its library or a game still starting names nothing.
        assertEquals("for p in $(pidof dev.nxnative.android.peanuts:game); do ls -l /proc/\$p/fd; done", cmd)
        assertNull("no game process, no name", GameDetect.openRom(""))
        // Other apps as before: their own processes.
        assertEquals("for p in $(pidof com.retroarch.aarch64); do ls -l /proc/\$p/fd; done", GameDetect.fdCommand("com.retroarch.aarch64"))
        val fds = """
            lr-x------ 1 u0_a170 u0_a170 64 2026-12-24 20:01 52 -> /storage/emulated/0/Android/data/dev.nxnative.android.peanuts/files/switch/Some Game/Some Game.nup
            lr-x------ 1 u0_a170 u0_a170 64 2026-12-24 20:01 18 -> /mnt/user/0/1A2B-3C4D/ROMs/switch/Some Game Upd v2.1.0.nsp
        """.trimIndent()
        val rom = GameDetect.openRom(fds)
        assertEquals("Some Game", rom?.let(GameDetect::nameOf))
    }

    @Test fun biosOpenBesideTheGameIsSkipped() {
        val fds = """
            lr-x------ 1 u0_a159 u0_a159 64 2026-12-18 11:00 40 -> /mnt/user/0/1A2B-3C4D/BIOS/gba_bios.bin
            lr-x------ 1 u0_a159 u0_a159 64 2026-12-18 11:00 41 -> /mnt/user/0/1A2B-3C4D/ROMs/gba/Ace's Tennis Open (Europe).gba
        """.trimIndent()
        assertEquals("/storage/1A2B-3C4D/ROMs/gba/Ace's Tennis Open (Europe).gba", GameDetect.openRom(fds))
        assertNull(GameDetect.openRom("a -> /mnt/user/0/1A2B-3C4D/BIOS/gba_bios.bin"))
    }

    @Test fun firmwareByFolderOrName() {
        listOf(
            "/storage/1A2B-3C4D/BIOS/STBIOS.bin", "/storage/emulated/0/RetroArch/system/dc/dc_boot.bin",
            "/x/firmware/a.bin", "gba_bios.bin", "bios7.bin", "SCPH1001.BIN", "ps2-bios.bin", "syscard3.pce",
        ).forEach { assertTrue(it, GameDetect.isFirmware(it)) }
        listOf(
            "/storage/1A2B-3C4D/ROMs/ps2/Biosphere.iso", "/storage/1A2B-3C4D/ROMs/gba/Gem Quest - Emerald Version (USA).gba",
            "/storage/1A2B-3C4D/ROMs/mastersystem/Kid Hero.sms",
        ).forEach { assertFalse(it, GameDetect.isFirmware(it)) }
    }

    @Test fun names() {
        assertEquals("Bandit Run", GameDetect.nameOf("/a/Bandit Run (USA) [b].chd"))
        assertEquals("Ghost's Manor", GameDetect.nameOf("Ghost's Manor (USA).cci"))
        assertEquals("(USA).gbc", GameDetect.nameOf("(USA).gbc"))
    }
}
