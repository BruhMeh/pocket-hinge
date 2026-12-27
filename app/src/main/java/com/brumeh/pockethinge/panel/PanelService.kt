package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.safety.currentOrNull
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

    /** Seconds without a touch before Touch goes back to Glance: 5, 10 (default) or 30. */
    private val _quietAfter = MutableStateFlow(prefs.getInt(KEY_QUIET, 10))
    val quietAfter: StateFlow<Int> = _quietAfter.asStateFlow()

    fun setQuietAfter(s: Int) {
        prefs.edit { putInt(KEY_QUIET, s) }
        _quietAfter.value = s
    }

    /** Half the bottom backlight while quiet (root only), off by default. */
    private val _dim = MutableStateFlow(prefs.getBoolean(KEY_DIM, false))
    val dim: StateFlow<Boolean> = _dim.asStateFlow()

    fun setDim(on: Boolean) {
        prefs.edit { putBoolean(KEY_DIM, on) }
        _dim.value = on
    }

    /** Runs the service while the switch is on (Hinge's start calls this too). */
    fun sync() {
        val i = Intent(context, PanelService::class.java)
        if (_on.value && shell.status.value.hasShell) runCatching { context.startForegroundService(i) } else context.stopService(i)
    }

    private companion object {
        const val KEY_ON = "on"
        const val KEY_QUIET = "quiet_after"
        const val KEY_DIM = "dim"
    }
}

enum class Sheet { NONE, SCREENS, MORE, CONFIRM_SWAP, CONFIRM_OFF, SHOT_ONCE, CONFIRM_CONTROL }

enum class PanelTab { PANEL, GUIDE, PERFORMANCE }

/**
 * The Guide tab: the game's own links, notes and checklist; [picking] lists the games to choose
 * from; [web] is the link open in the panel, if any.
 */
data class GuideState(
    val key: String? = null,
    val name: String = "",
    val notes: com.brumeh.pockethinge.companion.GameNotes = com.brumeh.pockethinge.companion.GameNotes(),
    val picking: Boolean = false,
    val web: String? = null,
    /** The user's file open in the panel, if any. */
    val file: com.brumeh.pockethinge.companion.FileRef? = null,
    /** Adding or editing from the panel; NONE reads. */
    val editor: GuideEditor = GuideEditor.NONE,
    /** The editor's field as typed with the panel's keys. */
    val draft: String = "",
    /** The checklist item added last from the panel, marked "just added". */
    val justAdded: String? = null,
    /** Add › File: the guides folder's name and its files (with sizes); null folder = not chosen yet. */
    val folder: String? = null,
    val folderFiles: List<Pair<com.brumeh.pockethinge.companion.FileRef, Long>> = emptyList(),
    /** Edit: the row being renamed, and the row whose Remove asks now. */
    val target: GuideTarget? = null,
    val confirm: GuideTarget? = null,
    /** The game's saved guides (text and images), for reading offline. */
    val saved: List<com.brumeh.pockethinge.companion.SavedGuide> = emptyList(),
    /** The saved guide open in the panel: text in the reader, an image in the map viewer. */
    val reading: com.brumeh.pockethinge.companion.SavedGuide? = null,
    /** Save guide is at work, or failed, on this page URL. */
    val saving: String? = null,
    val saveFailed: String? = null,
)

/** Nuts' controls as Nuts reports them; [state] says whether they can be used. */
data class PerfState(
    val state: NutsState = NutsState.Unknown,
    val target: Int = 0,
    val mode: String? = null,
    val fan: String? = null,
    val overlay: String? = null,
    /** Nuts' clock control; false = AutoTDP and the fan do nothing until it is on. */
    val control: Boolean? = null,
    /** Nuts refused an overlay: it may not draw over other apps. */
    val overlayBlocked: Boolean = false,
    /** Nuts did not take the last change to the FPS target, mode, fan or its control. */
    val refused: Boolean = false,
) {
    /** These controls with one of Nuts' keys set to [value]. */
    fun with(key: String, value: String?) = when (key) {
        "fps" -> copy(target = value?.toIntOrNull() ?: 0)
        "mode" -> copy(mode = value)
        "fan" -> copy(fan = value)
        "overlay" -> copy(overlay = value)
        else -> this
    }

    fun value(key: String) = when (key) {
        "fps" -> target.toString()
        "mode" -> mode
        "fan" -> fan
        "overlay" -> overlay
        else -> null
    }
}

