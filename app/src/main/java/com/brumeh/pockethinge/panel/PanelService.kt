package com.brumeh.pockethinge.panel

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.brumeh.pockethinge.MainActivity
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.keyboard.HingeIme
import com.brumeh.pockethinge.nuts.NutsState
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The user's switch for the panel; starts and stops [PanelService]. */
class Panel(private val context: Context, private val shell: ShellManager) {
    private val prefs = context.getSharedPreferences("panel", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean(KEY_ON, false))
    val on: StateFlow<Boolean> = _on.asStateFlow()

    fun set(on: Boolean) {
        prefs.edit { putBoolean(KEY_ON, on) }
        _on.value = on
        sync()
    }

    /** Runs the service while the switch is on (Hinge's start calls this too). */
    fun sync() {
        val i = Intent(context, PanelService::class.java)
        if (_on.value && shell.status.value.hasShell) runCatching { context.startForegroundService(i) } else context.stopService(i)
    }

    private companion object {
        const val KEY_ON = "on"
    }
}

enum class Sheet { NONE, SCREENS, MORE, CONFIRM_SWAP, CONFIRM_OFF }

/** Everything the panel draws; each value is text already, so a tick changes only what it touches. */
data class PanelState(
    val touch: Boolean = false,
    val sheet: Sheet = Sheet.NONE,
    val app: String = "",
    val clock: String = "",
    val fps: String = "–",
    val target: Int? = null,
    val word: PanelLogic.Word? = null,
    val nutsLine: PanelLogic.NutsLine = PanelLogic.NutsLine.NONE,
    val mode: String? = null,
    val watts: String = "–",
    val temp: String = "–",
    val hot: Boolean = false,
    val tempAlert: Boolean = false,
    val battery: String = "–",
    val timeLeft: String? = null,
    val batteryAlert: Boolean = false,
    val controller: PadScreen? = null,
    val shotDone: Boolean = false,
    val reopen: String = "",
    val topPct: Int? = null,
    val bottomPct: Int? = null,
    val root: Boolean = false,
)

/**
 * The bottom panel: a window over AYANEO's launcher on the bottom screen that never takes focus, so
 * the game on top keeps the pad. It shows only by [PanelLogic.shows]; Glance until a touch, which
 * only wakes it; back to Glance 10 s after the last touch. A foreground service, so it outlives the
 * app's pages and offers Show again in its notification after Hide.
 */
