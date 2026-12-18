package com.brumeh.pockethinge.screens

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import androidx.core.content.edit
import com.brumeh.pockethinge.R
import com.brumeh.pockethinge.safety.Guarded
import com.brumeh.pockethinge.safety.Safety
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import com.brumeh.pockethinge.touch.SettingKeys
import com.brumeh.pockethinge.touch.SettingsFix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A tint over the bottom screen: it adds colour, it can't take a cast away. */
enum class TintKind { OFF, WARM, COOL }

data class TintSettings(val kind: TintKind = TintKind.OFF, val intensity: Int = 30)

/** Pure parts: percent ↔ the screens' 0–255 values, the tint's colour and opacity. */
object Bright {
    const val MAX = 255

    /** Shown as 1–100 %; 0 would leave a screen black. */
    fun toValue(pct: Int) = (pct.coerceIn(1, 100) * MAX / 100f).roundToInt().coerceAtLeast(1)

    fun toPct(value: Int) = (value.coerceIn(0, MAX) * 100f / MAX).roundToInt().coerceAtLeast(1)

    /** The top's ledger value: "mode,brightness"; writing it also turns automatic brightness off. */
    fun topValue(pct: Int) = "0,${toValue(pct)}"

    /** The top's percent; null when unset or automatic. */
    fun topPct(value: String): Int? {
        val (mode, b) = value.split(',').let { it.getOrNull(0) to it.getOrNull(1)?.toIntOrNull() }
        return if (mode == "1" || b == null) null else toPct(b)
    }

    /** Opaque colour, see [alpha]. */
    fun tintColor(kind: TintKind): Int = when (kind) {
        TintKind.OFF -> 0
        TintKind.WARM -> 0xFFFF8C1A.toInt()
        TintKind.COOL -> 0xFF1A6CFF.toInt()
    }

    /**
     * The window's own alpha, at most 0.4: Android blocks touches through a non-touchable overlay
     * whose window alpha is above 0.8, and the colour's alpha does not count for that.
     */
    fun alpha(intensity: Int) = 0.4f * intensity.coerceIn(0, 100) / 100f
}

/**
 * The bottom screen's brightness. Only root can set it: the panel's backlight node, as AYANEO's
 * slider does; the global setting is AYANEO's saved value, re-applied on its screen mode changes.
 */
class BottomBrightness(private val context: Context, private val shell: ShellManager, private val safety: Safety) : Guarded {
    override val id = "bottom_brightness"
    override val label = R.string.scr_bottom
    override val reapplyOnWake = true
    override val lasting = true

    /** The panel itself with root (so a wake that reset it shows), else AYANEO's saved value. */
    override suspend fun current(): String = withContext(Dispatchers.IO) {
        val node = if (shell.status.value.hasRoot) {
            runCatching { shell.exec(Privilege.ROOT, "cat $NODE") }.getOrNull()?.takeIf { it.ok }?.output?.trim()?.takeIf { it.toIntOrNull() != null }
        } else null
        node ?: Settings.Global.getString(context.contentResolver, KEY).orEmpty()
    }

    override fun writeDirect(value: String) = false

    override suspend fun write(value: String): Boolean =
        shell.status.value.hasRoot && runCatching { shell.exec(Privilege.ROOT, shellCommand(value)).ok }.getOrDefault(false)

    /** In AYANEO's top-only mode the bottom stays dark: only the saved value changes. */
    override fun shellCommand(value: String) =
        if (value.isEmpty()) "settings delete global $KEY"
        else "[ \"\$(settings get global dual_display_mode)\" = 3 ] || echo $value > $NODE; settings put global $KEY $value"

    override fun describe(value: String) = R.string.scr_pct

    override fun describeText(context: Context, value: String) =
        value.toIntOrNull()?.let { context.getString(R.string.scr_pct, Bright.toPct(it)) } ?: context.getString(R.string.scr_unset)

    suspend fun set(value: String): Boolean {
        safety.beforeWrite(this)
        val ok = write(value) && current() == value
        if (ok) safety.wrote(this, value)
        return ok
    }

    companion object {
        const val KEY = "secondary_screen_brightness"
        const val NODE = "/sys/class/backlight/panel1-backlight/brightness"

        fun top(context: Context, shell: ShellManager, safety: Safety) = SettingsFix(
            context, shell, safety, "top_brightness", R.string.scr_top,
            SettingKeys("system", listOf("screen_brightness_mode", "screen_brightness")),
            text = { v -> Bright.topPct(v)?.let { context.getString(R.string.scr_pct, it) } ?: context.getString(R.string.scr_auto) },
        ) { R.string.scr_pct }
    }
}

/**
 * The bottom tint: a window over the whole bottom screen that never takes touches or focus. It lives
 * in Hinge's process (a visible overlay keeps it running), so it ends with Hinge; [restore] shows it
 * again when Hinge starts.
 */
class BottomTint(private val context: Context) {
    private val prefs = context.getSharedPreferences("screens", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(
        TintSettings(
            kind = prefs.getString(KEY_KIND, null)?.let { runCatching { TintKind.valueOf(it) }.getOrNull() } ?: TintKind.OFF,
            intensity = prefs.getInt(KEY_INTENSITY, 30),
        ),
    )
    val settings: StateFlow<TintSettings> = _settings.asStateFlow()
    private var shown: Pair<WindowManager, View>? = null

    fun set(t: TintSettings) {
        prefs.edit { putString(KEY_KIND, t.kind.name); putInt(KEY_INTENSITY, t.intensity) }
        _settings.value = t
        restore()
    }

    /** Shows the tint as set (or removes it). False when it should show but can't (no overlay grant). */
    fun restore(): Boolean {
        val t = _settings.value
        val view = shown
        if (t.kind == TintKind.OFF) {
            view?.let { (wm, v) -> runCatching { wm.removeView(v) } }
            shown = null
            return true
        }
        if (!Settings.canDrawOverlays(context)) return false
        if (view != null) {
            val (wm, v) = view
            v.setBackgroundColor(Bright.tintColor(t.kind))
            (v.layoutParams as WindowManager.LayoutParams).alpha = Bright.alpha(t.intensity)
            return runCatching { wm.updateViewLayout(v, v.layoutParams) }.isSuccess
        }
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(BOTTOM_DISPLAY) ?: return false
        val wc = context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        val wm = wc.getSystemService(WindowManager::class.java)
        val v = View(wc).apply { setBackgroundColor(Bright.tintColor(t.kind)) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { alpha = Bright.alpha(t.intensity) }
        return runCatching { wm.addView(v, lp) }.isSuccess.also { if (it) shown = wm to v }
    }

    private companion object {
        const val BOTTOM_DISPLAY = 2
        const val KEY_KIND = "tint_kind"
        const val KEY_INTENSITY = "tint_intensity"
    }
}
