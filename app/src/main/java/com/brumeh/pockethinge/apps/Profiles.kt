package com.brumeh.pockethinge.apps

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.panel.PanelLogic
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.ScreenOffMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** What an app's profile sets while it is in front on the top screen; null / false: left alone. */
data class Profile(val controller: PadScreen? = null, val topPct: Int? = null, val bottomOff: Boolean = false) {
    val empty get() = controller == null && topPct == null && !bottomOff
}

/** Pure rules, checked in tests. */
object ProfileRules {
    /** Apps that draw their own page on the other screen: never turned off for them, and the panel leaves it alone. */
    private val DUAL = listOf(
        "me.magnum.melon", "org.azahar_emu.", "org.citra.", "io.github.lime3ds", "info.cemu.", "com.seedlessds",
        // Draw their own page on the other screen: a game's map or second screen, a companion, a library.
        "dev.nxnative.android.peanuts", "com.pokedaisy.app", "io.github.exaltds",
    )

    fun dualScreen(pkg: String) = DUAL.any { pkg.startsWith(it) }

    /**
     * Whether [pkg] coming to the front of the top screen ends [active]'s profile: another app, the
     * home screen or Hinge does; a keyboard, a system dialog or AYANEO's overlays don't.
     */
    fun leaves(pkg: String, active: String?, counts: Boolean, home: Boolean, self: String) =
        active != null && pkg != active && (counts || home || pkg == self)

    /** Put back only what is still the profile's: something the user changed since stays. */
    fun <T> putBack(before: T, ours: T, now: T): T? = if (now == ours && before != ours) before else null
}

/**
 * Screen profiles per app: applied when the app comes to the front of the top screen, put back when
 * another app, home or Hinge takes its place. Every write goes through the guarded parts, so the
 * Safety ledger, "Put everything back" and the temporary-state watchdog cover them.
 */
class Profiles(private val context: Context) {
    private val app get() = context.applicationContext as PocketHingeApp
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _applied = MutableStateFlow<Pair<String, Long>?>(null)
    /** The app whose profile was just applied, and when: the panel's one-line note. */
    val applied: StateFlow<Pair<String, Long>?> = _applied.asStateFlow()

    private var active: String? = null
    private var job: Job? = null
    /** What was there before the profile, for putting back. */
    private var beforeController: PadScreen? = null
    private var beforeTop: String? = null
    private var turnedOff = false

    /** The app on top by the last front change that counts (an app, home or Hinge): the last change wins. */
    @Volatile private var front: String? = null

    fun get(pkg: String): Profile {
        val o = runCatching { JSONObject(prefs.getString(pkg, null) ?: return Profile()) }.getOrNull() ?: return Profile()
        return Profile(
            o.optString("c").takeIf { it.isNotEmpty() }?.let { c -> PadScreen.entries.firstOrNull { it.name == c } },
            o.optInt("t", -1).takeIf { it >= 0 },
            o.optBoolean("b"),
        )
    }

    fun set(pkg: String, p: Profile) = prefs.edit {
        if (p.empty) remove(pkg)
        else putString(pkg, JSONObject().put("c", p.controller?.name ?: "").put("t", p.topPct ?: -1).put("b", p.bottomOff).toString())
    }

    /** From the helper: [pkg] came to the front of the top screen. */
    fun onFront(pkg: String) {
        val self = context.packageName
        if (pkg == active) {
            front = pkg
            return
        }
        val counts = app.games.counts(pkg)
        val home = isHome(pkg)
        if (counts || home || pkg == self) front = pkg
        if (ProfileRules.leaves(pkg, active, counts, home, self)) {
            job?.cancel()
            scope.launch { lock.withLock { putBack() } }
        }
        if (!counts || get(pkg).empty) return
        job?.cancel()
        job = scope.launch { lock.withLock { apply(pkg) } }
    }

