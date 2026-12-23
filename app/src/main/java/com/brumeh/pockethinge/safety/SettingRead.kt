package com.brumeh.pockethinge.safety

import android.content.Context
import android.provider.Settings
import com.brumeh.pockethinge.shell.ShellManager
import java.util.concurrent.ConcurrentHashMap

/** A setting as read: [value] null is absent. */
data class SettingValue(val value: String?)

/** A [Guarded]'s current() when its setting could not be read: there is no value to keep or put back. */
class Unreadable(name: String) : Exception(name)

/** [Guarded.current], or null when its setting could not be read. */
suspend fun Guarded.currentOrNull(): String? = try {
    current()
} catch (_: Unreadable) {
    null
}

/**
 * Reads the firmware's and Android's hidden settings. From Android 12 the framework refuses an app a hidden key it
 * does not mark readable (SecurityException), and which keys it marks differs between firmware builds; the shell can
 * still read them. Null means unknown, never absent. Every refusal is logged and listed in Copy diagnostics.
 */
object SettingRead {
    /** "global locked_focus_display_id" and the like, for Copy diagnostics. */
    val unreadable: MutableSet<String> = ConcurrentHashMap.newKeySet()

    suspend fun read(
        name: String,
        own: () -> String?,
        shell: (suspend () -> String?)?,
        log: (String) -> Unit = { android.util.Log.w("PocketHinge", it) },
    ): SettingValue? {
        val e = try {
            return SettingValue(own())
        } catch (e: Exception) {
            e
        }
        unreadable += name
        log("$name: ${e.javaClass.simpleName} on Hinge's own read, ${if (shell == null) "no shell to read it" else "read through the shell"}")
        val out = shell?.let { runCatching { it() }.getOrNull() }?.trim() ?: return null
        // `settings get` prints "null" for an absent key.
        return SettingValue(out.takeUnless { it == "null" })
    }

    /** [table] is "system", "secure" or "global". */
    suspend fun get(context: Context, shell: ShellManager, table: String, key: String): SettingValue? {
        val cr = context.contentResolver
        return read(
            "$table $key",
            {
                when (table) {
                    "system" -> Settings.System.getString(cr, key)
                    "secure" -> Settings.Secure.getString(cr, key)
                    else -> Settings.Global.getString(cr, key)
                }
            },
            if (shell.status.value.hasShell) {
                suspend { shell.exec(shell.readPrivilege, "settings get $table $key").takeIf { it.ok }?.output }
            } else {
                null
            },
        )
    }
}
