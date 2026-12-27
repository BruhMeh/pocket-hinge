package com.brumeh.pockethinge.input

import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.input.GyroFix.Card
import com.brumeh.pockethinge.input.GyroFix.FirmwareText
import com.brumeh.pockethinge.input.GyroFix.Mark
import com.brumeh.pockethinge.shell.ProcessShell
import com.brumeh.pockethinge.shell.ShellResult
import com.brumeh.pockethinge.shell.XsuShell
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
        val read = GyroCommands.read(GyroFix.FILE)
        return when {
            command.trim() == "id -u" -> ShellResult(0, "0")
            command == read -> if (unreadable) ShellResult(1, "") else ShellResult(0, java.util.Base64.getEncoder().encodeToString(content.toByteArray()) + "\n" + meta)
            command.startsWith("echo '") && GyroFix.FILE in command -> {
                // What Hinge had on disk when it wrote: the mark must already be there.
                markAtWrite += recordMark()
                writes += command
                if (takes) content = String(java.util.Base64.getDecoder().decode(command.substringAfter("echo '").substringBefore("'")))
                ShellResult(0, "")
            }
            command == GyroCommands.RESTART -> ShellResult(if (restarts) 0 else 1, "")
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
