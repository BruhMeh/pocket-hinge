package com.brumeh.pockethinge.input

import java.io.Writer
import java.util.concurrent.Executors

/**
 * Lines for Android's `uinput` command (`/system/bin/uinput -`, AOSP's test tool), which reads JSON
 * from stdin and runs a virtual input device as long as it runs. Codes are numbers: this firmware's
 * build refuses the label strings.
 */
object UinputJson {
    private const val EV_SYN = 0
    private const val EV_KEY = 1
    private const val EV_REL = 2
    const val BTN_LEFT = 272
    const val BTN_RIGHT = 273
    private const val REL_X = 0
    private const val REL_Y = 1
    private const val REL_WHEEL = 8
    private const val SYN = "$EV_SYN,0,0"

    const val REGISTER =
        """{"id":1,"command":"register","name":"Pocket Hinge mouse","vid":6353,"pid":40961,"bus":"usb",""" +
            """"configuration":[{"type":100,"data":[$EV_KEY,$EV_REL]},{"type":101,"data":[$BTN_LEFT,$BTN_RIGHT]},""" +
            """{"type":102,"data":[$REL_X,$REL_Y,$REL_WHEEL]}]}"""

    private fun inject(events: String) = """{"id":1,"command":"inject","events":[$events,$SYN]}"""

    fun move(dx: Int, dy: Int) = inject("$EV_REL,$REL_X,$dx,$EV_REL,$REL_Y,$dy")
    fun button(code: Int, down: Boolean) = inject("$EV_KEY,$code,${if (down) 1 else 0}")
    fun wheel(ticks: Int) = inject("$EV_REL,$REL_WHEEL,$ticks")

    /** The command waits before the next line. */
    fun delay(ms: Int) = """{"id":1,"command":"delay","duration":$ms}"""
}

/** Whole steps out of a float stream, keeping the rest for the next call (slow fingers still move). */
class Steps(private val per: Float = 1f) {
    private var rest = 0f

    fun take(v: Float): Int {
        rest += v / per
        val whole = rest.toInt()
        rest -= whole
        return whole
    }
}

/**
 * A mouse made of a running `uinput` process: real relative motion and buttons, so a game that grabs
 * the pointer (RetroArch's DOSBox) moves its own cursor and other apps get Android's pointer. Writes
 * go through one background thread, so a stuck pipe never blocks the pad. Closing stdin ends the
 * process, and the device goes with it.
 */
class VirtualMouse(private val process: Process) {
    private val out: Writer = process.outputStream.bufferedWriter()
    private val writer = Executors.newSingleThreadExecutor()
    private val x = Steps()
    private val y = Steps()

    init { send(UinputJson.REGISTER) }

    private fun send(line: String) {
        if (writer.isShutdown) return
        writer.execute {
            runCatching {
                out.write(line)
                out.write("\n")
                out.flush()
            }
        }
    }

    fun move(dx: Float, dy: Float) {
        val sx = x.take(dx)
        val sy = y.take(dy)
        if (sx != 0 || sy != 0) send(UinputJson.move(sx, sy))
    }

    /** Held for a few frames: an emulator that reads the buttons once a frame misses a 1 ms click. */
    fun click(code: Int) {
        send(UinputJson.button(code, true))
        send(UinputJson.delay(CLICK_MS))
        send(UinputJson.button(code, false))
    }

    fun wheel(ticks: Int) {
        if (ticks != 0) send(UinputJson.wheel(ticks))
    }

    fun close() {
        if (writer.isShutdown) return
        writer.execute {
            runCatching { out.close() }
            runCatching { process.destroy() }
        }
        writer.shutdown()
    }

    companion object {
        /** Its output is not read, so it goes nowhere (a full pipe would stall the process). */
        const val COMMAND = "uinput - >/dev/null 2>&1"
        const val CLICK_MS = 50
    }
}