/** Everything the panel draws; each value is text already, so a tick changes only what it touches. */
data class PanelState(
    val touch: Boolean = false,
    /** The panel is on the top screen (the game is on the bottom): its top shape. */
    val onTop: Boolean = false,
    val sheet: Sheet = Sheet.NONE,
    val tab: PanelTab = PanelTab.PANEL,
    val perf: PerfState = PerfState(),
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
    /** Plugged in: Nuts gives no watts then, so the power row says so. */
    val charging: Boolean = false,
    val timeLeft: String? = null,
    val batteryAlert: Boolean = false,
    val controller: PadScreen? = null,
    val shotDone: Boolean = false,
    val reopen: String = "",
    val topPct: Int? = null,
    val bottomPct: Int? = null,
    val root: Boolean = false,
    val guide: GuideState = GuideState(),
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

    /** When the panel left the bottom with the top gone home: AYANEO's page is called if home still holds a while later. */
    private var freeSince: Long? = null

    /** The panel left the bottom while Hinge's own page was on top: AYANEO's page is called once the top goes home. */
    private var freeOwed = false
    private var topApp: String? = null

    /** The Nuts profile key of a PC game seen inside [topApp]; forgotten when the app changes. */
    @Volatile private var nutsKey: String? = null
    private var lastTouch = 0L
    private var nutsJob: Job? = null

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
        lifecycleScope.launch { app.touchpad.active.collect { evaluateSoon() } }
        lifecycleScope.launch { app.touchTests.active.collect { evaluateSoon() } }
        lifecycleScope.launch { app.companion.guidesFolder.collect { if (_state.value.guide.editor == GuideEditor.FILE) loadFolder() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW -> {
                hiddenFor = null
                evaluateSoon()
            }
            // Automation's panel=hide: as the Hide tab, until the app on top changes.
            ACTION_HIDE -> {
                hiddenFor = topApp
                removeWindow()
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
        // The switch went off or the service stops: the user's bottom level back at once.
        dimmedFrom?.let { (level, top) -> runCatching { kotlinx.coroutines.runBlocking { app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, PanelLogic.backlight(level, top)) } } }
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
            // The game, on whichever screen; the panel takes the other one.
            val top = snap?.game
            if (top != topApp) {
                topApp = top
                hiddenFor = null // Hide lasts until the app on top changes.
                nutsKey = null
                // The old app's number never shows under the new title: the dash at once, and Nuts' run and Hinge's
                // own count start over for the new app.
                fpsRun = null
                flips = null
                // A refusal belongs to the app it was made for.
                _state.update { it.copy(fps = PanelLogic.NO_FPS, perf = it.perf.copy(refused = false)) }
            }
            // The keys, the touchpad or a touch test take the panel's place while they are on.
            val keys = HingeIme.showing.value || app.touchpad.active.value || app.touchTests.active.value
            val show = awake && PanelLogic.shows(
                on = app.panel.on.value,
                // The helper's accessibility overlay needs no Display over other apps.
                overlay = Settings.canDrawOverlays(this) || com.brumeh.pockethinge.apps.HingeHelper.instance != null,
                snap = snap,
                hiddenFor = hiddenFor,
                screenOff = app.screenOff.state.value.mode != ScreenOffMode.NONE,
                keysShowing = keys,
            )
            if (show) {
                // The helper came or went since the window was made: made again with the right type.
                // Also when the helper connected again (an accessibility client such as UiAutomation unbinds
                // every service): the system removed the overlay made with the old connection.
                if (window != null && PanelLogic.newWindow(windowType, wantedType(), windowHelper === com.brumeh.pockethinge.apps.HingeHelper.instance)) removeWindow()
                // The app language changed: made again in the new one.
                if (window != null && windowLocales != appLocales()) removeWindow()
                // The game moved screens: the panel moves to the other one.
                if (window != null && windowDisplay != snap!!.panelDisplay) { undim(); removeWindow() }
                if (window == null) addWindow(snap!!.panelDisplay)
                refreshLocal(top)
                if (_state.value.perf.state !is NutsState.Connected) ownFps()
                // Quiet and the switch on: dimmed; touched or the switch off: the user's level.
                if (!_state.value.touch && app.panel.dim.value) dim() else undim()
                if (_state.value.tab == PanelTab.GUIDE) refreshGuide()
                // A guide being read stays up: no going quiet on the Guide tab.
                if (_state.value.touch && _state.value.sheet == Sheet.NONE && _state.value.tab != PanelTab.GUIDE && SystemClock.elapsedRealtime() - lastTouch > PanelLogic.quietMs(_state.value.tab, app.panel.quietAfter.value)) {
                    _state.update { it.copy(touch = false, tab = PanelTab.PANEL) }
                }
            } else {
                val wasUp = window != null && windowDisplay == PanelLogic.BOTTOM
                removeWindow()
                undim()
                val now = SystemClock.elapsedRealtime()
                val free = PanelLogic.free(freeSince, freeOwed || wasUp, PanelLogic.freesBottom(snap, keys), PanelLogic.owesBottom(snap, keys, awake), now)
                freeOwed = free == PanelLogic.Free.OWE
                when (free) {
                    PanelLogic.Free.WAIT -> if (freeSince == null) freeSince = now
                    PanelLogic.Free.SEND -> { freeSince = null; freeBottom() }
                    PanelLogic.Free.OWE, PanelLogic.Free.NONE -> freeSince = null
                }
            }
            if (show) { freeSince = null; freeOwed = false }
            val seen = poke.value
            for (i in 0 until 20) {
                delay(100)
                if (poke.value != seen) break
                // The wait for AYANEO's page is over: read again now, not at the end of the 2 s.
                if (freeSince?.let { SystemClock.elapsedRealtime() - it >= PanelLogic.FREE_WAIT_MS } == true) break
            }
        }
    }

    private fun currentCoroutineContextActive() = lifecycleScope.isActive

    /**
     * AYANEO's bottom launcher hides its page while another package's window is on the bottom and shows
     * it again only when its own activity resumes, which an overlay never makes happen: the home intent
     * delivered to it again pauses and resumes it.
     */
    private suspend fun freeBottom() {
        runCatching { app.shell.exec(app.shell.readPrivilege, PanelLogic.freeBottomIfHome(packageName)) }
    }

    private suspend fun readSnap(): Screensnap? {
        val shell = app.shell
        if (!shell.status.value.hasShell) return null
        val r = runCatching { shell.exec(shell.readPrivilege, PanelLogic.SNAP_COMMAND) }.getOrNull() ?: return null
        val (tasks, windows) = r.output.split(PanelLogic.SPLIT).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
        return PanelLogic.snap(
            tasks, windows, packageName, app.games::keepsBottom, app.games::isFrontend, app.games::keepsOther,
            // Read from the setting as it changes (Hinge's Controller tile and AYANEO's own lock both write it).
            padOnBottom = app.controller.state.value == PadScreen.BOTTOM,
        )
    }

    /** The user's pick for the Guide tab: (app on top, game key), kept while that app is on top. */
    private var picked: Pair<String, String>? = null

    /** The Guide tab's game and its notes, read again (notes change on the top screen). */
    private fun refreshGuide() {
        // Hinge, home or AYANEO's launcher on top is no game: the tab offers the list instead.
        val key = PanelLogic.guideKey(topApp?.takeIf { app.games.counts(it) }, app.companion.current.value, picked)
        val name = when {
            key == null -> ""
            key.startsWith(com.brumeh.pockethinge.companion.Companion.APP) -> app.placement.label(key.removePrefix(com.brumeh.pockethinge.companion.Companion.APP))
            else -> com.brumeh.pockethinge.companion.GameDetect.nameOf(key.removePrefix(com.brumeh.pockethinge.companion.Companion.ROM))
        }
        val notes = key?.let { app.companion.notes(it) } ?: com.brumeh.pockethinge.companion.GameNotes()
        val saved = key?.let { app.savedGuides.list(it) }.orEmpty()
        _state.update {
            // Another game: its editor closes (the note is saved; an unfinished item waits in itemDrafts).
            // Not while the folder picker is in front: Add › File is back when that game is.
            val other = key != it.guide.key && folderFor == null
            val g = if (other) it.guide.copy(editor = GuideEditor.NONE, draft = "", justAdded = null, target = null, confirm = null) else it.guide
            it.copy(guide = g.copy(key = key, name = name, notes = notes, saved = saved))
        }
        if (key == folderFor) folderFor = null
    }

    /** The game whose Add › File opened the folder picker on the top screen, until it is in front again. */
    private var folderFor: String? = null

    /** Add › File's list, read again when the folder changes. */
    private fun loadFolder() {
        lifecycleScope.launch(Dispatchers.IO) {
            val tree = app.companion.guidesFolder.value
            val name = tree?.let { runCatching { com.brumeh.pockethinge.companion.Companion.folderLabel(android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(it))) }.getOrNull() }
            val files = app.companion.guideFiles()
            _state.update { it.copy(guide = it.guide.copy(folder = name, folderFiles = files)) }
        }
    }

    /** Unfinished checklist items typed in the panel, per game, until added; memory only. */
    private val itemDrafts = mutableMapOf<String, String>()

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
                app = top?.let { p ->
                    val name = app.placement.label(p)
                    // One line for a few seconds after the app's screen profile was applied.
                    val note = app.profiles.applied.value?.takeIf { (pkg, at) -> pkg == p && System.currentTimeMillis() - at < PROFILE_NOTE_MS }
                    if (note != null) getString(R.string.panel_profile, name) else name
                } ?: "",
                clock = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date()),
                battery = if (pct in 0..100) "$pct %" else "–",
                // Plugged, not isCharging: on USB power the DS can still draw more than it gets.
                charging = (registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
                timeLeft = PanelLogic.timeLeft(minutes),
                batteryAlert = batOn,
                controller = app.controller.state.value,
                root = app.shell.status.value.hasRoot,
            )
        }
    }

    private fun NutsState.row() = (this as? NutsState.Connected)?.live ?: (this as? NutsState.Idle)?.live

    /** The profile key for [game] by [live]; a PC game's key is kept while the same app stays on the panel. */
    private fun keyFor(game: String?, live: com.brumeh.pockethinge.nuts.NutsLive?) =
        PanelLogic.nutsKey(game, live, nutsKey).also { if (game != null && game == topApp) nutsKey = it?.remember }

    /** Nuts' FPS run; null while Nuts is not connected. */
    private var fpsRun: PanelLogic.FpsRun? = null

    private fun onNuts(n: NutsState) {
        val now = SystemClock.elapsedRealtime()
        val live = (n as? NutsState.Connected)?.live
        val temp = live?.cpuTemp ?: live?.tempMax
        val hot = live?.hot == true
        val (tOn, tSince) = PanelLogic.alert(_state.value.tempAlert, hot || (temp ?: 0.0) >= PanelLogic.CPU_HOT, tempSince, now)
        tempSince = tSince
        val next = live?.let { PanelLogic.word(it) }
        // `/live` holds the profile Nuts uses now, which turns to the app on top only on Nuts' next cycle
        // after a first change: the Performance rows read the profile the panel writes to instead.
        val shown = n.row()
        val key = keyFor(topApp, shown)?.key
        val own = if (_state.value.touch && _state.value.tab == PanelTab.PERFORMANCE) app.nuts.profiles()?.let { PanelLogic.profileFor(it, key) } else null
        val (word, at) = if (next == null) null to now else PanelLogic.dwell(_state.value.word, wordAt, next, now)
        wordAt = at
        val run = PanelLogic.fpsRun(fpsRun, live, topApp)
        val wasRun = fpsRun
        fpsRun = run
        _state.update {
            it.copy(
                fps = PanelLogic.shownFps(wasRun, run, it.fps),
                target = live?.fpsTarget?.takeIf { t -> t > 0 && live.autoOn && word != PanelLogic.Word.WAITING },
                word = word,
                nutsLine = PanelLogic.nutsLine(n),
                mode = live?.mode,
                watts = live?.watts?.let { w -> live.powerLimitW?.let { l -> "%.1f / %d".format(w, l.toInt()) } ?: "%.1f".format(w) } ?: "–",
                temp = temp?.let { t -> "%d".format(t.toInt()) } ?: "–",
                hot = hot,
                tempAlert = tOn,
                perf = PerfState(n, own?.fpsTarget ?: shown?.fpsTarget ?: 0, own?.mode ?: shown?.mode, own?.fan ?: shown?.fan, shown?.overlay, shown?.control, it.perf.overlayBlocked, it.perf.refused),
            )
        }
    }

    /**
     * With the Hinge helper running the panel is an accessibility overlay: Android hides app overlays
     * while a system page that asks for it is in front (AYANEO's launcher pages do), and then touches
     * fall through to the page; an accessibility overlay is not hidden. Without the helper, an app
     * overlay as before.
     */
    private var windowType = 0

    /** The helper connection the window was made with; null for an app overlay. */
    private var windowHelper: Any? = null

    /** Hinge's app language when the window was made: its text keeps that language until it is made again. */
    private var windowLocales: String? = null

    private fun appLocales() = getSystemService(android.app.LocaleManager::class.java)?.applicationLocales?.toLanguageTags()

    private fun wantedType() =
        if (com.brumeh.pockethinge.apps.HingeHelper.instance != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    /** The display the window is on. */
    private var windowDisplay = PanelLogic.BOTTOM

    private fun addWindow(displayId: Int) {
        val helper = com.brumeh.pockethinge.apps.HingeHelper.instance
        val type = wantedType()
        val base: Context = helper ?: this
        val display = base.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return
        val wc = com.brumeh.pockethinge.windowContext(base, display, type)
        val wm = wc.getSystemService(WindowManager::class.java)
        val view = ComposeView(wc).apply {
            setViewTreeLifecycleOwner(this@PanelService)
            setViewTreeSavedStateRegistryOwner(this@PanelService)
            setContent { PanelContent(_state, actions) }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE,
        )
        if (runCatching { wm.addView(view, lp) }.isFailure) return
        window = wm to view
        onBottom.value = displayId == PanelLogic.BOTTOM
        windowType = type
        windowHelper = helper
        windowLocales = appLocales()
        windowDisplay = displayId
        registry.currentState = Lifecycle.State.RESUMED
        _state.update { it.copy(touch = false, sheet = Sheet.NONE, onTop = displayId == PanelLogic.TOP) }
        nutsJob = lifecycleScope.launch { app.nuts.follow(SystemClock::elapsedRealtime, ::onNuts) }
    }

    private fun removeWindow() {
        nutsJob?.cancel()
        nutsJob = null
        window?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        window = null
        onBottom.value = false
        if (registry.currentState.isAtLeast(Lifecycle.State.STARTED)) registry.currentState = Lifecycle.State.CREATED
    }

    /** What the panel's controls do. Pocket Nuts, Pocket Bolts and Hinge open on the top screen. */
    private val actions = object : PanelActions {
        override fun touched(wake: Boolean) {
            lastTouch = SystemClock.elapsedRealtime()
            if (wake) {
                lifecycleScope.launch { undim() }
                _state.update { it.copy(touch = true) }
                lifecycleScope.launch { readBrightness() }
            }
        }

        override fun screenshot() = screenshotWith(app.screenshots.settings.value)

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

        /** The screen the game leaves free goes off: the panel's own, the top while the panel is there. */
        override fun screenOff() {
            val top = _state.value.onTop
            _state.update { it.copy(sheet = Sheet.NONE) }
            lifecycleScope.launch {
                if (app.screenOff.turnOff(if (top) ScreenOffMode.TOP else ScreenOffMode.BOTTOM)) app.countdown.show(app.appScope, onTop = !top)
            }
        }

        override fun open(pkg: String) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
            runCatching { startActivity(launch, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
            _state.update { it.copy(sheet = Sheet.NONE) }
        }

        /** The keys when Hinge's keyboard is in use; else Hinge on top at Input, where it is set up. */
        override fun keyboard() {
            _state.update { it.copy(sheet = Sheet.NONE) }
            if (app.keyboard.on && HingeIme.showNow()) return
            val i = packageManager.getLaunchIntentForPackage(packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                ?.putExtra(com.brumeh.pockethinge.MainActivity.EXTRA_SECTION, com.brumeh.pockethinge.Screen.INPUT.name) ?: return
            runCatching { startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
        }

        override fun installed(pkg: String) = packageManager.getLaunchIntentForPackage(pkg) != null

        override fun tab(t: PanelTab) {
            _state.update { it.copy(tab = t, guide = it.guide.copy(picking = false, web = null, file = null)) }
            if (t == PanelTab.GUIDE) {
                refreshGuide()
                // The emulator may have loaded another game since it came up.
                val top = topApp?.takeIf { app.games.counts(it) }
                lifecycleScope.launch { app.companion.refresh(top); refreshGuide() }
            }
        }

        /** Guides' list on the top screen, in its order: the game playing now, emulator games, Android games. */
        override fun guideChoices(): List<Pair<String, String>> =
            com.brumeh.pockethinge.ui.Catalog.guides(app.companion.games.value, app.games.list.value, app.companion.current.value, topApp, app.games::isGame, app.placement::label)
                .map { it.key to it.name }

        override fun guidePicking(on: Boolean) = _state.update { it.copy(guide = it.guide.copy(picking = on)) }

        override fun guidePick(key: String) {
            topApp?.let { picked = it to key }
            _state.update { it.copy(guide = it.guide.copy(picking = false)) }
            refreshGuide()
        }

        override fun guideToggle(index: Int) {
            val key = _state.value.guide.key ?: return
            val n = app.companion.notes(key)
            app.companion.save(key, n.copy(checks = n.checks.mapIndexed { i, c -> if (i == index) c.copy(done = !c.done) else c }))
            refreshGuide()
        }

        override fun guideEditor(e: GuideEditor) {
            val key = _state.value.guide.key ?: return
            val draft = when (e) {
                GuideEditor.NOTE -> app.companion.notes(key).text
                GuideEditor.ITEM -> itemDrafts[key].orEmpty()
                // Prefilled with the game's name: fixable by hand when detection got it wrong.
                GuideEditor.LINK -> _state.value.guide.name
                else -> ""
            }
            _state.update { it.copy(guide = it.guide.copy(editor = e, draft = draft, justAdded = null, target = null, confirm = null)) }
            if (e == GuideEditor.NONE) refreshGuide()
            if (e == GuideEditor.FILE) loadFolder()
        }

        /** The system folder picker on the top screen (the only step that leaves the bottom), once. */
        override fun guideFolderPick() {
            folderFor = _state.value.guide.key
            val i = Intent(this@PanelService, com.brumeh.pockethinge.companion.GuidesFolderActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
        }

        override fun guideAddFile(f: com.brumeh.pockethinge.companion.FileRef) {
            val key = _state.value.guide.key ?: return
            app.companion.addFolderFile(key, f)
            refreshGuide()
        }

        override fun guideAsk(t: GuideTarget?) = _state.update { it.copy(guide = it.guide.copy(confirm = t)) }

        override fun guideRemove(t: GuideTarget) {
            val key = _state.value.guide.key ?: return
            val n = app.companion.notes(key)
            val i = PanelEdit.find(n, t)
            // A file also lets go of its read permission when no other game lists it.
            when {
                t.part == GuideTarget.Part.SAVED -> savedAt(t)?.let { app.savedGuides.remove(key, it.id) }
                t.part == GuideTarget.Part.FILE && i >= 0 -> app.companion.removeFile(key, n.files[i])
                else -> app.companion.save(key, PanelEdit.remove(n, t))
            }
            _state.update { it.copy(guide = it.guide.copy(confirm = null)) }
            refreshGuide()
        }

        override fun guideRename(t: GuideTarget) =
            _state.update { it.copy(guide = it.guide.copy(editor = GuideEditor.RENAME, target = t, draft = t.text, confirm = null)) }

        /** The note saves on every key (read, change, write: an edit on the top screen is not lost). */
        override fun guideDraft(text: String) {
            val g = _state.value.guide
            val key = g.key ?: return
            _state.update { it.copy(guide = it.guide.copy(draft = text)) }
            when (g.editor) {
                GuideEditor.NOTE -> app.companion.save(key, app.companion.notes(key).copy(text = text))
                GuideEditor.ITEM -> if (text.isEmpty()) itemDrafts.remove(key) else itemDrafts[key] = text
                else -> Unit
            }
        }

        /** ⏎: a new line in the note; in the checklist, adds the item and starts the next one. */
        override fun guideEnter() {
            val g = _state.value.guide
            val key = g.key ?: return
            when (g.editor) {
                GuideEditor.NOTE -> guideDraft(g.draft + "\n")
                GuideEditor.ITEM -> {
                    val item = g.draft.trim().ifEmpty { return }
                    val n = app.companion.notes(key)
                    app.companion.save(key, n.copy(checks = n.checks + com.brumeh.pockethinge.companion.Check(item, false)))
                    itemDrafts.remove(key)
                    _state.update { it.copy(guide = it.guide.copy(draft = "", justAdded = item)) }
                    refreshGuide()
                }
                GuideEditor.LINK -> if (PanelEdit.isAddress(g.draft)) guideAddAddress() else guideSearch()
                GuideEditor.RENAME -> guideRenameDone()
                else -> Unit
            }
        }

        /** The renamed text saved, back to Edit. */
        override fun guideRenameDone() {
            val g = _state.value.guide
            val key = g.key ?: return
            val t = g.target ?: return
            val title = g.draft.trim()
            if (t.part == GuideTarget.Part.SAVED) {
                if (title.isNotEmpty()) savedAt(t)?.let { s -> app.savedGuides.update(key, s.id) { it.copy(title = title) } }
            } else app.companion.save(key, PanelEdit.rename(app.companion.notes(key), t, g.draft))
            _state.update { it.copy(guide = it.guide.copy(editor = GuideEditor.EDIT, target = null, draft = "")) }
            refreshGuide()
        }

        /** GameFAQs' search for the field's text, in the panel's web view (Keep there adds a page). */
        override fun guideSearch() {
            val text = _state.value.guide.draft.trim().ifEmpty { return }
            val url = com.brumeh.pockethinge.companion.Companion.gameFaqsSearch(text).url
            _state.update { it.copy(guide = it.guide.copy(editor = GuideEditor.NONE, draft = "", web = url)) }
        }

        override fun guideAddAddress() {
            val key = _state.value.guide.key ?: return
            val link = PanelEdit.typedLink(_state.value.guide.draft) ?: return
            val n = app.companion.notes(key)
            if (n.links.none { it.url == link.url }) app.companion.save(key, n.copy(links = n.links + link))
            _state.update { it.copy(guide = it.guide.copy(editor = GuideEditor.NONE, draft = "")) }
            refreshGuide()
        }

        /** A saved guide row in Edit, by its place and title (the list may have changed meanwhile). */
        private fun savedAt(t: GuideTarget): com.brumeh.pockethinge.companion.SavedGuide? {
            val all = _state.value.guide.saved
            return all.getOrNull(t.index)?.takeIf { it.title == t.text } ?: all.firstOrNull { it.title == t.text }
        }

        /**
         * Save guide: the page the user has open, at their tap. Text goes to a .txt as the page shows
         * it (an HTML guide gets a first line naming its title, author and address); a map is the image
         * the page shows, as a data: address read inside the page.
         */
        override fun guideSave(url: String, found: GuidePage.Found, text: String?) {
            val key = _state.value.guide.key ?: return
            _state.update { it.copy(guide = it.guide.copy(saving = url, saveFailed = null)) }
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        when (found.kind) {
                            GuidePage.Kind.PLAIN -> app.savedGuides.saveText(key, url, found.title, found.author, text!!.ifBlank { error("empty") })
                            GuidePage.Kind.HTML -> app.savedGuides.saveText(
                                key, url, found.title, found.author,
                                com.brumeh.pockethinge.companion.GuideSave.sourceLine(found.title, found.author, url) + "\n\n" + text!!.ifBlank { error("empty") },
                            )
                            GuidePage.Kind.IMAGE -> {
                                val (bytes, ext) = GuideImage.decode(text.orEmpty()) ?: error("image")
                                app.savedGuides.saveImage(key, url, found.title, found.author, bytes, ext)
                            }
                        }
                    }.isSuccess
                }
                _state.update { it.copy(guide = it.guide.copy(saving = null, saveFailed = if (ok) null else url)) }
                refreshGuide()
            }
        }

        override fun guideRead(g: com.brumeh.pockethinge.companion.SavedGuide?) {
            _state.update { it.copy(guide = it.guide.copy(reading = g)) }
            if (g == null) refreshGuide()
        }

        // The key the guide was opened under: the Guide tab may follow another game meanwhile.
        private var readingKey: String? = null

        override fun guideSavedFile(g: com.brumeh.pockethinge.companion.SavedGuide): java.io.File {
            readingKey = _state.value.guide.key
            return app.savedGuides.file(readingKey ?: "", g)
        }

        override fun guideKeepMap(id: String, place: String) {
            val key = readingKey ?: return
            app.savedGuides.update(key, id) { it.copy(place = place) }
        }

        override fun guideKeepPlace(id: String, first: Int, at: String, size: Int) {
            val key = readingKey ?: return
            app.savedGuides.update(key, id) { it.copy(place = first.toString(), at = at, textSize = size) }
        }

        override fun guideOpenSaved(g: com.brumeh.pockethinge.companion.SavedGuide) {
            if (_state.value.guide.key != null) guideRead(g)
        }

        override fun guideWeb(url: String?) = _state.update { it.copy(guide = it.guide.copy(web = url)) }

        override fun guideFile(f: com.brumeh.pockethinge.companion.FileRef?) = _state.update { it.copy(guide = it.guide.copy(file = f)) }

        override fun guideOpenTop(f: com.brumeh.pockethinge.companion.FileRef) { app.companion.openOnTop(f) }

        /** One of Nuts' Automation keys, saved to the profile Nuts uses for the game (see [PanelLogic.nutsKey]). */
        override fun nuts(key: String, value: String) {
            val before = _state.value.perf
            _state.update { it.copy(perf = it.perf.with(key, value)) }
            val game = topApp
            lifecycleScope.launch(Dispatchers.IO) {
                if (key == "overlay") {
                    // One setting for every game in Nuts: no profile, and on its own, so a refusal loses nothing else.
                    val reply = app.nuts.set(mapOf(key to value))
                    _state.update { it.copy(perf = it.perf.copy(overlayBlocked = PanelLogic.overlayBlocked(it.perf.overlayBlocked, key, reply))) }
                    return@launch
                }
                // `/live` read again now: the key seen up to 2 s ago may be another app's, and a write to it makes a profile.
                val choice = keyFor(game, app.nuts.live().row())
                val reply = choice?.let { app.nuts.set(mapOf(key to value, "profile" to it.key)) }
                if (reply?.ok == true) {
                    _state.update { it.copy(perf = it.perf.copy(refused = false)) }
                    return@launch
                }
                // Refused, or no game to send it for: the row shows what Nuts has again.
                val had = choice?.let { c -> app.nuts.profiles()?.let { PanelLogic.profileFor(it, c.key) } }
                val back = had?.let { mapOf("fps" to it.fpsTarget.toString(), "mode" to it.mode, "fan" to it.fan)[key] } ?: before.value(key)
                _state.update { it.copy(perf = it.perf.with(key, back).copy(refused = game == topApp)) }
            }
        }

        /** Android's Display over other apps page, on the top screen; Android 11+ shows the list and ignores the package. */
        override fun nutsOverlayPermission() {
            val pkg = com.brumeh.pockethinge.nuts.NutsProvider.found(this@PanelService) ?: return
            val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
        }

        /** Asked first in the panel: it applies to every game, so Hinge never sends it on its own. */
        override fun nutsControlOn() {
            _state.update { it.copy(sheet = Sheet.NONE, perf = it.perf.copy(control = true)) }
            lifecycleScope.launch(Dispatchers.IO) {
                val ok = app.nuts.set(mapOf("control" to "true")).ok
                // Refused: the control-off line and its button come back, with the refusal.
                _state.update { it.copy(perf = if (ok) it.perf.copy(refused = false) else it.perf.copy(control = false, refused = true)) }
            }
        }

        override fun openUrl(url: String) {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(0).toBundle()) }
        }

        override fun shotOnce(s: com.brumeh.pockethinge.screens.ShotSettings) {
            _state.update { it.copy(sheet = Sheet.NONE) }
            screenshotWith(s)
        }

        override fun touchpad() {
            _state.update { it.copy(sheet = Sheet.NONE) }
            app.touchpad.start()
        }

        override fun padAvailable() = com.brumeh.pockethinge.apps.HingeHelper.instance != null

        override fun hide() {
            hiddenFor = topApp
            removeWindow()
            lifecycleScope.launch { undim() }
        }
    }

    private fun screenshotWith(settings: com.brumeh.pockethinge.screens.ShotSettings) {
        lifecycleScope.launch {
            val saved = app.screenshots.take(settings, around = { capture ->
                // Never in a bottom shot: hidden for the capture only. Views only on the main thread.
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

    /** The user's level of the panel's screen while the panel dims it, and whether that is the top; null when not dimmed. */
    private var dimmedFrom: Pair<Int, Boolean>? = null

    /**
     * Quiet: half the user's level of the panel's screen (root, opt-in). Only the live backlight is written, never
     * the saved level, and the level is read each time so a change made meanwhile is kept. A temporary state: if
     * Hinge's process goes, the watchdog (and the next start) put it back.
     */
    private suspend fun dim() {
        if (dimmedFrom != null || !app.panel.dim.value || !app.shell.status.value.hasRoot) return
        val top = windowDisplay == PanelLogic.TOP
        val level = if (top) {
            runCatching { app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, "cat ${Bright.TOP_NODE}").output.trim().toIntOrNull() }.getOrNull()
        } else {
            com.brumeh.pockethinge.safety.SettingRead.get(this, app.shell, "global", com.brumeh.pockethinge.screens.BottomBrightness.KEY)?.value?.toIntOrNull()
        } ?: return
        val low = PanelLogic.dimLevel(level) ?: return
        app.safety.setTemporary(DIM_ID, PanelLogic.backlight(level, top))
        if (runCatching { app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, PanelLogic.backlight(low, top)).ok }.getOrDefault(false)) dimmedFrom = level to top
        else app.safety.setTemporary(DIM_ID, null)
    }

    private suspend fun undim() {
        val (level, top) = dimmedFrom ?: return
        dimmedFrom = null
        runCatching { app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, PanelLogic.backlight(level, top)) }
        app.safety.setTemporary(DIM_ID, null)
    }

    private var flips: Pair<Long, Long>? = null

    /** Without Pocket Nuts: the FPS from SurfaceFlinger's frame count (shell), shown only when it reads. */
    private suspend fun ownFps() {
        val r = runCatching { app.shell.exec(app.shell.readPrivilege, PanelLogic.FLIPS_COMMAND) }.getOrNull() ?: return
        val count = PanelLogic.flips(r.output) ?: return
        val now = SystemClock.elapsedRealtime()
        val fps = flips?.let { (c, t) -> PanelLogic.fps(count - c, now - t) }
        flips = count to now
        if (fps != null) _state.update { it.copy(fps = "$fps") }
    }

    private suspend fun readBrightness() {
        val top = Bright.topPct(app.topBright.current())
        val bottom = app.bottomBright.currentOrNull()?.toIntOrNull()?.let { Bright.toPct(it) }
        _state.update { it.copy(topPct = top, bottomPct = bottom) }
    }

    companion object {
        /** The panel's window is on the bottom screen now (as the helper's overlay it sits above a touch test's window). */
        val onBottom = MutableStateFlow(false)

        const val ACTION_SHOW = "show"
        const val ACTION_HIDE = "hide"
        private const val CHANNEL = "panel"
        private const val DIM_ID = "panel_dim"
        private const val PROFILE_NOTE_MS = 4_000L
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
    fun screenOff()
    fun open(pkg: String)
    fun keyboard()
    fun installed(pkg: String): Boolean
    fun hide()
    fun tab(t: PanelTab)
    fun touchpad()
    /** The Hinge helper runs, so the touchpad can start. */
    fun padAvailable(): Boolean
    fun nuts(key: String, value: String)
    fun nutsControlOn()
    fun nutsOverlayPermission()
    fun openUrl(url: String)
    fun guideChoices(): List<Pair<String, String>>
    fun guidePicking(on: Boolean)
    fun guidePick(key: String)
    fun guideToggle(index: Int)
    fun guideEditor(e: GuideEditor)
    fun guideDraft(text: String)
    fun guideEnter()
    fun guideSearch()
    fun guideFolderPick()
    fun guideAddFile(f: com.brumeh.pockethinge.companion.FileRef)
    fun guideAsk(t: GuideTarget?)
    fun guideRemove(t: GuideTarget)
    fun guideRename(t: GuideTarget)
    fun guideRenameDone()
    fun guideAddAddress()
    /** Save guide on the page in view: [text] is the page's text, or a map's picture as a data: address. */
    fun guideSave(url: String, found: GuidePage.Found, text: String?)
    fun guideOpenSaved(g: com.brumeh.pockethinge.companion.SavedGuide)
    /** Opens [g] in the reader or the map viewer, or closes it when null. */
    fun guideRead(g: com.brumeh.pockethinge.companion.SavedGuide?)
    fun guideSavedFile(g: com.brumeh.pockethinge.companion.SavedGuide): java.io.File
    /** A map's zoom and centre, kept per guide. */
    fun guideKeepMap(id: String, place: String)
    /** The reader's place ([first] line in view, [at] as the row says it) and text size, kept per guide. */
    fun guideKeepPlace(id: String, first: Int, at: String, size: Int)
    /** Opens [url] in the panel, or closes the page when null. */
    fun guideWeb(url: String?)
    /** Shows [f] in the panel (PDF, image, text), or closes it when null. */
    fun guideFile(f: com.brumeh.pockethinge.companion.FileRef?)
    /** Opens [f] with the user's viewer on the top screen (types the panel doesn't draw). */
    fun guideOpenTop(f: com.brumeh.pockethinge.companion.FileRef)
    fun shotOnce(s: com.brumeh.pockethinge.screens.ShotSettings)
}
