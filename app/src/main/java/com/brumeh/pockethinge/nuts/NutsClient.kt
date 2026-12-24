package com.brumeh.pockethinge.nuts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Pocket Nuts' `/live` row, the fields Hinge shows. Null = Nuts has no reading. Units as Nuts states
 * them: W, °C, frames per second; `ageMs` ms since the sample.
 */
data class NutsLive(
    val api: Int,
    val running: Boolean,
    val ageMs: Long?,
    val game: String?,
    val profile: String?,
    val autoOn: Boolean,
    /** 0 = AutoTDP off. */
    val fpsTarget: Int,
    val mode: String?,
    val action: String?,
    /** What holds AutoTDP back (`system`, `reach`); null when nothing does or this Nuts does not say. */
    val limit: String?,
    val fps: Double?,
    val watts: Double?,
    val tempMax: Double?,
    /** Nuts' power limit in W; null when none. */
    val powerLimitW: Double? = null,
    val cpuTemp: Double? = null,
    /** Nuts flags the device hot (CPU or GPU). */
    val hot: Boolean = false,
    /** Fan mode (`auto`, `quiet`, `balanced`, `cool`, `ayaneo`) and overlay style (`off`, `mini`, `compact`, `full`). */
    val fan: String? = null,
    val overlay: String? = null,
    /** Nuts' clock control (`control`): AutoTDP and the fan act only while it is on; null when this Nuts does not say. */
    val control: Boolean? = null,
    /**
     * Nuts holds the top refresh rate (`refresh_held_hz` not null: the pinned Hz, 0 when unknown), also when its loop is
     * not running (a crash, a reboot). False without a pin and with an older Nuts that has no such column.
     */
    val refreshHeld: Boolean = false,
    /** Epoch ms of Nuts' sample: it advances on each Nuts cycle; null when there is none. */
    val ts: Long? = null,
) {
    /** Nuts' loop runs and the sample is fresh: older than 6 s means it stopped measuring. */
    val measuring: Boolean get() = running && ageMs != null && ageMs <= MAX_AGE_MS

    companion object {
        const val MAX_AGE_MS = 6_000L

        /** One row as column → value; unknown columns are ignored, a missing one is null. */
        fun from(row: Map<String, Any?>): NutsLive {
            fun num(k: String) = row[k] as? Number
            fun str(k: String) = (row[k] as? String)?.takeIf { it.isNotEmpty() }
            return NutsLive(
                api = num("api")?.toInt() ?: 0,
                running = num("running")?.toInt() == 1,
                ageMs = num("age_ms")?.toLong(),
                game = str("game"),
                profile = str("profile"),
                autoOn = num("auto_on")?.toInt() == 1,
                fpsTarget = num("fps_target")?.toInt() ?: 0,
                mode = str("mode"),
                action = str("action"),
                limit = str("limit"),
                fps = num("fps")?.toDouble(),
                watts = num("watts")?.toDouble(),
                tempMax = num("temp_max")?.toDouble(),
                powerLimitW = num("power_limit_w")?.toDouble()?.takeIf { it > 0 },
                cpuTemp = num("cpu_temp")?.toDouble(),
                hot = num("hot")?.toInt() == 1,
                fan = str("fan"),
                overlay = str("overlay"),
                control = num("control")?.toInt()?.let { it == 1 },
                refreshHeld = row["refresh_held_hz"] is Number,
                ts = num("ts")?.toLong(),
            )
        }
    }
}

/** One of Nuts' AutoTDP profiles; [key] is the game's package, "" for the default profile. */
data class NutsProfile(val key: String, val label: String, val fpsTarget: Int, val mode: String?, val fan: String?)

/** What the Home card says about Pocket Nuts. */
sealed interface NutsState {
    data object Unknown : NutsState
    data object NotInstalled : NutsState

    /** Installed but no answer we may read: a Nuts without the API, or one that does not trust this build's key. */
    data object NoAccess : NutsState

