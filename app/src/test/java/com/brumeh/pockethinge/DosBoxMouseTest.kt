package com.brumeh.pockethinge

import com.brumeh.pockethinge.input.DosBoxMouse
import org.junit.Assert.assertEquals
import org.junit.Test

class DosBoxMouseTest {
    private fun out(mode: String, core: String) = """
        @@OPT
        dosbox_pure_mouse_input = "$mode"
        @@RA
        { "version": "1.5", "items": [ { "path": "/sdcard/ROMs/dos/Day of the Tentacle (1993).zip",
          "core_path": "/data/user/0/com.retroarch.aarch64/cores/$core" } ] }
    """.trimIndent()

    @Test fun saysSoOnlyForDosBoxPureInTouchpadModeWithRetroArchInFront() {
        assertEquals(true, DosBoxMouse.touchpadMode(out("pad", "dosbox_pure_libretro_android.so"), "com.retroarch.aarch64"))
        assertEquals(false, DosBoxMouse.touchpadMode(out("true", "dosbox_pure_libretro_android.so"), "com.retroarch.aarch64"))
        assertEquals(false, DosBoxMouse.touchpadMode(out("pad", "mgba_libretro_android.so"), "com.retroarch.aarch64"))
        assertEquals(false, DosBoxMouse.touchpadMode(out("pad", "dosbox_pure_libretro_android.so"), "com.duckstation"))
        assertEquals(false, DosBoxMouse.touchpadMode("", "com.retroarch.aarch64"))
    }
}
