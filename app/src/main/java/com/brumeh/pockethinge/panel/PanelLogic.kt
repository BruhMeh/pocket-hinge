package com.brumeh.pockethinge.panel

import com.brumeh.pockethinge.nuts.NutsLive
import com.brumeh.pockethinge.nuts.NutsProfile
import com.brumeh.pockethinge.nuts.NutsState

/** What the top screen and the bottom screen hold, read from two small dumps. */
data class Screensnap(
    /** The app in front on the top screen; null when it is the home launcher. */
    val topApp: String?,
    /** Something other than AYANEO's launcher owns the bottom: a task or a window of another app. */
    val bottomTaken: Boolean,
    /** A dual-screen frontend's view is on the bottom (the panel may cover it, but never sends it away). */
    val frontendBelow: Boolean = false,
)

/**
 * The panel's pure parts: when it shows, what the bottom screen holds, the AutoTDP word and its
 * dwell, the alert hold. Checked in tests.
 */
object PanelLogic {
    /** Packages whose windows on the bottom screen are not an app using it. */
    private val OWN_BOTTOM = listOf("com.ayaneo.", "com.android.systemui", "android")

    /**
     * The panel shows when the user turned it on and may draw over apps, an app other than the
     * launcher is in front on top, nothing but AYANEO's launcher has the bottom, the user did not
     * hide it for this app, and both screens are on.
     */
    fun shows(on: Boolean, overlay: Boolean, snap: Screensnap?, hiddenFor: String?, screenOff: Boolean, keysShowing: Boolean): Boolean =
        on && overlay && snap != null && snap.topApp != null && !snap.bottomTaken && hiddenFor != snap.topApp && !screenOff && !keysShowing

    /**
     * From `dumpsys activity activities | grep -E "^Display #|\* Task\{"` and
     * `dumpsys window windows | grep -E "Window #|mDisplayId=|isVisible="`. [self]: Hinge, whose own
     * windows (this panel, the keys) never count as an app on the bottom.
     */
    fun snap(tasks: String, windows: String, self: String, frontend: (String) -> Boolean = { false }): Screensnap {
        var display = -1
        var top: String? = null
        var topSeen = false
        // Visible apps on the bottom, by package.
        val bottom = mutableListOf<String>()
        // The task's affinity (A=) is not always its package (Settings: com.android.settings.root, RetroHRAI's
        // second screen: com.retrohrai.launcher.secondary): the first activity listed under a task names the app.
        var naming: ((String) -> Unit)? = null
        // Root tasks only (two spaces in): the dump lists every task again, nested, under the last display.
        val task = Regex("""^  \* Task\{\w+ #\d+ type=(\w+)(?: A=\d+:([\w.]+))? .*?visible=(true|false)""")
        val activity = Regex("""\* Hist\s+#\d+: ActivityRecord\{\w+ u\d+ ([\w.]+)/""")
        tasks.lineSequence().forEach { line ->
            Regex("""^Display #(\d+)""").find(line.trim())?.let { display = it.groupValues[1].toInt(); naming = null; return@forEach }
            naming?.let { name ->
                activity.find(line)?.takeIf { it.groupValues[1] !in com.brumeh.pockethinge.apps.Placement.PASSING }?.let {
                    name(it.groupValues[1])
                    naming = null
                    return@forEach
                }
            }
            val m = task.find(line) ?: return@forEach
            val (type, pkg, visible) = m.destructured
            naming = null
            if (display == 0 && !topSeen) {
                topSeen = true
                top = if (type == "home") null else pkg
                if (top != null) naming = { top = it }
            }
            if (display == 2 && type != "home" && visible == "true") {
                bottom += pkg
                val i = bottom.lastIndex
                naming = { bottom[i] = it }
            }
        }
        // Hinge's own pages on top are no game.
        if (top == self) top = null
        // A dual-screen frontend left on the bottom while another app (its game) runs on top is a launcher.
        fun uses(pkg: String) = pkg != self && !(pkg != top && frontend(pkg))
        val bottomTask = bottom.any(::uses)
        var frontendBelow = bottom.any { it != self && frontend(it) }
        // A frontend on top holds both screens, its bottom view shown or not: it is no game to put the panel under.
        val frontendTop = top?.let(frontend) == true
        var bottomWindow = false
        var name: String? = null
        var onBottom = false
        fun close() {
            val pkg = name?.substringBefore('/')
            if (onBottom && pkg != null && '.' in pkg && OWN_BOTTOM.none { pkg == it || pkg.startsWith(it) }) {
                if (uses(pkg)) bottomWindow = true
                if (pkg != self && frontend(pkg)) frontendBelow = true
            }
        }
        windows.lineSequence().forEach { line ->
            Regex("""Window #\d+ Window\{\w+ u\d+ ([^}]+)\}""").find(line)?.let {
                name = it.groupValues[1].trim()
                onBottom = false
                return@forEach
            }
            if (Regex("""mDisplayId=2\b""").containsMatchIn(line)) onBottom = true
            if (line.contains("isVisible=true")) close()
        }
        return Screensnap(top, bottomTask || bottomWindow || frontendTop, frontendBelow)
    }

