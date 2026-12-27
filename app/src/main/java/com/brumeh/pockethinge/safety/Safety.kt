package com.brumeh.pockethinge.safety

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.DateFormat
import java.util.Date

/** A system setting Hinge changes and can put back. Values are the setting's own text ("0", "none"…). */
interface Guarded {
    val id: String
    @get:StringRes val label: Int

    /** Written again after the screen wakes (when the user keeps that switch on). */
    val reapplyOnWake: Boolean

    /** A fix the user chose to keep: a crash does not put it back (Put everything back and the watchdog do). */
    val lasting: Boolean get() = false

    /** Throws [Unreadable] when the setting can't be read. */
    suspend fun current(): String

    /** Without the shell and blocking: for the crash handler. False when it cannot. */
    fun writeDirect(value: String): Boolean

    /** Through whatever access there is. */
    suspend fun write(value: String): Boolean

    /** The shell command that writes [value], for the root watchdog. */
    fun shellCommand(value: String): String

    @StringRes fun describe(value: String): Int

    /**
     * Hinge's change is gone: after Hinge last wrote [set], something else put the setting back to [before] (now
     * [now]). Then nothing is put back, and an old part of [before] is never written over a newer one.
     */
    fun gone(before: String, set: String?, now: String): Boolean = false

    /** Another app holds the setting right now: Hinge neither writes nor puts it back meanwhile. */
    suspend fun held(): Boolean = false

    /** The uninstall watchdog's command that puts [before] back; [set] is what Hinge last wrote, if known. */
    fun restoreCommand(before: String, set: String?): String = shellCommand(before)

    /** [value] for the Safety list; a setting whose value is a number formats it here. */
    fun describeText(context: Context, value: String): String = context.getString(describe(value))
}

/** [held]: another app holds the setting for now; [now] is then the value Hinge set. */
data class SafetyRow(@StringRes val label: Int, val now: String, val was: String, val held: Boolean = false)

data class SafetyState(
    /** Settings that differ from the value Hinge found before changing them. */
    val changed: List<SafetyRow> = emptyList(),
    /** What the crash handler put back, for the card on Home; empty without a crash. */
    @StringRes val crashed: List<Int> = emptyList(),
    /** Null: no root, so no watchdog. */
    val watchdog: Boolean? = null,
    val wake: Boolean = true,
    /** "21:38: bottom touch kept off" for the last wake that re-applied something. */
    val lastWake: String? = null,
    /** The last Put back / Apply again left something undone. */
    val failed: Boolean = false,
    /** The last Put back did everything else, but another app holds a setting for now: not a failure. */
    val heldLeft: Boolean = false,
) {
    /** What Put everything back can put back now: a held entry waits for the other app. */
    val canPutBack: Int get() = changed.count { !it.held }
}

/** The temporary states under [prefix] that a process now gone left, by key: not those this process set ([mine]). */
fun leftByGone(all: Map<String, *>, prefix: String, mine: Set<String>): Map<String, String> =
    all.filterKeys { it.startsWith(prefix) && it !in mine }.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()

/** How putting settings back went. */
enum class PutBack {
    DONE, HELD, FAILED;

    companion object {
        /** One failure outweighs a held setting, which outweighs done. */
        fun overall(results: Collection<PutBack>): PutBack = when {
            FAILED in results -> FAILED
            HELD in results -> HELD
            else -> DONE
        }
    }
}

/**
 * Keeps every system setting Hinge changes recoverable: the value found before the first change
 * ([Ledger]), put back on a crash, with "Put everything back", and by a root watchdog when Hinge is
 * uninstalled; and, if the user wants, written again after the screen wakes.
 */
class Safety(private val context: Context, private val shell: ShellManager) {
    private val prefs = context.getSharedPreferences("safety", Context.MODE_PRIVATE)
    val ledger = Ledger(PrefsStore(prefs))
    private val guarded = mutableListOf<Guarded>()

    private val _state = MutableStateFlow(SafetyState(wake = prefs.getBoolean(KEY_WAKE, true), lastWake = prefs.getString(KEY_LAST_WAKE, null)))
    val state: StateFlow<SafetyState> = _state.asStateFlow()

    fun register(g: Guarded) {
        guarded += g
    }

    private fun byId(id: String) = guarded.firstOrNull { it.id == id }

    /**
     * Before [g] is written: keeps the value it has now, unless one is kept already. False when its setting could not be
     * read: with nothing to go back to, [g] must not be written.
     */
    suspend fun beforeWrite(g: Guarded): Boolean {
        val now = if (ledger.before(g.id) == null) g.currentOrNull() else null
        return ledger.keepBefore(g.id) { now }
    }

