package com.brumeh.pockethinge.ui

import com.brumeh.pockethinge.apps.Games
import com.brumeh.pockethinge.apps.OpensOn
import com.brumeh.pockethinge.apps.Profile
import com.brumeh.pockethinge.companion.Companion
import com.brumeh.pockethinge.companion.EmuGame
import com.brumeh.pockethinge.companion.GameNotes
import com.brumeh.pockethinge.input.PadScreen

/** What the Apps and Guides sections list, in what order, and what each row says on its right. Pure, tested. */
object Catalog {
    enum class Group { PLAYING, EMULATOR, ANDROID }

    /** One game in Guides: its notes' [key], the emulator or app [pkg], when it was last in front. */
    data class Game(val key: String, val name: String, val pkg: String, val seen: Long, val group: Group)

    /**
     * Guides' rows: the game playing now first (the one the companion found in the app on top, or
     * that app itself when it is a game), then games in emulators and Android games, newest first.
     * An app counts as an emulator once a game was found in it. Android games are the apps that say they
     * are games ([isGame]), so tools played beside them stay out.
     */
    fun guides(emu: List<EmuGame>, apps: List<Games.Entry>, playing: EmuGame?, front: String?, isGame: (String) -> Boolean, label: (String) -> String): List<Game> {
        val emulators = emu.map { it.pkg }.toSet()
        val inEmu = emu.sortedByDescending { it.lastSeen }.map { Game(it.key, it.name, it.pkg, it.lastSeen, Group.EMULATOR) }
        val android = apps.filter { it.pkg !in emulators && isGame(it.pkg) }.sortedByDescending { it.lastSeen }
            .map { Game(Companion.APP + it.pkg, label(it.pkg), it.pkg, it.lastSeen, Group.ANDROID) }
        val now = when {
            front == null -> null
            playing != null && playing.pkg == front -> playing.key
            front !in emulators -> Companion.APP + front
            else -> null
        }
        val all = inEmu + android
        val pinned = all.firstOrNull { it.key == now }?.copy(group = Group.PLAYING)
        return listOfNotNull(pinned) + all.filter { it.key != now }
    }

    /** Apps' rows: the app on top when Hinge opened first, then the others newest first. */
    fun apps(apps: List<Games.Entry>, front: String?): List<Games.Entry> {
        val sorted = apps.sortedByDescending { it.lastSeen }
        return sorted.filter { it.pkg == front } + sorted.filter { it.pkg != front }
    }

    /** Whole calendar days from [at] to [now] in [zone]: 0 today, 1 yesterday. */
    fun daysAgo(at: Long, now: Long, zone: java.time.ZoneId): Long {
        fun day(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
        return java.time.temporal.ChronoUnit.DAYS.between(day(at), day(now)).coerceAtLeast(0)
    }

    /** A game's own things, as its row counts them. */
    data class Things(val guides: Int, val note: Boolean, val done: Int, val checks: Int, val files: Int) {
        val none get() = guides == 0 && !note && checks == 0 && files == 0
    }

    fun things(n: GameNotes, saved: Int) =
        Things(saved + n.links.size, n.text.isNotBlank(), n.checks.count { it.done }, n.checks.size, n.files.size)

    /** What an app's row says is set, in this order; empty: nothing set. */
    enum class Set { OPENS_TOP, OPENS_BOTTOM, CONTROLLER_TOP, CONTROLLER_FOLLOW, TOP_BRIGHTNESS, BOTTOM_OFF }

    fun set(rule: OpensOn?, p: Profile): List<Set> = listOfNotNull(
        when (rule) { OpensOn.TOP -> Set.OPENS_TOP; OpensOn.BOTTOM -> Set.OPENS_BOTTOM; null -> null },
        when (p.controller) { PadScreen.TOP -> Set.CONTROLLER_TOP; PadScreen.FOLLOW -> Set.CONTROLLER_FOLLOW; else -> null },
        Set.TOP_BRIGHTNESS.takeIf { p.topPct != null },
        Set.BOTTOM_OFF.takeIf { p.bottomOff },
    )
}
