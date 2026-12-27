package com.brumeh.pockethinge.input

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Base64
import com.brumeh.pockethinge.input.GyroFix.Card
import com.brumeh.pockethinge.input.GyroFix.Decision
import com.brumeh.pockethinge.input.GyroFix.FirmwareText
import com.brumeh.pockethinge.input.GyroFix.Keep
import com.brumeh.pockethinge.input.GyroFix.Mark
import com.brumeh.pockethinge.input.GyroFix.Once
import com.brumeh.pockethinge.input.GyroFix.Record
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * The motion sensor fix on the device: reads and writes [GyroFix.FILE] with root, over the same file (its owner, mode and
 * SELinux context stay), and keeps Hinge's record in app storage. The record and its mark reach the disk before the first
 * write; every write is read back. Not one of Safety's states: Put everything back, the crash restore and the watchdog
 * leave it alone, and only [undo] takes it back, on the build it was made on.
 */
class GyroSensor(private val context: Context, private val shell: ShellManager) {
    enum class Busy { NONE, FIXING, UNDOING }

    /** What the last operation left to say, beside the card. */
    enum class Line { NONE, FAIL_NOCHANGE, FAIL_RESTART, UNDO_FAIL_NOCHANGE, UNDO_FAIL_RESTART, PUT_BACK_FAIL }

