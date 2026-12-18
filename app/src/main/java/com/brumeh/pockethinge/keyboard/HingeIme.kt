package com.brumeh.pockethinge.keyboard

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.display.DisplayManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.brumeh.pockethinge.R

/**
 * Hinge's keyboard: it shows no window over the app being typed into. Its keys sit in a window on
 * the bottom screen that never takes focus, so the app on top keeps the focus and the pad, and they
 * are there only while a text field (inputType ≠ 0) has the focus: otherwise they would take the
 * bottom screen's touches. It types only what is pressed and keeps nothing.
 */
class HingeIme : InputMethodService() {
    private var window: Pair<WindowManager, View>? = null
    private var layer = KbLayer.LETTERS
    private var shift = false
    private val handler = Handler(Looper.getMainLooper())

    override fun onEvaluateInputViewShown() = false

    // The language chosen in Hinge while the keys show: they change at once.
    private val langListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY_LANG) redraw() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(langListener)
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if ((attribute?.inputType ?: 0) == 0) hideKeys() else if (!restarting || window == null) showKeys()
    }

    /** The app asks for the keyboard (a tap on a field that kept the focus, after ⌄): the keys come back. */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (window == null && (currentInputEditorInfo?.inputType ?: 0) != 0) showKeys()
        return false
    }

    override fun onFinishInput() {
        hideKeys()
        super.onFinishInput()
    }

    override fun onDestroy() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(langListener)
        hideKeys()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private val lang: KbLang get() = lang(this)

    private fun showKeys() {
        hideKeys()
        if (!Settings.canDrawOverlays(this)) return
        val display = getSystemService(DisplayManager::class.java).getDisplay(BOTTOM) ?: return
        val wc = com.brumeh.pockethinge.windowContext(this, display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        val wm = wc.getSystemService(WindowManager::class.java)
        val view = build(wc)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM }
        if (runCatching { wm.addView(view, lp) }.isSuccess) {
            window = wm to view
            showing.value = true
        }
    }

    private fun hideKeys() {
        handler.removeCallbacksAndMessages(null)
        window?.let { (wm, v) -> runCatching { wm.removeView(v) } }
        window = null
        showing.value = false
    }

    /** Rebuilds the keys in place (layer or Shift changed). */
    private fun redraw() {
        val (wm, old) = window ?: return
        val view = build(old.context)
        runCatching {
            wm.removeView(old)
            wm.addView(view, old.layoutParams)
        }.onSuccess { window = wm to view }.onFailure { window = null }
    }

    private fun build(c: Context): View {
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.resources.displayMetrics).toInt()
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(c.getColor(R.color.kbd_bg))
            setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
        }
        val rows = Keys.rows(layer, lang)
        // A short row of letters keeps the letters' width, centred, instead of stretching them.
        val widest = rows.filter { r -> r.all { it is Key.Text } }.maxOfOrNull { it.size } ?: 0
        rows.forEach { row ->
            val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL }
            val gap = if (row.all { it is Key.Text }) (widest - row.size) / 2f else 0f
            if (gap > 0) line.addView(View(c), LinearLayout.LayoutParams(0, 0, gap))
            row.forEach { key ->
                val wide = when (key) {
                    Key.Space -> 4f
                    is Key.Text -> 1f
                    else -> 1.4f
                }
                line.addView(keyView(c, key), LinearLayout.LayoutParams(0, dp(56f), wide).apply { setMargins(dp(3f), dp(3f), dp(3f), dp(3f)) })
            }
            if (gap > 0) line.addView(View(c), LinearLayout.LayoutParams(0, 0, gap))
            root.addView(line)
        }
        return root
    }

    private fun keyView(c: Context, key: Key): View = TextView(c).apply {
        text = label(key)
        gravity = Gravity.CENTER
        setTextColor(c.getColor(R.color.kbd_text))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (key is Key.Text) 22f else 16f)
        val radius = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8f, c.resources.displayMetrics)
        fun shape(color: Int) = GradientDrawable().apply { cornerRadius = radius; setColor(c.getColor(color)) }
        val normal = if (key is Key.Text || key == Key.Space) R.color.kbd_key else R.color.kbd_key_fn
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(R.color.kbd_key_pressed))
            addState(intArrayOf(), shape(if (key == Key.Shift && shift) R.color.kbd_key_pressed else normal))
        }
        contentDescription = keyName(c, key) ?: label(key)
        // Delete repeats while held (its touch listener); the click is for TalkBack and switch access.
        setOnClickListener { press(key) }
        if (key == Key.Back) setOnTouchListener(::repeatBack)
    }

    private fun label(key: Key): String = when (key) {
        is Key.Text -> Keys.typed(key.s, shift && layer != KbLayer.SYMBOLS)
        is Key.Layer -> getString(
            when (key.to) {
                KbLayer.LETTERS -> R.string.kbd_key_letters
                KbLayer.SYMBOLS -> R.string.kbd_key_symbols
                KbLayer.ACCENTS -> R.string.kbd_key_accents
            },
        )
        Key.Shift -> "⇧"
        Key.Back -> "⌫"
        Key.Enter -> "⏎"
        Key.Space -> getString(R.string.kbd_key_space)
        Key.Hide -> "⌄"
    }

    private fun press(key: Key) {
        val ic = currentInputConnection
        when (key) {
            is Key.Text -> {
                ic?.commitText(Keys.typed(key.s, shift && layer != KbLayer.SYMBOLS), 1)
                if (shift) {
                    shift = false
                    redraw()
                }
            }
            Key.Space -> ic?.commitText(" ", 1)
            Key.Back -> back()
            Key.Enter -> enter()
            Key.Shift -> {
                shift = !shift
                redraw()
            }
            is Key.Layer -> {
                layer = key.to
                redraw()
            }
            Key.Hide -> hideKeys()
        }
    }

    private fun back() {
        val ic = currentInputConnection ?: return
        if (ic.getSelectedText(0).isNullOrEmpty()) ic.deleteSurroundingTextInCodePoints(1, 0) else ic.commitText("", 1)
    }

    /** The field's own action (Search, Go, Next…) when it has one, else a new line or Enter. */
    private fun enter() {
        val info = currentInputEditorInfo ?: return
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val noAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    /** ⌫ held: one delete at once, then one every 60 ms after 400 ms. */
    private fun repeatBack(v: View, e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                v.isPressed = true
                back()
                handler.postDelayed(object : Runnable {
                    override fun run() {
                        back()
                        handler.postDelayed(this, 60)
                    }
                }, 400)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.isPressed = false
                handler.removeCallbacksAndMessages(null)
            }
        }
        return true
    }

    companion object {
        /** The keys are on the bottom screen now: the bottom panel steps aside meanwhile. */
        val showing = kotlinx.coroutines.flow.MutableStateFlow(false)

        /** The running keyboard, while Android has it bound. */
        @Volatile private var instance: HingeIme? = null

        /** The keys on the bottom now, for the field the top app has (the panel's Keyboard tile); false when Hinge's keyboard is not running. */
        fun showNow(): Boolean = instance?.run { showKeys(); window != null } ?: false
        const val PREFS = "keyboard"

        /** The keys' language chosen in Hinge, else the device's. */
        fun lang(c: Context): KbLang = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANG, null)
            ?.let { runCatching { KbLang.valueOf(it) }.getOrNull() } ?: KbLang.default()
        const val KEY_LANG = "lang"
        private const val BOTTOM = 2
    }
}
