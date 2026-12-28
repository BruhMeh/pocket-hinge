package com.brumeh.pockethinge.ui

import com.brumeh.pockethinge.safety.currentOrNull
import android.app.Application
import android.os.Build
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.keyboard.KbLang
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.screens.ShotFile
import com.brumeh.pockethinge.screens.TintKind
import com.brumeh.pockethinge.screens.TintSettings
import com.brumeh.pockethinge.screens.ShotSaved
import com.brumeh.pockethinge.screens.ShotWhat
import com.brumeh.pockethinge.screens.showShotNote
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.apps.OpensOn
import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.apps.Screens
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.touch.AccuracyResult
import com.brumeh.pockethinge.touch.CheckResult
import com.brumeh.pockethinge.touch.EdgeBack
import com.brumeh.pockethinge.touch.TestOutcome
import com.brumeh.pockethinge.touch.TouchStats
import com.brumeh.pockethinge.touch.TouchTest
import com.brumeh.pockethinge.touch.ensureOverlay
import com.brumeh.pockethinge.touch.TopRefresh
import com.brumeh.pockethinge.nuts.NutsState
import android.os.SystemClock
import com.brumeh.pockethinge.shell.BackendsStatus
import com.brumeh.pockethinge.shell.RootStarter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class HomeState(
    /** This app is made for one device; anywhere else it says so. */
    val isPocketDs: Boolean,
    val model: String,
    val backends: BackendsStatus = BackendsStatus(),
    val loading: Boolean = true,
    /** Where the "start Shizuku as root" script was saved, shown after the user taps save. */
    val rootStarterPath: String? = null,
    /** The controller lock can be written: the app holds the grant, or a shell can give it. */
    val controllerWritable: Boolean = false,
    /** The last controller change did not take. */
    val controllerFailed: Boolean = false,
    /** What each screen shows; null until read or without shell. */
    val screens: Screens? = null,
    /** App names for [screens], by package. */
    val labels: Map<String, String> = emptyMap(),
    val placing: Boolean = false,
    /** The last swap or close did not take. */
    val placeFailed: Boolean = false,
    /** Touch fixes: the settings' values as the ledger keeps them ("min,peak", "left,right"); null until read. */
    val topRefresh: String? = null,
    /** Pocket Nuts holds the top refresh rate now: Hinge neither sets nor undoes it. */
    val refreshHeld: Boolean = false,
    val edgeBack: String? = null,
    /** Hinge changed them (their before values are kept). */
    val refreshChanged: Boolean = false,
    val edgeChanged: Boolean = false,
    val fixFailed: Boolean = false,
    /** The touch test on the bottom screen now, if any, and the last results. */
    val testing: TouchTest? = null,
    val testFailed: Boolean = false,
    val check: CheckResult? = null,
    /** Accuracy per tool, by tool. */
    val accuracy: Map<Tool, AccuracyResult> = emptyMap(),
    val tool: Tool = Tool.FINGER,
    /** The Ghost recorder's kept rounds, oldest first; the round running now; the last one stopped before its end. */
    val ghostRounds: List<com.brumeh.pockethinge.touch.GhostRound> = emptyList(),
    val ghostLive: com.brumeh.pockethinge.touch.GhostLive? = null,
    val ghostStopped: GhostStopped? = null,
    /** A round picked in Other round…, started by the card's filled button. */
    val ghostChosen: com.brumeh.pockethinge.touch.GhostKind? = null,
    /** The accessibility services on, by name: for the screen only. */
    val ghostServices: List<com.brumeh.pockethinge.touch.GhostService> = emptyList(),
    /** Other apps' services on at the end of the round that started at this time (wall clock): kept in memory only. */
    val ghostEndNames: Pair<Long, List<String>>? = null,
    /** The detailed report's preview is open; its text as it would leave now (null while it is made). */
    val reportOpen: Boolean = false,
    val reportText: String? = null,
    /** Both files' size, bytes. */
    val reportBytes: Int = 0,
    /** The whole report's page is shown. */
    val reportWhole: Boolean = false,
    /** Include the names of other apps' accessibility services (this report only). */
    val reportNames: Boolean = false,
    val reportOutcome: ReportOutcome = ReportOutcome.NONE,
    /** The names Downloads gave the last saved files. */
    val reportFiles: Pair<String, String>? = null,
    /** Brightness as the ledger keeps it: top "mode,value", bottom "value"; null until read. */
    val topBright: String? = null,
    val bottomBright: String? = null,
    /** The last brightness or tint change did not take. */
    val screenFailed: Boolean = false,
    /** Hinge's keyboard is the one in use, and its keys may show over other apps. */
    val keyboardOn: Boolean = false,
    val overlayAllowed: Boolean = false,
)

