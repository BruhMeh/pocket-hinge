package com.brumeh.pockethinge.touch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.annotation.StringRes
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.safety.currentOrNull
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Several keys of one settings table as one value for the Safety ledger: their values joined with
 * ',', "" for a key that is absent (put back by deleting it). Pure, so it is checked in tests.
 */
data class SettingKeys(val table: String, val keys: List<String>) {
    fun join(values: List<String?>) = values.joinToString(",") { it.orEmpty() }

    fun split(value: String): List<String> = value.split(',').let { v -> keys.indices.map { v.getOrElse(it) { "" } } }

    /** The keys' values as [join] gives them, read in a shell (an absent key reads "null"). */
    fun read() = keys.joinToString(",") { "\$(settings get $table $it)" }

    /** [command] for [before], only while the keys still hold [set]: a value written since by another app stays. */
    fun restoreIf(before: String, set: String) = "[ \"${read()}\" = \"$set\" ] && { ${command(before)}; }"

    /** Writes [value] from a shell; an empty part deletes its key. */
    fun command(value: String) = keys.zip(split(value)).joinToString("; ") { (k, v) ->
        if (v.isEmpty()) "settings delete $table $k" else "settings put $table $k $v"
    }
}

/** The bottom screen's edge-Back strip: swipes starting there become Back (SystemUI, both screens). */
enum class EdgeBack(val scale: String) {
    NORMAL(""), NARROW("0.5"), OFF("0");

    companion object {
        /** The left inset's scale; unset or anything else counts as normal. */
        fun of(value: String): EdgeBack {
            val left = value.substringBefore(',').trim().toFloatOrNull() ?: return NORMAL
            return when {
                left <= 0f -> OFF
                left < 1f -> NARROW
                else -> NORMAL
            }
        }
    }
}

/** Pure rules of a setting another app can hold, checked in tests. */
object PinRules {
    /** After a set: a hold found now that was not there with no entry before means the entry may keep the hold's value. */
    fun forgetBefore(hadEntry: Boolean, heldNow: Boolean) = !hadEntry && heldNow
}

/** `min,peak` of the top screen's refresh rate settings; Hz as numbers, null when unset. */
data class TopRefresh(val min: Float?, val peak: Float?) {
    /** Below 120 Hz the top shows what is done on it later; touches on the bottom screen don't change with it (measured with a finger). */
    val fast: Boolean get() = (min ?: 0f) >= FAST && (peak ?: 0f) >= FAST

    companion object {
        const val FAST = 120f
        const val FAST_VALUE = "120,120"
        /** Settings.System keys, in the order of the stored "min,peak" value. */
        val KEYS = listOf("min_refresh_rate", "peak_refresh_rate")

        fun of(value: String) = value.split(',').let { TopRefresh(it.getOrNull(0)?.toFloatOrNull(), it.getOrNull(1)?.toFloatOrNull()) }
    }
}

/**
 * A lasting fix on one or more settings keys. Lasting: chosen by the user to stay, so a crash does
 * not put it back; Put everything back and the root watchdog do (see [Safety]).
 */
class SettingsFix(
    private val context: Context,
    private val shell: ShellManager,
    private val safety: Safety,
    override val id: String,
    @StringRes override val label: Int,
    private val setting: SettingKeys,
    private val describeValue: (String) -> Int,
    /** Another app holds the keys now (Pocket Nuts' refresh pin): not set, not put back, the watchdog checks first. */
    private val heldBy: (suspend () -> Boolean)? = null,
) : Guarded {
    private val cr = context.contentResolver
    override val reapplyOnWake = false
    override val lasting = true

    override suspend fun current(): String = withContext(Dispatchers.IO) {
        setting.join(
            setting.keys.map { k ->
                (com.brumeh.pockethinge.safety.SettingRead.get(context, shell, setting.table, k) ?: throw com.brumeh.pockethinge.safety.Unreadable("${setting.table} $k")).value
            },
        )
    }

    /** Secure and global keys with the app's own grant; system ones need the shell. */
    override fun writeDirect(value: String): Boolean {
        if (setting.table == "system") return false
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return false
        return runCatching {
            setting.keys.zip(setting.split(value)).all { (k, v) ->
                val put = if (v.isEmpty()) null else v
                if (setting.table == "secure") Settings.Secure.putString(cr, k, put) else Settings.Global.putString(cr, k, put)
            }
        }.getOrDefault(false)
    }

    override suspend fun write(value: String): Boolean =
        shell.status.value.hasShell && runCatching { shell.exec(Privilege.SHELL, shellCommand(value)).ok }.getOrDefault(false)

    override fun shellCommand(value: String) = setting.command(value)

    override fun describe(value: String) = describeValue(value)

    override suspend fun held() = heldBy?.invoke() == true

    /**
     * Uninstalled while another app may hold the keys: the value found first goes back only if the keys still
     * read what Hinge wrote. Accepted cost: uninstalled during a hold, the value Hinge set stays.
     */
    override fun restoreCommand(before: String, set: String?) =
        if (heldBy != null && set != null) setting.restoreIf(before, set) else shellCommand(before)

    /** Sets [value], keeping the value found first so it can be put back; not while another app holds the keys. */
    suspend fun set(value: String): Boolean {
        if (held()) return false
        val had = safety.changed(this)
        if (!safety.beforeWrite(this)) return false
        val ok = write(value) && currentOrNull() == value
        if (ok) safety.wrote(this, value)
        // A hold that began in between may have been read as the value to go back to: never kept as Hinge's.
        if (PinRules.forgetBefore(had, held())) safety.forget(this)
        return ok
    }

    companion object {
        /** Shared with Pocket Nuts: its pin ([held]) sits on top of the user's lasting rate set here. */
        fun topRefresh(context: Context, shell: ShellManager, safety: Safety, held: suspend () -> Boolean) = SettingsFix(
            context, shell, safety, "top_refresh", R.string.fix_refresh_title,
            SettingKeys("system", TopRefresh.KEYS),
            { v -> if (TopRefresh.of(v).fast) R.string.fix_refresh_fast else R.string.fix_refresh_slow },
            held,
        )

        fun edgeBack(context: Context, shell: ShellManager, safety: Safety) = SettingsFix(
            context, shell, safety, "edge_back", R.string.fix_edge_title,
            SettingKeys("secure", listOf("back_gesture_inset_scale_left", "back_gesture_inset_scale_right")),
            describeValue = { v ->
                when (EdgeBack.of(v)) {
                    EdgeBack.NORMAL -> R.string.fix_edge_normal
                    EdgeBack.NARROW -> R.string.fix_edge_narrow
                    EdgeBack.OFF -> R.string.fix_edge_off
                }
            },
        )
    }
}
