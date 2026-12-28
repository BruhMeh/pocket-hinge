package com.brumeh.pockethinge

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.apps.AppPlacement
import com.brumeh.pockethinge.screens.BottomBrightness
import com.brumeh.pockethinge.screens.BottomTint
import com.brumeh.pockethinge.keyboard.KeyboardAccess
import com.brumeh.pockethinge.panel.Panel
import com.brumeh.pockethinge.automation.Automation
import com.brumeh.pockethinge.input.Touchpad
import com.brumeh.pockethinge.screens.ScreenOff
import com.brumeh.pockethinge.screens.Screenshots
import com.brumeh.pockethinge.screens.TopBrightness
import com.brumeh.pockethinge.apps.Games
import com.brumeh.pockethinge.apps.HelperAccess
import com.brumeh.pockethinge.input.ControllerLock
import com.brumeh.pockethinge.nuts.NutsClient
import com.brumeh.pockethinge.nuts.NutsProvider
import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.shell.ShizukuInstaller
import com.brumeh.pockethinge.shell.awaitLateShell
import com.brumeh.pockethinge.touch.SettingsFix
import com.brumeh.pockethinge.touch.TouchLock
import com.brumeh.pockethinge.touch.TouchTests
import com.brumeh.pockethinge.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Manual DI: one instance of each service for the whole app. */
class PocketHingeApp : Application() {
    lateinit var shell: ShellManager
        private set
    lateinit var shizukuInstaller: ShizukuInstaller
        private set
    lateinit var updater: AppUpdater
        private set
    lateinit var safety: Safety
        private set
    lateinit var controller: ControllerLock
        private set
    lateinit var nuts: NutsClient
        private set
    lateinit var placement: AppPlacement
        private set
    lateinit var topRefresh: SettingsFix
        private set
    lateinit var edgeBack: SettingsFix
        private set
    lateinit var touchLock: TouchLock
        private set
    lateinit var touchTests: TouchTests
        private set
    lateinit var games: Games
        private set
    lateinit var companion: com.brumeh.pockethinge.companion.Companion
    lateinit var savedGuides: com.brumeh.pockethinge.companion.SavedGuides
        private set
    lateinit var profiles: com.brumeh.pockethinge.apps.Profiles
        private set
    lateinit var helper: HelperAccess
    lateinit var screenshots: Screenshots
    lateinit var topBright: TopBrightness
    lateinit var bottomBright: BottomBrightness
    lateinit var tint: BottomTint
    lateinit var screenOff: ScreenOff

    /** The main thread for app-wide windows such as [countdown]. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Keep / Undo on the screen that stays on, when Hinge's page is not there to show them. */
    val countdown by lazy {
        com.brumeh.pockethinge.panel.OffCountdown(this, screenOff.state, keep = { screenOff.keep() }, undo = { appScope.launch { screenOff.bothOn() } })
    }
    lateinit var keyboard: KeyboardAccess
    lateinit var panel: Panel
    lateinit var automation: Automation
    lateinit var touchpad: Touchpad
        private set
    lateinit var gyro: com.brumeh.pockethinge.input.GyroSensor
        private set

    override fun onCreate() {
        super.onCreate()
        // First: a throw in any of the constructors below must reach it too.
        onCrash()
        shell = ShellManager(this)
        shizukuInstaller = ShizukuInstaller(this, shell)
        updater = AppUpdater(this, shell)
        safety = Safety(this, shell)
        controller = ControllerLock(this, shell, safety).also(safety::register)
        nuts = NutsClient(NutsProvider(this)) { NutsProvider.installed(this) }
        placement = AppPlacement(this, shell)
        topRefresh = SettingsFix.topRefresh(this, shell, safety) { withContext(Dispatchers.IO) { nuts.refreshHeld() } }.also(safety::register)
        edgeBack = SettingsFix.edgeBack(this, shell, safety).also(safety::register)
        touchLock = TouchLock(this, shell, safety)
        touchTests = TouchTests(this)
        games = Games(this, shell, placement)
        companion = com.brumeh.pockethinge.companion.Companion(this, shell)
        savedGuides = com.brumeh.pockethinge.companion.SavedGuides(this)
        profiles = com.brumeh.pockethinge.apps.Profiles(this)
        helper = HelperAccess(this, shell, safety).also(safety::register)
        screenshots = Screenshots(this, shell, placement)
        topBright = TopBrightness(this, shell, safety).also(safety::register)
        bottomBright = BottomBrightness(this, shell, safety).also(safety::register)
        tint = BottomTint(this).also { it.restore() }
        screenOff = ScreenOff(this, shell, safety).also(safety::register)
        keyboard = KeyboardAccess(this, shell, safety).also(safety::register)
        panel = Panel(this, shell)
        automation = Automation(this)
        touchpad = Touchpad(this)
        // Not registered with Safety: its fix is a repair the user asked for, taken back only by its own Undo.
        gyro = com.brumeh.pockethinge.input.GyroSensor(this, shell)
        guard()
    }

    /**
     * A crash puts the system settings changed here back as they were before Hinge, so a broken app
     * never leaves the screens in a state the user did not pick through it; the next start offers
     * them again. With root a watchdog also covers Hinge's removal (see [Safety]). Installed before
     * anything else is made: a crash before [safety] exists has nothing to put back.
     */
    private fun onCrash() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            if (::safety.isInitialized) runCatching { safety.onCrash() }
            // Downloads/PocketHinge-crash.txt, for a report; bounded in time, swallows its own failures.
            com.brumeh.pockethinge.safety.CrashFile.write(this, e)
            previous?.uncaughtException(t, e)
        }
    }

    /** Each step does what it can with the shell found now, and skips the rest; again once a late shell shows. */
    private suspend fun start() {
        safety.onStart()
        screenOff.refresh(start = true)
        // Needs the shell checked first: without it the panel can't tell what the screens hold.
        panel.sync()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun guard() {
        scope.launch {
            start()
            // No shell yet (just after a restart, or Shizuku starting late): what start skipped runs once one shows.
            if (!shell.status.value.hasShell && awaitLateShell { shell.lateShell() }) start()
        }
        // Registered by the process for now: only while Hinge runs. The system delivers SCREEN_ON
        // to a not-exported receiver too.
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    scope.launch {
                        safety.afterWake()
                        if (safety.state.value.wake) screenOff.afterWake()
                    }
                }
            },
            IntentFilter(Intent.ACTION_SCREEN_ON),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // The touchpad never outlasts the screen: it would take the bottom's touches after wake.
        ContextCompat.registerReceiver(
            this,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = touchpad.stop()
            },
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

/** After an in-app update replaced the app: reopens it if the update was started from it. */
class PackageReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val updater = (context.applicationContext as PocketHingeApp).updater
        if (!updater.onReplaced()) return
        // The shell may take a moment in this fresh process: goAsync allows about 10 s.
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(9_000) { updater.reopen() }
            } finally {
                pending.finish()
            }
        }
    }
}
