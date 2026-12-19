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
import com.brumeh.pockethinge.MainActivity
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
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
    fun bothOn(topRaw: Int? = null) =
        "settings put global $KEY 1; sleep 1; b=\$(settings get system screen_brightness); " +
            "settings put system screen_brightness \$((b % 254 + 1)); settings put system screen_brightness \$b; " +
            // After [wakeFix] AYANEO's switch back leaves the bottom's touch off: on again (root; shell can't, harmless).
            "{ echo 1 > $EVENT_REPORT; } 2>/dev/null; " +
            // The framework picks its own top level for the setting; the one from before goes back (root).
            (topRaw?.let { Bright.settleThenWrite(it) } ?: "true")

    fun set(mode: ScreenOffMode, topRaw: Int? = null) = if (mode == ScreenOffMode.NONE) bothOn(topRaw) else "settings put global $KEY ${mode.value}"

    /**
     * After a wake in the top-only mode the firmware turns the dark bottom panel's touch on again and
     * maps it onto the top screen. Root turns the panel's touch reporting off again; without root the
     * mode is written again, which does the same.
     */
    fun wakeFix(root: Boolean) =
        if (root) "echo 0 > $EVENT_REPORT" else "settings put global $KEY 1; settings put global $KEY ${ScreenOffMode.BOTTOM.value}"

    /**
     * The bottom off with root: its backlight at 0 and its touch reporting off, AYANEO's mode left as
     * it is. Every mode change makes the system reopen all input devices with new ids, and a running
     * emulator then loses the pad; this way nothing is reopened. A wake turns the backlight on again.
     */
    const val DARK = "dark"
    fun dark() = "echo 0 > ${BottomBrightness.NODE}; echo 0 > $EVENT_REPORT"
    /** After a wake the firmware lights the bottom again about 1 s in: kept at 0 for 4 s. */
    fun darkAfterWake() =
        "echo 0 > $EVENT_REPORT; i=0; while [ \$i -lt 20 ]; do [ \"\$(cat ${BottomBrightness.NODE})\" = 0 ] || echo 0 > ${BottomBrightness.NODE}; " +
            "sleep 0.2; i=\$((i+1)); done"

    /** Also both on through the mode if something else (AYANEO's panel) has turned the bottom off since. */
    fun undark(raw: Int) =
        "echo $raw > ${BottomBrightness.NODE}; echo 1 > $EVENT_REPORT; [ \"\$(settings get global $KEY)\" = 1 ] || { ${bothOn()}; }"

    /**
     * Hinge's dark bottom is still on: AYANEO's [mode] is both-on and the backlight [node] reads 0. A node
     * that can't be read (null) counts as dark: lighting a lit screen is harmless, leaving a dark one is not.
     */
    inline fun stillDark(mode: String, node: () -> Int?) = ScreenOffMode.of(mode) == ScreenOffMode.NONE && (node() ?: 0) == 0

    /** The screen a ledger value turns off: AYANEO's mode, or [DARK]. */
    fun modeOf(value: String?) = if (value?.trim() == DARK) ScreenOffMode.BOTTOM else ScreenOffMode.of(value)
}

