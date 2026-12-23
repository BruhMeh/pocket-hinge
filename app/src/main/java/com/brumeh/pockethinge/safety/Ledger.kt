package com.brumeh.pockethinge.safety

/** Where the ledger keeps its values: SharedPreferences on the device, a map in tests. */
interface Store {
    fun get(key: String): String?

    /** [value] null removes the key. Written to disk before it returns: the crash handler reads it next. */
    fun put(key: String, value: String?)
    fun keys(): Set<String>
}

/**
 * The values Hinge found before it first changed each setting ("before"), and the value it last
 * wrote ("set"), by setting id. Before is recorded once and kept until the setting is put back, so it
 * is always the user's own value, never one of Hinge's.
 */
class Ledger(private val store: Store) {
    fun before(id: String): String? = store.get(BEFORE + id)
    fun set(id: String): String? = store.get(SET + id)

    /** Ids with a before value, in a stable order. */
    fun ids(): List<String> = store.keys().filter { it.startsWith(BEFORE) }.map { it.removePrefix(BEFORE) }.sorted()

    /** Call before writing [id]: keeps [current] as its before value unless one is kept already. */
    fun beforeWrite(id: String, current: String) {
        if (before(id) == null) store.put(BEFORE + id, current)
    }

    /**
     * Keeps [current] as [id]'s value to go back to, unless one is kept already. False when there is none and [current]
     * is unknown (the setting could not be read): then nothing is kept, and the caller must not write.
     */
    fun keepBefore(id: String, current: () -> String?): Boolean {
        if (before(id) != null) return true
        store.put(BEFORE + id, current() ?: return false)
        return true
    }

    fun wrote(id: String, value: String) = store.put(SET + id, value)

    /** [id] is back at its before value: nothing to remember for it any more. */
    fun forget(id: String) {
        store.put(BEFORE + id, null)
        store.put(SET + id, null)
    }

    /** Ids put back by the crash handler, for the "Apply my settings again" card on the next start. */
    var crashed: List<String>
        get() = store.get(CRASHED)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        set(v) = store.put(CRASHED, v.joinToString(",").ifEmpty { null })

    /** Ids the crash handler could not put back (no grant): the next start retries through the shell. */
    var pending: List<String>
        get() = store.get(PENDING)?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
        set(v) = store.put(PENDING, v.joinToString(",").ifEmpty { null })

    companion object {
        const val BEFORE = "before."
        const val SET = "set."
        const val CRASHED = "crashed"
        const val PENDING = "pending"
    }
}

/**
 * The root watchdog: a shell script that outlives the app (started through xsu or su, kept in
 * /data/local/tmp). Every [periodS] s it checks that [pkg] is still installed; once it is not, it
 * runs [restores] (the before values) and removes itself. Pure, so the script is checked in tests.
 */
object WatchdogScript {
    const val DIR = "/data/local/tmp"
    const val FILE = "$DIR/pockethinge-wd.sh"
    const val PID = "$DIR/pockethinge-wd.pid"

    /**
     * [temp]: commands that end a temporary state (bottom touch locked). While there are any the
     * watchdog checks every [tempPeriodS] s that Hinge's process still runs, and ends the state once
     * it is gone (crash, kill); then it keeps watching for the uninstall at [periodS].
     */
    fun build(pkg: String, restores: List<String>, temp: List<String> = emptyList(), periodS: Int = 60, tempPeriodS: Int = 5): String = buildString {
        appendLine("# Pocket Hinge watchdog: puts back the settings Hinge changed once Hinge is uninstalled.")
        appendLine("echo \$\$ > $PID")
        // Two misses in a row: during an in-place update `pm path` can fail for a moment.
        appendLine("miss=0")
        appendLine("temp=${if (temp.isEmpty()) 0 else 1}")
        appendLine("while true; do")
        appendLine("  if [ \$temp = 1 ]; then sleep $tempPeriodS; else sleep $periodS; fi")
        // Only the instance in the pid file runs on: a copy left behind by a restart stops here, before it acts.
        appendLine("  [ \"\$(cat $PID 2>/dev/null)\" = \"\$\$\" ] || exit 0")
        if (temp.isNotEmpty()) {
            appendLine("  if [ \$temp = 1 ] && ! pidof $pkg >/dev/null 2>&1; then")
            temp.forEach { appendLine("    $it") }
            appendLine("    log -t PocketHingeWatchdog \"$pkg stopped: ended ${temp.size} temporary state(s)\"")
            appendLine("    temp=0")
            appendLine("  fi")
        }
        appendLine("  if pm path $pkg >/dev/null 2>&1; then miss=0; continue; fi")
        appendLine("  miss=\$((miss + 1))")
        appendLine("  [ \$miss -lt 2 ] && continue")
        // Counted only when the command succeeded: a conditional restore that found another app's value skips.
        appendLine("  n=0")
        restores.forEach { appendLine("  { $it; } && n=\$((n + 1))") }
        appendLine("  log -t PocketHingeWatchdog \"$pkg removed: put back \$n of ${restores.size} setting(s)\"")
        appendLine("  rm -f $FILE $PID")
        appendLine("  exit 0")
        appendLine("done")
    }

    /**
     * The pid in [PID] only if that process is still this script: a stale pid reused by another
     * process must never be killed. Reading an open /proc/<pid>/cmdline after that process died fails
     * with ESRCH: toybox tr retries that read forever at full CPU, cat exits, so tr only ever reads
     * cat's pipe (then gets EOF). The script's own path as a whole line, not a substring.
     */
    private const val OURS = "p=\$(cat $PID 2>/dev/null); [ -n \"\$p\" ] && cat /proc/\$p/cmdline 2>/dev/null | tr '\\0' '\\n' | grep -qxF $FILE"

    /**
     * Stops every process running this script (not only the one in [PID]: a copy can be left behind),
     * each matched by its whole command line. -9: sh defers SIGTERM until its `sleep` child ends.
     */
    const val STOP = "for p in \$(pidof sh); do cat /proc/\$p/cmdline 2>/dev/null | tr '\\0' '\\n' | grep -qxF $FILE && kill -9 \$p; done; " +
        "rm -f $FILE $PID; true"

    /** Starts [FILE] in the background, detached from the caller, so it survives the app. */
    const val START = "chmod 755 $FILE && (nohup sh $FILE >/dev/null 2>&1 &) ; true"

    /** Prints "1" while the watchdog's process is alive. */
    const val ALIVE = "$OURS && echo 1 || echo 0"
}
