package com.brumeh.pockethinge.apps

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.edit
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Which screen an app should open on; null in the store = not set. */
enum class OpensOn(val display: Int) { TOP(Placement.TOP), BOTTOM(Placement.BOTTOM) }

/** Pure rules and list edits, checked in tests. */
object GameRules {
    /** Apps that never go in the Games list: Hinge, AYANEO's own, the system's. */
    /**
     * 0.9.1's "Bottom panel over this app" choices ([old] key prefix) as "Can use the bottom screen" ([new]): only an
     * explicit off (the app kept the bottom) carries over; an on is the default now. Returns what to set and remove.
     */
    fun migrate(saved: Map<String, *>, old: String, new: String): Pair<Map<String, Boolean>, List<String>> {
        val keys = saved.keys.filter { it.startsWith(old) }
        return keys.filter { saved[it] == false }.associate { new + it.removePrefix(old) to true } to keys
    }

    fun listed(pkg: String, self: String) =
        pkg != self && !pkg.startsWith("com.ayaneo.") && !pkg.startsWith("com.android.") && pkg != "android"

    /**
     * The display to move [pkg] to when it came up on [display] against its rule, or null: no rule,
     * already right, or an app that breaks when moved (it opens on the right screen only from Hinge).
     */
    fun moveTo(rule: OpensOn?, display: Int, pkg: String): Int? =
        rule?.display?.takeIf { it != display && !Placement.reopensOnMove(pkg) }

    /** `enabled_accessibility_services` with [component] added at the end; the others kept as they are. */
    fun append(list: String?, component: String): String {
        val items = list.orEmpty().split(':').filter { it.isNotEmpty() }
        return if (component in items) items.joinToString(":") else (items + component).joinToString(":")
    }

    /** The list without [component]; the others kept in their order. */
    fun remove(list: String?, component: String) = list.orEmpty().split(':').filter { it.isNotEmpty() && it != component }.joinToString(":")

    fun has(list: String?, component: String) = component in list.orEmpty().split(':')

    /** The same removal from a shell, for the root watchdog. */
    fun removeCommand(component: String) =
        "v=\$(settings get secure $KEY); settings put secure $KEY \"\$(echo \"\$v\" | tr ':' '\\n' | grep -vxF '$component' | tr '\\n' ':' | sed 's/:\$//')\""

    const val KEY = "enabled_accessibility_services"

    /**
     * The list as shown: in [frozen]'s order (the order when the section opened), apps seen since
     * appended at the end, apps gone dropped. So nothing moves under the pad while the page is open.
     */
    fun <T> keepOrder(frozen: List<String>, current: List<T>, key: (T) -> String): List<T> {
        val byKey = current.associateBy(key)
        val kept = frozen.mapNotNull { byKey[it] }
        return kept + current.filter { key(it) !in frozen }
    }
}

/**
 * The apps seen in front on each screen and each app's "Opens on" rule. The helper reports what
 * comes to the front; an app with a rule that shows up on the other screen is moved there when it
 * copes with a move.
 */
class Games(private val context: Context, private val shell: ShellManager, private val placement: AppPlacement) {
    private val prefs = context.getSharedPreferences("games", Context.MODE_PRIVATE)

    init {
        val (set, remove) = GameRules.migrate(prefs.all, PANEL_OVER, KEEPS_BOTTOM)
        if (remove.isNotEmpty()) prefs.edit { set.forEach { (k, v) -> putBoolean(k, v) }; remove.forEach { remove(it) } }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Entry(val pkg: String, val lastSeen: Long, val rule: OpensOn?, val keepsBottom: Boolean = false)

    private val _list = MutableStateFlow(read())
    /** Most recently seen first. */
    val list: StateFlow<List<Entry>> = _list.asStateFlow()

    private fun read(): List<Entry> {
        val seen = runCatching { JSONObject(prefs.getString(SEEN, "{}")!!) }.getOrDefault(JSONObject())
        return seen.keys().asSequence().map { p ->
            Entry(p, seen.getLong(p), prefs.getString(RULE + p, null)?.let { r -> OpensOn.entries.firstOrNull { it.name == r } }, keepsBottom(p))
        }.sortedByDescending { it.lastSeen }.toList()
    }

    fun rule(pkg: String) = prefs.getString(RULE + pkg, null)?.let { r -> OpensOn.entries.firstOrNull { it.name == r } }

    fun setRule(pkg: String, rule: OpensOn?) {
        prefs.edit { if (rule == null) remove(RULE + pkg) else putString(RULE + pkg, rule.name) }
        _list.value = read()
    }

    /**
     * [pkg] may keep the bottom screen: the bottom panel, which otherwise shows over whatever is there while an app
     * runs on top, leaves it alone. By default dual-screen emulators and apps set to open on the bottom.
     */
    fun keepsBottom(pkg: String) =
        prefs.getBoolean(KEEPS_BOTTOM + pkg, ProfileRules.dualScreen(pkg) || rule(pkg) == OpensOn.BOTTOM || isFrontend(pkg))

    /** [pkg] as the game: it keeps the other screen too when it is a dual-screen emulator, a frontend or the user says so. */
    fun keepsOther(pkg: String) = prefs.getBoolean(KEEPS_BOTTOM + pkg, ProfileRules.dualScreen(pkg) || isFrontend(pkg))

    /**
     * A launcher or frontend: it declares the HOME or SECONDARY_HOME category. It keeps the bottom screen only while
     * it is on top; once it starts a game there, the panel takes the bottom.
     */
    fun isFrontend(pkg: String): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        // Read again after a minute, so a frontend installed meanwhile counts without a restart.
        val c = frontends?.takeIf { now - it.first < 60_000 } ?: (now to readFrontends()).also { frontends = it }
        return pkg in c.second
    }

