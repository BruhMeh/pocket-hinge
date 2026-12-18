package com.brumeh.pockethinge.input

/**
 * RetroArch's DOSBox Pure in "Touchpad mode" (core option dosbox_pure_mouse_input = "pad") takes
 * touches and ignores a mouse, so the pad's Mouse mode seems dead there. Read once when the pad
 * starts as a mouse; pure apart from the command.
 */
object DosBoxMouse {
    /** DOSBox Pure's mouse option and RetroArch's latest launch (its core), from the first storage that has them. */
    const val COMMAND =
        "for r in /storage/emulated/0 /storage/* /data/media/0; do " +
            "f=\"\$r/RetroArch/config/DOSBox-pure/DOSBox-pure.opt\"; [ -z \"\$o\" ] && [ -f \"\$f\" ] && o=1 && echo @@OPT && grep mouse_input \"\$f\"; " +
            "f=\"\$r/RetroArch/playlists/builtin/content_history.lpl\"; [ -z \"\$h\" ] && [ -f \"\$f\" ] && h=1 && echo @@RA && head -c 1500 \"\$f\" && echo; " +
            "done; true"

    /** RetroArch is in front, its latest game runs on DOSBox Pure, and that core takes touches, not a mouse. */
    fun touchpadMode(out: String, front: String?): Boolean {
        if (front?.startsWith("com.retroarch") != true) return false
        val mode = Regex("dosbox_pure_mouse_input\\s*=\\s*\"(\\w+)\"").find(out)?.groupValues?.get(1)
        val core = Regex("\"core_path\": \"(.+?)\"").find(out.substringAfter("@@RA", ""))?.groupValues?.get(1)
        return mode == "pad" && core?.contains("dosbox_pure", ignoreCase = true) == true
    }
}
