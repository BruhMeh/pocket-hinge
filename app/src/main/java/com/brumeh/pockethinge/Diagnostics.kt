package com.brumeh.pockethinge

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.provider.Settings
import com.brumeh.pockethinge.screens.ScreenModes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings › About › Copy diagnostics: what a report about the screens needs, as text, copied to the
 * clipboard (and kept in Hinge's own files). Versions, firmware, access, the panels' ids and power, AYANEO's
 * screen mode and the last screen command. Nothing personal: no accounts, no app list, no user paths.
 */
object Diagnostics {
    const val FILE = "diagnostics.txt"

    suspend fun build(app: PocketHingeApp): String = withContext(Dispatchers.IO) {
        val shell = app.shell
        val s = shell.status.value
        suspend fun run(cmd: String) = if (!s.hasShell) "(no shell access)"
        else runCatching { shell.exec(shell.readPrivilege, cmd).output.trim() }.getOrElse { "(failed: ${it.javaClass.simpleName})" }
        buildString {
            appendLine("Pocket Hinge diagnostics")
            appendLine("Hinge: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Firmware: ${Build.DISPLAY} / ${Build.FINGERPRINT}")
            appendLine("Access: xsu=${s.xsu} root=${s.root} shizuku=${s.shizuku} shizukuRoot=${s.shizukuRoot}; helper ${if (com.brumeh.pockethinge.apps.HingeHelper.instance != null) "on" else "off"}")
            appendLine("Shell used: ${runCatching { shell.shellFor(shell.readPrivilege)?.kind }.getOrNull()}")
            // Which root ran, as what: two root tools (AYANEO's xsu, Magisk's su) can run commands differently.
            appendLine(run("id; id -Z 2>/dev/null; echo mnt=\$(readlink /proc/self/ns/mnt); for b in xsu su; do echo \"\$b: \$(command -v \$b)\"; done; su -v 2>/dev/null; su -V 2>/dev/null"))
            appendLine("dual_display_mode: ${Settings.Global.getString(app.contentResolver, ScreenModes.KEY)} (prop ${run("getprop persist.tc.dual_display_mode")})")
            val panels = run(ScreenModes.PANELS)
            appendLine("Panels (top, bottom): ${ScreenModes.panelIds(panels) ?: "not found"}")
            appendLine("SurfaceFlinger:")
            appendLine(run("dumpsys SurfaceFlinger | grep -E -A3 '^Display [0-9]+ \\(internal' | grep -E '^Display|powerMode'"))
            appendLine(run("dumpsys SurfaceFlinger --display-id"))
            appendLine("Logical displays (logical id, physical):")
            appendLine(run("dumpsys display | grep 'mBaseDisplayInfo=' | grep -oE 'displayId [0-9]+|uniqueId \"[^\"]*\"' | paste -d ' ' - -"))
            appendLine("Screen off: state ${app.screenOff.state.value.mode}, now ${app.screenOff.current()}")
            appendLine("Last screen commands (newest first):")
            append(app.screenOff.lastRun ?: "(none)")
        }
    }

    /** Builds the text, copies it and keeps it in Hinge's files. */
    suspend fun copy(app: PocketHingeApp): String {
        val text = build(app)
        withContext(Dispatchers.IO) { runCatching { File(app.filesDir, FILE).writeText(text) } }
        withContext(Dispatchers.Main) {
            app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pocket Hinge diagnostics", text))
        }
        return text
    }
}