    private var frontends: Pair<Long, Set<String>>? = null

    private fun readFrontends(): Set<String> = listOf(android.content.Intent.CATEGORY_HOME, android.content.Intent.CATEGORY_SECONDARY_HOME).flatMap { c ->
        // Negative priority: a fallback, not a launcher (Settings' FallbackHome, -1000, for while the device starts).
        context.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(c), 0)
            .filter { it.priority >= 0 }.map { it.activityInfo.packageName }
    }.toSet()

    fun setKeepsBottom(pkg: String, on: Boolean) {
        prefs.edit { putBoolean(KEEPS_BOTTOM + pkg, on) }
        _list.value = read()
    }

    /** An app the Games list keeps: listed and has a launcher entry. */
    fun counts(pkg: String) = GameRules.listed(pkg, context.packageName) && context.packageManager.getLaunchIntentForPackage(pkg) != null

    fun installed(pkg: String) = runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess

    /** The app declares itself a game (android:isGame or appCategory game); tools and launchers don't. */
    fun isGame(pkg: String) = runCatching {
        context.packageManager.getApplicationInfo(pkg, 0).category == android.content.pm.ApplicationInfo.CATEGORY_GAME
    }.getOrDefault(false)

    fun onFront(pkg: String, display: Int) {
        if (!counts(pkg)) return
        val seen = runCatching { JSONObject(prefs.getString(SEEN, "{}")!!) }.getOrDefault(JSONObject())
        seen.put(pkg, System.currentTimeMillis())
        prefs.edit { putString(SEEN, seen.toString()) }
        _list.value = read()
        val to = GameRules.moveTo(rule(pkg), display, pkg) ?: return
        scope.launch {
            val task = placement.task(pkg, display) ?: return@launch
            runCatching { shell.exec(Privilege.SHELL, Placement.moveCommand(task, to)) }
        }
    }

    /**
     * Open: an app that runs on the other screen and breaks when moved must be closed and opened
     * again, which ends it: the caller asks first.
     */
    suspend fun openEndsIt(pkg: String): Boolean {
        val (_, d) = placement.find(pkg) ?: return false
        return d != target(pkg) && Placement.reopensOnMove(pkg)
    }

    /**
     * Opens [pkg] on its screen (its rule, else the top): launched there when it isn't running, moved
     * there when it copes, otherwise closed and opened there again.
     */
    suspend fun open(pkg: String): Boolean = withContext(Dispatchers.IO) {
        val component = context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString() ?: return@withContext false
        val to = target(pkg)
        val running = placement.find(pkg)
        suspend fun run(cmd: String) = runCatching { shell.exec(Privilege.SHELL, cmd).ok }.getOrDefault(false)
        when {
            running == null || running.second == to -> run(Placement.launchCommand(component, to))
            !Placement.reopensOnMove(pkg) -> run(Placement.moveCommand(running.first, to))
            else -> run(Placement.closeCommand(running.first)).also { kotlinx.coroutines.delay(500) } && run(Placement.launchCommand(component, to))
        }
    }

    private fun target(pkg: String) = (rule(pkg) ?: OpensOn.TOP).display

    private companion object {
        const val SEEN = "seen"
        const val RULE = "rule."
        const val KEEPS_BOTTOM = "keeps_bottom."

        /** 0.9.1's opt-in "Bottom panel over this app": only an explicit off (the app kept the bottom) carries over. */
        const val PANEL_OVER = "panel_over."
    }
}

/**
 * The Hinge helper in the accessibility list, kept on the Safety ledger: "on" / "off". Turning it on
 * appends Hinge's service to the list; putting it back removes only Hinge's, whatever else changed.
 * Lasting: the user turned it on, so a crash does not turn it off.
 */
class HelperAccess(private val context: Context, private val shell: ShellManager, private val safety: Safety) : Guarded {
    private val cr = context.contentResolver
    private val component = ComponentName(context, HingeHelper::class.java).flattenToString()

    override val id = "helper"
    override val label = R.string.helper_title
    override val reapplyOnWake = false
    override val lasting = true

    val on: Boolean get() = GameRules.has(Settings.Secure.getString(cr, GameRules.KEY), component)

    override suspend fun current() = if (on) ON else OFF

