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

data class Suggestion(val key: String, val name: String, val crowding: Crowding, val metres: Double)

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

    fun option(now: Instant) = Balance.Option(
        metres?.div(1000) ?: Double.MAX_VALUE, reading?.takeIf { !it.stale(now) }?.crowding, facility.kinds, reading?.open != false,
    )
}

/** Puts entries in order. */
object Listing {
    /** The most to show at once */
    const val MOST = 30
    /** How many further ones are added each time, when asked for */
    const val FURTHER = 10
    private const val ENOUGH = 8
    private const val FEW = 3
    private const val AT_LEAST = 10_000.0
    private const val AT_MOST = 60_000.0

    /** The general one goes first where a hospital has others in the same place. */
    fun closest(entries: List<Entry>): List<Entry> = entries.sortedWith(compareBy<Entry, Double?>(nullsLast()) { it.metres }.thenBy { !it.facility.general })

    /**
     * The ones near enough to be of use, closest first: up to the [ENOUGH]th, but at least those
     * within 10 km and none over 60, unless there would be fewer than [FEW]. The specialised ones
     * that nobody asked for don't count, or a city's would leave out the next general one.
     * After those, [further] times as many more as [FURTHER].
     */
    fun nearby(entries: List<Entry>, further: Int = 0): List<Entry> {
        val sorted = closest(entries).filter { it.metres != null }
        val main = sorted.filter { !it.minor }.map { it.metres!! }.ifEmpty { sorted.map { it.metres!! } }
        if (main.isEmpty()) return emptyList()
        fun upTo(n: Int) = main[minOf(n, main.size) - 1]
        val radius = maxOf(upTo(ENOUGH).coerceIn(AT_LEAST, AT_MOST), upTo(FEW))
        val near = sorted.takeWhile { it.metres!! <= radius }.take(MOST)
        return sorted.take(near.size + further * FURTHER)
    }

    fun arrange(entries: List<Entry>, sort: Sort, worth: Int, now: Instant = Instant.now()): List<Entry> {
        val near = closest(entries)
        val balance = Balance(worth)
        val options = near.map { it.option(now) }
        return when (sort) {
            Sort.CLOSEST -> near.mapIndexed { i, e ->
                e.copy(suggestion = balance.better(options, i)?.let { b ->
                    val other = near[b]
                    Suggestion(other.key, other.facility.name, other.reading!!.crowding!!, other.metres!!)
                })
            }
            // Closed ones are no use, however near. A quiet specialised one isn't either to whoever
            // didn't ask for it: those count as full, so that they don't come before general ones.
            Sort.BALANCE -> near.indices.sortedWith(compareBy(
                { !options[it].open },
                { i -> balance.cost(options[i].let { o -> if (near[i].minor) o.copy(crowding = Crowding(Balance.FULL, null)) else o }) },
            )).map { near[it] }
        }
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
