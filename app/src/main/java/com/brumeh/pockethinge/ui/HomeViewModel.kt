package com.brumeh.pockethinge.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.apps.Screens
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.touch.EdgeBack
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
    val edgeBack: String? = null,
    /** Hinge changed them (their before values are kept). */
    val refreshChanged: Boolean = false,
    val edgeChanged: Boolean = false,
    val fixFailed: Boolean = false,
)

/** The AYANEO Pocket DS, by what its firmware reports (`ro.product.manufacturer` / `ro.product.model`). */
fun isPocketDs(manufacturer: String, model: String): Boolean =
    manufacturer.equals("AYANEO", ignoreCase = true) && model.trim().equals("Pocket DS", ignoreCase = true)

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
        }
    }

    /** Access only, cheap enough to poll while the user flips switches in Settings or Shizuku. */
    fun refreshAccess() {
        viewModelScope.launch {
            val backends = deps.shell.refresh()
            _state.update { it.copy(backends = backends, controllerWritable = deps.controller.canWrite) }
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
                topRefresh = deps.topRefresh.current(),
                edgeBack = deps.edgeBack.current(),
                refreshChanged = deps.safety.changed(deps.topRefresh),
                edgeChanged = deps.safety.changed(deps.edgeBack),
            )
        }
    }

    fun setTopFast() = fix { deps.topRefresh.set(TopRefresh.FAST_VALUE) }

    fun undoTopRefresh() = fix { deps.safety.putBack(deps.topRefresh) }

    fun setEdgeBack(e: EdgeBack) = fix { deps.edgeBack.set("${e.scale},${e.scale}") }

    val touchLocked = deps.touchLock.locked

    /** The route a lock would take now (NONE = it can't). */
    fun lockRoute() = deps.touchLock.route()

    fun lockTouch() = fix { deps.touchLock.lock() }

    fun unlockTouch() = fix { deps.touchLock.unlock() }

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

    fun putEverythingBack() {
        viewModelScope.launch { deps.safety.putEverythingBack() }
    }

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
