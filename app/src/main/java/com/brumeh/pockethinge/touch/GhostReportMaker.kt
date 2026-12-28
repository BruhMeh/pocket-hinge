package com.brumeh.pockethinge.touch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.view.InputDevice
import com.brumeh.pockethinge.BuildConfig
import com.brumeh.pockethinge.PocketHingeApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Makes the detailed report from what can be read now, and saves or sends it only when the person asks. */
object GhostReportMaker {
    /** The touch chip's readable settings and the kernel log, with root. */
    private const val ROOT_READ = "for f in /sys/bus/i2c/drivers/${TouchSignal.DEVICE}/*/touchpad_mode /sys/bus/i2c/drivers/${TouchSignal.DEVICE}/*/workmode; do " +
        "[ -f \"\$f\" ] && echo \"\${f##*/} \$(cat \$f)\"; done; echo @@; dmesg 2>/dev/null | grep -iE 'gt9xx|goodix|gtp'"

    /** The report's text; [names]: include the names of other apps' accessibility services. */
    suspend fun text(app: PocketHingeApp, rounds: List<GhostRound>, names: Boolean): String = withContext(Dispatchers.IO) {
        val s = app.shell.status.value
        val others = ghostServiceNames(app).filter { it.who == GhostService.Who.OTHER }.map { it.name }
        val head = GhostReportHead(
            hinge = BuildConfig.VERSION_NAME, firmware = Build.DISPLAY.orEmpty(), android = Build.VERSION.RELEASE.orEmpty(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}", access = if (s.hasRoot) "root" else if (s.hasShell) "shell" else "none",
            madeAt = System.currentTimeMillis(),
            hingeOn = hingeOn(app),
            ayaneo = listOf("dual_display_mode", "dual_display_pointer_mode", "locked_focus_display_id")
                .mapNotNull { k -> runCatching { Settings.Global.getString(app.contentResolver, k) }.getOrNull()?.let { k to it } }.toMap(),
            services = others.size,
            serviceNames = if (names) others else null,
        ).withConnected(app)
        val root = if (!s.hasRoot) null else runCatching {
            val out = app.shell.exec(com.brumeh.pockethinge.shell.Privilege.ROOT, ROOT_READ).output.split("@@")
            val chip = out.getOrNull(0).orEmpty().lines().map(String::trim).filter { it.contains(' ') }.associate { it.substringBefore(' ') to it.substringAfter(' ') }
            val windows = rounds.filter { it.startUptimeMs > 0 }.map { it.startUptimeMs..(it.startUptimeMs + it.lengthMs) }
            GhostReportRoot(chip, GhostReportFile.driverLines(out.getOrNull(1).orEmpty(), windows))
        }.getOrNull()
        GhostReportFile.text(head, rounds, root)
    }

    private fun hingeOn(app: PocketHingeApp) = listOf(
        "lock bottom touch " + if (app.touchLock.locked.value != LockRoute.NONE) "on" else "off",
        "panel " + if (app.panel.on.value) "on" else "off",
        "keyboard " + if (app.keyboard.on) "on" else "off",
        "touchpad " + if (app.touchpad.active.value) "on" else "off",
    )

    /** Devices counted by kind; Hinge's own virtual mouse isn't one of the person's. */
    private fun GhostReportHead.withConnected(context: Context): GhostReportHead {
        val im = context.getSystemService(InputManager::class.java) ?: return this
        val devices: List<InputDevice> = im.inputDeviceIds.toList().mapNotNull { id -> im.getInputDevice(id) }
            .filter { d -> !d.isVirtual && d.name != VirtualMouseName }
        fun has(d: InputDevice, source: Int) = (d.sources and source) == source
        val pads = devices.count { d -> has(d, InputDevice.SOURCE_GAMEPAD) || has(d, InputDevice.SOURCE_JOYSTICK) }
        val keys = devices.count { d -> d.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC }
        val mouse = devices.count { d -> has(d, InputDevice.SOURCE_MOUSE) }
        return copy(controllers = pads, keyboards = keys, mice = mouse)
    }

