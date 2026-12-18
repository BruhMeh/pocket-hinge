package com.brumeh.pockethinge.screens

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.provider.MediaStore
import androidx.core.content.edit
import com.brumeh.pockethinge.apps.AppPlacement
import com.brumeh.pockethinge.shell.Privilege
import com.brumeh.pockethinge.shell.ShellManager
import android.os.Process
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

/** What Screenshot captures: Auto takes both screens only when an app uses the bottom one. */
enum class ShotWhat { AUTO, TOP, BOTTOM, BOTH }

/** How both screens are saved. */
enum class ShotFile { ONE, TWO }

/** What a capture saved, for the toast; null = nothing saved. */
enum class ShotSaved { TOP, BOTTOM, BOTH, TWO }

data class ShotSettings(val what: ShotWhat = ShotWhat.AUTO, val file: ShotFile = ShotFile.ONE)

/** Where each picture goes in the one-picture file. */
data class Stitch(val width: Int, val height: Int, val bottomX: Int, val bottomY: Int)

/** Pure parts of the screenshot: display ids, what to capture, the stitched layout, file names. */
object Shots {
    private val DISPLAY = Regex("""^Display (\d+) \(HWC display (\d+)\)""")

    /**
     * Physical display ids (top, bottom) from `dumpsys SurfaceFlinger --display-id`. `screencap -d`
     * wants these: the logical ids 0 and 2 write empty files on the Pocket DS. HWC display 0 is the
     * built-in top screen; the other one is the bottom.
     */
    fun displays(dump: String): Pair<String, String>? {
        var top: String? = null
        var bottom: String? = null
        dump.lineSequence().forEach { line ->
            val m = DISPLAY.find(line.trim()) ?: return@forEach
            if (m.groupValues[2] == "0") top = m.groupValues[1] else if (bottom == null) bottom = m.groupValues[1]
        }
        return if (top != null && bottom != null) top!! to bottom!! else null
    }

    /** The screens to capture: (top, bottom). [bottomApp]: an app other than the launcher is on the bottom. */
    fun targets(what: ShotWhat, bottomApp: Boolean): Pair<Boolean, Boolean> = when (what) {
        ShotWhat.AUTO -> true to bottomApp
        ShotWhat.TOP -> true to false
        ShotWhat.BOTTOM -> false to true
        ShotWhat.BOTH -> true to true
    }

    /** The top above, the bottom centred under it at its real size, black sides. */
    fun stitch(topW: Int, topH: Int, bottomW: Int, bottomH: Int): Stitch {
        val w = maxOf(topW, bottomW)
        return Stitch(w, topH + bottomH, (w - bottomW) / 2, topH)
    }

    fun stamp(at: Date): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(at)

    fun name(stamp: String, part: String) = "Screenshot_${stamp}_$part.png"

    private fun captures(ids: List<String>, files: List<String>) =
        ids.zip(files).joinToString(" ") { (id, f) -> "screencap -p -d $id $f &" } + " wait"

    /**
     * With root: each screen captured in parallel straight into Hinge's own [dir], then made Hinge's
     * alone (600, its uid, its SELinux label), so no other app can read it. Not through the shell's
     * output: AYANEO's xsu pipes about 240 KB/s, ten seconds for two screens as text.
     */
    fun rootScript(ids: List<String>, dir: String, uid: Int): String {
        val files = ids.indices.map { "$dir/$it.png" }.joinToString(" ")
        return "rm -f $files; ${captures(ids, files.split(" "))}; chown $uid:$uid $files; chmod 600 $files; restorecon $files 2>/dev/null; true"
    }

    /**
     * Without root uid shell can't give a file to Hinge: the captures stay private to shell (umask
     * 077) and come back as base64 between markers, then go.
     */
    fun shellScript(ids: List<String>): String {
        val files = ids.indices.map { "$TMP$it.png" }
        val print = files.joinToString("; ") { "echo $MARK; base64 -w 0 $it" }
        return "umask 077; rm -f ${files.joinToString(" ")}; ${captures(ids, files)}; $print; rm -f ${files.joinToString(" ")}"
    }

    /** The pictures [shellScript] printed, in order; empty entries when a capture failed. */
    fun pictures(output: String): List<ByteArray> =
        output.split(MARK).drop(1).map { runCatching { Base64.getMimeDecoder().decode(it.trim()) }.getOrDefault(ByteArray(0)) }

    private const val MARK = "--pockethinge-shot--"
    private const val TMP = "/data/local/tmp/pockethinge-shot-"
}

/**
 * Screenshots of the top, the bottom or both: `screencap` through the shell (only it may read
 * another display), saved by MediaStore to Pictures/Screenshots so galleries file them there.
 */
