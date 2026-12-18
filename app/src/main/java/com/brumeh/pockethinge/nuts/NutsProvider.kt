package com.brumeh.pockethinge.nuts

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.brumeh.pockethinge.BuildConfig

/**
 * Pocket Nuts' ContentProvider. A debug build talks to Nuts' debug build (`<package>.debug`), whose
 * authority and permission carry its package name; a release build to the released Nuts.
 */
class NutsProvider(private val context: Context) : NutsSource {
    private val authority = "$PACKAGE.hinge"

    override fun query(path: String): List<Map<String, Any?>>? =
        context.contentResolver.query(Uri.parse("content://$authority/$path"), null, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add((0 until c.columnCount).associate { c.getColumnName(it) to value(c, it) })
            }
        }

    override fun call(method: String, extras: Map<String, String>): Map<String, Any?>? {
        val args = Bundle().apply { extras.forEach { (k, v) -> putString(k, v) } }
        val reply = try {
            context.contentResolver.call(authority, method, null, args)
        } catch (_: IllegalArgumentException) {
            // "Unknown authority": no Nuts with the API.
            return null
        } ?: return null
        @Suppress("DEPRECATION")
        return reply.keySet().associateWith { reply.get(it) }
    }

    private fun value(c: Cursor, i: Int): Any? = when (c.getType(i)) {
        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
        Cursor.FIELD_TYPE_STRING -> c.getString(i)
        else -> null
    }

    companion object {
        val PACKAGE: String = BuildConfig.NUTS_PACKAGE

        /** Where Nuts may be installed, the one Hinge talks to first. */
        val PACKAGES: List<String> = packages(PACKAGE, BuildConfig.DEBUG)

        /**
         * A debug build also counts the released Nuts as installed: it gives the debug build no answer,
         * so Home says to update it instead of "not installed".
         */
        fun packages(own: String, debug: Boolean): List<String> =
            if (debug) listOf(own, own.removeSuffix(".debug")).distinct() else listOf(own)

        fun installed(context: Context) = found(context) != null

        /** The first of [PACKAGES] installed, or null. */
        fun found(context: Context): String? =
            PACKAGES.firstOrNull { runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess }

        /** Pocket Nuts' own screen, on the display Hinge is on. */
        fun open(context: Context) {
            val pkg = found(context) ?: return
            context.packageManager.getLaunchIntentForPackage(pkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?.let { runCatching { context.startActivity(it) } }
        }
    }
}
