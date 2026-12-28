package com.brumeh.pockethinge.shell

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay

data class BackendsStatus(
    val xsu: Boolean = false,
    val root: Boolean = false,
    val shizuku: ShizukuState = ShizukuState.NOT_INSTALLED,
    /** Shizuku was started as root, so it grants ROOT-level commands too. */
    val shizukuRoot: Boolean = false,
    val checked: Boolean = false,
) {
    val hasRoot: Boolean get() = xsu || root || shizukuRoot
    val hasShell: Boolean get() = hasRoot || shizuku == ShizukuState.READY

    fun supports(privilege: Privilege): Boolean = when (privilege) {
        Privilege.ROOT -> hasRoot
        Privilege.SHELL -> hasShell
    }
}

/**
 * Picks the backend for each command. Root backends (xsu first, then su) are preferred for
 * everything because they survive reboots; Shizuku covers SHELL-level commands when there is no root.
 */
class ShellManager(context: Context) {
    private val cacheDir = context.cacheDir
    val xsu = XsuShell(context.cacheDir)
    val root = RootShell()
    val shizuku = ShizukuShell(context.applicationContext)

    private val _status = MutableStateFlow(BackendsStatus())
    val status: StateFlow<BackendsStatus> = _status.asStateFlow()

    /** For reads uid shell can do too: root when there is root, else Shizuku. */
    val readPrivilege: Privilege get() = if (_status.value.hasRoot) Privilege.ROOT else Privilege.SHELL

    /** [askRoot]: ask su again after it was denied and probe xsu again; only for the user's explicit refresh. */
    suspend fun refresh(askRoot: Boolean = false): BackendsStatus {
        if (askRoot) {
            root.forget()
            // AYANEO's daemon can lose its socket access while Hinge runs; a working probe is kept otherwise.
            xsu.recheck()
        }
        val x = xsu.isReady()
        val s = BackendsStatus(
            xsu = x,
            // Only probe su without AYANEO's root, so Magisk does not pop a prompt for nothing.
            root = if (x) false else root.isReady(),
            shizuku = run {
                shizuku.refreshState()
                shizuku.state.value
            },
            shizukuRoot = shizuku.isReady() && shizuku.isRoot(),
            checked = true,
        )
        _status.value = s
        return s
    }

    /** A shell that came up after [refresh] found none: xsu probed again, or Shizuku. Never su: each ask is a prompt or a toast. */
    suspend fun lateShell(): Boolean = xsu.isReady() || shizuku.isReady()

    suspend fun shellFor(privilege: Privilege): PrivilegedShell? {
        if (xsu.isReady()) return xsu
        if (root.isReady()) return root
        // A root-started Shizuku (AYANEO's option) covers ROOT work too.
        if (shizuku.isReady() && (privilege == Privilege.SHELL || shizuku.isRoot())) return shizuku
        return null
    }

    /** A long-lived SHELL-level [command] with its stdin piped to us; null without a backend. */
    suspend fun spawn(command: String): Process? = when (shellFor(Privilege.SHELL)) {
        xsu -> xsuSpawn(command)
        root -> runCatching { ProcessBuilder("su", "-c", command).start() }.getOrNull()
        shizuku -> shizuku.spawn(arrayOf("sh", "-c", command))
        else -> null
    }

    /**
     * xsu does not pass our stdin on, and its daemon holds the command's output back until the command ends: the command
     * uses two FIFOs in our cache instead.
     */
    private fun xsuSpawn(command: String): Process? {
        val fifo = File(cacheDir, "spawn.fifo")
        val outFifo = File(cacheDir, "spawn.out")
        return runCatching {
            for (f in listOf(fifo, outFifo)) { f.delete(); Os.mkfifo(f.path, "600".toInt(8)) }
            // A reader already there, or the command would wait for one before it opens its input.
            val read = Os.open(outFifo.path, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
            try {
                val p = ProcessBuilder(XsuShell.XSU_PATH, "{ $command; } > ${outFifo.path} < ${fifo.path}").start()
                val probe = readerOpened(fifo) ?: run {
                    p.destroy()
                    fifo.delete()
                    return null
                }
                // A reader is there now, so this blocking open returns at once; the probe stays open
                // until then, or the command would read end-of-file in between and quit.
                val out = FileOutputStream(fifo)
                Os.close(probe)
                // The command opened its output before its input: from here a read waits for a line, or for its end.
                Os.fcntlInt(read, OsConstants.F_SETFL, 0)
                FifoProcess(p, out, ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(read)), fifo)
            } finally {
                Os.close(read)
                outFifo.delete()
            }
        }.getOrNull()
    }

    /** Waits up to 3 s for the command to open [fifo]; a plain open would block forever if xsu failed. */
    private fun readerOpened(fifo: File): FileDescriptor? {
        val until = SystemClock.uptimeMillis() + 3_000
        while (SystemClock.uptimeMillis() < until) {
            try {
                return Os.open(fifo.path, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK, 0)
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.ENXIO) return null
                Thread.sleep(50)
            }
        }
        return null
    }

    /** The xsu client, with the FIFOs as its stdin and stdout; closing its stdin ends the command. */
    private class FifoProcess(private val p: Process, private val out: OutputStream, private val input: InputStream, private val fifo: File) : Process() {
        override fun getOutputStream(): OutputStream = out
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = p.errorStream
        override fun waitFor(): Int = p.waitFor()
        override fun exitValue(): Int = p.exitValue()
        override fun destroy() {
            runCatching { out.close() }
            p.destroy()
            fifo.delete()
        }
    }

    suspend fun exec(
        privilege: Privilege,
        command: String,
        timeoutMs: Long = PrivilegedShell.DEFAULT_TIMEOUT_MS,
    ): ShellResult {
        val shell = shellFor(privilege) ?: throw NoBackendException(privilege)
        val result = shell.exec(command, timeoutMs)
        if (!result.ok) {
            Log.w(
                TAG,
                "${shell.kind} rc=${result.exitCode} timedOut=${result.timedOut} " +
                    "cmd=${command.take(120).replace('\n', ' ')} out=${result.output.take(500)}",
            )
        }
        return result
    }

    companion object {
        private const val TAG = "PocketHingeShell"

        /** About 2 minutes: every 2 s for the first 30 s, then every 10 s for 90 s. */
        val LATE_WAITS: List<Long> = List(15) { 2_000L } + List(9) { 10_000L }
    }
}

/**
 * Right after a restart AYANEO's xsu is refused until its firmware relaxes SELinux, a moment after Hinge
 * starts, and Shizuku may start later still: [probe] after each of [waits] until it answers. False once
 * they run out, so a device without any shell is not probed for ever.
 */
suspend fun awaitLateShell(waits: List<Long> = ShellManager.LATE_WAITS, probe: suspend () -> Boolean): Boolean {
    for (w in waits) {
        delay(w)
        if (probe()) return true
    }
    return false
}
