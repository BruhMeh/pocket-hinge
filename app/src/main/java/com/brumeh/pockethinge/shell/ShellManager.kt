package com.brumeh.pockethinge.shell

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    val xsu = XsuShell(context.cacheDir)
    val root = RootShell()
    val shizuku = ShizukuShell(context.applicationContext)

    private val _status = MutableStateFlow(BackendsStatus())
    val status: StateFlow<BackendsStatus> = _status.asStateFlow()

    /** For reads uid shell can do too: root when there is root, else Shizuku. */
    val readPrivilege: Privilege get() = if (_status.value.hasRoot) Privilege.ROOT else Privilege.SHELL

    /** [askRoot]: ask su again after it was denied; only for the user's explicit refresh. */
    suspend fun refresh(askRoot: Boolean = false): BackendsStatus {
        if (askRoot) root.forget()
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

    suspend fun shellFor(privilege: Privilege): PrivilegedShell? {
        if (xsu.isReady()) return xsu
        if (root.isReady()) return root
        // A root-started Shizuku (AYANEO's option) covers ROOT work too.
        if (shizuku.isReady() && (privilege == Privilege.SHELL || shizuku.isRoot())) return shizuku
        return null
    }

    /** A long-lived SHELL-level [command] with its stdin piped to us; null without a backend. */
    suspend fun spawn(command: String): Process? = when (shellFor(Privilege.SHELL)) {
        xsu -> runCatching { ProcessBuilder(XsuShell.XSU_PATH, command).start() }.getOrNull()
        root -> runCatching { ProcessBuilder("su", "-c", command).start() }.getOrNull()
        shizuku -> shizuku.spawn(arrayOf("sh", "-c", command))
        else -> null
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
    }
}