    /** Connected, but Nuts is not measuring right now. */
    data class Idle(val live: NutsLive) : NutsState
    data class Connected(val live: NutsLive) : NutsState
}

/** Where Nuts answers: its ContentProvider on the device, a fake in tests. */
interface NutsSource {
    /** Rows of [path] as column → value maps; null when no provider answers. Throws SecurityException without the permission. */
    fun query(path: String): List<Map<String, Any?>>?

    /** The reply Bundle as a map; null when no provider answers. Throws SecurityException without the permission. */
    fun call(method: String, extras: Map<String, String>): Map<String, Any?>?
}

/**
 * Pocket Nuts' companion API: live numbers, the AutoTDP profiles and commands. Every failure is an
 * answer (a [NutsState] or a [Reply]), never an exception, so a missing or older Nuts never breaks Hinge.
 */
class NutsClient(private val source: NutsSource, private val installed: () -> Boolean) {
    data class Reply(val ok: Boolean, val error: String? = null)

    /**
     * Whether Nuts holds the top refresh rate now (see [NutsLive.refreshHeld]). No Nuts, no access or no answer: not
     * held. A pin left by a Nuts that stopped clears at its next start, which this query triggers.
     */
    fun refreshHeld(): Boolean =
        installed() && runCatching { source.query("live")?.firstOrNull()?.let { NutsLive.from(it).refreshHeld } }.getOrNull() == true

    fun live(): NutsState {
        if (!installed()) return NutsState.NotInstalled
        val row = try {
            source.query("live")?.firstOrNull()
        } catch (_: SecurityException) {
            return NutsState.NoAccess
        } catch (_: Exception) {
            null
        } ?: return NutsState.NoAccess
        val live = NutsLive.from(row)
        return if (live.measuring) NutsState.Connected(live) else NutsState.Idle(live)
    }

    /** Null when Nuts cannot be read. */
    fun profiles(): List<NutsProfile>? = runCatching {
        source.query("profiles")?.map { r ->
            NutsProfile(
                key = r["key"] as? String ?: "",
                label = r["label"] as? String ?: "",
                fpsTarget = (r["fps_target"] as? Number)?.toInt() ?: 0,
                mode = r["mode"] as? String,
                fan = r["fan"] as? String,
            )
        }
    }.getOrNull()

    /** A command with Nuts' Automation keys (control, overlay, profile, fps, mode, fan). */
    fun set(extras: Map<String, String>): Reply = try {
        val r = source.call("set", extras) ?: return Reply(false, NO_ANSWER)
        Reply(r["ok"] == true, r["error"] as? String)
    } catch (_: SecurityException) {
        Reply(false, NO_PERMISSION)
    } catch (e: Exception) {
        Reply(false, e.javaClass.simpleName)
    }

    /** Keeps Nuts measuring for 15 s; sent about every 5 s while a live view is on screen. */
    fun watch(): Boolean = runCatching { source.call("watch", emptyMap())?.get("ok") == true }.getOrDefault(false)

    /**
     * While it runs (the caller cancels it when its view leaves the screen): reads `/live` every 2 s
     * and sends `watch` every 5 s once Nuts can be read. [clock]: elapsed ms.
     */
    suspend fun follow(clock: () -> Long, update: (NutsState) -> Unit) = withContext(Dispatchers.IO) {
        var lastWatch: Long? = null
        while (isActive) {
            val state = live()
            val now = clock()
            if ((state is NutsState.Idle || state is NutsState.Connected) && watchDue(lastWatch, now)) {
                watch()
                lastWatch = now
            }
            update(state)
            delay(READ_EVERY_MS)
        }
    }

    companion object {
        const val READ_EVERY_MS = 2_000L
        const val WATCH_EVERY_MS = 5_000L
        const val NO_ANSWER = "no answer"
        const val NO_PERMISSION = "no permission"

        fun watchDue(lastWatch: Long?, now: Long) = lastWatch == null || now - lastWatch >= WATCH_EVERY_MS
    }
}
