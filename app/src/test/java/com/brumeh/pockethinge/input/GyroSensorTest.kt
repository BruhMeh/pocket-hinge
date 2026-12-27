package com.brumeh.pockethinge.input

import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.input.GyroFix.Card
import com.brumeh.pockethinge.input.GyroFix.FirmwareText
import com.brumeh.pockethinge.input.GyroFix.Mark
import com.brumeh.pockethinge.shell.ProcessShell
import com.brumeh.pockethinge.shell.ShellResult
import com.brumeh.pockethinge.shell.XsuShell
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowBuild

/** The sensor file on a device, as root sees it: what is written there, and when. */
@Implements(ProcessShell::class)
class SensorFile {
    @RealObject lateinit var real: ProcessShell

    @Implementation suspend fun isReady(): Boolean = real is XsuShell

    @Implementation suspend fun exec(command: String, timeoutMs: Long): ShellResult {
        // A real call suspends while the process runs: a cancelled caller is seen here.
        kotlinx.coroutines.delay(1)
        val read = GyroCommands.read(GyroFix.FILE)
        return when {
            command.trim() == "id -u" -> ShellResult(0, "0")
            // What the command prints, with its word before the bytes when it has one.
            command == read -> if (unreadable) ShellResult(1, "") else
                ShellResult(
                    0,
                    (if ("printf 'b64:'" in command) "b64:" else "") + (if (brokenBase64) "" else java.util.Base64.getEncoder().encodeToString(content.toByteArray())) +
                        "\n" + meta + (if ("%s" in command) " ${content.toByteArray().size}" else ""),
                )
            command.startsWith("echo '") && GyroFix.FILE in command -> {
                // What Hinge had on disk when it wrote: the mark must already be there.
                markAtWrite += recordMark()
                writes += command
                onWrite?.invoke()
                if (takes) content = String(java.util.Base64.getDecoder().decode(command.substringAfter("echo '").substringBefore("'")))
                ShellResult(0, "")
            }
            command == GyroCommands.RESTART -> { restartsAsked++; ShellResult(if (restarts) 0 else 1, "") }
            else -> ShellResult(0, "")
        }
    }

    companion object {
        var content = ""
        var meta = "system:system 600 u:object_r:vendor_persist_sensors_file:s0"
        var takes = true
        var restarts = true
        var unreadable = false
        val writes = mutableListOf<String>()
        var onWrite: (() -> Unit)? = null
        /** base64 can't read the file, stat still can. */
        var brokenBase64 = false
        var restartsAsked = 0
        val markAtWrite = mutableListOf<Mark?>()

        private fun recordMark(): Mark? = (RuntimeEnvironment.getApplication() as PocketHingeApp).gyro.record()?.mark
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [SensorFile::class], instrumentedPackages = ["com.brumeh.pockethinge.shell"])
class GyroSensorTest {
    private val turned = """{"icm4x6xx_0_platform.orient":{"owner":"sns_icm4x6xx","x":{"type":"str","ver":"0","data":"-x"},"y":{"type":"str","ver":"0","data":"-y"},"z":{"type":"str","ver":"0","data":"+z"}}}"""
    private val right = GyroFix.fixed(turned)!!
    private val app get() = RuntimeEnvironment.getApplication() as PocketHingeApp
    private val gyro get() = app.gyro

    @Before fun device() {
        ShadowBuild.setManufacturer("AYANEO")
        ShadowBuild.setModel("Pocket DS")
        ShadowBuild.setFingerprint("AYANEO/PocketDS/kalama:13/01.00_20261104/1:user/release-keys")
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "DISPLAY", "01.00_20261104")
        SensorFile.content = turned
        SensorFile.takes = true
        SensorFile.restarts = true
        SensorFile.unreadable = false
        SensorFile.writes.clear()
        SensorFile.markAtWrite.clear()
        SensorFile.onWrite = null
        SensorFile.brokenBase64 = false
        SensorFile.restartsAsked = 0
        runBlocking { app.shell.refresh() }
    }

    @Test fun theFixWritesOnlyAfterItsRecordAndMarkAreOnDisk() = runBlocking {
        gyro.refresh()
        assertEquals(Card.OFFERED, gyro.state.value.decision.card)
        gyro.fix()
        assertEquals(right, SensorFile.content)
        assertEquals(listOf<Mark?>(Mark.FIXING), SensorFile.markAtWrite)
        assertEquals("the copy is the file as it was", turned, gyro.record()?.original)
        assertEquals(Mark.NONE, gyro.record()?.mark)
        assertEquals(Card.DONE, gyro.state.value.decision.card)
        assertTrue(gyro.state.value.kept)
        // Undo: the mark first again, then the copy back, and the record goes.
        gyro.undo()
        assertEquals(turned, SensorFile.content)
        assertEquals(listOf<Mark?>(Mark.FIXING, Mark.UNDOING), SensorFile.markAtWrite)
        assertNull(gyro.record())
        assertEquals(Card.OFFERED, gyro.state.value.decision.card)
    }