    private const val VirtualMouseName = "Pocket Hinge mouse"

    /** Every kept round's map in one picture (up to 12), the same marks as the card's. */
    fun maps(rounds: List<GhostRound>): Bitmap {
        val shown = rounds.takeLast(12)
        val w = 360
        val h = 270
        val cols = 3
        val rows = ((shown.size + cols - 1) / cols).coerceAtLeast(1)
        val pad = 16
        val bmp = Bitmap.createBitmap(cols * (w + pad) + pad, rows * (h + pad + 28) + pad, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(0xFF111214.toInt())
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB4B5BC.toInt(); textSize = 20f }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E6E8.toInt() }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE6E6E8.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.5f }
        val frame = Paint().apply { color = 0xFF0C0D0F.toInt() }
        shown.forEachIndexed { i, r ->
            val x0 = pad + (i % cols) * (w + pad)
            val y0 = pad + (i / cols) * (h + pad + 28)
            c.drawText("round ${rounds.size - shown.size + i + 1} · ${r.touches.size}", x0.toFloat(), (y0 + 20).toFloat(), label)
            val top = y0 + 28
            c.drawRect(x0.toFloat(), top.toFloat(), (x0 + w).toFloat(), (top + h).toFloat(), frame)
            val k = w / r.widthDp.coerceAtLeast(1f)
            val marks = TouchSignal.marks(r.screen, r.touches.size)
            r.touches.forEachIndexed { j, t ->
                val p = if (marks[j] == TouchSignal.Mark.ONLY_ANDROID) ring else fill
                c.drawCircle(x0 + t.x * k, top + t.y * k, 6f, p)
            }
        }
        return bmp
    }

    /** Both files as saved: their content URIs and the names Downloads gave them. */
    data class Saved(val txt: Uri, val png: Uri, val txtName: String, val pngName: String)

    /** Saves both files to Downloads through MediaStore, each new report over the last; null when it fails. */
    suspend fun save(context: Context, text: String, rounds: List<GhostRound>): Saved? = withContext(Dispatchers.IO) {
        runCatching {
            val txt = write(context, GhostReportFile.TXT, "text/plain") { it.write(text.toByteArray()) }
            val png = write(context, GhostReportFile.PNG, "image/png") { maps(rounds).compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (txt == null || png == null) null
            // Downloads may have named a file "… (1)" (one left by an earlier install, which isn't Hinge's to overwrite).
            else Saved(txt, png, name(context, txt) ?: GhostReportFile.TXT, name(context, png) ?: GhostReportFile.PNG)
        }.getOrNull()
    }

    private fun name(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun write(context: Context, name: String, mime: String, body: (java.io.OutputStream) -> Unit): Uri? {
        val cr = context.contentResolver
        val files = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val args = android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} = ?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(name))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        val id = cr.query(files, arrayOf(MediaStore.MediaColumns._ID), args, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
        val uri = id?.let { android.content.ContentUris.withAppendedId(files, it) } ?: cr.insert(files, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
        }) ?: return null
        cr.openOutputStream(uri, "wt")?.use(body) ?: return null
        return uri
    }

    /** Android's share menu with both files; Hinge itself sends nothing. False when it couldn't open. */
    fun share(context: Context, files: Saved): Boolean = runCatching {
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(files.txt, files.png))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    /**
     * The GitHub bug form with the summary in the link; the full report on the clipboard. False when either failed: the
     * clipboard refuses a very large text, and a browser can be missing.
     */
    fun github(context: Context, summary: String, text: String): Boolean {
        val copied = runCatching {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pocket Hinge ghost touch report", text))
        }.isSuccess
        val url = com.brumeh.pockethinge.Diagnostics.issueUrl("${Build.MANUFACTURER} ${Build.MODEL}", BuildConfig.VERSION_NAME, summary)
        val opened = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        return copied && opened
    }
}
