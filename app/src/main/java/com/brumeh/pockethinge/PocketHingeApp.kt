package com.brumeh.pockethinge

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import com.brumeh.pockethinge.input.ControllerLock
import com.brumeh.pockethinge.nuts.NutsClient
import com.brumeh.pockethinge.nuts.NutsProvider
import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.shell.ShizukuInstaller
import com.brumeh.pockethinge.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual DI: one instance of each service for the whole app. */
class PocketHingeApp : Application() {
    lateinit var shell: ShellManager
        private set
    lateinit var shizukuInstaller: ShizukuInstaller
        private set
    lateinit var updater: AppUpdater
        private set
    lateinit var controller: ControllerLock
        private set
    lateinit var nuts: NutsClient
        private set

    override fun onCreate() {
        super.onCreate()
        shell = ShellManager(this)
        shizukuInstaller = ShizukuInstaller(this, shell)
        updater = AppUpdater(this, shell)
        controller = ControllerLock(this, shell)
        nuts = NutsClient(NutsProvider(this)) { NutsProvider.installed(this) }
        restoreAfterCrash()
    }

    /**
     * A crash puts the system settings changed here back as they were before Hinge, so a broken app
     * never leaves the device in a state the user did not pick through it. What the handler could not
     * restore (no grant yet) is retried on the next start, through the shell.
     */
    private fun restoreAfterCrash() {
        val prefs = getSharedPreferences("safety", MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                prefs.edit(commit = true) { putBoolean(KEY_RESTORE_PENDING, true) }
                if (controller.restoreOriginal()) prefs.edit(commit = true) { remove(KEY_RESTORE_PENDING) }
            }
            previous?.uncaughtException(t, e)
        }
        if (!prefs.getBoolean(KEY_RESTORE_PENDING, false)) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            shell.refresh()
            if (controller.restoreOriginalWithShell()) prefs.edit(commit = true) { remove(KEY_RESTORE_PENDING) }
        }
    }

    private companion object {
        const val KEY_RESTORE_PENDING = "restore_pending"
    }
}

/** After an in-app update replaced the app: reopens it if the update was started from it. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        (context.applicationContext as PocketHingeApp).updater.onReplaced()
    }
}
