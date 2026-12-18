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
        Dec 18 03:10:01 Info:   %ROM% expanded: /storage/6FFF-B826/ROMs/nes/Old.nes
        --
        Dec 18 03:16:51 Info:   Launching game "Adventure" from system "Atari 2600 (atari2600)"...
        Dec 18 03:16:51 Info:   Expanded emulator launch arguments:
        Dec 18 03:16:51 Info:   Package: com.retroarch.aarch64
        Dec 18 03:16:51 Info:   Activity: com.retroarch.browser.retroactivity.RetroActivityFuture
        Dec 18 03:16:51 Info:   Extra name: ROM
        Dec 18 03:16:51 Info:   Extra value: %ROM%
        Dec 18 03:16:51 Info:   %ROM% expanded: /storage/6FFF-B826/ROMs/atari2600/Adventure (USA).a26
    """.trimIndent()

    private val cocoonLog = """
        [2026-04-14 10:12:32.174] [----] ══════ Launch: Simpsons, The - Hit & Run ══════
        [2026-04-14 10:12:32.175] [INFO] Game: Simpsons, The - Hit & Run | File: Simpsons, The - Hit & Run (USA).rvz
        [2026-04-14 10:12:32.177] [INFO] Player: Dolphin Emulator (org.dolphinemu.dolphinemu/.ui.main.MainActivity)
        [2026-04-14 10:12:32.181] [INFO] Resolved file: /storage/6FFF-B826/ROMs/gc/Simpsons, The - Hit & Run (USA).rvz (exists=true, hasRealPath=true)
        [2026-04-14 10:12:32.183] [INFO] {file.path} → /storage/6FFF-B826/ROMs/gc/Simpsons, The - Hit & Run (USA).rvz
        [2026-04-14 10:12:32.212] [INFO] Launch SUCCESS — taskId=null
    """.trimIndent()

    private val history = """
        {
          "version": "1.5",
          "items": [
            {
              "path": "/storage/6FFF-B826/ROMs/gbc/Aladdin (USA).gbc",
              "label": "",
              "core_path": "/data/user/0/com.retroarch.aarch64/cores/gambatte_libretro_android.so",
              "core_name": "Nintendo - Game Boy / Color (Gambatte)"
            },
            { "path": "/storage/6FFF-B826/ROMs/gbc/Older.gbc" }
    """.trimIndent()

    @Test fun esdeTakesTheLastLaunch() {
        val l = GameDetect.esde(esdeLog, now, zone)!!
        assertEquals("Adventure", l.name)
        assertEquals("com.retroarch.aarch64", l.pkg)
        assertEquals("/storage/6FFF-B826/ROMs/atari2600/Adventure (USA).a26", l.rom)
        assertEquals(t("2026-12-18T03:16:51"), l.at)
    }

    @Test fun esdeDateInTheFutureIsLastYear() {
        val jan = t("2027-01-02T10:00:00")
        assertEquals(t("2026-12-18T03:16:51"), GameDetect.esde(esdeLog, jan, zone)!!.at)
    }

    @Test fun esdeWithoutALaunchIsNothing() = assertNull(GameDetect.esde("Dec 11 22:57:12 Info:   Total game count: 949", now, zone))

    @Test fun cocoonBlock() {
        val l = GameDetect.cocoon(cocoonLog, zone)!!
        assertEquals("Simpsons, The - Hit & Run", l.name)
        assertEquals("org.dolphinemu.dolphinemu", l.pkg)
        assertEquals("Simpsons, The - Hit & Run (USA).rvz", l.key)
        assertEquals(t("2026-04-14T10:12:32.174"), l.at)
    }

    @Test fun retroArchFirstItemAndPackageFromCore() {
        val l = GameDetect.retroArch(history, 5_000)!!
        assertEquals("Aladdin", l.name)
        assertEquals("com.retroarch.aarch64", l.pkg)
        assertEquals("Aladdin (USA).gbc", l.key)
        assertEquals(5_000, l.at)
    }

    @Test fun sectionsSplit() {
        val out = "@@ESDE\n$esdeLog\n@@COCOON\n$cocoonLog\n@@RA 1700000000\n$history\n"
        val all = GameDetect.parseAll(out, now, zone)
        assertEquals(listOf("Adventure", "Simpsons, The - Hit & Run", "Aladdin"), all.map { it.name })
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
            lr-x------ 1 u0_a153 u0_a153 64 2026-12-18 03:11 41 -> /mnt/user/0/6FFF-B826/ROMs/psx/Crash Bandicoot (USA).chd
        """.trimIndent()
        assertEquals("/storage/6FFF-B826/ROMs/psx/Crash Bandicoot (USA).chd", GameDetect.openRom(fds))
        assertEquals("/storage/emulated/0/Games/x.iso", GameDetect.openRom("a -> /mnt/user/0/emulated/0/Games/x.iso"))
        assertNull(GameDetect.openRom("a -> /storage/6FFF-B826/saves/log/azahar_log.txt"))
    }

    @Test fun biosOpenBesideTheGameIsSkipped() {
        val fds = """
            lr-x------ 1 u0_a159 u0_a159 64 2026-12-18 11:00 40 -> /mnt/user/0/6FFF-B826/BIOS/gba_bios.bin
            lr-x------ 1 u0_a159 u0_a159 64 2026-12-18 11:00 41 -> /mnt/user/0/6FFF-B826/ROMs/gba/Droopy's Tennis Open (Europe).gba
        """.trimIndent()
        assertEquals("/storage/6FFF-B826/ROMs/gba/Droopy's Tennis Open (Europe).gba", GameDetect.openRom(fds))
        assertNull(GameDetect.openRom("a -> /mnt/user/0/6FFF-B826/BIOS/gba_bios.bin"))
    }

    @Test fun firmwareByFolderOrName() {
        listOf(
            "/storage/6FFF-B826/BIOS/STBIOS.bin", "/storage/emulated/0/RetroArch/system/dc/dc_boot.bin",
            "/x/firmware/a.bin", "gba_bios.bin", "bios7.bin", "SCPH1001.BIN", "ps2-bios.bin", "syscard3.pce",
        ).forEach { assertTrue(it, GameDetect.isFirmware(it)) }
        listOf(
            "/storage/6FFF-B826/ROMs/ps2/Bioshock.iso", "/storage/6FFF-B826/ROMs/gba/Pokemon - Emerald Version (USA).gba",
            "/storage/6FFF-B826/ROMs/mastersystem/Alex Kidd.sms",
        ).forEach { assertFalse(it, GameDetect.isFirmware(it)) }
    }

    @Test fun names() {
        assertEquals("Crash Bandicoot", GameDetect.nameOf("/a/Crash Bandicoot (USA) [b].chd"))
        assertEquals("Luigi's Mansion", GameDetect.nameOf("Luigi's Mansion (USA).cci"))
        assertEquals("(USA).gbc", GameDetect.nameOf("(USA).gbc"))
    }
}
