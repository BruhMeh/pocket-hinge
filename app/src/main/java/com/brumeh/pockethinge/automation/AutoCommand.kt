package com.brumeh.pockethinge.automation

import java.security.SecureRandom

/** What the device allows right now; a key that needs more rejects the whole intent. */
data class Access(val shell: Boolean, val root: Boolean, val overlay: Boolean, val panelOn: Boolean)

/** One key of a command, in the order they apply. */
sealed interface Step {
    /** `both`, `top` (the bottom off) or `bottom` (the top off). */
    data class Screens(val keep: String) : Step
    data class Controller(val target: String) : Step
    data class Brightness(val top: Boolean, val pct: Int) : Step
    /** `on` = touch works, `off` = the bottom touch locked. */
    data class BottomTouch(val on: Boolean) : Step
    data object Swap : Step
    data object CloseBottom : Step
    data class Panel(val show: Boolean) : Step
    /** [file] null: the user's setting. */
    data class Screenshot(val what: String, val file: String?) : Step
}

/** Why a command did nothing; [key] and [value] fill "%1$s can't be %2$s". */
sealed interface Reject {
    data object Token : Reject
    data object Empty : Reject
    data class Unknown(val key: String) : Reject
    data class Value(val key: String, val value: String) : Reject
    data object NeedsShell : Reject
    data object NeedsRoot : Reject
    data object NeedsOverlay : Reject
    data object PanelOff : Reject
}

/**
 * Hinge's automation contract, the same shape as Pocket Nuts': one action, a token, string extras
 * applied in a fixed order whatever order they came in. An unknown key, a bad value or a key whose
 * access is missing rejects the whole intent, so a macro never half-applies. Pure: checked in tests.
 */
object AutoCommand {
    const val ACTION = "com.brumeh.pockethinge.action.SET"
    const val TOKEN = "token"
    private val KEYS = listOf("screens", "controller", "brightness_top", "brightness_bottom", "bottom_touch", "swap", "close_bottom", "panel", "screenshot", "file")

    /** 12 letters and digits; shown in groups of four. */
    fun newToken(random: SecureRandom = SecureRandom()): String {
        val abc = "abcdefghijkmnpqrstuvwxyz23456789" // no 0/o, 1/l: read aloud and typed by hand
        return (1..12).map { abc[random.nextInt(abc.length)] }.joinToString("")
    }

    fun shown(token: String) = token.chunked(4).joinToString("-")

    /** The dashes are optional when sent, and case does not matter. */
    fun sameToken(sent: String?, token: String) =
        // Compared in constant time: how long a wrong token takes says nothing about how close it was.
        sent != null && java.security.MessageDigest.isEqual(sent.replace("-", "").trim().lowercase().toByteArray(), token.toByteArray())

    /** [extras]: every string extra but the token. The steps in apply order, or why none apply. */
    fun parse(extras: Map<String, String>, access: Access): Result<List<Step>> {
        fun no(r: Reject) = Result.failure<List<Step>>(Rejected(r))
        if (extras.isEmpty()) return no(Reject.Empty)
        extras.keys.firstOrNull { it !in KEYS }?.let { return no(Reject.Unknown(it)) }
        val steps = mutableListOf<Step>()
        fun v(k: String) = extras[k]?.trim()?.lowercase()
        fun bad(k: String) = no(Reject.Value(k, extras[k].orEmpty()))

        v("screens")?.let { if (it !in listOf("both", "top", "bottom")) return bad("screens"); steps += Step.Screens(it) }
        v("controller")?.let { if (it !in listOf("top", "bottom", "follow")) return bad("controller"); steps += Step.Controller(it) }
        for ((k, top) in listOf("brightness_top" to true, "brightness_bottom" to false)) {
            v(k)?.let { val p = it.toIntOrNull() ?: return bad(k); if (p !in 0..100) return bad(k); steps += Step.Brightness(top, p) }
        }
        v("bottom_touch")?.let { if (it !in listOf("on", "off")) return bad("bottom_touch"); steps += Step.BottomTouch(it == "on") }
        v("swap")?.let { if (it != "true") return bad("swap"); steps += Step.Swap }
        v("close_bottom")?.let { if (it != "true") return bad("close_bottom"); steps += Step.CloseBottom }
        v("panel")?.let { if (it !in listOf("show", "hide")) return bad("panel"); steps += Step.Panel(it == "show") }
        val file = v("file")
        v("screenshot")?.let {
            if (it !in listOf("top", "bottom", "both", "auto")) return bad("screenshot")
            if (file != null && (file !in listOf("one", "two") || it == "top" || it == "bottom")) return bad("file")
            steps += Step.Screenshot(it, file)
        } ?: run { if (file != null) return bad("file") }

        // Access: checked for every step before any applies.
        for (s in steps) {
            val needs: Reject? = when (s) {
                is Step.Brightness -> if (!s.top && !access.root) Reject.NeedsRoot else if (!access.shell) Reject.NeedsShell else null
                is Step.BottomTouch -> if (!access.root && !(access.overlay || access.shell)) Reject.NeedsRoot else null
                is Step.Panel -> if (!access.overlay) Reject.NeedsOverlay else if (!access.panelOn) Reject.PanelOff else null
                else -> if (!access.shell) Reject.NeedsShell else null
            }
            if (needs != null) return no(needs)
        }
        return Result.success(steps)
    }

    class Rejected(val reason: Reject) : Exception()
}
