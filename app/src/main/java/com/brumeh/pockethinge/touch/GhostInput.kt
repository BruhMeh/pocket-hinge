package com.brumeh.pockethinge.touch

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent

/** One window touch event into the recorder, places in dp; times are the events' own (uptime ms), as is the start. */
fun ContactRecorder.feed(e: MotionEvent, density: Float) {
    fun down(i: Int) = down(
        e.getPointerId(i), e.eventTime, e.getX(i) / density, e.getY(i) / density, e.getToolType(i),
        InputDevice.getDevice(e.deviceId)?.name.orEmpty(), e.source, e.getSize(i), e.getPressure(i), inputKind(e),
    )
    when (e.actionMasked) {
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(e.actionIndex)
        MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i) / density, e.getY(i) / density)
        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex), e.eventTime)
        MotionEvent.ACTION_CANCEL -> cancel(e.eventTime)
    }
}

/** The kind of input an event came from, for the report: an app's or adb's (virtual), a mouse, or the touchscreen. Never a name. */
fun inputKind(e: MotionEvent): String {
    val device = InputDevice.getDevice(e.deviceId)
    return when {
        e.deviceId < 0 || device == null || device.isVirtual -> "virtual"
        e.isFromSource(InputDevice.SOURCE_MOUSE) -> "mouse"
        else -> "touchscreen"
    }
}

/** The charge state and battery temperature now, from the sticky battery broadcast (no permission). */
fun ghostPower(context: Context): GhostPower {
    val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return GhostPower(false)
    val temp = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }?.div(10f)
    return GhostPower(b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0, temp)
}

/** Other apps' accessibility services on now. */
fun ghostServices(context: Context): Int =
    GhostRead.otherServices(Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), context.packageName)

/** An accessibility service that is on, by its name as Android's settings show it. */
data class GhostService(val name: String, val who: Who) {
    enum class Who { OTHER, AYANEO, HINGE }
}

/** Services that show no label of their own. */
private val SERVICE_NAMES = mapOf("com.ayaneo.gamewindow" to "AYANEO Game Window")

/** The accessibility services on now, other apps' first: names for the screen only, never for the report. */
fun ghostServiceNames(context: Context): List<GhostService> {
    val pm = context.packageManager
    val on = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        .split(':').mapNotNull { android.content.ComponentName.unflattenFromString(it) }
    return on.map { cn ->
        // Without a label Android gives the package name: a known one gets its product name.
        val name = runCatching { pm.getServiceInfo(cn, 0).loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() && it != cn.packageName }
            ?: SERVICE_NAMES[cn.packageName] ?: cn.packageName
        val who = when {
            cn.packageName == context.packageName -> GhostService.Who.HINGE
            cn.packageName.startsWith("com.ayaneo.") -> GhostService.Who.AYANEO
            else -> GhostService.Who.OTHER
        }
        GhostService(name, who)
    }.sortedBy { it.who.ordinal }
}