class Screenshots(private val context: Context, private val shell: ShellManager, private val placement: AppPlacement) {
    private val prefs = context.getSharedPreferences("screenshots", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(
        ShotSettings(
            what = prefs.getString(KEY_WHAT, null)?.let { runCatching { ShotWhat.valueOf(it) }.getOrNull() } ?: ShotWhat.AUTO,
            file = prefs.getString(KEY_FILE, null)?.let { runCatching { ShotFile.valueOf(it) }.getOrNull() } ?: ShotFile.ONE,
        ),
    )
    val settings: StateFlow<ShotSettings> = _settings.asStateFlow()

    fun setWhat(w: ShotWhat) {
        prefs.edit { putString(KEY_WHAT, w.name) }
        _settings.value = _settings.value.copy(what = w)
    }

    fun setFile(f: ShotFile) {
        prefs.edit { putString(KEY_FILE, f.name) }
        _settings.value = _settings.value.copy(file = f)
    }

    private var ids: Pair<String, String>? = null

    /**
     * Captures with the settings; null when nothing could be saved. [around] runs the capture itself,
     * so a caller can hide its own window from the shot for just that moment (the bottom panel).
     */
    // Nullable, not a default lambda: a suspend function-type parameter with a default suspend lambda
    // crashes the Kotlin 2.0 JVM backend on a clean build (AddContinuationLowering).
    suspend fun take(s: ShotSettings = settings.value, around: (suspend (suspend () -> Unit) -> Unit)? = null): ShotSaved? = withContext(Dispatchers.IO) {
        if (!shell.status.value.hasShell) return@withContext null
        val ids = ids ?: run {
            val r = runCatching { shell.exec(shell.readPrivilege, "dumpsys SurfaceFlinger --display-id") }.getOrNull()
            r?.takeIf { it.ok }?.let { Shots.displays(it.output) }?.also { ids = it }
        } ?: return@withContext null
        val bottomApp = s.what != ShotWhat.AUTO ||
            placement.screens()?.bottom?.let { it.pkg != context.packageName } == true
        val (top, bottom) = Shots.targets(s.what, bottomApp)
        val wanted = listOfNotNull(ids.first.takeIf { top }, ids.second.takeIf { bottom })
        var pics: List<ByteArray> = emptyList()
        if (around != null) around { pics = capture(wanted) } else pics = capture(wanted)
        if (pics.size != wanted.size || pics.any { it.isEmpty() }) return@withContext null
        val stamp = Shots.stamp(Date())
        when {
            !bottom -> ShotSaved.TOP.takeIf { save(Shots.name(stamp, "top"), pics[0]) }
            !top -> ShotSaved.BOTTOM.takeIf { save(Shots.name(stamp, "bottom"), pics[0]) }
            s.file == ShotFile.TWO ->
                ShotSaved.TWO.takeIf { save(Shots.name(stamp, "top"), pics[0]) && save(Shots.name(stamp, "bottom"), pics[1]) }
            else -> ShotSaved.BOTH.takeIf { stitched(pics[0], pics[1])?.let { save(Shots.name(stamp, "both"), it) } == true }
        }
    }

    private suspend fun capture(ids: List<String>): List<ByteArray> {
        if (!shell.status.value.hasRoot) {
            val r = runCatching { shell.exec(Privilege.SHELL, Shots.shellScript(ids)) }.getOrNull() ?: return emptyList()
            return Shots.pictures(r.output)
        }
        val dir = File(context.cacheDir, "shots").apply { mkdirs() }
        val files = ids.indices.map { File(dir, "$it.png") }
        return try {
            runCatching { shell.exec(Privilege.ROOT, Shots.rootScript(ids, dir.path, Process.myUid())) }.getOrNull() ?: return emptyList()
            files.map { runCatching { it.readBytes() }.getOrDefault(ByteArray(0)) }
        } finally {
            files.forEach { it.delete() }
        }
    }

    private fun stitched(top: ByteArray, bottom: ByteArray): ByteArray? {
        val t = BitmapFactory.decodeByteArray(top, 0, top.size) ?: return null
        val b = BitmapFactory.decodeByteArray(bottom, 0, bottom.size) ?: return null
        val l = Shots.stitch(t.width, t.height, b.width, b.height)
        val out = Bitmap.createBitmap(l.width, l.height, Bitmap.Config.ARGB_8888)
        Canvas(out).apply {
            drawColor(Color.BLACK)
            drawBitmap(t, 0f, 0f, null)
            drawBitmap(b, l.bottomX.toFloat(), l.bottomY.toFloat(), null)
        }
        return java.io.ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun save(name: String, png: ByteArray): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Screenshots")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return false
        val ok = runCatching { resolver.openOutputStream(uri)!!.use { it.write(png) } }.isSuccess
        if (!ok) {
            runCatching { resolver.delete(uri, null, null) }
            return false
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return true
    }

    private companion object {
        const val KEY_WHAT = "what"
        const val KEY_FILE = "file"
    }
}
