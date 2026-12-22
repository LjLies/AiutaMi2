// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import kotlin.math.max

/**
 * Weighing distance against crowding, with a single exchange rate: [worth], the extra minutes of
 * travel one would accept to find an empty emergency room instead of an overcrowded one.
 */
class Balance(private val worth: Int) {
    /** What the balance needs to know of a place. */
    data class Option(val minutes: Double, val crowding: Crowding?, val kinds: Set<Kind>, val open: Boolean = true)

    /** A place further on, and the extra minutes to get there. */
    data class Better(val index: Int, val extraMinutes: Double)

    /** Travel plus crowding, in minutes. Unknown crowding counts as the usual one. */
    fun cost(o: Option): Double = o.minutes + worth * (o.crowding?.load ?: USUAL).coerceAtMost(FULL) / FULL.toDouble()

    /**
     * For the place [at] a position of [options], sorted by travel time: the best of the ones
     * further on that is enough less crowded to be worth the way. The ones before it, which one
     * has already gone past in the list, don't come into it.
     */
    fun better(options: List<Option>, at: Int): Better? {
        val here = options[at]
        val load = here.crowding?.load ?: return null
        if (here.crowding.level == Level.QUIET) return null
        return (at + 1 until options.size)
            .filter { i ->
                val o = options[i]
                val other = o.crowding ?: return@filter false
                o.open && o.kinds.containsAll(here.kinds) && o.minutes - here.minutes <= worth &&
                    load - other.load >= NOTICEABLE && other.level < here.crowding.level && cost(o) < cost(here)
            }
            .minByOrNull { cost(options[it]) }
            ?.let { Better(it, max(0.0, options[it].minutes - here.minutes)) }
    }

    companion object {
        /** Overcrowded: beyond this, more people don't make a difference to the choice. */
        const val FULL = 200
        /** About the median in Lombardy, on a weekday afternoon */
        const val USUAL = 140
        /** A difference worth mentioning, considering how rough the figures are */
        const val NOTICEABLE = 40
        val WORTH_CHOICES = listOf(10, 20, 35)
    }
}
