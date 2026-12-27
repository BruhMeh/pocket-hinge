package com.brumeh.pockethinge

import com.brumeh.pockethinge.input.GyroFix
import com.brumeh.pockethinge.input.GyroFix.Card
import com.brumeh.pockethinge.input.GyroFix.Decision
import com.brumeh.pockethinge.input.GyroFix.FirmwareText
import com.brumeh.pockethinge.input.GyroFix.Keep
import com.brumeh.pockethinge.input.GyroFix.Kind
import com.brumeh.pockethinge.input.GyroFix.Mark
import com.brumeh.pockethinge.input.GyroFix.Once
import com.brumeh.pockethinge.input.GyroFix.Record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GyroFixTest {
    /** The Pocket DS's file before firmware 20261226, byte for byte (178 bytes). */
    private val turned = """{"icm4x6xx_0_platform.orient":{"owner":"sns_icm4x6xx","x":{"type":"str","ver":"0","data":"-x"},"y":{"type":"str","ver":"0","data":"-y"},"z":{"type":"str","ver":"0","data":"+z"}}}"""
    private val right = turned.replace("\"-x\"", "\"+x\"").replace("\"-y\"", "\"+y\"")
    private val build = "AYANEO/PocketDS/kalama:13/01.00_20261104/1:user/release-keys"
    private val other = "AYANEO/PocketDS/kalama:13/01.00_20261226/1:user/release-keys"
    private fun record(mark: Mark = Mark.NONE, on: String = build) = Record(turned, "system:system", "600", "u:object_r:vendor_persist_sensors_file:s0", on, mark)
    private fun decide(content: String?, record: Record?, root: Boolean = true, display: String = "01.00_20261104") =
        GyroFix.decide(root, content, record, build, display)

    @Test fun theFileIsReadByItsEntries() {
        assertEquals(178, turned.length)
        assertEquals(Kind.TURNED, GyroFix.kind(turned))
        assertEquals(Kind.RIGHT, GyroFix.kind(right))
        assertEquals(Kind.OTHER, GyroFix.kind(turned.replace("\"+z\"", "\"-z\"")))
        assertEquals(Kind.OTHER, GyroFix.kind(turned.dropLast(40)))
        assertEquals(Kind.OTHER, GyroFix.kind(""))
        // Only x and y change; every other byte stays, so the fix is the same length.
        assertEquals(right, GyroFix.fixed(turned))
        assertEquals(turned.length, GyroFix.fixed(turned)!!.length)
        assertNull(GyroFix.fixed(right))
    }

    // When the card shows: one test per row.

    @Test fun noRootHidesIt() = assertEquals(Decision(Card.HIDDEN, Keep.KEEP), decide(turned, record(), root = false))

    @Test fun theTurnedFileWithNoRecordIsOffered() = assertEquals(Decision(Card.OFFERED, Keep.KEEP), decide(turned, null))

    @Test fun theFixOnThisBuildIsDone() = assertEquals(Decision(Card.DONE, Keep.KEEP), decide(right, record()))

    @Test fun rightWithNoRecordIsHidden() = assertEquals(Decision(Card.HIDDEN, Keep.KEEP), decide(right, null))

    @Test fun anythingElseWithARecordIsUnfinished() {
        val half = right.take(90)
        assertEquals(Decision(Card.UNFINISHED, Keep.KEEP), decide(half, record()))
        assertEquals(Decision(Card.UNFINISHED, Keep.CLEAR_MARK), decide(half, record(Mark.FIXING)))
    }

    @Test fun anythingElseWithNoRecordIsHidden() = assertEquals(Decision(Card.HIDDEN, Keep.KEEP), decide(turned.replace("\"+z\"", "\"-z\""), null))

    @Test fun aFailedReadHidesItAndKeepsTheRecord() {
        assertEquals(Decision(Card.HIDDEN, Keep.KEEP), decide(null, record()))
        assertEquals(Decision(Card.HIDDEN, Keep.KEEP), decide(null, record(Mark.FIXING)))
    }

    @Test fun anotherBuildDropsTheRecordAndSaysSoOnce() {
        assertEquals(Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = FirmwareText.NEW), decide(right, record(on = other), display = "01.00_20261226"))
        assertEquals(Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = FirmwareText.OLDER), decide(right, record(on = other), display = "01.00_20261201"))
        assertEquals(Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = FirmwareText.OLDER), decide(right, record(on = other), display = "custom"))
        assertEquals(Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = FirmwareText.OTHER), decide(turned.replace("\"+z\"", "\"-z\""), record(on = other)))
        // The update put the old value back: offered again, with its line.
        assertEquals(Decision(Card.OFFERED, Keep.DROP, Once.FIRMWARE_REVERTED), decide(turned, record(on = other)))
        // A mark on another build is dropped the same way.
        assertEquals(Card.FIRMWARE_CHANGED, decide(right, record(Mark.FIXING, other)).card)
    }

    @Test fun theCopyAgainDropsTheRecord() = assertEquals(Decision(Card.OFFERED, Keep.DROP), decide(turned, record()))

    // At the next start with a mark set (same build): one test per row.

    @Test fun fixingThenTheFix() = assertEquals(Decision(Card.DONE, Keep.CLEAR_MARK, Once.RESTARTED_FIX), decide(right, record(Mark.FIXING)))

    @Test fun fixingThenTheOriginal() = assertEquals(Decision(Card.OFFERED, Keep.DROP, Once.FIX_UNFINISHED), decide(turned, record(Mark.FIXING)))

    @Test fun fixingThenAnythingElse() = assertEquals(Decision(Card.UNFINISHED, Keep.CLEAR_MARK), decide("", record(Mark.FIXING)))

    @Test fun undoingThenTheOriginal() = assertEquals(Decision(Card.OFFERED, Keep.DROP, Once.RESTARTED_UNDO), decide(turned, record(Mark.UNDOING)))

    @Test fun undoingThenTheFix() = assertEquals(Decision(Card.DONE, Keep.CLEAR_MARK, Once.UNDO_UNFINISHED), decide(right, record(Mark.UNDOING)))

    @Test fun undoingThenAnythingElse() = assertEquals(Decision(Card.UNFINISHED, Keep.CLEAR_MARK), decide(right.take(120), record(Mark.UNDOING)))

    /** A write cut half way (power, a hang): the next start finds the mark and a file that is neither; the copy may go back, nothing else. */
    @Test fun aCutWrite() {
        for (cut in listOf("", right.take(1), right.take(89), right.dropLast(1))) {
            val d = decide(cut, record(Mark.FIXING))
            assertEquals("cut at ${cut.length}", Decision(Card.UNFINISHED, Keep.CLEAR_MARK), d)
            assertTrue(GyroFix.mayPutBack(record(), build))
            assertFalse("no fix over a cut file", GyroFix.mayFix(cut, null))
        }
    }

    @Test fun whatMayBeWritten() {
        assertTrue(GyroFix.mayFix(turned, null))
        assertFalse("not twice", GyroFix.mayFix(turned, record()))
        assertFalse(GyroFix.mayFix(right, null))
        assertFalse(GyroFix.mayFix(null, null))
        assertTrue(GyroFix.mayPutBack(record(), build))
        assertFalse("never on another build", GyroFix.mayPutBack(record(on = other), build))
        assertFalse(GyroFix.mayPutBack(null, build))
    }

    @Test fun theFirmwaresDate() {
        assertEquals(20261226, GyroFix.buildDate("01.00_20261226"))
        assertEquals(20261104, GyroFix.buildDate("PocketDS_01.00_20261104_user"))
        assertNull(GyroFix.buildDate("TQ3A.230901.001"))
        assertEquals(FirmwareText.NEW, GyroFix.firmwareText("01.00_20270115"))
        assertEquals(FirmwareText.OLDER, GyroFix.firmwareText("TQ3A.230901.001"))
    }
}