    data class State(
        val decision: Decision = Decision(Card.HIDDEN, Keep.KEEP),
        val busy: Busy = Busy.NONE,
        val line: Line = Line.NONE,
        /** A line shown once, on the next visit to Input. */
        val once: Once = Once.NONE,
        /** A firmware change dropped the record: its notice, on Home and Input until OK. */
        val notice: FirmwareText = FirmwareText.NONE,
    ) {
        /** The fix is in, on this build: Safety says it is kept. */
        val kept get() = decision.card == Card.DONE
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val recordFile = File(context.filesDir, "gyro-record.json")
    private val prefs = context.getSharedPreferences("gyro", Context.MODE_PRIVATE)
    private val lock = Mutex()

    /** The file as read, with what must stay when it is written. */
    data class Read(val content: String, val owner: String, val mode: String, val context: String)

    private val build get() = Build.FINGERPRINT.orEmpty()

    private fun bootCount() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    init {
        _state.update { it.copy(notice = notice(), once = once(), line = lastingLine()) }
    }

    /** Reads the file again and decides; the record follows the decision. */
    suspend fun refresh() = lock.withLock { decide() }

    private suspend fun decide() {
        // Only the Pocket DS has this file, and only root can read it.
        val root = shell.status.value.hasRoot && com.brumeh.pockethinge.ui.isPocketDs(Build.MANUFACTURER, Build.MODEL)
        val read = if (root) read() else null
        val rec = record()
        val decided = GyroFix.decide(root, read?.content, rec, build, Build.DISPLAY.orEmpty())
        // A mark from this same boot: Hinge stopped before the sensor restart and the DS never restarted, so the sensor
        // still runs the old setting. The restart line instead of "the DS restarted".
        val sameBoot = rec?.boot != null && rec.boot == bootCount()
        val restartLine = when (decided.once) {
            Once.RESTARTED_FIX -> Line.FAIL_RESTART
            Once.RESTARTED_UNDO -> Line.UNDO_FAIL_RESTART
            else -> null
        }?.takeIf { sameBoot }
        val d = if (restartLine != null) decided.copy(once = Once.NONE) else decided
        if (restartLine != null) line(restartLine)
        // What the card must still say is stored first: a kill as the record goes must not lose it.
        if (d.once != Once.NONE) prefs.edit().putString(ONCE, d.once.name).commit()
        if (d.text != FirmwareText.NONE) prefs.edit().putString(NOTICE, d.text.name).commit()
        when (d.keep) {
            Keep.DROP -> dropRecord()
            Keep.CLEAR_MARK -> record()?.let { save(it.copy(mark = Mark.NONE)) }
            Keep.KEEP -> Unit
        }
        _state.update { it.copy(decision = d, once = once(), notice = notice(), line = if (it.line in LASTING) lastingLine() else it.line) }
    }

    /**
     * The operations run in the sensor's own scope, so they end by themselves: a page that closes in those two seconds
     * must not leave a mark cleared with the sensor not restarted. The caller only waits.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Fixes the turned file: record and mark first, then write, read back, restart the sensor, read back. */
    suspend fun fix() = scope.launch { doFix() }.join()

    /** Undo, and Put the original back. */
    suspend fun undo() = scope.launch { doUndo() }.join()

    private suspend fun doFix() = operate(Busy.FIXING) {
        val r = read() ?: return@operate
        val old = record()
        if (!GyroFix.mayFix(r.content, old)) return@operate
        val target = GyroFix.fixed(r.content) ?: return@operate
        val rec = Record(r.content, r.owner, r.mode, r.context, build, Mark.FIXING, bootCount())
        if (!save(rec)) return@operate
        if (!writeChecked(target, rec)) {
            // The copy back; only a read-back that matches it lets the record go.
            if (writeChecked(rec.original, rec)) { dropRecord(); line(Line.FAIL_NOCHANGE) } else save(rec.copy(mark = Mark.NONE))
            return@operate
        }
        val restarted = restart()
        val after = read()
        save(rec.copy(mark = Mark.NONE))
        if (!restarted || after?.content != target) line(Line.FAIL_RESTART)
    }

    /** The copy written back on the record's own build, then the same restart. */
    private suspend fun doUndo() = operate(Busy.UNDOING) {
        val rec = record() ?: return@operate
        // Nothing is written to a file that can't be read first.
        if (!GyroFix.mayPutBack(rec, build) || read() == null) return@operate
        if (!save(rec.copy(mark = Mark.UNDOING, boot = bootCount()))) return@operate
        if (!writeChecked(rec.original, rec)) {
            val now = read()?.content
            save(rec.copy(mark = Mark.NONE))
            line(if (now != null && now == GyroFix.fixed(rec.original)) Line.UNDO_FAIL_NOCHANGE else Line.PUT_BACK_FAIL)
            return@operate
        }
        val restarted = restart()
        val after = read()
        dropRecord()
        if (!restarted || after?.content != rec.original) line(Line.UNDO_FAIL_RESTART)
    }

    /** OK on the firmware notice: gone from Home and Input both. */
    fun acknowledge() {
        prefs.edit().remove(NOTICE).commit()
        _state.update { it.copy(notice = FirmwareText.NONE) }
    }

    /** The visit to Input ended: its once line goes, and so does a line that is not a restart line. */
    fun onceSeen() {
        prefs.edit().remove(ONCE).commit()
        _state.update { it.copy(once = Once.NONE, line = if (it.line in LASTING) it.line else Line.NONE) }
    }

    private suspend fun operate(busy: Busy, work: suspend () -> Unit) = lock.withLock {
        if (_state.value.busy != Busy.NONE) return@withLock
        _state.update { it.copy(busy = busy, line = Line.NONE, once = Once.NONE) }
        prefs.edit().remove(ONCE).remove(LINE).commit()
        try { work() } finally {
            // Whatever happens in the last reading, the card is free again.
            try { runCatching { decide() } } finally { _state.update { it.copy(busy = Busy.NONE) } }
        }
    }

    private fun line(l: Line) {
        // A restart line lasts until the DS restarts; the others until the next visit.
        if (l in LASTING) prefs.edit().putString(LINE, l.name).putInt(LINE_BOOT, bootCount()).commit()
        _state.update { it.copy(line = l) }
    }

    private fun lastingLine(): Line {
        val l = prefs.getString(LINE, null)?.let { n -> Line.entries.firstOrNull { it.name == n } } ?: return Line.NONE
        if (prefs.getInt(LINE_BOOT, -2) != bootCount()) { prefs.edit().remove(LINE).remove(LINE_BOOT).commit(); return Line.NONE }
        return l
    }

    private fun once() = prefs.getString(ONCE, null)?.let { n -> Once.entries.firstOrNull { it.name == n } } ?: Once.NONE
    private fun notice() = prefs.getString(NOTICE, null)?.let { n -> FirmwareText.entries.firstOrNull { it.name == n } } ?: FirmwareText.NONE

    // --- the device ---

    /** The file and its owner, mode and context; null when any of it can't be read. */
    private suspend fun read(): Read? = runCatching {
        val out = shell.exec(Privilege.ROOT, GyroCommands.read(GyroFix.FILE)).output
        GyroCommands.parseRead(out)
    }.getOrNull()

    /** Writes [content] over the file and reads it back: true when it reads [content] with the record's owner, mode and context. */
    private suspend fun writeChecked(content: String, rec: Record): Boolean {
        val tmp = File(context.cacheDir, "gyro.new").absolutePath
        runCatching { shell.exec(Privilege.ROOT, GyroCommands.write(GyroFix.FILE, content, tmp)) }
        val back = read() ?: return false
        return back.content == content && back.owner == rec.owner && back.mode == rec.mode && back.context == rec.context
    }

    /** Restarts the sensor processor, which reads the file as it starts; it is back in about 0.6 s. */
    private suspend fun restart(): Boolean {
        val ok = runCatching { shell.exec(Privilege.ROOT, GyroCommands.RESTART).ok }.getOrDefault(false)
        delay(1_500)
        return ok
    }

    // --- the record ---

    fun record(): Record? = runCatching {
        if (!recordFile.exists()) return null
        val o = JSONObject(recordFile.readText())
        Record(
            String(Base64.decode(o.getString("original"), Base64.NO_WRAP), Charsets.ISO_8859_1),
            o.getString("owner"), o.getString("mode"), o.getString("context"), o.getString("build"),
            Mark.entries.firstOrNull { it.name == o.optString("mark") } ?: Mark.NONE,
            if (o.has("boot")) o.getInt("boot") else null,
        )
    }.getOrNull()

    /** On disk before this returns: written beside, synced, then moved over the old one. False if it could not be written. */
    internal fun save(r: Record): Boolean = runCatching {
        val o = JSONObject()
            .put("original", Base64.encodeToString(r.original.toByteArray(Charsets.ISO_8859_1), Base64.NO_WRAP))
            .put("owner", r.owner).put("mode", r.mode).put("context", r.context).put("build", r.build).put("mark", r.mark.name)
            .apply { r.boot?.let { put("boot", it) } }
        val tmp = File(recordFile.path + ".new")
        FileOutputStream(tmp).use { it.write(o.toString().toByteArray()); it.fd.sync() }
        java.nio.file.Files.move(tmp.toPath(), recordFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        true
    }.getOrDefault(false)

    private fun dropRecord() {
        dropping?.invoke()
        recordFile.delete()
    }

    /** Tests stand in for a kill here: what must be stored before the record goes. */
    internal var dropping: (() -> Unit)? = null

    private companion object {
        const val ONCE = "once"
        const val NOTICE = "notice"
        const val LINE = "line"
        const val LINE_BOOT = "line_boot"
        val LASTING = setOf(Line.FAIL_RESTART, Line.UNDO_FAIL_RESTART)
    }
}

/** The shell commands, pure, so tests can read them. */
object GyroCommands {
    const val RESTART = "echo 1 > /sys/kernel/boot_adsp/ssr"

    /**
     * `b64:` and the file's bytes as base64 on one line, then `owner:group mode context size`. The word and the size tell
     * an empty file (a write cut after `cat >` emptied it) from a read that failed or was cut: the pipe's status is tr's,
     * so a base64 that can't read the file still ends with stat's line.
     */
    fun read(file: String) = "printf 'b64:' && base64 $file | tr -d '\\n' && echo && stat -c '%U:%G %a %C %s' $file"

    fun parseRead(out: String): GyroSensor.Read? {
        val lines = out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val at = lines.indexOfFirst { it.startsWith("b64:") }
        if (at < 0 || at + 1 >= lines.size) return null
        val bytes = runCatching { java.util.Base64.getDecoder().decode(lines[at].removePrefix("b64:")) }.getOrNull() ?: return null
        val meta = lines[at + 1].split(' ')
        if (meta.size != 4 || meta[3].toIntOrNull() != bytes.size) return null
        return GyroSensor.Read(String(bytes, Charsets.ISO_8859_1), meta[0], meta[1], meta[2])
    }

    /**
     * Decodes [content] to [tmp] first and writes it over [file] only when the size is right: a failed decode never
     * empties the file. `cat >` keeps the file itself, so its owner, mode and context stay. The first sync puts Hinge's
     * record (written and moved into place just before) on disk before the file changes. The read-back decides.
     */
    fun write(file: String, content: String, tmp: String): String {
        val b64 = java.util.Base64.getEncoder().encodeToString(content.toByteArray(Charsets.ISO_8859_1))
        val size = content.toByteArray(Charsets.ISO_8859_1).size
        return "echo '$b64' | base64 -d > $tmp && [ \"$(wc -c < $tmp)\" = $size ] && sync && cat $tmp > $file && sync; rm -f $tmp"
    }
}
