package com.brumeh.pockethinge.automation

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.core.content.edit
import com.brumeh.pockethinge.PocketHingeApp
import com.brumeh.pockethinge.apps.Placement
import com.brumeh.pockethinge.input.PadScreen
import com.brumeh.pockethinge.panel.PanelService
import com.brumeh.pockethinge.screens.Bright
import com.brumeh.pockethinge.screens.ScreenOffMode
import com.brumeh.pockethinge.screens.ShotFile
import com.brumeh.pockethinge.screens.ShotSettings
import com.brumeh.pockethinge.screens.ShotWhat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** One line of Settings › Automation › Last commands; [result] is a code the page words. */
data class AutoLog(val time: String, val keys: String, val result: String)

/**
 * Other apps controlling Hinge (Tasker, Key Mapper, frontends): off by default; on, a token every
 * command must carry. Ignored while the device is locked or the screen is off. Each command is
 * checked whole first ([AutoCommand.parse]), then applied in order, the screenshot last.
 */
class Automation(private val context: Context) {
    private val prefs = context.getSharedPreferences("automation", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _token = MutableStateFlow(prefs.getString(KEY_TOKEN, null))
    /** Null while off. */
    val token: StateFlow<String?> = _token.asStateFlow()

    private val _log = MutableStateFlow(readLog())
    val log: StateFlow<List<AutoLog>> = _log.asStateFlow()

    /** On makes a new token; off forgets it. */
    fun set(on: Boolean) {
        val t = if (on) AutoCommand.newToken() else null
        prefs.edit { if (t == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, t) }
        _token.value = t
    }

    /** From the receiver or the invisible activity. Returns at once; [done] runs when the work has. */
    fun handle(extras: Bundle?, done: () -> Unit = {}) {
        val token = _token.value ?: return done() // off: nothing to log, nothing done
        val all = extras?.keySet().orEmpty().associateWith { extras?.get(it)?.toString().orEmpty() }
        val keys = all - AutoCommand.TOKEN
        val summary = keys.entries.joinToString(", ") { "${it.key} ${it.value}" }
        if (!AutoCommand.sameToken(all[AutoCommand.TOKEN], token)) return note(summary, "token").also { done() }
        val pm = context.getSystemService(PowerManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        if (!pm.isInteractive || km.isKeyguardLocked) return note(summary, "asleep").also { done() }
        scope.launch {
            try { note(summary, run(keys)) } finally { done() }
        }
    }

    /** Applies [keys]; the log's result code. */
    private suspend fun run(keys: Map<String, String>): String {
        val app = context.applicationContext as PocketHingeApp
        val status = app.shell.status.value
        // The panel needs Display over other apps only without the Hinge helper (then it is the helper's overlay).
        val overlay = android.provider.Settings.canDrawOverlays(context) || com.brumeh.pockethinge.apps.HingeHelper.instance != null
        val access = Access(status.hasShell, status.hasRoot, overlay, app.panel.on.value)
        val steps = AutoCommand.parse(keys, access).getOrElse { e -> return code((e as AutoCommand.Rejected).reason) }
        // A swap that would end an app (it can't move) would need the user's confirm: refused before anything applies.
        if (Step.Swap in steps) {
            val s = app.placement.screens() ?: return "shell"
            val plan = Placement.swap(s)
            if (plan.reopens.isNotEmpty()) return "swap:" + plan.reopens.joinToString(", ") { app.placement.label(it.first.pkg) }
        }
        var ok = true
        for (step in steps) {
            if (step is Step.Screenshot) delay(300) // after the others, so it captures their result
            ok = apply(app, step) && ok
        }
        return if (ok) "ok" else "partly"
    }

    private suspend fun apply(app: PocketHingeApp, step: Step): Boolean = when (step) {
        is Step.Screens -> when (step.keep) {
            "both" -> app.screenOff.bothOn()
            // No countdown: the user asked for it. The ways back stay (Hinge, its notification, the watchdog).
            else -> app.screenOff.turnOff(if (step.keep == "top") ScreenOffMode.BOTTOM else ScreenOffMode.TOP).also { if (it) app.screenOff.keep() }
        }
        is Step.Controller -> app.controller.set(
            when (step.target) {
                "top" -> PadScreen.TOP
                "bottom" -> PadScreen.BOTTOM
                else -> PadScreen.FOLLOW
            },
        )
        is Step.Brightness -> if (step.top) app.topBright.set(Bright.topValue(step.pct)) else app.bottomBright.set(Bright.toValue(step.pct).toString())
        is Step.BottomTouch -> if (step.on) app.touchLock.unlock() else app.touchLock.lock()
        Step.Swap -> app.placement.screens()?.let { app.placement.swap(Placement.swap(it)) } ?: false
        Step.CloseBottom -> app.placement.screens()?.bottom?.let { app.placement.close(it) } ?: true
        is Step.Panel -> {
            context.startService(android.content.Intent(context, PanelService::class.java).setAction(if (step.show) PanelService.ACTION_SHOW else PanelService.ACTION_HIDE))
            true
        }
        is Step.Screenshot -> {
            val base = app.screenshots.settings.value
            val what = ShotWhat.valueOf(step.what.uppercase())
            val file = step.file?.let { ShotFile.valueOf(it.uppercase()) } ?: base.file
            app.screenshots.take(ShotSettings(what, file)) != null
        }
    }

    private fun code(r: Reject) = when (r) {
        Reject.Token -> "token"
        Reject.Empty -> "empty"
        is Reject.Unknown -> "unknown:${r.key}"
        is Reject.Value -> "value:${r.key}:${r.value}"
        Reject.NeedsShell -> "shell"
        Reject.NeedsRoot -> "root"
        Reject.NeedsOverlay -> "overlay"
        Reject.PanelOff -> "panel"
    }

    private fun note(keys: String, result: String) {
        val line = AutoLog(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()), keys, result)
        val next = (listOf(line) + _log.value).take(5)
        _log.value = next
        prefs.edit { putString(KEY_LOG, next.joinToString("\n") { "${it.time}\t${it.keys.replace('\n', ' ')}\t${it.result}" }) }
    }

    private fun readLog() = prefs.getString(KEY_LOG, null)?.lines()?.mapNotNull { l ->
        l.split('\t').takeIf { it.size == 3 }?.let { AutoLog(it[0], it[1], it[2]) }
    }.orEmpty()

    private companion object {
        const val KEY_TOKEN = "token"
        const val KEY_LOG = "log"
    }
}

/** The broadcast route: `am broadcast -a com.brumeh.pockethinge.action.SET -p <package> --es token … --es …`. */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AutoCommand.ACTION) return
        // Keeps the process alive until the command has run (a screenshot takes a second or two).
        val pending = goAsync()
        (context.applicationContext as PocketHingeApp).automation.handle(intent.extras) { pending.finish() }
    }
}

/**
 * The same for frontends that can only start activities: applies and closes, never shown.
 *
 * Also started with no action, by the shell, to move the focused display (and the pad) back to the top screen
 * ([com.brumeh.pockethinge.panel.PanelLogic.focusTop]): it does nothing and finishes, so whatever was in front stays.
 * That use needs it exported (Shizuku's shell can't start a private activity), NoDisplay (no window, nothing shown,
 * nothing paused) and with no task affinity (Hinge's own page is not brought forward with it).
 */
class AutomationActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.action == AutoCommand.ACTION) (application as PocketHingeApp).automation.handle(intent.extras)
        finish()
    }
}