    /** After [g] took [value]: remembered for "Apply my settings again", and the watchdog learns it. */
    suspend fun wrote(g: Guarded, value: String) {
        ledger.wrote(g.id, value)
        syncWatchdog()
        refresh()
    }

    /** The uncaught-exception handler: puts everything back without the shell, blocking. */
    fun onCrash() {
        val ids = ledger.ids().filterNot { byId(it)?.lasting == true }
        if (ids.isEmpty()) return
        ledger.pending = ids.filterNot { id -> ledger.before(id)?.let { b -> byId(id)?.writeDirect(b) } == true }
        ledger.crashed = ids
    }

    /**
     * A temporary state (bottom touch locked, a screen off) and the shell command that ends it, or null once it has
     * ended. It never outlives Hinge's process: the root watchdog ends it if the process goes, and the
     * next start ends whatever is left.
     */
    suspend fun setTemporary(id: String, end: String?) {
        mine += TEMP + id
        prefs.edit(commit = true) { if (end == null) remove(TEMP + id) else putString(TEMP + id, end) }
        syncWatchdog()
    }

    /** Temporary states set by this process: a start run again later (a late shell) leaves them to their own end. */
    private val mine: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun temporary(): List<String> = prefs.all.filterKeys { it.startsWith(TEMP) }.values.mapNotNull { it as? String }

    /** App start: finishes what the crash handler could not put back, and keeps the watchdog current. */
    suspend fun onStart() {
        // A temporary state from a process that is gone ends now (a reboot already ended it). Without a shell
        // nothing can end it: it waits for the start that finds one.
        if (shell.refresh().hasShell) {
            val left = leftByGone(prefs.all, TEMP, mine)
            left.values.forEach { runCatching { shell.exec(shell.readPrivilege, it) } }
            prefs.edit(commit = true) { left.keys.forEach { remove(it) } }
        }
        val pending = ledger.pending
        if (pending.isNotEmpty()) ledger.pending = pending.filterNot { id -> putBack(id) == PutBack.DONE }
        syncWatchdog()
        refresh()
    }

    /** Settings › Safety: every setting back to its before value. True when all of them took. */
    suspend fun putEverythingBack(): Boolean {
        val r = PutBack.overall(ledger.ids().map { putBack(it) })
        ledger.crashed = emptyList()
        syncWatchdog()
        refresh(failed = r == PutBack.FAILED, heldLeft = r == PutBack.HELD)
        return r == PutBack.DONE
    }

    /** One setting back to its before value (a fix's own Undo). */
    suspend fun putBack(g: Guarded): Boolean {
        val r = putBack(g.id)
        syncWatchdog()
        refresh(failed = r == PutBack.FAILED, heldLeft = r == PutBack.HELD)
        return r == PutBack.DONE
    }

    /** Hinge no longer keeps a value to put [g] back to. */
    suspend fun forget(g: Guarded) {
        ledger.forget(g.id)
        syncWatchdog()
        refresh()
    }

    /** Hinge changed [g] and its before value is kept. */
    fun changed(g: Guarded) = ledger.before(g.id) != null

    /** The crash card's undo: Hinge's own values again. */
    suspend fun applyAgain(): Boolean {
        val ok = ledger.crashed.map { id ->
            val g = byId(id)
            val v = ledger.set(id)
            g == null || v == null || g.write(v)
        }.all { it }
        ledger.crashed = emptyList()
        syncWatchdog()
        refresh(failed = !ok, heldLeft = false)
        return ok
    }

    /** The crash card's other answer: the before values stay, so there is nothing left to remember. */
    suspend fun keepAsItIs() {
        ledger.crashed.forEach { ledger.forget(it) }
        ledger.crashed = emptyList()
        syncWatchdog()
        refresh()
    }

    fun setWake(on: Boolean) {
        prefs.edit { putBoolean(KEY_WAKE, on) }
        _state.value = _state.value.copy(wake = on)
    }