enum class Tool { FINGER, STYLUS }

/** A Ghost recorder round that ended early, at [atMs] of its recording; [left]: Hinge left the screen. Never stored. */
data class GhostStopped(val kind: com.brumeh.pockethinge.touch.GhostKind, val long: Boolean, val asked: Boolean, val atMs: Long, val left: Boolean)

/** The AYANEO Pocket DS, by what its firmware reports (`ro.product.manufacturer` / `ro.product.model`). */
fun isPocketDs(manufacturer: String, model: String): Boolean =
    manufacturer.equals("AYANEO", ignoreCase = true) && model.trim().equals("Pocket DS", ignoreCase = true)

/** What the last Send report did, one line in the card until the next round. */
enum class ReportOutcome { NONE, SHARED, GITHUB, FAILED }

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val deps = app as PocketHingeApp

    private val _state = MutableStateFlow(HomeState(isPocketDs(Build.MANUFACTURER, Build.MODEL), Build.MODEL))
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // The screen refreshes on resume; this only follows later Shizuku changes (service
            // started, permission granted), which arrive asynchronously.
            deps.shell.shizuku.state.drop(1).collect { refreshAccess() }
        }
    }

    /** [force]: the refresh button, which also asks GitHub for a new version right away and asks su again after a deny. */
    fun refresh(force: Boolean = false) {
        viewModelScope.launch { deps.updater.check(force) }
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val backends = deps.shell.refresh(askRoot = force)
            _state.update { it.copy(backends = backends, loading = false, controllerWritable = deps.controller.canWrite) }
            deps.controller.refresh()
            deps.safety.refresh()
            readScreens()
            readFixes()
            deps.screenOff.refresh()
            readKeyboard()
            deps.gyro.refresh()
        }
    }

    /** The motion sensor fix: its card, the firmware notice and Safety's line. */
    val gyro = deps.gyro.state
    fun gyroFix() { viewModelScope.launch { deps.gyro.fix() } }
    fun gyroUndo() { viewModelScope.launch { deps.gyro.undo() } }
    fun gyroAcknowledge() = deps.gyro.acknowledge()
    fun gyroOnceSeen() = deps.gyro.onceSeen()

    /** Access only, cheap enough to poll while the user flips switches in Settings or Shizuku. */
    fun refreshAccess() {
        viewModelScope.launch {
            val backends = deps.shell.refresh()
            _state.update { it.copy(backends = backends, controllerWritable = deps.controller.canWrite) }
            readKeyboard()
        }
    }

    private fun readKeyboard() = _state.update {
        it.copy(keyboardOn = deps.keyboard.on, overlayAllowed = android.provider.Settings.canDrawOverlays(getApplication()))
    }

    val autoToken = deps.automation.token
    val autoLog = deps.automation.log

    fun setAutomation(on: Boolean) = deps.automation.set(on)
    val touchpadActive = deps.touchpad.active
    val touchpadSpeed = deps.touchpad.speed
    val touchpadMode = deps.touchpad.chosen
    fun setTouchpadMode(m: com.brumeh.pockethinge.input.PadMode) = deps.touchpad.setMode(m)

    fun setTouchpadSpeed(s: com.brumeh.pockethinge.input.PadSpeed) = deps.touchpad.setSpeed(s)

    fun startTouchpad() {
        deps.touchpad.start()
    }

    fun stopTouchpad() = deps.touchpad.stop()

    /** The Hinge helper is running now (the touchpad lives in it). */
    fun helperRunning() = com.brumeh.pockethinge.apps.HingeHelper.instance != null

    val panelOn = deps.panel.on

    /** The bottom panel on (overlays allowed first, through the shell when there is one) or off. */
    fun setPanel(on: Boolean) {
        viewModelScope.launch {
            if (on) ensureOverlay(getApplication(), deps.shell)
            deps.panel.set(on && android.provider.Settings.canDrawOverlays(getApplication()))
            readKeyboard()
        }
    }

    val panelQuietAfter = deps.panel.quietAfter

    fun setPanelQuietAfter(s: Int) = deps.panel.setQuietAfter(s)

    val panelDim = deps.panel.dim

    fun setPanelDim(on: Boolean) = deps.panel.setDim(on)

    val keyboardLang = deps.keyboard.lang

    fun setKeyboardLang(l: KbLang) = deps.keyboard.setLang(l)

    /** After the disclosure: the keyboard on through the ledger, overlays allowed; false when Android's own screens must do it. */
    fun turnOnKeyboard(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            ensureOverlay(getApplication(), deps.shell)
            val ok = deps.keyboard.turnOn()
            readKeyboard()
            deps.safety.refresh()
            onResult(ok)
        }
    }

    /** The keyboard the user had, back; false when Hinge did not set it (then Android's picker). */
    fun turnOffKeyboard(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = deps.safety.changed(deps.keyboard) && deps.safety.putBack(deps.keyboard)
            readKeyboard()
            onResult(ok)
        }
    }

    fun allowOverlayForKeyboard() {
        viewModelScope.launch {
            ensureOverlay(getApplication(), deps.shell)
            readKeyboard()
        }
    }

    val update = deps.updater.state

    val controller = deps.controller.state

    val safety = deps.safety.state

    private suspend fun readScreens() {
        val s = deps.placement.screens()
        val labels = listOfNotNull(s?.top, s?.bottom).associate { it.pkg to deps.placement.label(it.pkg) }
        _state.update { it.copy(screens = s, labels = labels) }
    }

    private suspend fun readFixes() {
        _state.update {
            it.copy(
                topRefresh = deps.topRefresh.currentOrNull(),
                refreshHeld = deps.topRefresh.held(),
                edgeBack = deps.edgeBack.currentOrNull(),
                refreshChanged = deps.safety.changed(deps.topRefresh),
                edgeChanged = deps.safety.changed(deps.edgeBack),
                topBright = deps.topBright.current(),
                bottomBright = deps.bottomBright.currentOrNull(),
            )
        }
    }

    fun setTopFast() = fix { deps.topRefresh.set(TopRefresh.FAST_VALUE) }

    fun undoTopRefresh() = fix { deps.safety.putBack(deps.topRefresh) }

    /** The top refresh rate changed while the Touch page is on screen: another app or the shell set it. */
    fun refreshRateChanged() {
        viewModelScope.launch {
            deps.safety.refresh()
            readFixes()
        }
    }

    fun setEdgeBack(e: EdgeBack) = fix { deps.edgeBack.set("${e.scale},${e.scale}") }

    val touchLocked = deps.touchLock.locked

    /** The route a lock would take now (NONE = it can't). */
    fun lockRoute() = deps.touchLock.route()

    fun lockTouch() = fix { deps.touchLock.lock() }

    fun unlockTouch() = fix { deps.touchLock.unlock() }

    val games = deps.games.list

    fun gameLabel(pkg: String) = deps.placement.label(pkg)

    fun isGame(pkg: String) = deps.games.isGame(pkg)

    fun installed(pkg: String) = deps.games.installed(pkg)

    val emuGames = deps.companion.games
    val currentGame = deps.companion.current
    val companionEdits = deps.companion.edits
    fun gameNotes(key: String) = deps.companion.notes(key)
    fun saveNotes(key: String, n: com.brumeh.pockethinge.companion.GameNotes) = deps.companion.save(key, n)
    fun addFile(key: String, uri: android.net.Uri) = deps.companion.addFile(key, uri)
    fun removeFile(key: String, f: com.brumeh.pockethinge.companion.FileRef) = deps.companion.removeFile(key, f)
    fun openFileOnTop(f: com.brumeh.pockethinge.companion.FileRef) = deps.companion.openOnTop(f)
    fun refreshGame() { viewModelScope.launch { deps.companion.refresh() } }
    /** The app that was on top when Hinge opened: pinned first in Apps, its game first in Guides. */
    fun frontApp() = deps.companion.frontPkg
    val savedEdits = deps.savedGuides.edits
    fun savedGuides(key: String) = deps.savedGuides.list(key)
    fun removeSaved(key: String, id: String) = deps.savedGuides.remove(key, id)

    /** A link between Apps and Guides: the section to show, with the page to open there. */
    val goTo = kotlinx.coroutines.flow.MutableStateFlow<Pair<com.brumeh.pockethinge.Screen, String>?>(null)
    /** Where Back on that page returns (the page the link was on); null after a plain visit. */
    var backTo: Pair<com.brumeh.pockethinge.Screen, String>? = null
    private val pending = mutableMapOf<com.brumeh.pockethinge.Screen, String>()

    fun link(to: com.brumeh.pockethinge.Screen, page: String, from: Pair<com.brumeh.pockethinge.Screen, String>?) {
        pending[to] = page
        backTo = from
        goTo.value = to to page
    }

    /** On a page inside Apps or Guides: where B goes, for the hint bar ("Ⓑ Guides"); null on a list. */
    val backLabel = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** The page a link asked [s] to open, once. */
    fun takePage(s: com.brumeh.pockethinge.Screen): String? = pending.remove(s)
    fun canFindGames() = deps.shell.status.value.hasShell
    val gameGrants = deps.companion.grants
    fun grantSource(src: com.brumeh.pockethinge.companion.Source, tree: android.net.Uri) = deps.companion.grant(src, tree)
    fun sourceFound(src: com.brumeh.pockethinge.companion.Source) = deps.companion.found(src)

    fun setOpensOn(pkg: String, rule: OpensOn?) = deps.games.setRule(pkg, rule)

    fun setKeepsBottom(pkg: String, on: Boolean) = deps.games.setKeepsBottom(pkg, on)
    fun profile(pkg: String) = deps.profiles.get(pkg)
    fun setProfile(pkg: String, p: com.brumeh.pockethinge.apps.Profile) = deps.profiles.set(pkg, p)

    fun openGame(pkg: String) = fix { deps.games.open(pkg) }

    /** Open would end [pkg] (it runs on the other screen and can't move): ask first. */
    fun checkOpen(pkg: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(deps.games.openEndsIt(pkg)) }
    }

    /** The helper is on (read when asked: the user may turn it off in Android's settings). */
    fun helperOn() = deps.helper.on

    /** After the disclosure: on through the ledger; false when Android's own screen must do it. */
    fun turnOnHelper(onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = deps.helper.turnOn()
            onResult(ok)
            refreshAccess()
        }
    }

    fun allowOverlay(onResult: (Boolean) -> Unit) {
        viewModelScope.launch { onResult(ensureOverlay(getApplication(), deps.shell)) }
    }

    fun setTool(t: Tool) = _state.update { it.copy(tool = t) }

    fun startTest(test: TouchTest) {
        viewModelScope.launch {
            val ok = readyBottom() && deps.touchTests.start(test) { o -> onOutcome(o) }
            _state.update { it.copy(testing = if (ok) test else null, testFailed = !ok) }
        }
    }

    /**
     * Before any touch test: the touchpad off (it lies over the test's window and would take every touch), and the
     * overlay allowed.
     */
    private suspend fun readyBottom(): Boolean {
        deps.touchpad.stop()
        return ensureOverlay(getApplication(), deps.shell)
    }

    /** Leaving the page or Hinge ends a test; a Ghost recorder round then reads "Hinge left the screen". */
    fun stopTest() {
        if (_state.value.testing == TouchTest.GHOST) return stopGhost(left = true)
        deps.touchTests.stop()
        _state.update { it.copy(testing = null) }
    }

    init {
        viewModelScope.launch {
            val rounds = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.brumeh.pockethinge.touch.GhostStore.load(getApplication<Application>().filesDir) }
            _state.update { it.copy(ghostRounds = rounds) }
        }
    }

    /** Why a round of [kind] can't run now, from the lock, Hinge's screen off and the bottom display's state. */
    fun ghostBlock(kind: com.brumeh.pockethinge.touch.GhostKind?, charging: Boolean, bottomOn: Boolean = bottomOn()) = com.brumeh.pockethinge.touch.GhostGate.blocked(
        kind, deps.touchLock.locked.value != com.brumeh.pockethinge.touch.LockRoute.NONE,
        deps.screenOff.state.value.mode == ScreenOffMode.BOTTOM, bottomOn, charging,
    )

    /** The bottom screen is on (AYANEO's own modes can turn it off too). */
    fun bottomOn(): Boolean =
        getApplication<Application>().getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(2)?.state == android.view.Display.STATE_ON

    fun readGhostServices() {
        viewModelScope.launch {
            val on = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.brumeh.pockethinge.touch.ghostServiceNames(getApplication()) }
            _state.update { it.copy(ghostServices = on) }
        }
    }

    fun chooseGhost(kind: com.brumeh.pockethinge.touch.GhostKind) = _state.update { it.copy(ghostChosen = kind) }

    /** A round of [kind] (10 minutes with [long]); [asked]: started from the request to turn other apps' services off. */
    fun startGhost(kind: com.brumeh.pockethinge.touch.GhostKind, long: Boolean = false, asked: Boolean = false) {
        val length = if (long) com.brumeh.pockethinge.touch.GhostRules.LONG_MS else com.brumeh.pockethinge.touch.GhostRules.ROUND_MS
        viewModelScope.launch {
            _state.update { it.copy(ghostStopped = null, ghostChosen = null, reportOutcome = ReportOutcome.NONE) }
            // The bottom chip's interrupt count once recording starts (after the check and the countdown).
            var interruptsAtStart: kotlinx.coroutines.Deferred<Long?>? = null
            val ok = readyBottom() && deps.touchTests.startGhost(kind, length, asked, deps.shell.status.value.hasRoot, { l ->
                _state.update { it.copy(ghostLive = l) }
                if (interruptsAtStart == null && l.countdown == null && !l.check) {
                    interruptsAtStart = viewModelScope.async(kotlinx.coroutines.Dispatchers.IO) { com.brumeh.pockethinge.touch.GhostEnvRead.interruptsNow(deps.shell) }
                }
                // A lock, a dark bottom or one of Hinge's windows over the test would read as 0 touches: it ends without a result.
                val covered = com.brumeh.pockethinge.touch.GhostGate.covered(
                    deps.touchpad.active.value, com.brumeh.pockethinge.keyboard.HingeIme.showing.value,
                    com.brumeh.pockethinge.panel.PanelService.onBottom.value, recording = l.countdown == null,
                )
                if (covered || com.brumeh.pockethinge.touch.GhostGate.ends(ghostBlock(kind, charging = false))) stopGhost(left = false)
            }) { round ->
                val rounds = com.brumeh.pockethinge.touch.GhostStore.add(_state.value.ghostRounds, round)
                _state.update { it.copy(testing = null, ghostLive = null, ghostRounds = rounds) }
                viewModelScope.launch {
                    val on = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.brumeh.pockethinge.touch.ghostServiceNames(getApplication()) }
                    val others = on.filter { it.who == com.brumeh.pockethinge.touch.GhostService.Who.OTHER }.map { it.name }
                    _state.update { it.copy(ghostServices = on, ghostEndNames = round.startedAt to others) }
                }
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val dir = getApplication<Application>().filesDir
                    com.brumeh.pockethinge.touch.GhostStore.save(dir, rounds)
                    // Its surroundings for the detailed report, read now, then kept with the round and saved again.
                    val start = runCatching { interruptsAtStart?.await() }.getOrNull()
                    val env = com.brumeh.pockethinge.touch.GhostEnvRead.read(getApplication(), deps.shell, round.powerEnd.charging, start)
                    var kept = emptyList<com.brumeh.pockethinge.touch.GhostRound>()
                    _state.update { st ->
                        st.copy(ghostRounds = st.ghostRounds.map { if (it.startedAt == round.startedAt && it.kind == round.kind) it.copy(env = env) else it }.also { kept = it })
                    }
                    com.brumeh.pockethinge.touch.GhostStore.save(dir, kept)
                }
            }
            val first = com.brumeh.pockethinge.touch.GhostLive(kind, length, (com.brumeh.pockethinge.touch.GhostRules.COUNTDOWN_MS / 1000).toInt())
            _state.update { it.copy(testing = if (ok) TouchTest.GHOST else null, testFailed = !ok, ghostLive = if (ok) first else null) }
            if (ok) pendingAsked = asked
        }
    }

    private var pendingAsked = false

    /** Ends the round without a result: by Stop or B, or [left] when Hinge left the screen. */
    fun stopGhost(left: Boolean) {
        val l = _state.value.ghostLive
        deps.touchTests.stop()
        _state.update {
            it.copy(
                testing = null,
                ghostLive = null,
                ghostStopped = l?.let { g -> GhostStopped(g.kind, g.lengthMs >= com.brumeh.pockethinge.touch.GhostRules.LONG_MS, pendingAsked, g.elapsedMs, left) },
            )
        }
    }

    fun ghostTap() = deps.touchTests.ghostTap()

    /** "Start without the check": the round runs without the touchscreen check. */
    fun ghostSkipCheck() = deps.touchTests.ghostSkipCheck()

    /** Send report…: the preview, with the report's text made from what can be read now. */
    fun openReport() {
        _state.update { it.copy(reportOpen = true, reportWhole = false, reportNames = false, reportText = null, reportOutcome = ReportOutcome.NONE) }
        makeReport()
    }

    fun closeReport() = _state.update { it.copy(reportOpen = false, reportWhole = false, reportText = null) }

    fun setReportNames(on: Boolean) {
        // The old text goes at once: Share or GitHub pressed before the new one is made must not send the old names.
        _state.update { it.copy(reportNames = on, reportText = null) }
        makeReport()
    }

    fun showWholeReport(on: Boolean) = _state.update { it.copy(reportWhole = on) }

    /** Makes the report's text; tests swap it for a slow one. */
    internal var reportMaker: suspend (List<com.brumeh.pockethinge.touch.GhostRound>, Boolean) -> String =
        { rounds, names -> com.brumeh.pockethinge.touch.GhostReportMaker.text(deps, rounds, names) }

    private fun makeReport() {
        val names = _state.value.reportNames
        viewModelScope.launch {
            val rounds = _state.value.ghostRounds
            val text = reportMaker(rounds, names)
            val png = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                java.io.ByteArrayOutputStream().also { com.brumeh.pockethinge.touch.GhostReportMaker.maps(rounds).compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.size()
            }
            _state.update { if (it.reportNames == names && it.reportOpen) it.copy(reportText = text, reportBytes = text.toByteArray().size + png) else it }
        }
    }

    /** Share file: both files in Downloads, then Android's share menu. */
    fun shareReport() {
        val text = _state.value.reportText ?: return
        viewModelScope.launch {
            val files = com.brumeh.pockethinge.touch.GhostReportMaker.save(getApplication(), text, _state.value.ghostRounds)
            if (files != null) com.brumeh.pockethinge.touch.GhostReportMaker.share(getApplication(), files)
            _state.update { it.copy(reportOpen = false, reportOutcome = if (files != null) ReportOutcome.SHARED else ReportOutcome.FAILED, reportFiles = files?.let { f -> f.txtName to f.pngName }) }
        }
    }

    /** Open GitHub form: the summary in the link, the full report on the clipboard, both files in Downloads. */
    fun githubReport() {
        val text = _state.value.reportText ?: return
        viewModelScope.launch {
            val files = com.brumeh.pockethinge.touch.GhostReportMaker.save(getApplication(), text, _state.value.ghostRounds)
            val summary = com.brumeh.pockethinge.touch.GhostReport.lines(_state.value.ghostRounds).joinToString("\n")
            val sent = com.brumeh.pockethinge.touch.GhostReportMaker.github(getApplication(), summary, text)
            // Saved but the form or the clipboard failed: the files are still in Downloads, and the line says so.
            val outcome = if (files == null) ReportOutcome.FAILED else if (sent) ReportOutcome.GITHUB else ReportOutcome.SHARED
            _state.update { it.copy(reportOpen = false, reportOutcome = outcome, reportFiles = files?.let { f -> f.txtName to f.pngName }) }
        }
    }

    fun clearGhost() {
        _state.update { it.copy(ghostRounds = emptyList(), ghostStopped = null, ghostChosen = null, reportOutcome = ReportOutcome.NONE) }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { com.brumeh.pockethinge.touch.GhostStore.clear(getApplication<Application>().filesDir) }
    }

    private fun onOutcome(o: TestOutcome) {
        val topFast = _state.value.topRefresh?.let { TopRefresh.of(it).fast } ?: true
        _state.update {
            when (o) {
                is TestOutcome.Check -> it.copy(testing = null, check = TouchStats.check(o.latencies, o.missed, o.total, topFast))
                is TestOutcome.Accuracy -> it.copy(testing = null, accuracy = it.accuracy + (it.tool to TouchStats.accuracy(o.errorsPx, o.missed, o.total)))
            }
        }
    }

    override fun onCleared() {
        deps.touchTests.stop()
    }

    private fun fix(action: suspend () -> Boolean) {
        viewModelScope.launch {
            val ok = action()
            readFixes()
            _state.update { it.copy(fixFailed = !ok) }
        }
    }

    /** Swap screens as [Placement.swap] plans it (the UI confirms first when an app has to reopen). */
    fun swap() = place { s -> deps.placement.swap(Placement.swap(s)) }

    fun closeBottom() = place { s -> s.bottom?.let { deps.placement.close(it) } ?: true }

    private fun place(action: suspend (Screens) -> Boolean) {
        val s = _state.value.screens ?: return
        if (_state.value.placing) return
        viewModelScope.launch {
            _state.update { it.copy(placing = true, placeFailed = false) }
            val ok = action(s)
            // The window manager settles the tasks a moment after the commands return.
            kotlinx.coroutines.delay(800)
            readScreens()
            _state.update { it.copy(placing = false, placeFailed = !ok) }
        }
    }

    val shots = deps.screenshots.settings

    fun setShotWhat(w: ShotWhat) = deps.screenshots.setWhat(w)

    fun setShotFile(f: ShotFile) = deps.screenshots.setFile(f)

    /** Called after Hinge has moved to the back, so the screens show what the user wants kept. */
    fun screenshot() {
        viewModelScope.launch {
            // The window manager needs a moment to bring the app under Hinge back to the screen.
            kotlinx.coroutines.delay(600)
            val saved = deps.screenshots.take()
            ensureOverlay(getApplication(), deps.shell)
            val app = getApplication<Application>()
            val text = saved?.let {
                app.getString(R.string.shot_saved, app.getString(when (it) {
                    ShotSaved.TOP -> R.string.shot_saved_top
                    ShotSaved.BOTTOM -> R.string.shot_saved_bottom
                    ShotSaved.BOTH -> R.string.shot_saved_both
                    ShotSaved.TWO -> R.string.shot_saved_two
                }))
            } ?: app.getString(R.string.shot_failed)
            // Shown after the capture, so it is never in the picture.
            showShotNote(app, text)
        }
    }

    private val screenPrefs = app.getSharedPreferences("screens", android.content.Context.MODE_PRIVATE)
    private val _sameBright = MutableStateFlow(screenPrefs.getBoolean("same", false))
    val sameBright: StateFlow<Boolean> = _sameBright.asStateFlow()

    fun setSameBright(on: Boolean) {
        screenPrefs.edit().putBoolean("same", on).apply()
        _sameBright.value = on
        val top = _state.value.topBright?.let { Bright.topPct(it) }
        if (on && top != null) setBright(top = false, pct = top)
    }

    private var brightJob: kotlinx.coroutines.Job? = null

    /** Shown at once; written after the slider rests for a moment, so a held key sends one write. */
    fun setBright(top: Boolean, pct: Int) {
        val both = _sameBright.value && _state.value.backends.hasRoot
        val toTop = top || both
        val toBottom = !top || both
        _state.update {
            it.copy(
                topBright = if (toTop) Bright.topValue(pct) else it.topBright,
                bottomBright = if (toBottom) Bright.toValue(pct).toString() else it.bottomBright,
            )
        }
        brightJob?.cancel()
        brightJob = viewModelScope.launch {
            kotlinx.coroutines.delay(150)
            var ok = true
            if (toTop) ok = deps.topBright.set(Bright.topValue(pct))
            if (toBottom) ok = deps.bottomBright.set(Bright.toValue(pct).toString()) && ok
            _state.update { it.copy(screenFailed = !ok) }
            deps.safety.refresh()
        }
    }

    val tint = deps.tint.settings

    val screenOff = deps.screenOff.state

    fun turnScreenOff(mode: ScreenOffMode) {
        viewModelScope.launch {
            val ok = deps.screenOff.turnOff(mode)
            // The top's panel off leaves Hinge's page on the dark screen: Keep and Undo on the bottom.
            if (ok && mode == ScreenOffMode.TOP && deps.shell.status.value.hasRoot) deps.countdown.show(deps.appScope, onTop = false)
            _state.update { it.copy(screenFailed = !ok) }
            readScreens()
        }
    }

    fun keepScreenOff() = deps.screenOff.keep()

    fun bothScreensOn() {
        viewModelScope.launch {
            val ok = deps.screenOff.bothOn()
            _state.update { it.copy(screenFailed = !ok) }
            readScreens()
        }
    }

    fun setTint(t: TintSettings) {
        viewModelScope.launch {
            if (t.kind != TintKind.OFF) ensureOverlay(getApplication(), deps.shell)
            deps.tint.set(t)
            _state.update { it.copy(screenFailed = !deps.tint.restore()) }
        }
    }

    fun putEverythingBack() {
        viewModelScope.launch {
            deps.safety.putEverythingBack()
            readFixes()
            readKeyboard()
        }
    }

    fun safetyLeft() = deps.safety.pageLeft()

    fun applyAgain() {
        viewModelScope.launch { deps.safety.applyAgain() }
    }

    fun keepAsItIs() {
        viewModelScope.launch { deps.safety.keepAsItIs() }
    }

    fun setWake(on: Boolean) = deps.safety.setWake(on)

    /** Pocket Nuts' state, read while the caller runs it (only while its card is on screen). */
    suspend fun followNuts(update: (NutsState) -> Unit) = deps.nuts.follow(SystemClock::elapsedRealtime, update)

    fun setController(target: PadScreen) {
        viewModelScope.launch {
            val ok = deps.controller.set(target)
            _state.update { it.copy(controllerFailed = !ok) }
        }
    }

    fun installUpdate() {
        viewModelScope.launch { deps.updater.install() }
    }

    fun requestShizukuPermission() = deps.shell.shizuku.requestPermission()

    val shizukuSetup = deps.shizukuInstaller.state

    val shizukuAdbCommand: String? get() = deps.shizukuInstaller.adbCommand()

    fun installShizuku() {
        viewModelScope.launch {
            deps.shizukuInstaller.installLatest()
            refresh()
        }
    }

    /** Writes the "start Shizuku as root" script to Downloads for AYANEO's Root Script. */
    fun saveRootStarter() {
        val cmd = deps.shizukuInstaller.starterCommand() ?: return
        val path = RootStarter.saveToDownloads(getApplication(), cmd)
        _state.update { it.copy(rootStarterPath = path) }
    }

    fun openShizuku() = deps.shizukuInstaller.openShizuku()
}
