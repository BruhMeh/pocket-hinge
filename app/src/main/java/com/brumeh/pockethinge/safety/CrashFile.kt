package com.brumeh.pockethinge.safety

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.brumeh.pockethinge.BuildConfig
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The crash's text for Downloads/PocketHinge-crash.txt: when, which Hinge and which firmware, then class names,
 * masked messages and frames of the exception, its causes and suppressed ones. Pure, so the text, the masking and the
 * cap are checked in tests.
 */
object CrashText {
    const val KEEP = 3
    const val MAX_BYTES = 64 * 1024
    const val HEAD = "Pocket Hinge crash"
    /** Frames kept per exception; the rest are counted. */
    const val FRAMES = 60

    fun report(at: String, version: String, code: Long, android: String, firmware: String, e: Throwable): String =
        buildString {
            append("$HEAD, $at\n")
            append("Hinge $version ($code), Android $android, firmware $firmware\n")
            throwable(e, "", mutableSetOf())
        }

    private fun StringBuilder.throwable(e: Throwable, label: String, seen: MutableSet<Throwable>) {
        // A cause that points back at an exception already written: a loop, written once.
        if (!seen.add(e)) { append("${label}${e.javaClass.name} (again)\n"); return }
        append("$label${e.javaClass.name}${message(e)?.let { ": $it" }.orEmpty()}\n")
        val frames = e.stackTrace
        frames.take(FRAMES).forEach { append("\tat $it\n") }
        if (frames.size > FRAMES) append("\t... ${frames.size - FRAMES} more\n")
        e.suppressed.forEach { throwable(it, "Suppressed: ", seen) }
        e.cause?.let { throwable(it, "Caused by: ", seen) }
    }

    const val MESSAGE_MAX = 200
    const val HIDDEN = "<hidden>"
    private val OURS = listOf("com.brumeh.", "android.", "com.android.", "androidx.", "java.", "javax.", "kotlin.", "kotlinx.")

    /** Classes whose messages echo raw input that has no shape to mask (JSON values without quotes). */
    private val NO_MESSAGE = setOf("org.json.JSONException")

    /** [e]'s message, masked, then one line and [MESSAGE_MAX] characters; null when it has none or can't be masked. */
    fun message(e: Throwable): String? {
        if (e.javaClass.name in NO_MESSAGE) return null
        return mask(e.message ?: return null)
    }

    fun mask(text: String): String {
        var t = text
        // Quotes: double and backtick, then single ones that are not an apostrophe inside a word. Unclosed: to the end.
        t = t.replace(Regex("\"[^\"]*\"?|`[^`]*`?|(?<![A-Za-z])'[^']*'?"), HIDDEN)
        t = t.replace(Regex("(?i)\\b(?:content|https?|file)://\\S+"), HIDDEN)
        // A path runs to ": " (Android's "<path>: open failed") or the line's end, spaces included.
        t = t.replace(Regex("(?m)(^|[\\s(=\\[])/\\w[^\\n]*?(?=: |$)"), "$1$HIDDEN")
        t = Regex("[A-Za-z_][\\w$]*(?:\\.[A-Za-z_][\\w$]*)+").replace(t) { m ->
            if (OURS.any { m.value.startsWith(it) }) m.value else HIDDEN
        }
        // A component's class after a hidden package (cmp=pkg/.Main, ProcessRecord{... pkg/u0a12}).
        t = t.replace(Regex("$HIDDEN/\\S+"), HIDDEN)
        t = t.replace(Regex("\\s*\\n\\s*"), " ").trim()
        return if (t.length > MESSAGE_MAX) t.take(MESSAGE_MAX - 1) + "…" else t
    }

    /** [new] first, then the reports already in [old], at most [KEEP] of them and [MAX_BYTES] in all. */
    fun merge(new: String, old: String?): String {
        val all = listOf(new) + split(old.orEmpty())
        var kept = all.take(KEEP)
        while (kept.size > 1 && bytes(kept) > MAX_BYTES) kept = kept.dropLast(1)
        val text = kept.joinToString("\n")
        if (text.toByteArray().size <= MAX_BYTES) return text
        // One report alone above the cap: cut at a line end.
        val cut = String(text.toByteArray().copyOf(MAX_BYTES - 64))
        return cut.substring(0, cut.lastIndexOf('\n').coerceAtLeast(0)) + "\n\t... cut at ${MAX_BYTES / 1024} KB\n"
    }

    private fun bytes(reports: List<String>) = reports.joinToString("\n").toByteArray().size

    private fun split(text: String): List<String> {
        val starts = Regex("^${Regex.escape(HEAD)}, ", RegexOption.MULTILINE).findAll(text).map { it.range.first }.toList()
        return starts.mapIndexed { i, s -> text.substring(s, starts.getOrElse(i + 1) { text.length }).trimEnd('\n') + "\n" }
    }
}

/**
 * Writes the crash to Downloads through MediaStore (no permission). Called from the uncaught-exception handler, so it
 * must not be able to hang or loop: it runs on its own thread, waited for [WAIT_MS] at most; a crash while one is
 * being written (another thread, or the writing itself) is not written; nothing escapes.
 */
object CrashFile {
    const val NAME = "PocketHinge-crash.txt"
    const val WAIT_MS = 2_000L
    private val busy = AtomicBoolean(false)

    fun write(context: Context, e: Throwable) {
        try {
            if (!busy.compareAndSet(false, true)) return
            val at = ZonedDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            val report = CrashText.report(
                at, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong(),
                "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", Build.DISPLAY, e,
            )
            val w = Thread({ try { save(context, report) } catch (_: Throwable) {} }, "crash-file")
            w.isDaemon = true
            w.start()
            w.join(WAIT_MS)
        } catch (_: Throwable) {
        }
    }

    /**
     * Our own row, found by name among the rows this install owns (a file left by an earlier install, or by the other
     * build, is not ours: MediaStore names ours "PocketHinge-crash (1).txt" and the next crash finds that one again).
     */
    private fun save(context: Context, report: String) {
        val cr = context.contentResolver
        val files = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("PocketHinge-crash%.txt"))
            // A row left pending (never by this code, but by any earlier writer killed mid-way) is still ours to reuse.
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        val id = cr.query(files, arrayOf(MediaStore.MediaColumns._ID), args, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
        val uri = if (id != null) {
            android.content.ContentUris.withAppendedId(files, id)
        } else {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            cr.insert(files, values) ?: return
        }
        val old = if (id != null) {
            runCatching { cr.openInputStream(uri)?.use { String(it.readNBytes(CrashText.MAX_BYTES)) } }.getOrNull()
        } else null
        cr.openOutputStream(uri, "wt")?.use { it.write(CrashText.merge(report, old).toByteArray()) }
        if (id != null) cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }
}
