package com.brumeh.pockethinge.touch

import kotlinx.serialization.Serializable
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * A round's surroundings, read at its start and end. Anything that couldn't be read is null and leaves its field out of
 * the report: never a 0 in its place.
 */
@Serializable
data class GhostEnv(
    /** USB, USB PD, AC or wireless; null on battery or unknown. */
    val charger: String? = null,
    val volts: Float? = null,
    val amps: Float? = null,
    val skinC: Float? = null,
    val cpuC: Float? = null,
    val topOn: Boolean? = null,
    val topPct: Int? = null,
    val topHz: Int? = null,
    val bottomOn: Boolean? = null,
    val bottomPct: Int? = null,
    val bottomHz: Int? = null,
    val upMs: Long? = null,
    /** How many times the bottom touchscreen's chip raised its interrupt from the recording's start to its end. */
    val interrupts: Long? = null,
)

/** A raw touch-down the touchscreen sent that Android never delivered to the recorder's window: its place, raw units. */
@Serializable
data class GhostRawPoint(val x: Int? = null, val y: Int? = null)

/** The report's first lines, read when it is made; a null field leaves its part out. */
data class GhostReportHead(
    val hinge: String,
    val firmware: String,
    val android: String,
    val device: String,
    /** root, shell or none. */
    val access: String,
    val madeAt: Long,
    /** Hinge's own windows and modes, each "name state". */
    val hingeOn: List<String> = emptyList(),
    /** AYANEO's input settings by key, only those read. */
    val ayaneo: Map<String, String> = emptyMap(),
    val services: Int? = null,
    /** Only when the person ticked the switch; null: not included. */
    val serviceNames: List<String>? = null,
    val controllers: Int? = null,
    val keyboards: Int? = null,
    val mice: Int? = null,
)

/** The root section: the touch chip's readable settings and the driver's own log lines; null without root. */
data class GhostReportRoot(val chip: Map<String, String> = emptyMap(), val driverLines: List<String> = emptyList())

/**
 * The detailed ghost touch report, as it leaves the device: English in every UI language, for developers and support.
 * Pure, so tested. User paths are scrubbed; input devices go by kind, never by name.
 */
object GhostReportFile {
    const val TXT = "PocketHinge-ghost-report.txt"
    const val PNG = "PocketHinge-ghost-maps.png"

    /** Touches written per round and driver lines in all: a ghost storm stays a file that opens and shares. */
    const val MAX_TOUCHES = 200
    const val MAX_DRIVER_LINES = 100

    private val KINDS = listOf("still", "top only", "no charger", "services off", "clean and dry", "no protector")

