package com.brumeh.pockethinge

import com.brumeh.pockethinge.safety.CrashText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashTextTest {
    private fun report(n: Int, e: Throwable = IllegalStateException("secret /sdcard/x \"quoted\"")) =
        CrashText.report("2026-12-23T17:00:0${n}-03:00", "0.9.8", 18, "13 (API 33)", "PocketDS.1.0", e)

    @Test
    fun theReportHasClassesMaskedMessagesAndFrames() {
        val cause = RuntimeException("cause from com.other.app")
        val e = IllegalStateException("top message", cause).apply { addSuppressed(IllegalArgumentException()) }
        val r = report(1, e)
        assertTrue(r.startsWith("${CrashText.HEAD}, 2026-12-23T17:00:01-03:00\nHinge 0.9.8 (18), Android 13 (API 33), firmware PocketDS.1.0\n"))
        assertTrue(r.contains("\njava.lang.IllegalStateException: top message\n"))
        assertTrue(r.contains("\nCaused by: java.lang.RuntimeException: cause from <hidden>\n"))
        // No message: the class alone.
        assertTrue(r.contains("\nSuppressed: java.lang.IllegalArgumentException\n"))
        assertTrue(r.contains("\tat com.brumeh.pockethinge.CrashTextTest."))
    }

    private fun m(text: String) = CrashText.mask(text)

    @Test
    fun securityExceptionLosesOtherPackagesNotPermissionsOrUids() {
        assertEquals(
            "Permission Denial: opening provider <hidden> from ProcessRecord{6a3f 4321:<hidden> (pid=4321, uid=10233) " +
                "requires android.permission.READ_LOGS or com.android.permission.X",
            m("Permission Denial: opening provider org.other.data.Provider from ProcessRecord{6a3f 4321:org.other.app/u0a233} " +
                "(pid=4321, uid=10233) requires android.permission.READ_LOGS or com.android.permission.X"),
        )
        assertEquals(
            "<hidden> from uid 10233 not allowed to call com.brumeh.pockethinge.Api",
            m("org.other.app from uid 10233 not allowed to call com.brumeh.pockethinge.Api"),
        )
    }

    @Test
    fun anIntentLosesItsDataAndComponent() {
        assertEquals(
            // The space in the address ends it; the rest is a dotted name, hidden too.
            "No Activity found to handle Intent { act=android.intent.action.VIEW dat=<hidden> <hidden> cmp=<hidden> flg=0x10000000 }",
            m("No Activity found to handle Intent { act=android.intent.action.VIEW dat=content://org.other.files/root/My Game.zip " +
                "cmp=org.other.app/.MainActivity flg=0x10000000 }"),
        )
        assertEquals(
            "No Activity found to handle Intent { act=android.intent.action.VIEW dat=<hidden> cmp=<hidden> }",
            m("No Activity found to handle Intent { act=android.intent.action.VIEW dat=https://example.com/a?b=c cmp=org.other.app/.Main }"),
        )
    }

    @Test
    fun jsonExceptionLosesItsMessage() {
        val e = org.json.JSONException("Value my-secret-42 of type java.lang.String cannot be converted to JSONObject")
        assertEquals(null, CrashText.message(e))
    }

    @Test
    fun aPathWithSpacesIsHiddenToItsColon() {
        assertEquals(
            "<hidden>: open failed: ENOENT (No such file or directory)",
            m("/storage/emulated/0/Download/My Game (USA) v1.2.zip: open failed: ENOENT (No such file or directory)"),
        )
        assertEquals("cannot read <hidden>", m("cannot read /storage/emulated/0/Roms/Some Game (Rev 1).nds"))
    }

    @Test
    fun quotesMultiLineNullAndUnclosed() {
        assertEquals("bad value <hidden> in <hidden> and <hidden>", m("bad value \"abc\" in 'key' and `cmd`"))
        assertEquals("Can't parse <hidden>", m("Can't parse \"never closed and more text"))
        assertEquals("first line second line", m("first line\n  second line"))
        assertEquals(null, CrashText.message(RuntimeException()))
        val long = m("x ".repeat(300))
        assertEquals(CrashText.MESSAGE_MAX, long.length)
        assertFalse(long.contains("\n"))
    }

    @Test
    fun aCauseLoopIsWrittenOnce() {
        val a = RuntimeException()
        val b = IllegalStateException(a)
        a.initCause(b)
        val r = report(1, b)
        assertTrue(r.contains("Caused by: java.lang.IllegalStateException (again)"))
    }

    @Test
    fun framesAreCapped() {
        val e = RuntimeException().apply { stackTrace = Array(100) { StackTraceElement("C", "m$it", "C.kt", it) } }
        val r = report(1, e)
        assertEquals(CrashText.FRAMES, r.lines().count { it.startsWith("\tat ") })
        assertTrue(r.contains("\t... 40 more\n"))
    }

    @Test
    fun newestFirstAndOnlyTheLastThree() {
        var file: String? = null
        for (n in 1..5) file = CrashText.merge(report(n), file)
        val heads = file!!.lines().filter { it.startsWith(CrashText.HEAD) }
        assertEquals(listOf("05", "04", "03"), heads.map { it.substringAfter("17:00:").take(2) })
    }

    @Test
    fun theFileStaysUnder64KB() {
        val big = RuntimeException().apply { stackTrace = Array(60) { StackTraceElement("com.brumeh.pockethinge.${"x".repeat(300)}", "m", "F.kt", it) } }
        var file: String? = null
        repeat(4) { file = CrashText.merge(report(it, big), file) }
        assertTrue(file!!.toByteArray().size <= CrashText.MAX_BYTES)
        assertTrue(file!!.startsWith("${CrashText.HEAD}, 2026-12-23T17:00:03"))
        // One report alone above the cap is cut at a line end.
        val huge = RuntimeException().apply { stackTrace = Array(60) { StackTraceElement("com.brumeh.pockethinge.${"y".repeat(1300)}", "m", "F.kt", it) } }
        val one = CrashText.merge(report(9, huge), null)
        assertTrue(one.toByteArray().size <= CrashText.MAX_BYTES)
        assertTrue(one.endsWith("cut at 64 KB\n"))
    }

    @Test
    fun aFileFromBeforeOrForeignTextIsKeptOnlyAsReports() {
        val merged = CrashText.merge(report(1), "garbage line\n")
        assertTrue(merged.startsWith(CrashText.HEAD))
        assertFalse(merged.contains("garbage"))
    }
}
