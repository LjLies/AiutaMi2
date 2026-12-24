// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import kotlin.math.ceil

/**
 * Weighing distance against crowding, with a single exchange rate: [worth], the extra kilometres
 * one would travel to find an empty emergency room instead of an overcrowded one. As the crow
 * flies: without a map and the traffic, a time would only look more exact than it is.
 */
class Balance(private val worth: Int) {
    /** What the balance needs to know of a place. */
    data class Option(val km: Double, val crowding: Crowding?, val kinds: Set<Kind>, val open: Boolean = true)

    /** Distance plus crowding, in kilometres. Unknown crowding counts as the usual one. */
    fun cost(o: Option): Double = o.km + worth * (o.crowding?.load ?: USUAL).coerceAtMost(FULL) / FULL.toDouble()

    /**
     * For the place [at] a position of [options], sorted by distance: the best of the ones further
     * on that is enough less crowded to be worth the way. The ones before it, which one has already
     * gone past in the list, don't come into it.
     */
    fun better(options: List<Option>, at: Int): Int? {
        val here = options[at]
        val load = here.crowding?.load ?: return null
        if (here.crowding.level == Level.QUIET) return null
        return (at + 1 until options.size)
            .filter { i ->
                val o = options[i]
                val other = o.crowding ?: return@filter false
                o.open && o.kinds.containsAll(here.kinds) && o.km - here.km <= worth &&
                    load - other.load >= (if (other.estimated == here.crowding.estimated) NOTICEABLE else ROUGHLY) && other.level < here.crowding.level && cost(o) < cost(here)
            }
            .minByOrNull { cost(options[it]) }
    }

    companion object {
        /** Overcrowded: beyond this, more people don't make a difference to the choice. */
        const val FULL = 200
        /** About the median in Lombardy, on a weekday afternoon */
        const val USUAL = 140
        /** A difference worth mentioning, considering how rough the figures are */
        const val NOTICEABLE = 40
        /** The same between an index and an estimate, which is off by 40 on average */
        const val ROUGHLY = 80
        /** Depending on how far apart emergency rooms are */
        const val AUTOMATIC = 0
        val WORTH_CHOICES = listOf(AUTOMATIC, 5, 10, 20)

        /**
         * What [AUTOMATIC] means where the general emergency rooms are at these [distances], in
         * metres: as far as the third closest. In a city there are others at hand and going 10 km
         * past them makes no sense, in the country that may be the way to the next one.
         */
        fun worth(distances: List<Double>): Int = distances.sorted().getOrNull(2)?.let { ceil(it / 1000).toInt().coerceIn(5, 20) } ?: 20
    }
}
