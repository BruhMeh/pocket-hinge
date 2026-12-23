package com.brumeh.pockethinge.screens

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.provider.Settings
import com.brumeh.pockethinge.BuildConfig
import com.brumeh.pockethinge.MainActivity
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.safety.currentOrNull
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which screen is off; AYANEO's own modes in `global dual_display_mode`. */
enum class ScreenOffMode(val value: String) {
    NONE("1"), BOTTOM("3"), TOP("4");

    companion object {
        fun of(value: String?) = entries.firstOrNull { it.value == value?.trim() } ?: NONE
    }
}

data class ScreenOffState(
    val mode: ScreenOffMode = ScreenOffMode.NONE,
    /** Seconds left before both screens come back unless the user keeps it; null once kept or both on. */
    val countdown: Int? = null,
)

/** The shell commands, pure so they are checked in tests. */
object ScreenModes {
    const val KEY = "dual_display_mode"
    const val EVENT_REPORT = "/sys/bus/i2c/devices/2-005d/event_report"
    const val SECONDS = 15

    /**
     * Both screens on. Leaving the bottom-only mode leaves the top panel at half brightness (firmware):
     * writing the brightness setting to another value and back makes the framework set the panel again.
     */
    fun bothOn() =
        "settings put global $KEY 1; sleep 1; b=\$(settings get system screen_brightness); " +
            "settings put system screen_brightness \$((b % 254 + 1)); settings put system screen_brightness \$b; " +
            // After [wakeFix] AYANEO's switch back leaves the bottom's touch off: on again (root; shell can't, harmless).
            "{ echo 1 > $EVENT_REPORT; } 2>/dev/null; true"

    fun set(mode: ScreenOffMode) = if (mode == ScreenOffMode.NONE) bothOn() else "settings put global $KEY ${mode.value}"

    /**
     * After a wake in the top-only mode the firmware turns the dark bottom panel's touch on again and
     * maps it onto the top screen. Root turns the panel's touch reporting off again; without root the
     * mode is written again, which does the same.
     */
    fun wakeFix(root: Boolean) =
        if (root) "echo 0 > $EVENT_REPORT" else "settings put global $KEY 1; settings put global $KEY ${ScreenOffMode.BOTTOM.value}"

    /**
     * A screen off with root: its panel powered off through SurfaceFlinger and its touch stopped
     * ([PanelPowerCli]), AYANEO's mode left as it is. Every mode change makes the system reopen all
     * input devices with new ids, and a running emulator then loses the pad; this way nothing is
     * reopened. The ledger values, one per panel.
     */
    const val POWER_BOTTOM = "power-bottom"
    const val POWER_TOP = "power-top"

    /** The copy the commands run from: it outlives an uninstall, so the watchdog can still turn the panel on. */
    const val APK = "/data/local/tmp/pockethinge-panel.apk"

    fun powerValue(mode: ScreenOffMode) = if (mode == ScreenOffMode.TOP) POWER_TOP else POWER_BOTTOM

    private fun panel(mode: ScreenOffMode) = if (mode == ScreenOffMode.TOP) "top" else "bottom"

    private fun cli(action: String, mode: ScreenOffMode, id: Long, apk: String = APK) =
        "CLASSPATH=$apk app_process /system/bin ${PanelPowerCli::class.java.name} $action ${panel(mode)} $id"

    /** A panel command that fails takes its copy away with it (the mode switch follows, which needs none). */
    fun powerOff(mode: ScreenOffMode, id: Long, apk: String) =
        "cp '$apk' $APK && chmod 644 $APK && ${cli("off", mode, id)} || { r=\$?; rm -f $APK; (exit \$r); }"

    /** The internal panels as SurfaceFlinger lists them (`Display <id> (internal[, primary], …)`). */
    const val PANELS = "dumpsys SurfaceFlinger | grep -E '^Display [0-9]+ \\(internal'"

    /**
     * [PANELS]' output: the top and bottom panels' physical ids, or null unless there are exactly two
     * internal panels, one of them primary. The primary is the top: SurfaceFlinger's primary display is
     * the physical panel the system boots on; AYANEO's top-off mode moves the logical display 0 onto the
     * bottom panel but not SurfaceFlinger's primary, so this holds in any mode.
     */
    fun panelIds(out: String?): Pair<Long, Long>? {
        val panels = out.orEmpty().lines().mapNotNull { l ->
            Regex("""^Display (\d+) \(internal(, primary)?""").find(l.trim())?.let { it.groupValues[1].toLongOrNull()?.let { id -> id to it.groupValues[2].isNotEmpty() } }
        }.distinctBy { it.first }
        if (panels.size != 2) return null
        val top = panels.singleOrNull { it.second }?.first ?: return null
        return top to panels.first { it.first != top }.first
    }

