package com.brumeh.pockethinge.input

import android.content.Context
import androidx.core.content.edit
import com.brumeh.pockethinge.apps.HingeHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How far the cursor travels on top for a finger's travel on the bottom. */
enum class PadSpeed(val gain: Float) { SLOW(1.5f), NORMAL(2f), FAST(3f) }

/** The touchpad's pure parts: what a finger did, and where the cursor goes. Checked in tests. */
object PadMath {
    /** A tap: short and almost still (the finger rolls a little on the glass). */
    const val TAP_MS = 250L
    const val TAP_SLOP_PX = 16f

    fun isTap(durationMs: Long, travelPx: Float) = durationMs <= TAP_MS && travelPx <= TAP_SLOP_PX

    /** The cursor moved by the finger's step times [gain], kept on the screen. */
    fun move(x: Float, y: Float, dx: Float, dy: Float, gain: Float, w: Int, h: Int): Pair<Float, Float> =
        (x + dx * gain).coerceIn(0f, w - 1f) to (y + dy * gain).coerceIn(0f, h - 1f)

    /**
     * A scroll stroke: from the cursor along the two fingers' travel times [gain], ending on the
     * screen; null when the fingers hardly moved.
     */
    fun scroll(x: Float, y: Float, dx: Float, dy: Float, gain: Float, w: Int, h: Int): Pair<Float, Float>? {
        if (kotlin.math.hypot(dx, dy) < TAP_SLOP_PX) return null
        return (x + dx * gain).coerceIn(0f, w - 1f) to (y + dy * gain).coerceIn(0f, h - 1f)
    }
}

/**
 * The bottom screen as a touchpad for the top one, run by the Hinge helper (an accessibility
 * service may draw over every app and tap on the user's behalf). It is on only while the user asked
 * and ends on Done, when the screen turns off or when the helper goes.
 */
class Touchpad(context: Context) {
    private val prefs = context.getSharedPreferences("touchpad", Context.MODE_PRIVATE)
    private val _speed = MutableStateFlow(prefs.getString(KEY_SPEED, null)?.let { runCatching { PadSpeed.valueOf(it) }.getOrNull() } ?: PadSpeed.NORMAL)
    val speed: StateFlow<PadSpeed> = _speed.asStateFlow()

    /** The pad is on the bottom screen now. */
    val active = MutableStateFlow(false)

    fun setSpeed(s: PadSpeed) {
        prefs.edit { putString(KEY_SPEED, s.name) }
        _speed.value = s
    }

    /** False when the helper is not running (then the user turns it on first). */
    fun start(): Boolean = HingeHelper.instance?.startPad(this) ?: false

    fun stop() {
        HingeHelper.instance?.stopPad()
        active.value = false
    }

    private companion object {
        const val KEY_SPEED = "speed"
    }
}