    fun text(head: GhostReportHead, rounds: List<GhostRound>, root: GhostReportRoot?, zone: TimeZone = TimeZone.getDefault()): String {
        fun fmt(p: String) = SimpleDateFormat(p, Locale.ENGLISH).apply { timeZone = zone }
        val out = mutableListOf<String>()
        out += "Pocket Hinge ghost touch report"
        out += "Hinge ${head.hinge} · firmware ${head.firmware} · Android ${head.android} · ${head.device} · access: ${head.access}"
        val touches = rounds.sumOf { it.touches.size }
        val made = "Made ${fmt("d MMM yyyy HH:mm").format(head.madeAt)}"
        out += if (rounds.isEmpty()) made else {
            val from = rounds.first().startedAt
            val last = rounds.last()
            val to = last.startedAt + (last.stoppedAtMs ?: last.lengthMs)
            val sameDay = fmt("d MMM").format(from) == fmt("d MMM").format(to)
            "$made · ${plural(rounds.size, "round")}, ${fmt("d MMM HH:mm").format(from)}-${fmt(if (sameDay) "HH:mm" else "d MMM HH:mm").format(to)} · ${plural(touches, "touch", "touches")}"
        }
        if (head.hingeOn.isNotEmpty()) out += "Hinge on: " + head.hingeOn.joinToString(" · ")
        if (head.ayaneo.isNotEmpty()) out += "AYANEO settings: " + head.ayaneo.entries.joinToString(" · ") { "${it.key} ${it.value}" }
        head.services?.let { n ->
            out += "Accessibility services on: $n" + (head.serviceNames?.let { if (it.isEmpty()) "" else " (${it.joinToString(", ")})" } ?: " (names not included)")
        }
        val connected = listOfNotNull(
            head.controllers?.let { plural(it, "controller") }, head.keyboards?.let { plural(it, "keyboard") }, head.mice?.let { plural(it, "mouse", "mice") },
        )
        if (connected.isNotEmpty()) out += "Connected: ${connected.joinToString(", ")} (names never included)"

        if (rounds.isNotEmpty()) {
            out += ""
            out += "So far"
            out += soFar(rounds)
            out += ""
            out += "Rounds"
            rounds.forEachIndexed { i, r -> out += round(i + 1, r, fmt("d MMM HH:mm")) }
            if (touches > 0) {
                out += ""
                out += "Touches (round, time, x,y dp, place, length, fingers, moved, size, pressure, tool, input, screen)"
                rounds.forEachIndexed { i, r ->
                    r.touches.take(MAX_TOUCHES).forEachIndexed { j, c -> out += touch(i + 1, r, j, c) }
                    if (r.touches.size > MAX_TOUCHES) out += "… and ${r.touches.size - MAX_TOUCHES} more in round ${i + 1}"
                }
            }
        }
        if (root != null) {
            out += ""
            out += "Touchscreen (root)"
            if (root.chip.isNotEmpty()) out += "Touch chip: " + root.chip.entries.joinToString(" · ") { "${it.key} ${it.value}" }
            val counted = rounds.withIndex().filter { it.value.env?.interrupts != null }
            if (counted.isNotEmpty()) out += "Interrupts: " + counted.joinToString(", ") { (i, r) -> "round ${i + 1} +${r.env!!.interrupts}" }
            val sent = rounds.withIndex().filter { it.value.undelivered != null }
            if (sent.isNotEmpty()) out += "Sent by the touchscreen, not delivered by Android: " + sent.joinToString(", ") { (i, r) ->
                val u = r.undelivered!!
                "round ${i + 1} ${u.size}" + if (u.isEmpty()) "" else " (" + u.take(6).joinToString(" ") { p -> "${p.x ?: "?"},${p.y ?: "?"}" } + ")"
            }
            out += "Driver log lines during the rounds: ${root.driverLines.size}"
            root.driverLines.take(MAX_DRIVER_LINES).forEach { out += "  $it" }
            if (root.driverLines.size > MAX_DRIVER_LINES) out += "  … and ${root.driverLines.size - MAX_DRIVER_LINES} more"
        }
        return com.brumeh.pockethinge.Diagnostics.scrub(out.joinToString("\n")) + "\n"
    }

    /** The card's So far in English: seen, ruled out, maybe, the next step. */
    private fun soFar(rounds: List<GhostRound>): List<String> {
        val f = GhostSteps.soFar(rounds)
        val out = mutableListOf<String>()
        if (f.seenTouches > 0) {
            val seenRound = rounds.indexOfLast { it.touches.size == f.seenTouches && !it.stopped } + 1
            val r = rounds.getOrNull(seenRound - 1)
            val screen = r?.screen?.takeIf { it.isNotEmpty() }?.let { s ->
                when (s.count { it }) {
                    s.size -> " The touchscreen reported all of them."
                    0 -> " The touchscreen reported none of them."
                    else -> " The touchscreen reported ${s.count { it }} of them."
                }
            }.orEmpty()
            out += "Seen: ${plural(f.seenTouches, "touch", "touches")} in round $seenRound.$screen"
        } else out += "Seen: no touches."
        if (f.ruledOut.isNotEmpty()) out += "Ruled out: " + f.ruledOut.joinToString(", ") { FACTOR.getValue(it) } + "."
        if (f.maybe.isNotEmpty()) out += "Maybe: " + f.maybe.joinToString(", ") { FACTOR.getValue(it.factor) } + "."
        out += GhostReport.lines(rounds).last()
        return out
    }

    private val FACTOR = mapOf(
        GhostFactor.HANDS to "your hands, if the DS stayed on the table",
        GhostFactor.CHARGER to "the charger",
        GhostFactor.SERVICES to "other apps' accessibility services",
        GhostFactor.MOISTURE to "moisture on the screen",
        GhostFactor.PROTECTOR to "the screen protector",
    )

