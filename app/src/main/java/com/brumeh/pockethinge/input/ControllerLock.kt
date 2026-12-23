package com.brumeh.pockethinge.input

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ProcessRunner
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which screen the real gamepad goes to; [value] is what `locked_focus_display_id` holds for it. */
enum class PadScreen(val value: String) { TOP("0"), BOTTOM("2"), FOLLOW("none") }

/**
 * Locks the gamepad to one screen through `settings global locked_focus_display_id`, the key the
 * firmware's input dispatcher reads and AYANEO's own Controller Focus Lock writes. The state is
 * always the real value (AYANEO's panel may change it); [Safety] keeps the value found before the
 * first write here and puts it back.
 */
class ControllerLock(private val context: Context, private val shell: ShellManager, private val safety: Safety) : Guarded {
    private val cr = context.contentResolver
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<PadScreen?>(null)
    /** Null until read. */
    val state: StateFlow<PadScreen?> = _state.asStateFlow()

    init {
        cr.registerContentObserver(
            Settings.Global.getUriFor(KEY),
            false,
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refresh()
            },
        )
        refresh()
    }

    fun refresh() {
        scope.launch { _state.value = read() }
    }

    /** Granted once through the shell, the app then writes the key itself, also when Shizuku has stopped. */
    val granted: Boolean
        get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    val canWrite: Boolean get() = granted || shell.status.value.hasShell

    /** Writes [target]; false when it could not be written. */
    suspend fun set(target: PadScreen): Boolean = withContext(Dispatchers.IO) {
        if (!safety.beforeWrite(this@ControllerLock)) return@withContext false
        val ok = write(target.value)
        (ok && _state.value == target).also { if (it) safety.wrote(this@ControllerLock, target.value) }
    }

    override val id = "controller"
    override val label = R.string.ctl_title

    // The firmware keeps the lock across sleep and reboot; another writer (AYANEO's panel) wins.
    override val reapplyOnWake = false

    override suspend fun current() = read()?.value ?: throw com.brumeh.pockethinge.safety.Unreadable("global $KEY")

    override fun writeDirect(value: String): Boolean =
        granted && runCatching { Settings.Global.putString(cr, KEY, value) }.getOrDefault(false)

    override suspend fun write(value: String): Boolean = writeValue(value).also { _state.value = read() }

    override fun shellCommand(value: String) = "settings put global $KEY $value"

    override fun describe(value: String) = when (parse(value, null)) {
        PadScreen.TOP -> R.string.ctl_top
        PadScreen.BOTTOM -> R.string.ctl_bottom
        PadScreen.FOLLOW -> R.string.ctl_follow
    }

    private suspend fun writeValue(value: String): Boolean {
        if (!granted && shell.status.value.hasShell) {
            runCatching { shell.exec(Privilege.SHELL, "pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
        }
        if (granted) return runCatching { Settings.Global.putString(cr, KEY, value) }.getOrDefault(false)
        // Never `settings delete`: the firmware then falls back to the persist prop and keeps the old lock.
        return shell.status.value.hasShell &&
            runCatching { shell.exec(Privilege.SHELL, "settings put global $KEY $value").ok }.getOrDefault(false)
    }

    /** Null when the setting could not be read. */
    private suspend fun read(): PadScreen? {
        val setting = (com.brumeh.pockethinge.safety.SettingRead.get(context, shell, "global", KEY) ?: return null).value
        return parse(setting, if (setting.isNullOrBlank()) prop() else null)
    }

    /** The prop the firmware falls back to when the setting is absent. */
    private suspend fun prop(): String =
        if (shell.status.value.hasShell) {
            runCatching { shell.exec(shell.readPrivilege, "getprop $PROP").output.trim() }.getOrDefault("")
        } else {
            runCatching { ProcessRunner.run(listOf("getprop", PROP), 2_000).stdout.trim() }.getOrDefault("")
        }

    companion object {
        const val KEY = "locked_focus_display_id"
        const val PROP = "persist.tc.locked_focus_display_id"

        /**
         * What the firmware does with [setting], or with [prop] when the setting is absent: `0` = top,
         * empty or `none` = follow touch, any other number = bottom (a display that is gone falls back
         * to the bottom), anything else is ignored (follow touch).
         */
        fun parse(setting: String?, prop: String?): PadScreen {
            val v = setting?.trim()?.takeIf { it.isNotEmpty() } ?: prop?.trim().orEmpty()
            return when {
                v.isEmpty() || v == "none" -> PadScreen.FOLLOW
                v == "0" -> PadScreen.TOP
                v.toIntOrNull() != null -> PadScreen.BOTTOM
                else -> PadScreen.FOLLOW
            }
        }
    }
}
