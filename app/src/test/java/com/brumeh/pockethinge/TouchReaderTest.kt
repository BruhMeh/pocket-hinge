package com.brumeh.pockethinge

import com.brumeh.pockethinge.touch.TouchReader
import com.brumeh.pockethinge.touch.TouchSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PipedInputStream
import java.io.PipedOutputStream

class TouchReaderTest {
    /** A process whose output the test writes, and which remembers being ended. */
    private class FakeProcess : Process() {
        val out = PipedOutputStream()
        private val input = PipedInputStream(out)
        @Volatile var destroyed = false
        override fun getOutputStream() = java.io.ByteArrayOutputStream()
        override fun getInputStream() = input
        override fun getErrorStream() = java.io.ByteArrayInputStream(ByteArray(0))
        override fun waitFor() = 0
        override fun exitValue() = 0
        override fun destroy() { destroyed = true; runCatching { out.close() } }
        fun write(s: String) { out.write(s.toByteArray()); out.flush() }
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done()) { check(System.currentTimeMillis() < end) { "never: $what" }; Thread.sleep(10) }
    }

    @Test fun readsTheDeviceUntilStopAndEndsItsProcess() {
        val p = FakeProcess()
        var now = 1_000L
        var asked: String? = null
        val reader = TouchReader({ asked = it; p }, { now })
        reader.start()
        p.write("${TouchReader.MARK} goodix-ts\n[    1.500000] EV_ABS       ABS_MT_TRACKING_ID   00000001\n[    1.500000] EV_SYN       SYN_REPORT           00000000\n")
        until("the touch-down is read") { reader.downs().isNotEmpty() }
        assertEquals(listOf(1_500L), reader.downs().map { it.atMs })
        now = 9_000
        val r = reader.stop()
        assertEquals(TouchSignal.Reading(TouchSignal.DEVICE, 1_000, 9_000), r)
        assertTrue("its process is left running", p.destroyed)
        // Its own command: the device by name, one group for the stdin redirect, getevent replacing the shell.
        val cmd = asked!!
        assertTrue(cmd.startsWith("{ ") && cmd.endsWith("; }"))
        assertTrue("exec getevent -lt" in cmd && "device/name" in cmd && "event4" !in cmd)
        // getevent outlives a closed client (the root daemon keeps its output open): something must end it when its input closes.
        assertTrue("nothing ends getevent with its input", "cat <&3" in cmd && "kill \$\$" in cmd)
        assertNull(TouchSignal.check(true, r, countdownEnd = 3_000, roundEnd = 9_000, proved = true, skipped = false))
    }

    /** A stop that comes while the process is still starting ends it once it is there. */
    @Test fun aStopDuringTheStartEndsTheProcess() {
        val p = FakeProcess()
        val gate = java.util.concurrent.CountDownLatch(1)
        val reader = TouchReader({ gate.await(); p }, { 1_000L })
        reader.start()
        reader.stop()
        gate.countDown()
        until("the late process is ended") { p.destroyed }
    }

    @Test fun outputThatEndsBeforeStopIsAFailedReading() {
        val p = FakeProcess()
        val reader = TouchReader({ p }, { 1_000L })
        reader.start()
        p.write("${TouchReader.MARK} goodix-ts\n")
        p.out.close()
        Thread.sleep(200)
        val r = reader.stop()
        assertTrue(r.failed)
        assertEquals(TouchSignal.Unchecked.NOT_READ, TouchSignal.check(true, r, 3_000, 9_000, proved = true, skipped = false))
    }

    @Test fun noProcessOrNoDeviceIsNotRead() {
        val none = TouchReader({ null }, { 1_000L })
        none.start()
        Thread.sleep(200)
        assertEquals(TouchSignal.Unchecked.NOT_READ, TouchSignal.check(true, none.stop(), 3_000, 9_000, proved = true, skipped = false))
        val p = FakeProcess()
        val noDevice = TouchReader({ p }, { 1_000L })
        noDevice.start()
        p.write("no-device\n")
        Thread.sleep(200)
        val r = noDevice.stop()
        assertFalse(r.device == TouchSignal.DEVICE)
        assertEquals(TouchSignal.Unchecked.NOT_READ, TouchSignal.check(true, r, 3_000, 9_000, proved = true, skipped = false))
    }
}