    /** SCREEN_ON: writes Hinge's values again for the settings the firmware loses or breaks on wake. */
    suspend fun afterWake() {
        if (!prefs.getBoolean(KEY_WAKE, true)) return
        val again = ledger.ids().mapNotNull { id ->
            val g = byId(id)?.takeIf { it.reapplyOnWake } ?: return@mapNotNull null
            val v = ledger.set(id) ?: return@mapNotNull null
            val now = g.currentOrNull() ?: return@mapNotNull null
            if (now != v && g.write(v)) context.getString(g.label) else null
        }
        if (again.isEmpty()) return
        val line = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()) + ": " + again.joinToString(", ")
        prefs.edit { putString(KEY_LAST_WAKE, line) }
        _state.value = _state.value.copy(lastWake = line)
    }

    /** The held message answers a Put back in this visit only. */
    fun pageLeft() {
        _state.value = _state.value.copy(heldLeft = false)
    }

    suspend fun refresh(failed: Boolean = _state.value.failed, heldLeft: Boolean = _state.value.heldLeft) {
        var dropped = false
        val changed = ledger.ids().mapNotNull { id ->
            val g = byId(id) ?: return@mapNotNull null
            val before = ledger.before(id) ?: return@mapNotNull null
            // Held by another app: the setting reads its value, but Hinge's change is still the one kept.
            if (g.held()) {
                val set = ledger.set(id) ?: g.currentOrNull() ?: return@mapNotNull null
                return@mapNotNull if (set == before) null
                else SafetyRow(g.label, g.describeText(context, set), g.describeText(context, before), held = true)
            }
            // Unreadable now: no row, and the entry stays (it can't be told whether it is gone).
            val now = g.currentOrNull() ?: return@mapNotNull null
            if (g.gone(before, ledger.set(id), now)) {
                ledger.forget(id)
                dropped = true
                return@mapNotNull null
            }
            if (now == before) null else SafetyRow(g.label, g.describeText(context, now), g.describeText(context, before))
        }
        if (dropped) syncWatchdog()
        val watchdog = if (shell.status.value.hasRoot) {
            runCatching { shell.exec(Privilege.ROOT, WatchdogScript.ALIVE).output.trim() == "1" }.getOrDefault(false)
        } else null
        _state.value = _state.value.copy(
            changed = changed,
            crashed = ledger.crashed.mapNotNull { byId(it)?.label },
            watchdog = watchdog,
            failed = failed,
            // Gone once no held entry is left.
            heldLeft = heldLeft && changed.any { it.held },
        )
    }

    private suspend fun putBack(id: String): PutBack {
        val g = byId(id) ?: return PutBack.DONE
        val before = ledger.before(id) ?: return PutBack.DONE
        // Held by another app: the entry stays, to be put back once it lets go.
        if (g.held()) return PutBack.HELD
        // Unreadable now: write the kept value anyway, it was read before Hinge's change.
        if (g.currentOrNull() != before && !g.write(before)) return PutBack.FAILED
        ledger.forget(id)
        return PutBack.DONE
    }

    /**
     * With root, a watchdog holds the before values and writes them once Hinge is uninstalled; it is
     * restarted when they change and stopped when there is nothing to put back.
     */
    private suspend fun syncWatchdog() {
        watchdogLock.withLock { sync() }
    }

    private suspend fun sync() {
        if (!shell.status.value.hasRoot) return
        val restores = ledger.ids().mapNotNull { id -> ledger.before(id)?.let { b -> byId(id)?.restoreCommand(b, ledger.set(id)) } }
        val temp = temporary()
        runCatching {
            if (restores.isEmpty() && temp.isEmpty()) {
                shell.exec(Privilege.ROOT, WatchdogScript.STOP)
                prefs.edit { remove(KEY_SCRIPT) }
                return
            }
            val script = WatchdogScript.build(context.packageName, restores, temp)
            val alive = shell.exec(Privilege.ROOT, WatchdogScript.ALIVE).output.trim() == "1"
            if (alive && prefs.getString(KEY_SCRIPT, null) == script) return
            // Root reads the app's cache; /data/local/tmp outlives the app's removal.
            val tmp = File(context.cacheDir, "pockethinge-wd.sh").apply { writeText(script) }
            shell.exec(Privilege.ROOT, "${WatchdogScript.STOP}; cp '${tmp.absolutePath}' ${WatchdogScript.FILE} && ${WatchdogScript.START}")
            tmp.delete()
            prefs.edit { putString(KEY_SCRIPT, script) }
        }
    }

    /** One sync at a time: two at once each stopped the running loop and started their own, leaving one behind. */
    private val watchdogLock = Mutex()

    private class PrefsStore(private val p: SharedPreferences) : Store {
        override fun get(key: String) = p.getString(key, null)
        override fun put(key: String, value: String?) = p.edit(commit = true) { if (value == null) remove(key) else putString(key, value) }
        override fun keys(): Set<String> = p.all.keys
    }

    private companion object {
        const val KEY_WAKE = "wake"
        const val KEY_LAST_WAKE = "last_wake"
        const val KEY_SCRIPT = "watchdog_script"
        const val TEMP = "temp."
    }
}
