package com.brumeh.pockethinge.companion

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A game launch read from a front-end log or an emulator's history: [rom] is the file's full path. */
data class Launch(val name: String, val pkg: String, val rom: String, val at: Long) {
    val key get() = GameDetect.keyOf(rom)
}

/**
 * Which game an emulator is running, from what front-ends and emulators write down. Pure: the
 * files' text comes in, launches come out. Times are epoch milliseconds.
 */
object GameDetect {
    /**
     * One shell command printing every source in sections (a cut chunk gets its own line end), small enough for a slow pipe. Shell sees
     * the storage under /storage; a root daemon may see it only under /mnt/media_rw and /data/media.
     */
    const val READ_COMMAND =
        "for r in /storage/emulated/0 /storage/* /data/media/0 /mnt/media_rw/*; do " +
            // Each source once: root sees the same file under several roots.
            "f=\"\$r/ES-DE/logs/es_log.txt\"; [ -z \"\$e\" ] && [ -f \"\$f\" ] && e=1 && echo @@ESDE && grep -A30 'Launching game' \"\$f\" | tail -40; " +
            "f=\"\$r/Cocoon/launch_debug.log\"; [ -z \"\$c\" ] && [ -f \"\$f\" ] && c=1 && echo @@COCOON && tail -c 6000 \"\$f\" && echo; " +
            "f=\"\$r/RetroArch/playlists/builtin/content_history.lpl\"; [ -z \"\$a\" ] && [ -f \"\$f\" ] && a=1 && echo \"@@RA \$(stat -c %Y \"\$f\")\" && head -c 1500 \"\$f\" && echo; " +
            "done; true"

    /**
     * Root only: the files [pkg]'s processes hold open. An app that runs its games in a ":game" process (Peanuts Native)
     * is read there only: its main process holds the update file, and with no game running it names nothing.
     */
    fun fdCommand(pkg: String): String {
        val process = if (pkg in GAME_PROCESS) "$pkg:game" else pkg
        return "for p in $(pidof $process); do ls -l /proc/${'$'}p/fd; done"
    }

    private val GAME_PROCESS = setOf("dev.nxnative.android.peanuts")

    /** Every launch found in the output of [READ_COMMAND]. */
    fun parseAll(out: String, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): List<Launch> {
        val result = mutableListOf<Launch>()
        val sections = Regex("(?m)^@@(ESDE|COCOON|RA)(?: (\\d+))?$").findAll(out).toList()
        sections.forEachIndexed { i, m ->
            val body = out.substring(m.range.last + 1, sections.getOrNull(i + 1)?.range?.first ?: out.length)
            when (m.groupValues[1]) {
                "ESDE" -> esde(body, now, zone)
                "COCOON" -> cocoon(body, zone)
                else -> retroArch(body, (m.groupValues[2].toLongOrNull() ?: 0) * 1000)
            }?.takeUnless { isFirmware(it.rom) }?.let { result += it }
        }
        return result
    }

    private val esdeTime = DateTimeFormatter.ofPattern("yyyy MMM d HH:mm:ss", Locale.ENGLISH)

