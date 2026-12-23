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
        InputDevice.getDevice(e.deviceId)?.name.orEmpty(), e.source, e.getSize(i), e.getPressure(i),
    )
    when (e.actionMasked) {
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> down(e.actionIndex)
        MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) move(e.getPointerId(i), e.getX(i) / density, e.getY(i) / density)
        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> up(e.getPointerId(e.actionIndex), e.eventTime)
        MotionEvent.ACTION_CANCEL -> cancel(e.eventTime)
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
