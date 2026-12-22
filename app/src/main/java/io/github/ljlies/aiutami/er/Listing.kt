// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import java.text.Normalizer
import java.time.Instant

/** Which emergency rooms to show. */
data class Filter(val general: Boolean = true, val special: Boolean = true, /** Only these specialised ones; empty for all */ val kinds: Set<Kind> = emptySet()) {
    fun shows(f: Facility) = f.general && general || special && f.kinds.any { it != Kind.GENERAL && (kinds.isEmpty() || it in kinds) }

    /** A specialised one that nobody asked for in particular, shown but not to be mistaken for the others */
    fun minor(f: Facility) = !f.general && general && kinds.isEmpty()
}

enum class Sort { CLOSEST, BALANCE }

/** Whether there's live data about a facility. */
enum class Service { NONE, LOADING, READY, FAILED }

data class Suggestion(val key: String, val name: String, val level: Level, val extraMinutes: Double)

/** An emergency room as shown in a list. */
data class Entry(
    val facility: Facility,
    val metres: Double? = null,
    val bearing: Double? = null,
    val reading: Reading? = null,
    val service: Service = Service.NONE,
    val publisher: String? = null,
    val website: String? = null,
    val minor: Boolean = false,
    val bookmarked: Boolean = false,
    val suggestion: Suggestion? = null,
) {
    val key get() = facility.key
    val minutes get() = metres?.let(Geo::driveMinutes)

    fun option(now: Instant) = Balance.Option(
        minutes ?: Double.MAX_VALUE, reading?.takeIf { !it.stale(now) }?.crowding, facility.kinds, reading?.open != false,
    )
}

/** Puts entries in order. */
object Listing {
    /** How many of the closest ones are weighed against each other. */
    const val WEIGHED = 40

    fun closest(entries: List<Entry>): List<Entry> = entries.sortedWith(compareBy(nullsLast()) { it.metres })

    fun arrange(entries: List<Entry>, sort: Sort, worth: Int, now: Instant = Instant.now()): List<Entry> {
        val byDistance = closest(entries)
        val balance = Balance(worth)
        val near = byDistance.take(WEIGHED).filter { it.metres != null }
        val options = near.map { it.option(now) }
        val weighed = when (sort) {
            Sort.CLOSEST -> near.mapIndexed { i, e ->
                e.copy(suggestion = balance.better(options, i)?.let { b ->
                    val other = near[b.index]
                    Suggestion(other.key, other.facility.name, other.reading!!.crowding!!.level, b.extraMinutes)
                })
            }
            // Closed ones are no use, however near. A quiet specialised one isn't either to whoever
            // didn't ask for it: those count as full, so that they don't come before general ones.
            Sort.BALANCE -> near.indices.sortedWith(compareBy(
                { !options[it].open },
                { i -> balance.cost(options[i].let { o -> if (near[i].minor) o.copy(crowding = Crowding(Balance.FULL, null)) else o }) },
            )).map { near[it] }
        }
        return weighed + byDistance.drop(near.size)
    }

    /** [fresh] in the order that [shown] had, so that nothing moves under a finger. */
    fun held(fresh: List<Entry>, shown: List<String>): List<Entry> {
        val place = shown.withIndex().associate { it.value to it.index }
        return fresh.sortedBy { place[it.key] ?: Int.MAX_VALUE }
    }

    fun matches(f: Facility, query: String): Boolean {
        val text = plain("${f.name} ${f.municipality} ${f.province} ${f.address}")
        return plain(query).split(' ').filter { it.isNotEmpty() }.all { it in text }
    }

    private val MARKS = Regex("\\p{M}+")
    private val OTHER = Regex("[^\\p{L}\\p{N}]+")
    private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase().replace(OTHER, " ")
}
