package com.brumeh.pockethinge

import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.view.Display

/**
 * A window context for one of Hinge's overlays on [display], in Hinge's own language. A context made
 * from a display takes the system's language, not the one picked for Hinge in Android's app languages,
 * so the panel, keys and notes came out in English. The window manager is still the window context's
 * own (its token places the window); only the resources follow Hinge's language.
 */
fun windowContext(c: Context, display: Display, type: Int): Context {
    val wc = c.createDisplayContext(display).createWindowContext(type, null)
    val locales = c.getSystemService(LocaleManager::class.java)?.applicationLocales
    if (locales == null || locales.isEmpty) return wc
    val local = wc.createConfigurationContext(Configuration(wc.resources.configuration).apply { setLocales(locales) })
    return object : ContextWrapper(wc) {
        override fun getResources(): Resources = local.resources
        override fun getAssets(): AssetManager = local.assets
    }
}