    @Test fun aWriteThatDoesNotTakePutsTheCopyBack() = runBlocking {
        gyro.refresh()
        SensorFile.takes = false
        gyro.fix()
        // The fix, then the copy: two writes, each after the mark; nothing changed, so the record goes.
        assertEquals(2, SensorFile.writes.size)
        assertEquals(turned, SensorFile.content)
        assertNull(gyro.record())
        assertEquals(GyroSensor.Line.FAIL_NOCHANGE, gyro.state.value.line)
        assertEquals(Card.OFFERED, gyro.state.value.decision.card)
    }

    @Test fun aSensorThatDoesNotRestartAsksForARestart() = runBlocking {
        gyro.refresh()
        SensorFile.restarts = false
        gyro.fix()
        assertEquals(right, SensorFile.content)
        assertEquals(GyroSensor.Line.FAIL_RESTART, gyro.state.value.line)
        assertEquals(Card.DONE, gyro.state.value.decision.card)
    }

    @Test fun nothingIsWrittenOnAnotherBuild() = runBlocking {
        gyro.refresh()
        gyro.fix()
        SensorFile.writes.clear()
        // A firmware update: the fingerprint changes and the file reads right.
        ShadowBuild.setFingerprint("AYANEO/PocketDS/kalama:13/01.00_20261226/1:user/release-keys")
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "DISPLAY", "01.00_20261226")
        gyro.undo()
        assertEquals(emptyList<String>(), SensorFile.writes)
        assertNull("the record goes", gyro.record())
        assertEquals(FirmwareText.NEW, gyro.state.value.notice)
        gyro.undo()
        gyro.fix()
        assertEquals("not by Undo, not by anything else", emptyList<String>(), SensorFile.writes)
        assertEquals(right, SensorFile.content)
    }

    private fun rec(mark: Mark) = GyroFix.Record(turned, "system:system", "600", "u:object_r:vendor_persist_sensors_file:s0", android.os.Build.FINGERPRINT, mark)

    /** `cat tmp > file` empties the file before it writes: a cut there leaves 0 bytes, or part of them. That is state 5c, never a failed read. */
    @Test fun anEmptyOrHalfFileIsUnfinishedAndTheCopyGoesBack() = runBlocking {
        for (mark in listOf(Mark.FIXING, Mark.UNDOING)) for (cut in listOf("", right.take(89))) {
            SensorFile.content = cut
            gyro.save(rec(mark))
            gyro.refresh()
            assertEquals("$mark, ${cut.length} bytes", Card.UNFINISHED, gyro.state.value.decision.card)
            gyro.undo()
            assertEquals("$mark, ${cut.length} bytes: the copy back", turned, SensorFile.content)
            assertNull(gyro.record())
            assertEquals(Card.OFFERED, gyro.state.value.decision.card)
        }
    }

    /** The screen that asked may close in those two seconds: the operation still ends, restart, mark and busy included. */
    @Test fun anOperationOutlivesItsCaller() = runBlocking {
        gyro.refresh()
        val caller = launch(kotlinx.coroutines.Dispatchers.Default) { gyro.fix() }
        SensorFile.onWrite = { caller.cancel() }
        caller.join()
        val end = System.currentTimeMillis() + 10_000
        while (gyro.state.value.busy != GyroSensor.Busy.NONE && System.currentTimeMillis() < end) kotlinx.coroutines.delay(50)
        kotlinx.coroutines.delay(200)
        assertEquals(GyroSensor.Busy.NONE, gyro.state.value.busy)
        assertEquals(right, SensorFile.content)
        assertEquals("the sensor restarted", 1, SensorFile.restartsAsked)
        assertEquals(Mark.NONE, gyro.record()?.mark)
        assertEquals(Card.DONE, gyro.state.value.decision.card)
    }

    /** The record reaches the disk before the file changes: synced in the same command, before the copy goes over it. */
    @Test fun theWriteSyncsBeforeItTouchesTheFile() {
        val cmd = GyroCommands.write(GyroFix.FILE, right, "/tmp/x")
        val copy = cmd.indexOf("cat /tmp/x > ")
        assertTrue("no sync before the file changes: $cmd", cmd.lastIndexOf("sync", copy) in 0 until copy)
        assertTrue("no sync after: $cmd", cmd.indexOf("sync", copy) > copy)
    }

    /** A kill as the record goes, after a firmware update: the notice was stored first. */
    @Test fun theNoticeIsStoredBeforeTheRecordGoes() = runBlocking {
        gyro.refresh()
        gyro.fix()
        ShadowBuild.setFingerprint("AYANEO/PocketDS/kalama:13/01.00_20261226/1:user/release-keys")
        org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "DISPLAY", "01.00_20261226")
        gyro.dropping = { throw IllegalStateException("killed") }
        runCatching { gyro.refresh() }
        gyro.dropping = null
        val prefs = app.getSharedPreferences("gyro", android.content.Context.MODE_PRIVATE)
        assertEquals("NEW", prefs.getString("notice", null) ?: "lost")
    }

    /** "Couldn't fix it" and the like last until the next visit; the restart lines until the DS restarts. */
    @Test fun aLineGoesWithTheVisitButARestartLineStays() = runBlocking {
        gyro.refresh()
        SensorFile.takes = false
        gyro.fix()
        assertEquals(GyroSensor.Line.FAIL_NOCHANGE, gyro.state.value.line)
        gyro.onceSeen()
        assertEquals(GyroSensor.Line.NONE, gyro.state.value.line)
        SensorFile.takes = true
        SensorFile.restarts = false
        gyro.fix()
        assertEquals(GyroSensor.Line.FAIL_RESTART, gyro.state.value.line)
        gyro.onceSeen()
        assertEquals(GyroSensor.Line.FAIL_RESTART, gyro.state.value.line)
    }

    /** base64 fails but stat works: the pipe's status is tr's, so only the size tells it from an empty file. */
    @Test fun theSizeTellsAFailedReadFromAnEmptyFile() = runBlocking {
        val meta = "system:system 600 u:object_r:vendor_persist_sensors_file:s0"
        assertNull("bytes missing", GyroCommands.parseRead("b64:\n$meta 178"))
        assertNull("cut half way", GyroCommands.parseRead("b64:" + java.util.Base64.getEncoder().encodeToString(turned.take(60).toByteArray()) + "\n$meta 178"))
        assertEquals("", GyroCommands.parseRead("b64:\n$meta 0")?.content)
        assertEquals(turned, GyroCommands.parseRead("b64:" + java.util.Base64.getEncoder().encodeToString(turned.toByteArray()) + "\n$meta 178")?.content)
        // That failed read on another build: the record stays.
        gyro.refresh()
        gyro.fix()
        SensorFile.brokenBase64 = true
        ShadowBuild.setFingerprint("AYANEO/PocketDS/kalama:13/01.00_20261226/1:user/release-keys")
        gyro.refresh()
        assertEquals(turned, gyro.record()?.original)
        assertEquals(Card.HIDDEN, gyro.state.value.decision.card)
    }

    private fun boot(n: Int) = android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.BOOT_COUNT, n)

    /**
     * Hinge died after the write and before the sensor restart, and the DS did not restart: the same boot asks for a
     * restart (the sensor still runs the old setting); another boot, or a record from before the field, says it restarted.
     */
    @Test fun aMarkFromThisBootAsksForARestart() = runBlocking {
        boot(5)
        SensorFile.content = right
        gyro.save(rec(Mark.FIXING).copy(boot = 5))
        gyro.refresh()
        assertEquals(Card.DONE, gyro.state.value.decision.card)
        assertEquals(GyroFix.Once.NONE, gyro.state.value.once)
        assertEquals(GyroSensor.Line.FAIL_RESTART, gyro.state.value.line)
        // The line goes once the DS has restarted.
        boot(6)
        gyro.refresh()
        assertEquals(GyroSensor.Line.NONE, gyro.state.value.line)

        for ((b, label) in listOf(4 to "another boot", null to "no field")) {
            gyro.save(rec(Mark.FIXING).copy(boot = b))
            gyro.refresh()
            assertEquals(label, GyroFix.Once.RESTARTED_FIX, gyro.state.value.once)
            assertEquals(label, GyroSensor.Line.NONE, gyro.state.value.line)
            gyro.onceSeen()
        }
    }

    @Test fun anUndoMarkFromThisBootAsksForARestart() = runBlocking {
        boot(5)
        SensorFile.content = turned
        gyro.save(rec(Mark.UNDOING).copy(boot = 5))
        gyro.refresh()
        assertEquals(Card.OFFERED, gyro.state.value.decision.card)
        assertEquals(GyroFix.Once.NONE, gyro.state.value.once)
        assertEquals(GyroSensor.Line.UNDO_FAIL_RESTART, gyro.state.value.line)
        gyro.save(rec(Mark.UNDOING).copy(boot = 4))
        gyro.refresh()
        assertEquals(GyroFix.Once.RESTARTED_UNDO, gyro.state.value.once)
    }

    /** The mark is written with this boot's count. */
    @Test fun theMarkKeepsTheBoot() = runBlocking {
        boot(7)
        gyro.refresh()
        SensorFile.onWrite = { assertEquals(7, gyro.record()?.boot) }
        gyro.fix()
        assertEquals(right, SensorFile.content)
    }

    @Test fun aFailedReadKeepsTheRecord() = runBlocking {
        gyro.refresh()
        gyro.fix()
        SensorFile.unreadable = true
        gyro.refresh()
        assertEquals(Card.HIDDEN, gyro.state.value.decision.card)
        assertEquals(turned, gyro.record()?.original)
        gyro.undo()
        assertEquals("no read, no write", 1, SensorFile.writes.size)
    }
}