    /**
     * The copy is moved aside first, which also ends a [holdAfterWake] still running. Without the copy:
     * another runner has it (the watchdog and a restarted Hinge both turn the panel on after a kill), so
     * its power-on is awaited for 3 s; only a panel still off then (the copy removed by hand) gets a
     * sleep and wake, which makes the framework power both panels on. Also both on through the mode if
     * something else (AYANEO's panel) has switched it since.
     */
    fun powerOn(mode: ScreenOffMode, id: Long) =
        // No copy: app_process would only crash at start (a tombstone each time); straight to the wait.
        "mv $APK $APK.on 2>/dev/null; [ -f $APK.on ] && ${cli("on", mode, id, "$APK.on")} || { " +
            "i=0; while [ \$i -lt 12 ] && [ \"\$(${powerMode(id)})\" != powerMode=On ]; do sleep 0.25; i=\$((i+1)); done; " +
            "[ \"\$(${powerMode(id)})\" = powerMode=On ] || { echo 1 > $EVENT_REPORT; input keyevent SLEEP; sleep 1; input keyevent WAKEUP; }; }; " +
            "rm -f $APK.on; [ \"\$(settings get global $KEY)\" = 1 ] || { ${bothOn()}; }"

    /** The panel's power mode as SurfaceFlinger has it: a `powerMode=On|Off|…` line. */
    fun powerMode(id: Long) =
        "dumpsys SurfaceFlinger | grep -A3 '^Display $id (internal' | grep -o 'powerMode=[A-Za-z]*'"

    /** [powerMode]'s output: true off, false on, null unreadable. */
    fun isOff(out: String?): Boolean? = when (out?.trim()?.substringAfter("powerMode=")) {
        "Off" -> true
        "On" -> false
        else -> null
    }

    /**
     * Hinge's panel off is still on: AYANEO's [mode] is both-on and SurfaceFlinger has the panel off. A
     * power mode that can't be read (null) counts as off: turning a lit panel on is harmless, leaving one off is not.
     */
    inline fun stillOff(mode: String, off: () -> Boolean?) = ScreenOffMode.of(mode) == ScreenOffMode.NONE && (off() ?: true)

    /**
     * After a wake the framework powers the panels on again (the bottom 2–5 s in): for 10 s, once
     * SurfaceFlinger reads the panel on, it goes off again.
     */
    fun holdAfterWake(mode: ScreenOffMode, id: Long) =
        "i=0; while [ \$i -lt 40 ] && [ -f $APK ]; do if [ \"\$(${powerMode(id)})\" = powerMode=On ]; then ${cli("off", mode, id)}; break; fi; " +
            "sleep 0.25; i=\$((i+1)); done"

    /**
     * [out] without the stack trace AYANEO's firmware prints at every app_process start (a harmless
     * NumberFormatException from its property hook), so a pasted report stays short. Other errors stay.
     */
    fun withoutStartupTrace(out: String): String {
        val kept = mutableListOf<String>()
        var inTrace = false
        for (line in out.lines()) {
            if (line.trim() == "java.lang.NumberFormatException: For input string: \"\"") { inTrace = true; continue }
            if (inTrace && line.trimStart().startsWith("at ")) continue
            inTrace = false
            kept += line
        }
        return kept.joinToString("\n")
    }

    /**
     * A screen command in a line for a pasted report: the panel command's action, panel and id (the shell
     * around it is the same every time), anything else cut to 100 characters.
     */
    fun brief(cmd: String): String =
        Regex("""PanelPowerCli (\w+ \w+(?: \d+)?)""").find(cmd)?.let { "panel ${it.groupValues[1]}" } ?: cmd.take(100)

    /** At start, both screens on: a kept entry whose value to go back to is both on is a screen off that already ended. */
    fun endedAtStart(before: String?) = before != null && modeOf(before) == ScreenOffMode.NONE