    private suspend fun apply(pkg: String) {
        val p = get(pkg)
        active = pkg
        val shell = app.shell
        if (!shell.status.value.hasShell && !shell.refresh().hasShell) return
        p.controller?.let { want ->
            beforeController = app.controller.state.value
            app.controller.set(want)
        }
        p.topPct?.let { pct ->
            // With root this carries the panel's raw level too ("mode,setting,raw").
            beforeTop = app.topBright.current()
            app.topBright.set(Bright.topValue(pct))
        }
        if (p.bottomOff && !ProfileRules.dualScreen(pkg) && app.screenOff.state.value.mode == ScreenOffMode.NONE) {
            // A dual-screen game opens its bottom window a moment after it starts.
            delay(BOTTOM_WAIT)
            val snap = snap()
            if (active == pkg && front == pkg && snap != null && snap.topApp == pkg && !snap.bottomTaken && currentCoroutineContext().isActive) {
                // Not cancellable once started: a leave cancels this job, and a cancel inside turnOff (after the
                // screen went off) left turnedOff false, so the leave's putBack, queued behind, kept it off.
                withContext(NonCancellable) {
                    if (app.screenOff.turnOff(ScreenOffMode.BOTTOM)) {
                        // The user chose this for the game: no countdown; the notification and leaving the game bring it back.
                        app.screenOff.keep()
                        turnedOff = true
                    }
                    // Left while the screen went off: a leave that came before this app was active queued no putBack.
                    if (front != pkg) putBack()
                }
                if (turnedOff && active == pkg) watch(pkg)
            }
        }
        _applied.value = pkg to System.currentTimeMillis()
    }

    private suspend fun snap() = runCatching {
        val out = app.shell.exec(app.shell.readPrivilege, PanelLogic.SNAP_COMMAND).output
        PanelLogic.snap(out.substringBefore(PanelLogic.SPLIT), out.substringAfter(PanelLogic.SPLIT), context.packageName, app.games::keepsBottom, app.games::isFrontend, app.games::keepsOther)
    }.getOrNull()

    /**
     * While the profile holds the bottom off, what is on top is read from the screens themselves, at once and then
     * every [WATCH_MS]: a leave can come while the off still runs (it takes a second or two), and the front events
     * can miss one. Once [pkg] is no longer on top, everything goes back.
     */
    private fun watch(pkg: String) {
        scope.launch {
            while (active == pkg && turnedOff) {
                val s = snap()
                if (s != null && s.topApp != pkg) {
                    lock.withLock { if (active == pkg) putBack() }
                    return@launch
                }
                delay(WATCH_MS)
            }
        }
    }

    private suspend fun putBack() {
        val pkg = active ?: return
        val p = get(pkg)
        active = null
        // Still Hinge's off while it is on the ledger, whatever the state reads (a refresh can read the dark bottom
        // as lit for a moment); off the ledger, the user already brought it back. Failed: the next leave tries again.
        if (turnedOff && (!app.safety.changed(app.screenOff) || app.screenOff.bothOn())) turnedOff = false
        beforeController?.let { before ->
            p.controller?.let { ours -> ProfileRules.putBack(before, ours, app.controller.state.value)?.let { app.controller.set(it) } }
        }
        beforeTop?.let { before ->
            p.topPct?.let { pct ->
                ProfileRules.putBack(Bright.topSetting(before), Bright.topValue(pct), Bright.topSetting(app.topBright.current()))?.let { setting ->
                    app.topBright.set(setting)
                    // The framework picks its own panel level for a setting; the one the user saw goes back (root).
                    before.split(',').getOrNull(2)?.toIntOrNull()?.let { raw ->
                        runCatching { app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, Bright.settleThenWrite(raw)) }
                    }
                }
            }
        }
        beforeController = null
        beforeTop = null
    }

    private fun isHome(pkg: String): Boolean {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.queryIntentActivities(home, 0).any { it.activityInfo.packageName == pkg }
    }

    private companion object {
        const val BOTTOM_WAIT = 3_000L
        const val WATCH_MS = 2_000L
    }
}
