package com.brumeh.pockethinge.input

/**
 * The Pocket DS's motion sensor orientation, decided from the file's own value and Hinge's record of its fix, never
 * from the firmware version. Pure: the reads, writes and the record's storage live elsewhere.
 *
 * Before firmware 20261226 the file says x = "-x", y = "-y", z = "+z", which turns the accelerometer and gyroscope
 * 180° around z. The fix writes "+x" and "+y" over the same file and restarts the sensor DSP.
 */
object GyroFix {
    const val FILE = "/mnt/vendor/persist/sensors/registry/registry/icm4x6xx_0_platform.orient"

    /** What the file says, by its x, y and z entries. */
    enum class Kind { TURNED, RIGHT, OTHER }

    /** An operation set this before its first write and clears it after its last read-back. */
    enum class Mark { NONE, FIXING, UNDOING }

    /**
     * Hinge's record of a fix: the file as it was before (its bytes and its owner, mode and SELinux context, to compare
     * and restore), the build fingerprint at the time, and the mark of an operation that may not have finished.
     */
    data class Record(
        val original: String, val owner: String, val mode: String, val context: String, val build: String, val mark: Mark = Mark.NONE,
        /** The boot count when the mark was set; null in a record from before it was kept. */
        val boot: Int? = null,
    )

    enum class Card { HIDDEN, OFFERED, DONE, UNFINISHED, FIRMWARE_CHANGED }

    /** What to do with the record. */
    enum class Keep { KEEP, CLEAR_MARK, DROP }

    /** A line the card shows once, on the next visit. */
    enum class Once { NONE, RESTARTED_FIX, FIX_UNFINISHED, RESTARTED_UNDO, UNDO_UNFINISHED, FIRMWARE_REVERTED }

    /** Which text a firmware change shows: A for a firmware dated 20261226 or later, B older or undated, OTHER for a value that is neither. */
    enum class FirmwareText { NONE, NEW, OLDER, OTHER }

    data class Decision(val card: Card, val keep: Keep, val once: Once = Once.NONE, val text: FirmwareText = FirmwareText.NONE)

    private val ENTRY = Regex(""""(x|y|z)"\s*:\s*\{[^}]*"data"\s*:\s*"([^"]*)"""")

    /** The x, y and z entries, or null when the file is not the one we know (an entry missing or repeated). */
    fun axes(content: String): Triple<String, String, String>? {
        val found = ENTRY.findAll(content).map { it.groupValues[1] to it.groupValues[2] }.toList()
        if (found.map { it.first }.sorted() != listOf("x", "y", "z")) return null
        val m = found.toMap()
        return Triple(m.getValue("x"), m.getValue("y"), m.getValue("z"))
    }

    fun kind(content: String): Kind = when (axes(content)) {
        Triple("-x", "-y", "+z") -> Kind.TURNED
        Triple("+x", "+y", "+z") -> Kind.RIGHT
        else -> Kind.OTHER
    }

    /** [original] with only its x and y entries set right; every other byte stays. Null unless it is the turned file. */
    fun fixed(original: String): String? {
        if (kind(original) != Kind.TURNED) return null
        // Each match ends with the value and its closing quote.
        return ENTRY.replace(original) { m ->
            val (axis, value) = m.destructured
            if (axis == "z") m.value else m.value.dropLast(value.length + 1) + "+$axis\""
        }
    }

    /** The date in a firmware name such as `01.00_20261226`; null without one. */
    fun buildDate(display: String): Int? = Regex("""(?<!\d)(20\d{6})(?!\d)""").findAll(display).lastOrNull()?.value?.toInt()

    fun firmwareText(display: String): FirmwareText = if ((buildDate(display) ?: 0) >= 20261226) FirmwareText.NEW else FirmwareText.OLDER

    /**
     * The card and what happens to the record. [content]: the file as read, null when the read failed; [root]: the file can
     * be read at all; [build]: this build's fingerprint; [display]: the firmware's name, for the text of a change.
     */
    fun decide(root: Boolean, content: String?, record: Record?, build: String, display: String): Decision {
        if (!root || content == null) return Decision(Card.HIDDEN, Keep.KEEP)
        val kind = kind(content)
        // Another build: the record goes, and nothing old is written over what the firmware set.
        if (record != null && record.build != build) return when (kind) {
            Kind.RIGHT -> Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = firmwareText(display))
            Kind.TURNED -> Decision(Card.OFFERED, Keep.DROP, Once.FIRMWARE_REVERTED)
            Kind.OTHER -> Decision(Card.FIRMWARE_CHANGED, Keep.DROP, text = FirmwareText.OTHER)
        }
        val copy = record?.original
        val isCopy = copy != null && content == copy
        val isFix = copy != null && content == fixed(copy)
        if (record != null && record.mark != Mark.NONE) return when (record.mark) {
            Mark.FIXING -> when {
                isFix -> Decision(Card.DONE, Keep.CLEAR_MARK, Once.RESTARTED_FIX)
                isCopy -> Decision(Card.OFFERED, Keep.DROP, Once.FIX_UNFINISHED)
                else -> Decision(Card.UNFINISHED, Keep.CLEAR_MARK)
            }
            else -> when {
                isCopy -> Decision(Card.OFFERED, Keep.DROP, Once.RESTARTED_UNDO)
                isFix -> Decision(Card.DONE, Keep.CLEAR_MARK, Once.UNDO_UNFINISHED)
                else -> Decision(Card.UNFINISHED, Keep.CLEAR_MARK)
            }
        }
        return when {
            // Nothing to undo: the file is the copy again.
            isCopy -> Decision(if (kind == Kind.TURNED) Card.OFFERED else Card.HIDDEN, Keep.DROP)
            record != null && kind == Kind.RIGHT -> Decision(Card.DONE, Keep.KEEP)
            record != null -> Decision(Card.UNFINISHED, Keep.KEEP)
            kind == Kind.TURNED -> Decision(Card.OFFERED, Keep.KEEP)
            else -> Decision(Card.HIDDEN, Keep.KEEP)
        }
    }

    /** What may be written now: the fix only over the turned file with no record; the copy only on the record's own build. */
    fun mayFix(content: String?, record: Record?): Boolean = content != null && record == null && fixed(content) != null

    fun mayPutBack(record: Record?, build: String): Boolean = record != null && record.build == build
}
