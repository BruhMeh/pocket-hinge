package com.brumeh.pockethinge.touch

import android.view.InputDevice
import kotlin.system.exitProcess

/**
 * Run as root with `app_process` (see [TouchLock]): turns the bottom touch panel's input device off
 * or on through the hidden InputManager methods, which need DISABLE_INPUT_DEVICE (shell lacks it).
 * The state is runtime only: a reboot, or InputReader reopening the device, turns it back on.
 */
object TouchLockCli {
    /** The Pocket DS bottom panel (Goodix GT967, driver gt9xx). */
    const val DEVICE = "goodix-ts"

    @JvmStatic
    fun main(args: Array<String>) {
        val im = Class.forName("android.hardware.input.InputManager").let { c -> c.getMethod("getInstance").invoke(null) }
        val ids = im.javaClass.getMethod("getInputDeviceIds").invoke(im) as IntArray
        val get = im.javaClass.getMethod("getInputDevice", Int::class.javaPrimitiveType)
        val id = ids.firstOrNull { (get.invoke(im, it) as InputDevice?)?.name == DEVICE }
        if (id == null) {
            println("no $DEVICE")
            exitProcess(2)
        }
        val method = when (args.firstOrNull()) {
            "disable" -> "disableInputDevice"
            "enable" -> "enableInputDevice"
            else -> {
                println("usage: disable | enable")
                exitProcess(1)
            }
        }
        im.javaClass.getMethod(method, Int::class.javaPrimitiveType).invoke(im, id)
        println("ok")
    }
}