    /** The command that prints both dumps, small: filtered on the device. */
    const val SNAP_COMMAND =
        "dumpsys activity activities | grep -E '^Display #|\\* Task\\{|\\* Hist'; echo '--windows--'; " +
            "dumpsys window windows | grep -E 'Window #|mDisplayId=|isVisible='"

    const val SPLIT = "--windows--"

    /** Nuts' AutoTDP word, in Nuts' own terms; [limit] wins, as in Nuts' overlay. */
    enum class Word { HOLDING, CUT, RAISED, REVERTED, WAITING, OFF, LIMIT_SYSTEM, LIMIT_REACH }

    fun word(live: NutsLive): Word = when {
        live.limit == "system" -> Word.LIMIT_SYSTEM
        live.limit == "reach" -> Word.LIMIT_REACH
        !live.autoOn -> Word.OFF
        else -> when (live.action) {
            "holding" -> Word.HOLDING
            "cut" -> Word.CUT
            "raised" -> Word.RAISED
            "reverted" -> Word.REVERTED
            else -> Word.WAITING // the first cycle has no action yet
        }
    }

    /** A cut, raise or undo stays at least this long, so a cut then a hold is not a 2 s flash. */
    const val DWELL_MS = 4_000L

    /** What to show now: the new word, unless the one on screen is an event that has not stayed [DWELL_MS]. */
    fun dwell(shown: Word?, shownAt: Long, next: Word, now: Long): Pair<Word, Long> {
        if (shown == null || shown == next) return next to (if (shown == next) shownAt else now)
        val event = shown == Word.CUT || shown == Word.RAISED || shown == Word.REVERTED
        return if (event && now - shownAt < DWELL_MS) shown to shownAt else next to now
    }

    /** An alert turns on once its condition has held 5 s and off 5 s after it ends. */
    const val ALERT_HOLD_MS = 5_000L

    /** [since]: when the condition last changed; returns (on, since) for the next call. */
    fun alert(on: Boolean, condition: Boolean, since: Long, now: Long): Pair<Boolean, Long> = when {
        condition == on -> on to now
        now - since >= ALERT_HOLD_MS -> condition to now
        else -> on to since
    }

    /** Battery and heat thresholds when Nuts gives none. */
    const val BATTERY_LOW = 15
    const val CPU_HOT = 85.0

    /** The Nuts line under the FPS when there is no AutoTDP word. */
    enum class NutsLine { NONE, MISSING, UPDATE, IDLE }

    fun nutsLine(state: NutsState): NutsLine = when (state) {
        NutsState.NotInstalled -> NutsLine.MISSING
        NutsState.NoAccess -> NutsLine.UPDATE
        is NutsState.Idle -> NutsLine.IDLE
        else -> NutsLine.NONE
    }

