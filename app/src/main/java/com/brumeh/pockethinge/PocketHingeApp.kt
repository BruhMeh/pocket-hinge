package com.brumeh.pockethinge

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.shell.ShizukuInstaller
import com.brumeh.pockethinge.update.AppUpdater

/** Manual DI: one instance of each service for the whole app. */
class PocketHingeApp : Application() {
    lateinit var shell: ShellManager
        private set
    lateinit var shizukuInstaller: ShizukuInstaller
        private set
    lateinit var updater: AppUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        shell = ShellManager(this)
        shizukuInstaller = ShizukuInstaller(this, shell)
        updater = AppUpdater(this, shell)
    }
}

/** After an in-app update replaced the app: reopens it if the update was started from it. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        (context.applicationContext as PocketHingeApp).updater.onReplaced()
    }
}