    /** The screen a ledger value turns off: AYANEO's mode, or a panel powered off. */
    fun modeOf(value: String?) = when (value?.trim()) {
        POWER_BOTTOM -> ScreenOffMode.BOTTOM
        POWER_TOP -> ScreenOffMode.TOP
        else -> ScreenOffMode.of(value)
    }
}

/**
 * One screen off, through its panel's power with root ([ScreenModes.POWER_BOTTOM], [ScreenModes.POWER_TOP]),
 * else through AYANEO's modes; never without a way back: a 15 s countdown that turns both back on unless the user keeps it; Both screens on in
 * Hinge (on the screen that stays on) and in a notification; and, as a temporary state, the root
 * watchdog turns both on within 5 s if Hinge's process is gone (the next start does without root).
 * On the ledger too, so a crash, Put everything back and an uninstall restore it.
 */
class ScreenOff(private val context: Context, private val shell: ShellManager, private val safety: Safety) : Guarded {
    override val id = ID
    override val label = R.string.scr_off_title
    override val reapplyOnWake = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var timer: Job? = null
    private val _state = MutableStateFlow(ScreenOffState())
    val state: StateFlow<ScreenOffState> = _state.asStateFlow()

    override suspend fun current(): String = withContext(Dispatchers.IO) {
        val mode = (com.brumeh.pockethinge.safety.SettingRead.get(context, shell, "global", ScreenModes.KEY) ?: throw com.brumeh.pockethinge.safety.Unreadable("global ${ScreenModes.KEY}")).value.orEmpty()
        val p = powered
        val off = p != null && shell.status.value.hasRoot && ScreenModes.stillOff(mode) {
            // During the hold after a wake the framework has the panel on for a moment: still Hinge's off.
            // No ids stored: a panel powered off by 0.9.3, which used its own ids.
            val id = idOf(p) ?: PanelPowerCli.oldId(p == ScreenOffMode.TOP)
            if (holding) true else ScreenModes.isOff(runCatching { shell.exec(Privilege.ROOT, ScreenModes.powerMode(id)) }.getOrNull()?.takeIf { it.ok }?.output)
        }
        if (off && p != null) ScreenModes.powerValue(p) else mode
    }

    /** The crash handler: AYANEO's mode setting with the app's own grant. */
    override fun writeDirect(value: String): Boolean {
        // A powered-off panel needs root: the watchdog and the next start turn it on.
        if (powered != null) return false
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching { Settings.Global.putString(context.contentResolver, ScreenModes.KEY, value.ifEmpty { "1" }) }.getOrDefault(false)
    }

    /** Root when there is root: both on also turns the bottom's touch reporting back on. */
    override suspend fun write(value: String): Boolean {
        val power = value == ScreenModes.POWER_BOTTOM || value == ScreenModes.POWER_TOP
        if (!shell.status.value.hasShell) return false
        val cmd = shellCommand(value)
        val via = runCatching { shell.shellFor(shell.readPrivilege)?.kind }.getOrNull()
        val run = runCatching { shell.exec(shell.readPrivilege, cmd) }
        // For Copy diagnostics: which shell ran the last screen command, what it was and what it said (stdout and stderr).
        val entry = "via $via: " + ScreenModes.brief(cmd) + "\n" + run.fold(
            // The end: AYANEO's harmless start-up trace from app_process comes first, the result last.
            { r -> "exit ${r.exitCode}${if (r.timedOut) " (timed out)" else ""}\n${ScreenModes.withoutStartupTrace(r.output).trim().takeLast(200)}" },
            { e -> "failed: ${e.javaClass.simpleName}: ${e.message?.take(200)}" },
        )
        // The last three, newest first: a failed panel command stays visible behind the mode switch that followed it.
        lastRun = (listOf(entry) + lastRun.orEmpty().split(RUN_SEPARATOR).filter { it.isNotBlank() }).take(3).joinToString(RUN_SEPARATOR)
        val ok = run.getOrNull()?.ok == true
        if (ok) {
            if (power) powered = ScreenModes.modeOf(value) else if (ScreenOffMode.of(value) == ScreenOffMode.NONE) powered = null
        }
        return ok
    }

