package com.brumeh.pockethinge.apps

import android.content.Context
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.delay

/**
 * Runs [Placement]'s commands through the shell. Moving or closing a task changes no system
 * setting, so nothing goes to the Safety ledger.
 */
class AppPlacement(private val context: Context, private val shell: ShellManager) {
    private val pm = context.packageManager

    /** Null when the tasks cannot be read (no shell). */
    suspend fun screens(): Screens? {
        if (!shell.status.value.hasShell) return null
        val r = runCatching { shell.exec(shell.readPrivilege, "dumpsys activity activities") }.getOrNull() ?: return null
        if (!r.ok) return null
        return Placement.screens(Placement.parse(r.output), context.packageName)
    }

    /** [pkg]'s task on [display], if it has one there. */
    suspend fun task(pkg: String, display: Int): ScreenTask? {
        // The window comes to the front a moment before its task is listed.
        kotlinx.coroutines.delay(500)
        val r = runCatching { shell.exec(shell.readPrivilege, "dumpsys activity activities") }.getOrNull()?.takeIf { it.ok } ?: return null
        return Placement.parse(r.output)[display]?.firstOrNull { it.pkg == pkg }
    }

    /** [pkg]'s task and its display, wherever it runs; null when it doesn't. */
    suspend fun find(pkg: String): Pair<ScreenTask, Int>? {
        val r = runCatching { shell.exec(shell.readPrivilege, "dumpsys activity activities") }.getOrNull()?.takeIf { it.ok } ?: return null
        return Placement.parse(r.output).entries.firstNotNullOfOrNull { (d, tasks) -> tasks.firstOrNull { it.pkg == pkg }?.let { it to d } }
    }

    /** The app's name; a debug build says so, as it shares its name with the release one. */
    fun label(pkg: String): String =
        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) +
            if (pkg.endsWith(".debug")) " (debug)" else ""

    /** True when every move and reopen took. */
    suspend fun swap(plan: SwapPlan): Boolean {
        val moved = plan.moves.map { (t, d) -> run(Placement.moveCommand(t, d)) }
        val reopened = plan.reopens.map { (t, d) -> reopen(t, d) }
        return (moved + reopened).all { it }
    }

    suspend fun close(t: ScreenTask): Boolean = run(Placement.closeCommand(t))

    /** Closes [t]'s task and opens the app's launcher activity on [display] in a new task. */
    private suspend fun reopen(t: ScreenTask, display: Int): Boolean {
        val component = pm.getLaunchIntentForPackage(t.pkg)?.component?.flattenToShortString() ?: return false
        if (!run(Placement.closeCommand(t))) return false
        // The task has to be gone first, or the app opens on the display of its old task.
        delay(500)
        return run(Placement.launchCommand(component, display))
    }

    private suspend fun run(cmd: String) = runCatching { shell.exec(Privilege.SHELL, cmd).ok }.getOrDefault(false)
}
