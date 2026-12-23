package com.brumeh.pockethinge

import com.brumeh.pockethinge.safety.currentOrNull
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

    suspend fun build(app: PocketHingeApp): String = withContext(Dispatchers.IO) { scrub(text(app)) }

    private suspend fun text(app: PocketHingeApp): String = withContext(Dispatchers.IO) {
        val shell = app.shell
        val s = shell.status.value
        suspend fun run(cmd: String) = if (!s.hasShell) "(no shell access)"
        else runCatching { shell.exec(shell.readPrivilege, cmd).output.trim() }.getOrElse { "(failed: ${it.javaClass.simpleName})" }
        buildString {
            appendLine("Pocket Hinge diagnostics")
            appendLine("Hinge: ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Firmware: ${Build.DISPLAY} / ${Build.FINGERPRINT}")
            // The Ghost recorder's rounds, near the top: counts, places as a side and height, no app names.
            com.brumeh.pockethinge.touch.GhostReport.lines(com.brumeh.pockethinge.touch.GhostStore.load(app.filesDir)).forEach(::appendLine)
            appendLine("Access: xsu=${s.xsu} root=${s.root} shizuku=${s.shizuku} shizukuRoot=${s.shizukuRoot}; helper ${if (com.brumeh.pockethinge.apps.HingeHelper.instance != null) "on" else "off"}")
            appendLine("Shell used: ${runCatching { shell.shellFor(shell.readPrivilege)?.kind }.getOrNull()}")
            // Which root ran, as what: two root tools (AYANEO's xsu, Magisk's su) can run commands differently.
            appendLine(run("id; id -Z 2>/dev/null; echo mnt=\$(readlink /proc/self/ns/mnt); for b in xsu su; do echo \"\$b: \$(command -v \$b)\"; done; su -v 2>/dev/null; su -V 2>/dev/null"))
            val mode = com.brumeh.pockethinge.safety.SettingRead.get(app, shell, "global", ScreenModes.KEY)
            appendLine("dual_display_mode: ${mode?.let { it.value } ?: "(could not read)"} (prop ${run("getprop persist.tc.dual_display_mode")})")
            val panels = run(ScreenModes.PANELS)
            appendLine("Panels (top, bottom): ${ScreenModes.panelIds(panels) ?: "not found"}")
            appendLine("SurfaceFlinger:")
            appendLine(run("dumpsys SurfaceFlinger | grep -E -A3 '^Display [0-9]+ \\(internal' | grep -E '^Display|powerMode'"))
            appendLine(run("dumpsys SurfaceFlinger --display-id"))
            appendLine("Logical displays (logical id, physical):")
            appendLine(run("dumpsys display | grep 'mBaseDisplayInfo=' | grep -oE 'displayId [0-9]+|uniqueId \"[^\"]*\"' | paste -d ' ' - -"))
            appendLine("Screen off: state ${app.screenOff.state.value.mode}, now ${app.screenOff.currentOrNull() ?: "(could not read)"}")
            // Hidden settings the framework refused Hinge's own read of (read through the shell when there is one).
            appendLine("Settings Hinge could not read itself: ${com.brumeh.pockethinge.safety.SettingRead.unreadable.sorted().joinToString().ifEmpty { "none" }}")
            appendLine("Last screen commands (newest first):")
            append(app.screenOff.lastRun ?: "(none)")
        }
    }

    /**
     * The text goes into a public issue: any path in the user's storage (and so any file or folder name in it) or a
     * content link becomes "<user path>". Command output is the only part that could carry one.
     */
    fun scrub(text: String): String = USER_PATH.replace(text, "<user path>")

    private val USER_PATH = Regex("""(?:/storage|/sdcard|/mnt/user|/mnt/media_rw|/data/media|/data/user(?:_de)?|content:/)/\S*""")

    private const val ISSUE_FORM = "https://github.com/BruhMeh/pocket-hinge/issues/new?template="

    /**
     * Signed out, GitHub sends the link through its sign-in page, which drops (or fails on) links past
     * about 5000 characters; a longer report goes through the clipboard instead.
     */
    const val MAX_ISSUE_URL = 4000

    /** The GitHub bug form with title, model, version and the report filled in; the report left out past [MAX_ISSUE_URL]. */
    fun issueUrl(model: String, version: String, report: String): String {
        fun q(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val base = "${ISSUE_FORM}bug_report.yml&title=${q("Problem on $model")}&model=${q(model)}&version=${q(version)}"
        return "$base&report=${q("```\n${report.trimEnd()}\n```")}".takeIf { it.length <= MAX_ISSUE_URL } ?: base
    }

    /** Whether an app (a browser) can open the GitHub form; with none the button is hidden. */
    fun canOpenIssue(context: android.content.Context) =
        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(ISSUE_FORM)).resolveActivity(context.packageManager) != null

    /**
     * Opens the GitHub form filled in. True when the diagnostics are in the link; false when they were too long
     * and went to the clipboard instead, for the user to paste.
     */
    suspend fun openIssue(app: PocketHingeApp): Boolean {
        val report = build(app)
        val url = issueUrl("${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME, report)
        val inLink = "&report=" in url
        withContext(Dispatchers.Main) {
            if (!inLink) app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pocket Hinge diagnostics", report))
            app.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return inLink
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
