package com.brumeh.pockethinge.touch

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.BottomBrightness
import com.brumeh.pockethinge.shell.ShellManager
import kotlin.math.roundToInt

/** A round's surroundings at its end: Android's own readings, and with a shell the charger, temperatures and backlights. */
object GhostEnvRead {
    private const val SPLIT = "@@"

    /** The bottom touchscreen chip's line in /proc/interrupts, found by its name (its number can change). */
    const val INTERRUPTS = "grep -w gt9xx /proc/interrupts"

    /**
     * The parts a shell reads, in sections: the USB charger, its power mode, the thermal readings, both brightness levels
     * and the bottom chip's interrupts.
     */
    val COMMAND = "cat /sys/class/power_supply/usb/type /sys/class/power_supply/usb/voltage_now /sys/class/power_supply/usb/current_max 2>/dev/null; echo $SPLIT; " +
        "cat /sys/class/typec/port0/power_operation_mode 2>/dev/null; echo $SPLIT; " +
        "dumpsys thermalservice | grep -E 'Temperature\\{'; echo $SPLIT; " +
        "echo \"\$(settings get system screen_brightness_mode),\$(settings get system screen_brightness)\"; cat ${BottomBrightness.NODE} 2>/dev/null; echo $SPLIT; $INTERRUPTS"

    /** [out] of [COMMAND]; [charging]: the charger is in, so its fields count. Anything unreadable stays null. */
    fun parse(out: String, charging: Boolean): GhostEnv {
        val s = out.split(SPLIT).map { it.trim().lines().map(String::trim).filter(String::isNotEmpty) }
        val usb = s.getOrNull(0).orEmpty()
        // typec's power_operation_mode: default, 1.5A, 3.0A or usb_power_delivery.
        val pd = s.getOrNull(1)?.firstOrNull()?.let { Regex("""(?i)power.delivery|\bpd\b""").containsMatchIn(it) } == true || usb.getOrNull(0) == "USB_PD"
        fun micro(v: String?) = v?.toLongOrNull()?.takeIf { it > 0 }?.let { it / 1_000_000f }
        fun temp(name: String) = s.getOrNull(2).orEmpty().firstNotNullOfOrNull { l ->
            Regex("""mValue=([-\d.]+).*mName=([^,}]+)""").find(l)?.takeIf { name in it.groupValues[2].lowercase() }?.groupValues?.get(1)?.toFloatOrNull()
        }
        val levels = s.getOrNull(3).orEmpty()
        return GhostEnv(
            charger = if (!charging) null else if (pd) "USB PD" else usb.getOrNull(0)?.takeIf { it.isNotEmpty() && it != "Unknown" },
            volts = if (charging) micro(usb.getOrNull(1)) else null,
            amps = if (charging) micro(usb.getOrNull(2)) else null,
            skinC = temp("skin"),
            cpuC = temp("cpu"),
            topPct = levels.getOrNull(0)?.let { Bright.topPct(it) },
            bottomPct = levels.getOrNull(1)?.toIntOrNull()?.let { Bright.toPct(it) },
        )
    }

    /** The gt9xx line's count, all CPU columns added; null when the line isn't there. Never the top screen's fts_ts. */
    fun interrupts(out: String): Long? {
        val line = out.lines().firstOrNull { Regex("""^\s*\d+:.*\sgt9xx\s*$""").containsMatchIn(it) } ?: return null
        val counts = line.substringAfter(':').trim().split(Regex("""\s+""")).takeWhile { it.isNotEmpty() && it.all(Char::isDigit) }
        return if (counts.isEmpty()) null else counts.sumOf { it.toLong() }
    }

    /** The count now, through the shell; null without one or when unreadable. */
    suspend fun interruptsNow(shell: ShellManager): Long? =
        if (!shell.status.value.hasShell) null else runCatching { interrupts(shell.exec(shell.readPrivilege, INTERRUPTS).output) }.getOrNull()

    /** The end count of [out] of [COMMAND] less [start]; null when either side wasn't read. */
    fun interruptsSince(out: String, start: Long?): Long? {
        val end = interrupts(out.split(SPLIT).getOrNull(4).orEmpty()) ?: return null
        return start?.takeIf { end >= it }?.let { end - it }
    }

    /** Reads now; [charging] from the round's end. Without a shell only Android's own readings. */
    suspend fun read(context: Context, shell: ShellManager, charging: Boolean, interruptsAtStart: Long? = null): GhostEnv {
        val out = if (shell.status.value.hasShell) runCatching { shell.exec(shell.readPrivilege, COMMAND).output }.getOrDefault("") else ""
        val dm = context.getSystemService(DisplayManager::class.java)
        fun on(d: Display?) = d?.let { it.state == Display.STATE_ON }
        fun hz(d: Display?) = d?.refreshRate?.roundToInt()?.takeIf { it > 0 }
        val top = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val bottom = dm.getDisplay(BOTTOM)
        return parse(out, charging).copy(
            topOn = on(top), topHz = hz(top), bottomOn = on(bottom), bottomHz = hz(bottom), upMs = SystemClock.elapsedRealtime(),
            interrupts = interruptsSince(out, interruptsAtStart),
        )
    }

    private const val BOTTOM = 2
}