    private fun round(n: Int, r: GhostRound, day: SimpleDateFormat): List<String> {
        val e = r.env ?: GhostEnv()
        val length = (r.stoppedAtMs ?: r.lengthMs) / 1000
        val power = if (r.charging) {
            val parts = listOfNotNull(e.charger, e.volts?.let { "%.1f V".format(Locale.ROOT, it) }, e.amps?.let { "max %.1f A".format(Locale.ROOT, it) })
            "charging" + if (parts.isEmpty()) "" else " (${parts.joinToString(", ")})"
        } else "battery"
        val start = r.powerStart.tempC
        val end = r.powerEnd.tempC
        val temps = listOfNotNull(
            start?.let { s -> "battery " + if (end != null && end.roundToIntSafe() != s.roundToIntSafe()) "${s.roundToIntSafe()}-${end.roundToIntSafe()} °C" else "${s.roundToIntSafe()} °C" },
            e.skinC?.let { "skin ${it.roundToIntSafe()} °C" }, e.cpuC?.let { "CPU ${it.roundToIntSafe()} °C" },
        )
        val first = listOfNotNull("$n ${KINDS[r.kind.ordinal]}${if (r.long) " 10 min" else ""}", day.format(r.startedAt), "$length s", power, temps.joinToString(", ").ifEmpty { null })
        fun screen(name: String, on: Boolean?, pct: Int?, hz: Int?) =
            listOfNotNull(on?.let { if (it) "on" else "off" }, pct?.let { "$it %" }, hz?.let { "$it Hz" }).takeIf { it.isNotEmpty() }?.let { "$name ${it.joinToString(", ")}" }
        val second = listOfNotNull(
            screen("top", e.topOn, e.topPct, e.topHz), screen("bottom", e.bottomOn, e.bottomPct, e.bottomHz),
            e.upMs?.let { "DS up ${span(it)}" },
            "services ${r.servicesStart} at start, ${r.servicesEnd} at end",
        )
        val result = GhostReport.round(r).substringAfter(": ").substringBeforeLast(", ")
        return listOf(first.joinToString(" · "), "  " + second.joinToString(" · "), "  $result")
    }

    private fun touch(n: Int, r: GhostRound, i: Int, c: Contact): String {
        val place = GhostReport.place(GhostRead.spot(c.x, c.y, r.widthDp, r.heightDp))
        val screen = r.screen?.getOrNull(i)?.let { if (it) "yes" else "no" } ?: "–"
        val time = "%d:%04.1f".format(Locale.ROOT, c.atMs / 60_000, (c.atMs % 60_000) / 1000.0)
        return listOf(
            "$n", time, "${c.x.toInt()},${c.y.toInt()}", place, "${c.ms} ms", "${c.fingers}", if (c.moved) "yes" else "no",
            "%.2f".format(Locale.ROOT, c.size), "%.2f".format(Locale.ROOT, c.pressure), TOOLS.getOrElse(c.tool) { "unknown" }, c.input.ifEmpty { "–" }, screen,
        ).joinToString("  ")
    }

    private val TOOLS = listOf("unknown", "finger", "stylus", "mouse", "eraser")

    /**
     * The touch driver's own lines in `dmesg` output, during the rounds ([windows], uptime ms): only lines the driver
     * starts with its own name (gt9xx, goodix or GTP, after an optional level or thread tag), so nothing another part of
     * the system logs about it, such as an SELinux or audit line naming an app, can come along.
     */
    fun driverLines(dmesg: String, windows: List<LongRange>): List<String> = dmesg.lineSequence().mapNotNull { line ->
        val m = Regex("""^\[\s*(\d+)\.(\d+)\]\s*(.*)$""").find(line.trim()) ?: return@mapNotNull null
        if (!DRIVER.containsMatchIn(m.groupValues[3])) return@mapNotNull null
        val ms = m.groupValues[1].toLong() * 1000 + m.groupValues[2].padEnd(3, '0').take(3).toLong()
        if (windows.none { ms in it }) null else line.trim()
    }.toList()

    private val DRIVER = Regex("""^(?:<\d+>\s*)?(?:\[\s*[TC]\d+\]\s*)?(?:gt9xx|goodix|gtp)""", RegexOption.IGNORE_CASE)

    private fun span(ms: Long): String {
        val min = ms / 60_000
        return if (min < 60) "$min min" else "%d h %02d min".format(Locale.ROOT, min / 60, min % 60)
    }

    private fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

    private fun Float.roundToIntSafe() = kotlin.math.round(this).toInt()
}
