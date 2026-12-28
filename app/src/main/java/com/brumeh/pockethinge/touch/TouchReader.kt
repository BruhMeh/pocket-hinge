package com.brumeh.pockethinge.touch

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Reads the touch device's raw events for one recorder round, in a root process of its own (never the shared shell
 * session, which it would hold for the whole round). The device is found by its name. The process ends when its input
 * closes: at [stop], and when Hinge's own process ends.
 */
class TouchReader(
    private val spawn: suspend (String) -> Process?,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val parsed = TouchSignal.Downs()
    @Volatile private var process: Process? = null
    @Volatile private var device: String? = null
    @Volatile private var openedAt: Long? = null
    @Volatile private var failed = false
    @Volatile private var stopped = false

    /** Starts reading; the reading counts from the moment the device is open. */
    fun start() {
        scope.launch {
            val p = runCatching { spawn(COMMAND) }.getOrNull()
            if (p == null || stopped) { failed = p == null; p?.destroy(); return@launch }
            process = p
            // A stop between the check above and this line found no process to end: end it here.
            if (stopped) { p.destroy(); process = null; return@launch }
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    if (line.startsWith(MARK)) { device = line.removePrefix(MARK).trim(); openedAt = clock() }
                    else if (openedAt != null) parsed.feed(line)
                }
            }
            // The output ended before stop: the reading broke off.
            if (!stopped) failed = true
        }
    }

    /** The touch-downs read so far, on the uptime clock. */
    fun downs(): List<TouchSignal.RawDown> = parsed.list()

    /** Ends the process and says what the reading was. */
    fun stop(): TouchSignal.Reading {
        val closed = if (openedAt != null && !failed) clock() else null
        stopped = true
        process?.destroy()
        process = null
        return TouchSignal.Reading(device, openedAt, closed, failed = failed)
    }

    companion object {
        /** Printed with the device's name just before getevent replaces the shell. */
        const val MARK = "reading:"

        /**
         * The device whose name is [TouchSignal.DEVICE], read with getevent; one group, so the spawn's stdin redirect covers
         * it all, and `exec` so ending the command ends getevent. Closing the client isn't enough: xsu's daemon
         * keeps the command's output open, so getevent would run on without end. A second process waits for the input to
         * close and ends it (it keeps the shell's pid, `$$`).
         */
        val COMMAND = "{ exec 3<&0; (cat <&3; grep -q getevent /proc/\$\$/cmdline && kill \$\$) >/dev/null 2>&1 & for e in /sys/class/input/event*; do n=\$(cat \$e/device/name 2>/dev/null); " +
            "[ \"\$n\" = ${TouchSignal.DEVICE} ] && echo \"$MARK \$n\" && exec getevent -lt /dev/input/\${e##*/}; done; echo no-device; }"
    }
}