    /** ES-DE's es_log.txt: the last "Launching game" with its Package and %ROM% lines. */
    fun esde(text: String, now: Long, zone: ZoneId): Launch? {
        val start = text.lastIndexOf("Launching game \"").takeIf { it >= 0 } ?: return null
        val lineStart = text.lastIndexOf('\n', start) + 1
        val block = text.substring(lineStart)
        val name = Regex("Launching game \"(.+?)\" from system").find(block)?.groupValues?.get(1) ?: return null
        val pkg = Regex("Package: ([\\w.]+)").find(block)?.groupValues?.get(1) ?: return null
        val rom = Regex("%ROM% expanded: (.+)").find(block)?.groupValues?.get(1)?.trim() ?: return null
        // "Dec 18 03:16:51": no year, so this year unless that lands in the future.
        val stamp = Regex("^(\\w{3}) +(\\d+) (\\d\\d:\\d\\d:\\d\\d)").find(block)?.groupValues ?: return null
        val year = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone).year
        fun at(y: Int) = runCatching {
            LocalDateTime.parse("$y ${stamp[1]} ${stamp[2]} ${stamp[3]}", esdeTime).atZone(zone).toInstant().toEpochMilli()
        }.getOrNull()
        val t = at(year)?.let { if (it > now + DAY) at(year - 1) else it } ?: return null
        return Launch(name, pkg, rom, t)
    }

    private val cocoonTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    /** Cocoon's launch_debug.log: the last "Launch" block with its Game, Player and file path. */
    fun cocoon(text: String, zone: ZoneId): Launch? {
        val start = Regex("═+ (?:Launch|Swap): ").findAll(text).lastOrNull()?.range?.first ?: return null
        val lineStart = text.lastIndexOf('\n', start) + 1
        val block = text.substring(lineStart)
        val name = Regex("Game: (.+?) \\| File:").find(block)?.groupValues?.get(1) ?: return null
        val pkg = Regex("Player: .*\\(([\\w.]+)/").find(block)?.groupValues?.get(1) ?: return null
        val rom = Regex("\\{file\\.path\\} → (.+)").find(block)?.groupValues?.get(1)?.trim()
            ?: Regex("Resolved file: (.+?) \\(exists").find(block)?.groupValues?.get(1)
            ?: return null
        val stamp = Regex("^\\[(\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3})\\]").find(block)?.groupValues?.get(1) ?: return null
        val t = runCatching { LocalDateTime.parse(stamp, cocoonTime).atZone(zone).toInstant().toEpochMilli() }.getOrNull() ?: return null
        return Launch(name, pkg, rom, t)
    }

    /** RetroArch's content_history.lpl: the first item (the latest), at the file's change time. */
    fun retroArch(text: String, at: Long): Launch? {
        val rom = Regex("\"path\": \"(.+?)\"").find(text)?.groupValues?.get(1)?.replace("\\/", "/") ?: return null
        val core = Regex("\"core_path\": \"(.+?)\"").find(text)?.groupValues?.get(1)?.replace("\\/", "/") ?: return null
        val pkg = Regex("/data/(?:user/\\d+|data)/([\\w.]+)/").find(core)?.groupValues?.get(1) ?: return null
        val label = Regex("\"label\": \"(.*?)\"").find(text)?.groupValues?.get(1).orEmpty()
        return Launch(label.ifEmpty { nameOf(rom) }, pkg, rom, at)
    }

    /**
     * The game [pkg] runs: the newest launch for it from around the time it came to the front
     * ([frontAt]), else what was found for it before ([kept]), else its last launch of any age.
     * RetroArch does not write its history again when the game it loads is already first in it, so
     * a game started again (or Hinge started after it) has only that old entry to go by.
     */
    fun pick(pkg: String, frontAt: Long, launches: List<Launch>, kept: Launch?): Launch? {
        val own = launches.filter { it.pkg == pkg }
        return own.filter { it.at >= frontAt - FRESH }.maxByOrNull { it.at }
            ?: kept?.takeIf { it.pkg == pkg }
            ?: own.maxByOrNull { it.at }
    }

    /** From `ls -l /proc/<pid>/fd`: the first open file that looks like a game. */
    fun openRom(fdList: String): String? = fdList.lineSequence()
        .mapNotNull { it.substringAfter(" -> ", "").trim().takeIf { p -> p.startsWith("/") } }
        .firstOrNull { p ->
            val type = p.substringAfterLast('.').lowercase()
            // A game converted by Peanuts Native, which keeps it in its own folder: no other file has that type.
            type == "nup" || type in ROM_TYPES &&
                !p.startsWith("/data/") && !p.startsWith("/system/") && "/Android/data/" !in p && !isFirmware(p)
        }
        // The emulator sees the card through /mnt/user/<n>/; the user knows it as /storage/.
        ?.replace(Regex("^/mnt/user/\\d+/(emulated/\\d+|[\\w-]+)/"), "/storage/$1/")

    /**
     * A BIOS or firmware file, never the game: an emulator keeps one open beside the game (mGBA's
     * gba_bios.bin). Told by its folder (`bios`, `system` as RetroArch's, `firmware`) or its name.
     */
    fun isFirmware(path: String): Boolean {
        val parts = path.lowercase().split('/')
        return parts.dropLast(1).any { it in FIRMWARE_DIRS } || FIRMWARE_NAME.containsMatchIn(parts.last())
    }

    private val FIRMWARE_DIRS = setOf("bios", "system", "firmware")

    // "bios" as a word (gba_bios, bios7, ps2-bios), not inside one (Biosphere).
    private val FIRMWARE_NAME = Regex("(^|[^a-z])bios([^a-z]|$)|firmware|^scph\\d|^kick\\d|^dc_(boot|flash)|^syscard\\d?")

    /** The same game from any source: its file name. */
    fun keyOf(rom: String) = rom.substringAfterLast('/')

    /** "Crash Bandicoot (USA) [b].chd" → "Crash Bandicoot". */
    fun nameOf(rom: String) = keyOf(rom).substringBeforeLast('.')
        .replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "").trim()
        .ifEmpty { keyOf(rom) }

    private const val DAY = 24 * 3600 * 1000L
    /** A launch counts for an app that came to the front up to this long after it. */
    const val FRESH = 2 * 60 * 1000L

    private val ROM_TYPES = setOf(
        "chd", "iso", "cso", "pbp", "bin", "cue", "m3u", "img", "rvz", "gcz", "wbfs", "wia", "ciso", "gcm",
        "cci", "3ds", "cia", "cxi", "nds", "gba", "gbc", "gb", "nes", "sfc", "smc", "md", "gen", "smd", "n64",
        "z64", "v64", "a26", "pce", "ngp", "ngc", "ws", "wsc", "xci", "nsp", "zip", "7z", "elf",
    )
}