    override fun writeDirect(value: String): Boolean = runCatching {
        val list = Settings.Secure.getString(cr, GameRules.KEY)
        Settings.Secure.putString(cr, GameRules.KEY, if (value == ON) GameRules.append(list, component) else GameRules.remove(list, component))
    }.getOrDefault(false)

    override suspend fun write(value: String): Boolean = withContext(Dispatchers.IO) {
        // With the app's own grant when it has one, else through the shell.
        if (writeDirect(value) && current() == value) return@withContext true
        if (!shell.status.value.hasShell) return@withContext false
        val list = Settings.Secure.getString(cr, GameRules.KEY)
        val next = if (value == ON) GameRules.append(list, component) else GameRules.remove(list, component)
        runCatching { shell.exec(Privilege.SHELL, "settings put secure ${GameRules.KEY} '$next'; settings put secure accessibility_enabled 1").ok }.getOrDefault(false) &&
            current() == value
    }

    override fun shellCommand(value: String) =
        if (value == OFF) GameRules.removeCommand(component) else "true"

    override fun describe(value: String) = if (value == ON) R.string.helper_on else R.string.helper_off

    /** Turns it on after the disclosure; false without access (then Android's own screen is the way). */
    suspend fun turnOn(): Boolean {
        safety.beforeWrite(this)
        val ok = write(ON)
        if (ok) safety.wrote(this, ON)
        return ok
    }

    companion object {
        const val ON = "on"
        const val OFF = "off"
    }
}

/**
 * The Hinge helper: told when a window comes to the front, it passes the app and its screen to
 * [Games]. It reads no window content and sends nothing anywhere.
 */
class HingeHelper : AccessibilityService() {
    private var pad: com.brumeh.pockethinge.input.PadSession? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        // Only an activity is the app in front: an overlay (another app's FPS counter) sends these too.
        if (!isActivity(pkg, event.className?.toString())) return
        // Hinge's invisible focus step: never an app coming to the front (it would end the profile of a game in front).
        if (event.className?.toString() == com.brumeh.pockethinge.automation.AutomationActivity::class.java.name) return
        val app = application as PocketHingeApp
        app.games.onFront(pkg, event.displayId)
        if (event.displayId == Placement.TOP) {
            // Home or AYANEO's launcher on top: the game that was in front is gone (Hinge itself keeps it).
            if (app.games.counts(pkg)) app.companion.onFront(pkg) else if (pkg != packageName) app.companion.onLeft()
        }
        if (event.displayId == Placement.TOP) app.profiles.onFront(pkg)
    }

    private val activities = HashMap<String, Boolean>()

    private fun isActivity(pkg: String, cls: String?): Boolean = cls != null && activities.getOrPut("$pkg/$cls") {
        runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess
    }

    override fun onInterrupt() = Unit

    /** The touchpad: only while the user asked for it (Start, the panel's tile); false when it can't show. */
    fun startPad(touchpad: com.brumeh.pockethinge.input.Touchpad): Boolean {
        if (pad != null) return true
        val shell = (application as PocketHingeApp).shell
        val hasShell = shell.status.value.hasShell
        // Mouse runs a virtual mouse (uid shell may create uinput devices); Touch is the gesture pointer.
        val mouse = com.brumeh.pockethinge.input.PadMath.mode(touchpad.chosen.value, hasShell) == com.brumeh.pockethinge.input.PadMode.MOUSE
        val spawn: (suspend () -> Process?)? = if (mouse) suspend { shell.spawn(com.brumeh.pockethinge.input.VirtualMouse.COMMAND) } else null
        // Mouse in DOSBox Pure's Touchpad mode moves nothing: the pad says how to switch the core.
        // The app on top is read from the system, as the panel does: Hinge's own record is empty after a restart.
        val dosbox: (suspend () -> Boolean)? = if (mouse) suspend {
            val p = shell.readPrivilege
            val snap = runCatching { shell.exec(p, com.brumeh.pockethinge.panel.PanelLogic.SNAP_COMMAND).output }.getOrDefault("")
                .split(com.brumeh.pockethinge.panel.PanelLogic.SPLIT).let { com.brumeh.pockethinge.panel.PanelLogic.snap(it.getOrElse(0) { "" }, it.getOrElse(1) { "" }, packageName) }
            com.brumeh.pockethinge.input.DosBoxMouse.touchpadMode(runCatching { shell.exec(p, com.brumeh.pockethinge.input.DosBoxMouse.COMMAND).output }.getOrDefault(""), snap?.topApp)
        } else null
        val s = com.brumeh.pockethinge.input.PadSession(this, touchpad, spawn, canSwitch = hasShell, dosbox = dosbox) { touchpad.stop() }
        if (!s.start()) return false
        pad = s
        touchpad.active.value = true
        return true
    }

    fun stopPad() {
        pad?.stop()
        pad = null
    }

    override fun onDestroy() {
        stopPad()
        (application as PocketHingeApp).touchpad.active.value = false
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        /** The running helper, if the user turned it on. */
        @Volatile var instance: HingeHelper? = null
            private set
    }
}
