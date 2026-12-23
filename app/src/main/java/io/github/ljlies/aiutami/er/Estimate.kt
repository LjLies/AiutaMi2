// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Crowding where the service publishes how many people there are, but no index.
 *
 * NEDOCS weighs patients against beds and staff, which nobody publishes, so this can only be rough.
 * 27·√(people present) is the best fit on the 90 general emergency rooms of Lombardy, where both
 * are known: in an afternoon the rank correlation was 0.68, and 7 in 10 fell on the right one of
 * Lombardy's three levels; around midnight 0.84, and 6 in 10. (Setting the people against each hospital's
 * own usual peak instead did no better: 0.80, and 6 in 10.) It wasn't tried on specialised ones, so those get no estimate.
 */
object Estimate {
    /** [others] are people who are there too, but aren't in [counts]. */
    fun of(counts: List<Count>, kinds: Set<Kind>, others: Int = 0): Crowding? {
        if (Kind.GENERAL !in kinds) return null
        val people = counts.mapNotNull { it.total }.takeIf { it.isNotEmpty() }?.sum()?.plus(others) ?: return null
        return Crowding((27 * sqrt(people.toDouble())).roundToInt(), null)
    }

    /** [value] on a scale whose [steps] (from, to) are known, evenly between them and beyond the last. */
    fun scaled(value: Double, vararg steps: Pair<Int, Int>): Int {
        val i = (1 until steps.size - 1).firstOrNull { value <= steps[it].first } ?: (steps.size - 1)
        val (x0, y0) = steps[i - 1]
        val (x1, y1) = steps[i]
        return (y0 + (value - x0) * (y1 - y0) / (x1 - x0)).roundToInt().coerceAtLeast(0)
    }
}