    /** Minutes as "1 h 05" or "42 min". */
    fun timeLeft(minutes: Long?): String? = minutes?.takeIf { it >= 0 }?.let { if (it >= 60) "%d h %02d".format(it / 60, it % 60) else "$it min" }

    /** Half the user's bottom level, never below 8 of 255; null when it is already that low. */
    fun dimLevel(user: Int): Int? = (user / 2).coerceAtLeast(8).takeIf { it < user }

    fun backlight(level: Int) = "echo $level > /sys/class/backlight/panel1-backlight/brightness"

    /** SurfaceFlinger's page-flip count: how many frames the screens have shown. */
    const val FLIPS_COMMAND = "service call SurfaceFlinger 1013"

    /** The count from `Result: Parcel(00001234   '4...')`; null when the call failed. */
    fun flips(output: String): Long? = Regex("""Parcel\(\s*([0-9a-fA-F]{8})""").find(output)?.groupValues?.get(1)?.toLongOrNull(16)

    /** Frames per second over [ms]; null for a gap too short or long to mean anything, or a wrapped count. */
    fun fps(frames: Long, ms: Long): Int? = if (frames < 0 || ms !in 500..10_000) null else Math.round(frames * 1000.0 / ms).toInt()

    /**
     * The game the Guide tab shows for [top]: the user's pick while that app stays on top, else the
     * game found inside it (an emulator), else the app itself.
     */
    fun guideKey(top: String?, found: com.brumeh.pockethinge.companion.EmuGame?, picked: Pair<String, String>?): String? = when {
        top == null -> null
        picked != null && picked.first == top -> picked.second
        found != null && found.pkg == top -> found.key
        else -> com.brumeh.pockethinge.companion.Companion.APP + top
    }

    /** Touch goes back to Glance after the user's quiet time; Performance waits at least 30 s (its rows take a while to read). */
    fun quietMs(tab: PanelTab, quietAfterS: Int): Long = (if (tab == PanelTab.PERFORMANCE) maxOf(quietAfterS, PERF_QUIET_S) else quietAfterS) * 1_000L

    const val PERF_QUIET_S = 30

    /** The Nuts profile that applies to [top]: its own, else the default (key ""). */
    fun profileFor(profiles: List<NutsProfile>, top: String?): NutsProfile? =
        profiles.firstOrNull { top != null && it.key == top } ?: profiles.firstOrNull { it.key == "" }

    /** The panel left because the top went home and nothing holds the bottom (a frontend's view stays): AYANEO's page must come back. */
    fun freesBottom(snap: Screensnap?, keysShowing: Boolean): Boolean =
        snap != null && snap.topApp == null && !snap.bottomTaken && !snap.frontendBelow && !keysShowing

    /** AYANEO's bottom launcher, its home intent delivered again (no chooser: limited to its package). */
    const val FREE_BOTTOM_COMMAND =
        "am start --display 2 -a android.intent.action.MAIN -c android.intent.category.SECONDARY_HOME -p com.ayaneo.home"

    /** The panel's window is made again when the type it needs changed or the helper it was made with is gone. */
    fun newWindow(type: Int, wanted: Int, sameHelper: Boolean): Boolean = type != wanted || !sameHelper

    /** Nuts' answer to an overlay it may not draw. */
    const val OVERLAY_NOT_ALLOWED = "overlay_not_allowed"

    /** After a set of [key]: an overlay refused for the permission shows the hint; an overlay set that worked clears it. */
    fun overlayBlocked(was: Boolean, key: String, reply: com.brumeh.pockethinge.nuts.NutsClient.Reply): Boolean =
        if (key != "overlay") was else !reply.ok && reply.error == OVERLAY_NOT_ALLOWED

    /** Turning the panel on with the helper off asks for the helper too; turning it off never touches the helper. */
    fun askHelper(turningOn: Boolean, helperOn: Boolean): Boolean = turningOn && !helperOn
}
