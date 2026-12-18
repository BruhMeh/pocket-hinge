package com.brumeh.pockethinge.touch

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.annotation.StringRes
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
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

/** `min,peak` of the top screen's refresh rate settings; Hz as numbers, null when unset. */
data class TopRefresh(val min: Float?, val peak: Float?) {
    /** The bottom screen is composed on the top's vsync: below 120 Hz a bottom touch shows a frame later. */
    val fast: Boolean get() = (min ?: 0f) >= FAST && (peak ?: 0f) >= FAST

    companion object {
        const val FAST = 120f
        const val FAST_VALUE = "120,120"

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
    /** For values that are numbers: the text the Safety list shows. */
    private val text: ((String) -> String)? = null,
    private val describeValue: (String) -> Int,
) : Guarded {
    private val cr = context.contentResolver
    override val reapplyOnWake = false
    override val lasting = true

    override suspend fun current(): String = withContext(Dispatchers.IO) {
        setting.join(
            setting.keys.map { k ->
                when (setting.table) {
                    "system" -> Settings.System.getString(cr, k)
                    "secure" -> Settings.Secure.getString(cr, k)
                    else -> Settings.Global.getString(cr, k)
                }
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

    override fun describeText(context: Context, value: String) = text?.invoke(value) ?: super.describeText(context, value)

    /** Sets [value], keeping the value found first so it can be put back. */
    suspend fun set(value: String): Boolean {
        safety.beforeWrite(this)
        val ok = write(value) && current() == value
        if (ok) safety.wrote(this, value)
        return ok
    }

    companion object {
        fun topRefresh(context: Context, shell: ShellManager, safety: Safety) = SettingsFix(
            context, shell, safety, "top_refresh", R.string.fix_refresh_title,
            SettingKeys("system", listOf("min_refresh_rate", "peak_refresh_rate")),
        ) { v -> if (TopRefresh.of(v).fast) R.string.fix_refresh_fast else R.string.fix_refresh_slow }

        fun edgeBack(context: Context, shell: ShellManager, safety: Safety) = SettingsFix(
            context, shell, safety, "edge_back", R.string.fix_edge_title,
            SettingKeys("secure", listOf("back_gesture_inset_scale_left", "back_gesture_inset_scale_right")),
        ) { v ->
            when (EdgeBack.of(v)) {
                EdgeBack.NORMAL -> R.string.fix_edge_normal
                EdgeBack.NARROW -> R.string.fix_edge_narrow
                EdgeBack.OFF -> R.string.fix_edge_off
            }
        }
    }
}
