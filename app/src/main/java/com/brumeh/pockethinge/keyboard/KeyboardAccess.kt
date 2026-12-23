package com.brumeh.pockethinge.keyboard

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.edit
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.safety.currentOrNull
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.shell.sq
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Hinge's keyboard as the one in use: added to the enabled keyboards (the others kept) and made the
 * default, both through the Safety ledger, so Put everything back and the watchdog bring the
 * keyboard the user had back. Lasting: the user chose it, a crash does not undo that.
 */
class KeyboardAccess(private val context: Context, private val shell: ShellManager, private val safety: Safety) : Guarded {
    private val cr = context.contentResolver
    val ime: String = ComponentName(context, HingeIme::class.java).flattenToShortString()

    override val id = "keyboard"
    override val label = R.string.kbd_title
    override val reapplyOnWake = false
    override val lasting = true

    /** Hinge's keyboard is the one in use. */
    val on: Boolean get() = Settings.Secure.getString(cr, ImeSettings.DEFAULT) == ime

    override suspend fun current(): String = withContext(Dispatchers.IO) {
        ImeSettings.value(*ImeSettings.KEYS.map { (com.brumeh.pockethinge.safety.SettingRead.get(context, shell, "secure", it) ?: throw com.brumeh.pockethinge.safety.Unreadable("secure $it")).value }.toTypedArray())
    }

    /** With the app's own grant: the four keys as they were (blocking: the crash handler calls it). */
    override fun writeDirect(value: String): Boolean {
        if (context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return false
        val p = ImeSettings.parts(value)
        fun put(i: Int) = Settings.Secure.putString(cr, ImeSettings.KEYS[i], p[i].ifEmpty { null })
        return runCatching {
            val first = put(0) && put(1)
            // Android resets the subtype and the history once it has switched keyboards.
            Thread.sleep(1_000)
            first && put(2) && put(3)
        }.getOrDefault(false)
    }

    override suspend fun write(value: String): Boolean = withContext(Dispatchers.IO) {
        if (writeDirect(value) && currentOrNull() == value) return@withContext true
        shell.status.value.hasShell && runCatching { shell.exec(Privilege.SHELL, shellCommand(value)).ok }.getOrDefault(false) && currentOrNull() == value
    }

    override fun shellCommand(value: String) = ImeSettings.command(value, ::sq)

    override fun describe(value: String) = if (ImeSettings.parts(value)[1] == ime) R.string.kbd_on_short else R.string.kbd_other_short

    /**
     * Hinge's keyboard added and made the default; the subtype and history are Android's to set
     * then. False when there is neither the grant nor a shell: then Android's own keyboard settings
     * are the way.
     */
    suspend fun turnOn(): Boolean = withContext(Dispatchers.IO) {
        if (!safety.beforeWrite(this@KeyboardAccess)) return@withContext false
        val p = ImeSettings.parts(currentOrNull() ?: return@withContext false)
        val enabled = ImeSettings.append(p[0], ime)
        val direct = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED &&
            runCatching { Settings.Secure.putString(cr, ImeSettings.ENABLED, enabled) && Settings.Secure.putString(cr, ImeSettings.DEFAULT, ime) }.getOrDefault(false)
        if (!direct && shell.status.value.hasShell) {
            runCatching { shell.exec(Privilege.SHELL, "settings put secure ${ImeSettings.ENABLED} ${sq(enabled)}; settings put secure ${ImeSettings.DEFAULT} ${sq(ime)}") }
        }
        kotlinx.coroutines.delay(1_000)
        val now = currentOrNull() ?: return@withContext false
        val ok = ImeSettings.parts(now).let { it[0] == enabled && it[1] == ime }
        if (ok) safety.wrote(this@KeyboardAccess, now)
        ok
    }

    private val prefs = context.getSharedPreferences(HingeIme.PREFS, Context.MODE_PRIVATE)
    private val _lang = MutableStateFlow(
        prefs.getString(HingeIme.KEY_LANG, null)?.let { runCatching { KbLang.valueOf(it) }.getOrNull() } ?: KbLang.default(),
    )
    val lang: StateFlow<KbLang> = _lang.asStateFlow()

    fun setLang(l: KbLang) {
        prefs.edit { putString(HingeIme.KEY_LANG, l.name) }
        _lang.value = l
    }
}