class PanelService : Service(), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

    private val app get() = application as PocketHingeApp
    private val _state = MutableStateFlow(PanelState())
    private var window: Pair<WindowManager, ComposeView>? = null
    private var hiddenFor: String? = null
    private var topApp: String? = null
    private var lastTouch = 0L
    private var nutsJob: Job? = null

    /** Keep / Undo on the top screen while the bottom is dark (turned off from here). */
    private val countdown by lazy {
        TopCountdown(this, app.screenOff.state, keep = { app.screenOff.keep() }, undo = { lifecycleScope.launch { app.screenOff.bothOn() } })
    }
    private var wordAt = 0L
    private var tempSince = 0L
    private var batterySince = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.CREATED
        lifecycleScope.launch { loop() }
        lifecycleScope.launch { HingeIme.showing.collect { evaluateSoon() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                hiddenFor = null
                evaluateSoon()
            }
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.panel_switch), NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val show = PendingIntent.getService(this, 1, Intent(this, PanelService::class.java).setAction(ACTION_SHOW), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.panel_switch))
            .setContentText(getString(R.string.panel_switch_desc))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.panel_show), show).build())
            .setOngoing(true)
            .build()
        startForeground(3, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        return START_STICKY
    }

    override fun onDestroy() {
        countdown.remove()
        removeWindow()
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private var poke = MutableStateFlow(0)

    private fun evaluateSoon() = poke.update { it + 1 }

    /** Every 2 s (or at once when poked): what the screens hold, then show or hide; Glance after 10 s. */
    private suspend fun loop() {
        val pm = getSystemService(PowerManager::class.java)
        while (currentCoroutineContextActive()) {
            val awake = pm.isInteractive
            val snap = if (awake) readSnap() else null
            val top = snap?.topApp
            if (top != topApp) {
                topApp = top
                hiddenFor = null // Hide lasts until the app on top changes.
            }
            val show = awake && PanelLogic.shows(
                on = app.panel.on.value,
                overlay = Settings.canDrawOverlays(this),
                snap = snap,
                hiddenFor = hiddenFor,
                screenOff = app.screenOff.state.value.mode != ScreenOffMode.NONE,
                keysShowing = HingeIme.showing.value,
            )
            if (show) {
                if (window == null) addWindow()
                refreshLocal(top)
                if (_state.value.touch && _state.value.sheet == Sheet.NONE && SystemClock.elapsedRealtime() - lastTouch > QUIET_AFTER_MS) {
                    _state.update { it.copy(touch = false) }
                }
            } else {
                removeWindow()
            }
            val seen = poke.value
            for (i in 0 until 20) {
                delay(100)
                if (poke.value != seen) break
            }
        }
    }

    private fun currentCoroutineContextActive() = lifecycleScope.isActive

    private suspend fun readSnap(): Screensnap? {
        val shell = app.shell
        if (!shell.status.value.hasShell) return null
        val r = runCatching { shell.exec(shell.readPrivilege, PanelLogic.SNAP_COMMAND) }.getOrNull() ?: return null
        val (tasks, windows) = r.output.split(PanelLogic.SPLIT).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        return PanelLogic.snap(tasks, windows, packageName)
    }

    /** The values Hinge reads itself: app name, clock, battery, controller, brightness. */
    private suspend fun refreshLocal(top: String?) {
        val bm = getSystemService(BatteryManager::class.java)
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val minutes = getSystemService(PowerManager::class.java).batteryDischargePrediction?.toMinutes()
            ?.takeIf { !bm.isCharging }
        val now = SystemClock.elapsedRealtime()
        val (batOn, batSince) = PanelLogic.alert(_state.value.batteryAlert, pct in 0..PanelLogic.BATTERY_LOW, batterySince, now)
        batterySince = batSince
        _state.update {
            it.copy(
                app = top?.let { p -> app.placement.label(p) } ?: "",
                clock = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date()),
                battery = if (pct in 0..100) "$pct %" else "–",
                timeLeft = PanelLogic.timeLeft(minutes),
                batteryAlert = batOn,
                controller = app.controller.state.value,
                root = app.shell.status.value.hasRoot,
            )
        }
    }

    private fun onNuts(n: NutsState) {
        val now = SystemClock.elapsedRealtime()
        val live = (n as? NutsState.Connected)?.live
        val temp = live?.cpuTemp ?: live?.tempMax
        val hot = live?.hot == true
        val (tOn, tSince) = PanelLogic.alert(_state.value.tempAlert, hot || (temp ?: 0.0) >= PanelLogic.CPU_HOT, tempSince, now)
        tempSince = tSince
        val next = live?.let { PanelLogic.word(it) }
        val (word, at) = if (next == null) null to now else PanelLogic.dwell(_state.value.word, wordAt, next, now)
        wordAt = at
        _state.update {
            it.copy(
                fps = live?.fps?.let { f -> "%d".format(f.toInt()) } ?: "–",
                target = live?.fpsTarget?.takeIf { t -> t > 0 && live.autoOn && word != PanelLogic.Word.WAITING },
                word = word,
                nutsLine = PanelLogic.nutsLine(n),
                mode = live?.mode,
                watts = live?.watts?.let { w -> live.powerLimitW?.let { l -> "%.1f / %d".format(w, l.toInt()) } ?: "%.1f".format(w) } ?: "–",
                temp = temp?.let { t -> "%d".format(t.toInt()) } ?: "–",
                hot = hot,
                tempAlert = tOn,
            )
        }
    }

    private fun addWindow() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(BOTTOM) ?: return
        val wc = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = wc.getSystemService(WindowManager::class.java)
        val view = ComposeView(wc).apply {
            setViewTreeLifecycleOwner(this@PanelService)
            setViewTreeSavedStateRegistryOwner(this@PanelService)
            setContent { PanelContent(_state, actions) }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        if (runCatching { wm.addView(view, lp) }.isFailure) return
        window = wm to view
        registry.currentState = Lifecycle.State.RESUMED
        _state.update { it.copy(touch = false, sheet = Sheet.NONE) }
        nutsJob = lifecycleScope.launch { app.nuts.follow(SystemClock::elapsedRealtime, ::onNuts) }
    }

    private fun removeWindow() {
        nutsJob?.cancel()
        nutsJob = null
        window?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        window = null
        if (registry.currentState.isAtLeast(Lifecycle.State.STARTED)) registry.currentState = Lifecycle.State.CREATED
    }

    /** What the panel's controls do. Pocket Nuts, Pocket Bolts and Hinge open on the top screen. */
    private val actions = object : PanelActions {
        override fun touched(wake: Boolean) {
            lastTouch = SystemClock.elapsedRealtime()
            if (wake) {
                _state.update { it.copy(touch = true) }
                lifecycleScope.launch { readBrightness() }
            }
        }

        override fun screenshot() {
            lifecycleScope.launch {
                val saved = app.screenshots.take(around = { capture ->
                    // Never in a bottom shot: hidden for the capture only.
                    // Views only on the main thread: the capture itself runs on the shell's.
                    withContext(Dispatchers.Main) { window?.second?.visibility = android.view.View.INVISIBLE }
                    delay(50)
                    try { capture() } finally { withContext(Dispatchers.Main + NonCancellable) { window?.second?.visibility = android.view.View.VISIBLE } }
                })
                if (saved != null) {
                    _state.update { it.copy(shotDone = true) }
                    delay(1_500)
                    _state.update { it.copy(shotDone = false) }
                }
            }
        }

        override fun swap() {
            lifecycleScope.launch {
                val s = app.placement.screens() ?: return@launch
                val plan = Placement.swap(s)
                if (plan.reopens.isEmpty()) app.placement.swap(plan)
                else _state.update { it.copy(sheet = Sheet.CONFIRM_SWAP, reopen = plan.reopens.joinToString(", ") { r -> app.placement.label(r.first.pkg) }) }
            }
        }

        override fun swapConfirmed() {
            _state.update { it.copy(sheet = Sheet.NONE) }
            lifecycleScope.launch { app.placement.screens()?.let { app.placement.swap(Placement.swap(it)) } }
        }

        override fun controller() {
            lifecycleScope.launch {
                val next = if (app.controller.state.value == PadScreen.TOP) PadScreen.FOLLOW else PadScreen.TOP
                app.controller.set(next)
                _state.update { it.copy(controller = app.controller.state.value) }
            }
        }

        override fun sheet(s: Sheet) = _state.update { it.copy(sheet = s) }

        override fun bright(top: Boolean, pct: Int) {
            _state.update { if (top) it.copy(topPct = pct) else it.copy(bottomPct = pct) }
            lifecycleScope.launch {
                if (top) app.topBright.set(Bright.topValue(pct)) else app.bottomBright.set(Bright.toValue(pct).toString())
            }
        }

        override fun bottomOff() {
            _state.update { it.copy(sheet = Sheet.NONE) }
            lifecycleScope.launch { if (app.screenOff.turnOff(ScreenOffMode.BOTTOM)) countdown.show(lifecycleScope) }
        }

        override fun open(pkg: String) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
            runCatching { startActivity(launch, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
            _state.update { it.copy(sheet = Sheet.NONE) }
        }

        override fun installed(pkg: String) = packageManager.getLaunchIntentForPackage(pkg) != null

        override fun hide() {
            hiddenFor = topApp
            removeWindow()
        }
    }

    private suspend fun readBrightness() {
        val top = Bright.topPct(app.topBright.current())
        val bottom = app.bottomBright.current().toIntOrNull()?.let { Bright.toPct(it) }
        _state.update { it.copy(topPct = top, bottomPct = bottom) }
    }

    companion object {
        const val ACTION_SHOW = "show"
        private const val CHANNEL = "panel"
        private const val BOTTOM = 2
        const val QUIET_AFTER_MS = 10_000L
    }
}

interface PanelActions {
    /** Any touch-down; [wake]: it was the first one, in Glance (it does nothing else). */
    fun touched(wake: Boolean)
    fun screenshot()
    fun swap()
    fun swapConfirmed()
    fun controller()
    fun sheet(s: Sheet)
    fun bright(top: Boolean, pct: Int)
    fun bottomOff()
    fun open(pkg: String)
    fun installed(pkg: String): Boolean
    fun hide()
}
