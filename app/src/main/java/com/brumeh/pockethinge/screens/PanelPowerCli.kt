package com.brumeh.pockethinge.screens

import android.os.IBinder
import android.view.InputDevice
import java.io.File
import kotlin.system.exitProcess

/**
 * Run as root with `app_process` (see [ScreenModes.powerOff]): `off|on top|bottom` powers one panel
 * off or back on through SurfaceFlinger (the hidden SurfaceControl methods of Android 13) and stops
 * or starts its touch. AYANEO's screen mode is left alone, so no input device is reopened.
 */
object PanelPowerCli {
    // shortcut: the Pocket DS's physical display ids (screencap uses the same); read them from the
    // display info if another model or firmware ever changes them.
    const val TOP_ID = 4630946412288502659L
    const val BOTTOM_ID = 4630946708815090308L

    /** The top panel's touch (FocalTech): no reporting switch like the bottom's, so its input device is disabled. */
    const val TOP_TOUCH = "fts_ts"

    @JvmStatic
    fun main(args: Array<String>) {
        val off = when (args.getOrNull(0)) {
            "off" -> true
            "on" -> false
            else -> usage()
        }
        val top = when (args.getOrNull(1)) {
            "top" -> true
            "bottom" -> false
            else -> usage()
        }
        if (off) touch(top, false)
        val sc = Class.forName("android.view.SurfaceControl")
        val token = sc.getMethod("getPhysicalDisplayToken", Long::class.javaPrimitiveType).invoke(null, if (top) TOP_ID else BOTTOM_ID)
        if (token == null) {
            println("no panel")
            exitProcess(2)
        }
        // SurfaceControl.POWER_MODE_OFF 0, POWER_MODE_NORMAL 2.
        sc.getMethod("setDisplayPowerMode", IBinder::class.java, Int::class.javaPrimitiveType).invoke(null, token, if (off) 0 else 2)
        if (!off) touch(top, true)
        println("ok")
    }

    private fun touch(top: Boolean, on: Boolean) {
        if (!top) {
            File(ScreenModes.EVENT_REPORT).writeText(if (on) "1" else "0")
            return
        }
        val im = Class.forName("android.hardware.input.InputManager").let { c -> c.getMethod("getInstance").invoke(null) }
        val ids = im.javaClass.getMethod("getInputDeviceIds").invoke(im) as IntArray
        val get = im.javaClass.getMethod("getInputDevice", Int::class.javaPrimitiveType)
        val id = ids.firstOrNull { (get.invoke(im, it) as InputDevice?)?.name == TOP_TOUCH } ?: return
        im.javaClass.getMethod(if (on) "enableInputDevice" else "disableInputDevice", Int::class.javaPrimitiveType).invoke(im, id)
    }

    private fun usage(): Nothing {
        println("usage: off|on top|bottom")
        exitProcess(1)
    }
}
