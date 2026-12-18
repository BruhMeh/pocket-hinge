package com.brumeh.pockethinge.apps

/** A task as `dumpsys activity activities` lists it. [rootTaskId] is what move and close take. */
data class ScreenTask(val taskId: Int, val rootTaskId: Int, val pkg: String, val home: Boolean, val visible: Boolean)

/** The app shown on each screen, Hinge itself left out on the top; null = nothing but the home screen. */
data class Screens(val top: ScreenTask?, val bottom: ScreenTask?)

/** What Swap does: tasks moved as they are, apps closed and opened again on the other screen. */
data class SwapPlan(val moves: List<Pair<ScreenTask, Int>>, val reopens: List<Pair<ScreenTask, Int>>) {
    val empty: Boolean get() = moves.isEmpty() && reopens.isEmpty()
}

/**
 * Apps on the right screen, from `dumpsys activity activities` and `cmd activity`. Pure, so the
 * parsing and the decisions are checked in tests; [AppPlacement] runs the commands.
 */
object Placement {
    const val TOP = 0
    const val BOTTOM = 2

    /**
     * Apps whose picture or second screen breaks when their task moves to the other display (each
     * keeps the old size, or loses its second window): they are closed and opened again there.
     * Measured on the Pocket DS: RetroArch, PPSSPP's UI, WatermelonDS. DuckStation and Azahar adapt.
     */
    private val REOPEN = listOf("com.retroarch", "org.ppsspp.", "me.magnum.melondualds")

    fun reopensOnMove(pkg: String) = REOPEN.any { pkg == it || pkg.startsWith(if (it.endsWith(".")) it else "$it.") }

    private val TASK = Regex("""^\s*\* Task\{\w+ #(\d+) type=(\w+) A=\d+:([\w.]+) """)
    private val ROOT = Regex(""" rootTaskId=(\d+) """)
    private val VISIBLE = Regex(""" visible=(true|false) """)
    private val DISPLAY = Regex("""^Display #(\d+) """)
    private val ACTIVITY = Regex("""^\s*\* Hist\s+#\d+: ActivityRecord\{\w+ u\d+ ([\w.]+)/""")

    /**
     * System steps that leave an activity on top of another app's task (the installer's after "Open"): they never
     * name the task, the next activity under them does.
     */
    val PASSING = setOf(
        "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller",
    )

    /** Tasks per display id, top first, from the first listing in the dump (the per-display one). */
    fun parse(dump: String): Map<Int, List<ScreenTask>> {
        val out = linkedMapOf<Int, MutableList<ScreenTask>>()
        var display: Int? = null
        // The affinity (A=) is not always the package (Settings: com.android.settings.root): the task's first
        // activity line names the app.
        var named = true
        for (line in dump.lineSequence()) {
            DISPLAY.find(line)?.let {
                display = it.groupValues[1].toInt()
                return@let
            }
            // The listing ends at the next unindented section (ActivityTaskSupervisor state…).
            if (display != null && line.isNotEmpty() && !line[0].isWhitespace() && !line.startsWith("Display #")) break
            val d = display ?: continue
            val a = if (named) null else ACTIVITY.find(line)?.takeIf { it.groupValues[1] !in PASSING }
            if (a != null) {
                out[d]?.let { list -> list[list.lastIndex] = list.last().copy(pkg = a.groupValues[1]) }
                named = true
                continue
            }
            // Only tasks that hold an app (A=uid:package); container tasks have none.
            val m = TASK.find(line) ?: continue
            val id = m.groupValues[1].toInt()
            out.getOrPut(d) { mutableListOf() } += ScreenTask(
                taskId = id,
                rootTaskId = ROOT.find(line)?.groupValues?.get(1)?.toInt() ?: id,
                pkg = m.groupValues[3],
                home = m.groupValues[2] == "home",
                visible = VISIBLE.find(line)?.groupValues?.get(1) == "true",
            )
            named = false
        }
        return out
    }

    /**
     * What each screen shows: its first app task. On the top Hinge is skipped (it is open while the
     * user looks at this), so the top is the app under it; a home task (AYANEO's launchers) is null.
     */
    fun screens(tasks: Map<Int, List<ScreenTask>>, self: String): Screens {
        fun first(d: Int, skip: String?) = tasks[d].orEmpty().firstOrNull { it.pkg != skip }?.takeUnless { it.home }
        return Screens(top = first(TOP, self), bottom = first(BOTTOM, null))
    }

    /** Swap: the top app goes to the bottom and the bottom app to the top; either may be absent. */
    fun swap(s: Screens): SwapPlan {
        val all = listOfNotNull(s.top?.let { it to BOTTOM }, s.bottom?.let { it to TOP })
        val (reopen, move) = all.partition { reopensOnMove(it.first.pkg) }
        return SwapPlan(moves = move, reopens = reopen)
    }

    fun moveCommand(t: ScreenTask, display: Int) = "cmd activity display move-stack ${t.rootTaskId} $display"

    /** Finishes the task like swiping it away; the process stays, so the app saves as on a normal exit. */
    fun closeCommand(t: ScreenTask) = "cmd activity stack remove ${t.rootTaskId}"

    /** [component] as `package/.Activity`, quoted: inner-class names hold `$`. A closed app opens on [display] in a new task. */
    fun launchCommand(component: String, display: Int) = "am start --display $display -n '$component'"
}