/**
 * One screen off through AYANEO's modes (the bottom with root: [ScreenModes.DARK]), never without a
 * way back: a 15 s countdown that turns both back on unless the user keeps it; Both screens on in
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
        val mode = Settings.Global.getString(context.contentResolver, ScreenModes.KEY).orEmpty()
        val dark = bottomRaw != null && shell.status.value.hasRoot && ScreenModes.stillDark(mode) {
            runCatching { shell.exec(Privilege.ROOT, "cat ${BottomBrightness.NODE}") }.getOrNull()?.takeIf { it.ok }?.output?.trim()?.toIntOrNull()
        }
        if (dark) ScreenModes.DARK else mode
    }

    /** The crash handler: AYANEO's mode setting with the app's own grant. */
    override fun writeDirect(value: String): Boolean {
        // The dark bottom needs root: the watchdog and the next start end it.
        if (bottomRaw != null) return false
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching { Settings.Global.putString(context.contentResolver, ScreenModes.KEY, value.ifEmpty { "1" }) }.getOrDefault(false)
    }

    /** Root when there is root: both on also turns the bottom's touch reporting back on. */
    override suspend fun write(value: String): Boolean {
        val undark = value != ScreenModes.DARK && bottomRaw != null
        val ok = shell.status.value.hasShell && runCatching { shell.exec(shell.readPrivilege, shellCommand(value)).ok }.getOrDefault(false)
        if (ok && undark) bottomRaw = null
        return ok
    }

    override fun shellCommand(value: String): String {
        val raw = bottomRaw
        return when {
            value == ScreenModes.DARK -> ScreenModes.dark()
            // Leaving the dark bottom: AYANEO's mode was never changed.
            raw != null && ScreenOffMode.of(value) == ScreenOffMode.NONE -> ScreenModes.undark(raw)
            else -> ScreenModes.set(ScreenOffMode.of(value.ifEmpty { "1" }), topRaw)
        }
    }

    private val prefs = context.getSharedPreferences("screens", Context.MODE_PRIVATE)

    /** The top panel's raw level before the screen went off (root only), kept across a restart. */
    private var topRaw: Int?
        get() = prefs.getInt(KEY_RAW, -1).takeIf { it >= 0 }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_RAW) else putInt(KEY_RAW, v) }.apply()

    /** The bottom backlight before it went dark (root route), kept across a restart; null when not dark. */
    private var bottomRaw: Int?
        get() = prefs.getInt(KEY_BOTTOM_RAW, -1).takeIf { it >= 0 }
        set(v) = prefs.edit().apply { if (v == null) remove(KEY_BOTTOM_RAW) else putInt(KEY_BOTTOM_RAW, v) }.apply()

    override fun describe(value: String) = when (ScreenModes.modeOf(value)) {
        ScreenOffMode.NONE -> R.string.scr_off_none
        ScreenOffMode.BOTTOM -> R.string.scr_off_bottom_state
        ScreenOffMode.TOP -> R.string.scr_off_top_state
    }

    /**
     * Reads the mode now (AYANEO's panel may have changed it). At [start], after Safety ended what a
     * process that is gone left: a bottom found lit makes the raw kept for it stale.
     */
    suspend fun refresh(start: Boolean = false) {
        val m = ScreenModes.modeOf(current())
        if (start && m == ScreenOffMode.NONE) bottomRaw = null
        _state.update { if (m == ScreenOffMode.NONE) ScreenOffState() else it.copy(mode = m) }
    }

    suspend fun turnOff(mode: ScreenOffMode): Boolean {
        if (mode == ScreenOffMode.NONE || !shell.status.value.hasShell) return false
        safety.beforeWrite(this)
        if (shell.status.value.hasRoot) {
            topRaw = runCatching { shell.exec(Privilege.ROOT, "cat ${Bright.TOP_NODE}") }.getOrNull()?.takeIf { it.ok }?.output?.trim()?.toIntOrNull()
            if (mode == ScreenOffMode.BOTTOM) {
                // Already dark (0) keeps the raw saved before: never 0 as the level to go back to.
                bottomRaw = runCatching { shell.exec(Privilege.ROOT, "cat ${BottomBrightness.NODE}") }.getOrNull()?.takeIf { it.ok }?.output?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: bottomRaw
            }
        }
        val value = if (mode == ScreenOffMode.BOTTOM && bottomRaw != null) ScreenModes.DARK else mode.value
        val ok = write(value) && current() == value
        if (!ok) {
            if (value == ScreenModes.DARK) write(ScreenOffMode.NONE.value)
            return false
        }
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
        // Off from AYANEO's own panel: nothing on the ledger, both on all the same.
        val ok = if (safety.changed(this)) safety.putBack(this) else write(ScreenOffMode.NONE.value)
        if (ok) {
            topRaw = null
            safety.setTemporary(ID, null)
            context.stopService(Intent(context, ScreenOffService::class.java))
            _state.value = ScreenOffState()
        }
        return ok
    }

    /** SCREEN_ON while the bottom is off: the firmware's dark bottom panel would tap the top screen. */
    suspend fun afterWake() {
        if (_state.value.mode != ScreenOffMode.BOTTOM || !shell.status.value.hasShell) return
        val root = shell.status.value.hasRoot
        // The dark bottom: the wake turned its backlight on again.
        val cmd = if (root && bottomRaw != null) ScreenModes.darkAfterWake() else ScreenModes.wakeFix(root)
        runCatching { shell.exec(if (root) Privilege.ROOT else Privilege.SHELL, cmd) }
    }

    fun bothOnAsync() {
        scope.launch { bothOn() }
    }

    companion object {
        const val ID = "screen_off"
        private const val KEY_RAW = "top_raw_before_off"
        private const val KEY_BOTTOM_RAW = "bottom_raw_before_off"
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