    override fun shellCommand(value: String): String {
        val p = powered
        return when {
            value == ScreenModes.POWER_BOTTOM || value == ScreenModes.POWER_TOP ->
                idOf(ScreenModes.modeOf(value))?.let { ScreenModes.powerOff(ScreenModes.modeOf(value), it, context.applicationInfo.sourceDir) } ?: "false"
            // Leaving a powered-off panel: AYANEO's mode was never changed. A panel powered off by 0.9.3 kept no id.
            p != null && ScreenOffMode.of(value) == ScreenOffMode.NONE -> ScreenModes.powerOn(p, idOf(p) ?: PanelPowerCli.oldId(p == ScreenOffMode.TOP))
            else -> ScreenModes.set(ScreenOffMode.of(value.ifEmpty { "1" }))
        }
    }

    private val prefs = context.getSharedPreferences("screens", Context.MODE_PRIVATE)

    /** [afterWake] is holding the powered-off bottom off again. */
    @Volatile private var holding = false

    /**
     * The panels' physical ids (top, bottom) as read when a screen last went off, kept across a restart for
     * the commands that turn it back on. They differ between units.
     */
    private var ids: Pair<Long, Long>?
        get() = prefs.getString(KEY_IDS, null)?.split(',')?.let { p -> p.getOrNull(0)?.toLongOrNull()?.let { t -> p.getOrNull(1)?.toLongOrNull()?.let { b -> t to b } } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_IDS) else putString(KEY_IDS, "${v.first},${v.second}") }.apply()

    private fun idOf(mode: ScreenOffMode) = ids?.let { if (mode == ScreenOffMode.TOP) it.first else it.second }

    /** The last screen commands and their results, newest first, for Copy diagnostics. */
    var lastRun: String?
        get() = prefs.getString(KEY_LAST, null)
        private set(v) = prefs.edit().putString(KEY_LAST, v).apply()

    /**
     * The panels' ids now. A debug build reads "top,bottom" from [TEST_IDS] in its files instead, if there:
     * wrong ids check the fallback to the mode switch.
     */
    private suspend fun readIds(): Pair<Long, Long>? {
        if (BuildConfig.DEBUG) java.io.File(context.filesDir, TEST_IDS).takeIf { it.exists() }?.readText()?.trim()?.let { t ->
            return ScreenModes.panelIds("Display ${t.substringBefore(',')} (internal, primary\nDisplay ${t.substringAfter(',')} (internal")
        }
        return ScreenModes.panelIds(runCatching { shell.exec(Privilege.ROOT, ScreenModes.PANELS) }.getOrNull()?.output)
    }

    /** The panel Hinge powered off (root route), kept across a restart; null when none. */
    private var powered: ScreenOffMode?
        get() = prefs.getString(KEY_POWERED, null)?.let { n -> ScreenOffMode.entries.firstOrNull { it.name == n } }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_POWERED) else putString(KEY_POWERED, v.name) }.apply()

    override fun describe(value: String) = when (ScreenModes.modeOf(value)) {
        ScreenOffMode.NONE -> R.string.scr_off_none
        ScreenOffMode.BOTTOM -> R.string.scr_off_bottom_state
        ScreenOffMode.TOP -> R.string.scr_off_top_state
    }

    /**
     * Reads the mode now (AYANEO's panel may have changed it). At [start], after Safety ended what a
     * process that is gone left: a panel kept as powered off but found on gets its touch back, and an
     * entry whose value to go back to is both on has nothing left to put back (the watchdog or the start
     * already did), so it goes, and with it the Safety row and the uninstall watchdog.
     */
    suspend fun refresh(start: Boolean = false) {
        // Unreadable: nothing is known, so nothing is changed or put back.
        val m = ScreenModes.modeOf(currentOrNull() ?: return)
        // Its touch may still be off: the power-on (harmless on a lit panel) also forgets it.
        if (start && m == ScreenOffMode.NONE && powered != null) write(ScreenOffMode.NONE.value)
        if (start && m == ScreenOffMode.NONE && ScreenModes.endedAtStart(safety.ledger.before(ID))) safety.putBack(this)
        _state.update { if (m == ScreenOffMode.NONE) ScreenOffState() else it.copy(mode = m) }
    }

    suspend fun turnOff(mode: ScreenOffMode): Boolean {
        if (mode == ScreenOffMode.NONE || !shell.status.value.hasShell) return false
        if (!safety.beforeWrite(this)) return false
        // With root the panel's power first; if that does not take (ids not found, the command failed), AYANEO's
        // mode switch as without root. The ledger keeps the value of the route that took.
        var value = mode.value
        val read = if (shell.status.value.hasRoot) readIds() else null
        if (read != null) {
            ids = read
            val power = ScreenModes.powerValue(mode)
            if (write(power) && currentOrNull() == power) value = power
            else if (powered != null) write(ScreenOffMode.NONE.value)
        }
        if (value == mode.value && !(write(value) && currentOrNull() == value)) return false
        safety.wrote(this, value)
        safety.setTemporary(ID, shellCommand(ScreenOffMode.NONE.value))
        _state.value = ScreenOffState(mode, ScreenModes.SECONDS)
        context.startForegroundService(Intent(context, ScreenOffService::class.java))
        timer?.cancel()
        timer = scope.launch {
            for (s in ScreenModes.SECONDS downTo 1) {
                _state.update { it.copy(countdown = s) }
                delay(1_000)
            }
            // Not cancelled by bothOn(): this job is the timer.
            timer = null
            bothOn()
        }
        return true
    }

    /** Keep: the countdown stops; Both screens on stays in Hinge and the notification. */
    fun keep() {
        timer?.cancel()
        _state.update { it.copy(countdown = null) }
    }

    suspend fun bothOn(): Boolean {
        timer?.cancel()
        // A panel Hinge powered off that the framework powered on again (a wake) still has its touch off,
        // and the ledger then reads both on: the power-on runs all the same (it is harmless on a lit panel).
        val touch = powered != null && write(ScreenOffMode.NONE.value)
        // Off from AYANEO's own panel: nothing on the ledger, both on all the same.
        val ok = if (safety.changed(this)) safety.putBack(this) else touch || write(ScreenOffMode.NONE.value)
        if (ok) {
            safety.setTemporary(ID, null)
            context.stopService(Intent(context, ScreenOffService::class.java))
            _state.value = ScreenOffState()
        }
        return ok
    }

    /** SCREEN_ON while the bottom is off: the firmware's dark bottom panel would tap the top screen. */
    suspend fun afterWake() {
        val mode = _state.value.mode
        if (mode == ScreenOffMode.NONE || !shell.status.value.hasShell) return
        val root = shell.status.value.hasRoot
        val p = powered
        when {
            // With the top off, Hinge's own screen is the dark one: a wake (power pressed twice) is a way back.
            root && p == ScreenOffMode.TOP -> bothOn()
            root && p == ScreenOffMode.BOTTOM -> {
                holding = true
                try {
                    idOf(p)?.let { id -> runCatching { shell.exec(Privilege.ROOT, ScreenModes.holdAfterWake(p, id)) } }
                } finally {
                    holding = false
                }
                // A refresh during the wake (Hinge's page resuming) may have read the panel on: read it again.
                refresh()
            }
            mode == ScreenOffMode.BOTTOM -> runCatching { shell.exec(if (root) Privilege.ROOT else Privilege.SHELL, ScreenModes.wakeFix(root)) }
        }
    }

    /** The top's panel is off through its power (root route), so Hinge's page on it can't be seen. */
    fun topPoweredOff() = powered == ScreenOffMode.TOP && _state.value.mode == ScreenOffMode.TOP

    fun bothOnAsync() {
        scope.launch { bothOn() }
    }

    companion object {
        const val ID = "screen_off"
        private const val KEY_POWERED = "panel_powered_off"
        private const val KEY_IDS = "panel_ids"
        private const val KEY_LAST = "last_screen_command"
        private const val RUN_SEPARATOR = "\n---\n"
        /** Debug builds only: a file with "top,bottom" ids to use instead of SurfaceFlinger's. */
        const val TEST_IDS = "test_panel_ids"
    }
}

/** Keeps Hinge running while a screen is off and offers Both screens on in its notification. */
class ScreenOffService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as PocketHingeApp
        if (intent?.action == ACTION_ON) {
            app.screenOff.bothOnAsync()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.scr_off_title), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val on = PendingIntent.getService(this, 1, Intent(this, ScreenOffService::class.java).setAction(ACTION_ON), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(app.screenOff.describe(app.screenOff.state.value.mode.value)))
            .setContentText(getString(R.string.scr_off_notification))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.scr_both_on), on).build())
            .setOngoing(true)
            .build()
        startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        return START_NOT_STICKY
    }

    private companion object {
        const val CHANNEL = "screen_off"
        const val ACTION_ON = "both_on"
    }
}
