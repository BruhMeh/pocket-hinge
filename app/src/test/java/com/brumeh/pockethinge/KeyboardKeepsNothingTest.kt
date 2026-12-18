package com.brumeh.pockethinge

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A keyboard sees everything typed, passwords included. Hinge's keyboard code must never log,
 * store, copy, broadcast or send it: this fails the build if any of those calls appears there.
 */
class KeyboardKeepsNothingTest {
    // Unit tests run in the module's folder.
    private val dir = File("src/main/java/com/brumeh/pockethinge/keyboard")

    private val never = listOf(
        "Log.", "println", "print(", "Toast", "openFileOutput", "FileOutputStream", "FileWriter", "writeText",
        "URL(", "HttpURLConnection", "Socket", "ClipboardManager", "sendBroadcast", "startActivity", "shell.exec(Privilege.SHELL, \"input",
    )

    /** The typing path itself may not write anything at all (the language is written by Hinge's card). */
    private val neverWhileTyping = listOf("edit {", ".edit()", "putString", "putInt", "Settings.Secure", "Settings.System", "Settings.Global")

    @Test
    fun keyboardCodeHasNoWayToKeepOrSendText() {
        val files = dir.listFiles { f -> f.extension == "kt" }.orEmpty()
        assertTrue("keyboard sources not found from ${File(".").absolutePath}", files.isNotEmpty())
        files.forEach { f ->
            val code = f.readLines().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }.joinToString("\n")
            never.forEach { assertTrue("${f.name} uses $it", !code.contains(it)) }
        }
        val ime = File(dir, "HingeIme.kt").readText()
        neverWhileTyping.forEach { assertTrue("HingeIme.kt uses $it", !ime.contains(it)) }
    }
}
