package com.brumeh.pockethinge.touch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import com.brumeh.pockethinge.MainActivity
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How the bottom screen's touch is locked. */
enum class LockRoute { NONE, ROOT, OVERLAY }

/**
 * Locks the bottom screen's touch while a game runs on top. With root the panel's input device is
 * turned off (everything stops, edge Back too); without root a touchable, invisible overlay on the
 * bottom display takes the taps (edge Back still works). Either way the lock never outlives Hinge:
 * the overlay dies with the process, the device comes back on at reboot, and while locked a root
 * watchdog turns it on within 5 s if Hinge's process is gone ([Safety.setTemporary]). A foreground
 * service keeps Hinge running while locked and offers Unlock in its notification.
 */
class TouchLock(private val context: Context, private val shell: ShellManager, private val safety: Safety) {
    private val _locked = MutableStateFlow(LockRoute.NONE)
    val locked: StateFlow<LockRoute> = _locked.asStateFlow()

    /** The route a lock would take now; NONE = it can't (no root, no overlay permission, no shell to grant it). */
    fun route(): LockRoute = when {
        shell.status.value.hasRoot -> LockRoute.ROOT
        Settings.canDrawOverlays(context) || shell.status.value.hasShell -> LockRoute.OVERLAY
        else -> LockRoute.NONE
    }

    suspend fun lock(): Boolean {
        val ok = when (val r = route()) {
            LockRoute.ROOT -> {
                // The command runs from a copy of the APK, so the watchdog can still unlock after an uninstall.
                val apk = context.applicationInfo.sourceDir
                exec(Privilege.ROOT, "cp '$apk' ${TouchLockCommands.APK} && chmod 644 ${TouchLockCommands.APK}") &&
                    exec(Privilege.ROOT, TouchLockCommands.cli("disable")).also { if (it) safety.setTemporary(ID, TouchLockCommands.end()) }
            }
            LockRoute.OVERLAY -> {
                if (!Settings.canDrawOverlays(context)) exec(Privilege.SHELL, "appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
                Settings.canDrawOverlays(context)
            }
            LockRoute.NONE -> false
        }.also { if (it) _locked.value = route() }
        if (ok) context.startForegroundService(Intent(context, TouchLockService::class.java))
        return ok
    }

    suspend fun unlock(): Boolean {
        val ok = when (_locked.value) {
            LockRoute.ROOT -> exec(Privilege.ROOT, TouchLockCommands.end())
            else -> true
        }
        if (ok) {
            safety.setTemporary(ID, null)
            _locked.value = LockRoute.NONE
            context.stopService(Intent(context, TouchLockService::class.java))
        }
        return ok
    }

    private suspend fun exec(p: Privilege, cmd: String) = runCatching { shell.exec(p, cmd).ok }.getOrDefault(false)

    companion object {
        const val ID = "bottom_touch"
    }
}

/** The root route's shell commands. Pure, so they are checked in tests. */
object TouchLockCommands {
    const val APK = "/data/local/tmp/pockethinge-touch.apk"

    fun cli(action: String) =
        "CLASSPATH=$APK app_process /system/bin ${TouchLockCli::class.java.name} $action"

    /** Ends the root lock: the panel back on, the APK copy gone. */
    fun end() = "${cli("enable")}; rm -f $APK"
}

/**
 * Keeps Hinge running while the bottom touch is locked, shows how to unlock, and holds the overlay
 * window of the no-root route on the bottom display.
 */
class TouchLockService : Service() {
    private var overlay: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as PocketHingeApp
        if (intent?.action == ACTION_UNLOCK) {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { app.touchLock.unlock() }
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.lock_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val unlock = PendingIntent.getService(this, 1, Intent(this, TouchLockService::class.java).setAction(ACTION_UNLOCK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(getString(R.string.lock_on))
            .setContentText(getString(R.string.lock_notification))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.lock_unlock), unlock).build())
            .setOngoing(true)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (app.touchLock.locked.value == LockRoute.OVERLAY && overlay == null) addOverlay()
        return START_NOT_STICKY
    }

    /** A full-screen window on the bottom display that takes every tap and never takes focus. */
    private fun addOverlay() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(BOTTOM) ?: return
        val wc = createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val v = View(wc)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        runCatching { wc.getSystemService(WindowManager::class.java).addView(v, lp) }.onSuccess { overlay = v }
    }

    override fun onDestroy() {
        overlay?.let { v -> runCatching { (v.context.getSystemService(WindowManager::class.java)).removeView(v) } }
        overlay = null
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "touch_lock"
        const val ACTION_UNLOCK = "unlock"
        const val BOTTOM = 2
    }
}
