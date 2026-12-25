// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tells when an emergency room has been reached: the chosen one ([to]), if there is one, some time
 * after getting near, or any of the [others] after standing still there for as long, as an ambulance
 * may go elsewhere. [stay] is only changed in tests.
 */
class Arrival(private val to: Facility?, others: List<Facility>, private val stay: Long = STAY_MS) {
    private val others = others.filter { it.placed }

    /** Near [at], or away from all. [since] and [confirmed] only matter if it isn't the chosen one. */
    private data class State(val at: Facility?, val since: Long = 0, val confirmed: Boolean = false)

    private var anchor: Location? = null
    private var satellites = 0L
    /** Those around where one sets off don't count: one may live next to a hospital */
    private var left = false

    /** null if the position doesn't tell: too vague, too old, or in between */
    private fun state(at: Location, now: Long): State? {
        val age = now - at.time
        if (at.accuracy > VAGUE || age > THERE_MS) return null
        // The network's may be far off, whatever accuracy it claims, and jumps even if one doesn't move
        if (at.provider == LocationManager.GPS_PROVIDER) satellites = if (age > OLD_MS) at.time else now
        else if (now - satellites < TRUSTED_MS) return null
        val chosen = to?.let { metres(at, it) } ?: Double.MAX_VALUE
        // One may choose it when already inside, with no position since the entrance
        if (chosen <= NEAR) return State(to)
        if (age > OLD_MS) return null
        val other = others.minByOrNull { metres(at, it) }
        val metres = other?.let { metres(at, it) } ?: Double.MAX_VALUE
        if (metres > AWAY) left = true
        if (left && metres <= NEAR) {
            val still = anchor?.takeIf { metres(it, at) <= STILL } ?: at.also { anchor = it }
            // One position isn't enough here: it may be the last before a tunnel
            return State(other, still.time, at.time - still.time >= stay / 2)
        }
        anchor = null
        return if (chosen > AWAY) State(null) else null
    }

    /**
     * Returns the one that has been reached. At the chosen one, it doesn't take a second position
     * nearby, since indoors there may be no more. [onNear] is called as a wait begins.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun await(positions: Flow<Location>, onNear: () -> Unit = {}): Facility =
        positions.mapNotNull { state(it, System.currentTimeMillis()) }.distinctUntilChanged().transformLatest { s ->
            if (s.at == null) return@transformLatest
            onNear()
            if (s.at === to) delay(stay)
            else if (s.confirmed) delay(s.since + stay - System.currentTimeMillis())
            else return@transformLatest
            emit(s.at)
        }.first()

    companion object {
        /** Hospitals are large, and the catalogue's point may be the middle of the grounds or another entrance */
        private const val NEAR = 200.0
        private const val AWAY = 300.0
        private const val STILL = 60.0
        private const val VAGUE = 100f
        private const val OLD_MS = 120_000L
        /** How old a position at the chosen one may be */
        private const val THERE_MS = 10 * 60_000L
        /** For how long GPS counts more than the network: longer than the wait, or the network would call it off */
        private const val TRUSTED_MS = 120_000L
        /** Long enough not to take driving past for arriving */
        const val STAY_MS = 90_000L
        const val CHECK_MS = 20_000L
        private const val LEFT = 1_000.0
        private const val LEFT_MS = 10 * 60_000L

        /** Whether being away from [a], as far as [left] can tell, is also being away from [b] */
        fun sameArea(a: Facility, b: Facility) = Geo.distance(a.lat!!, a.lon!!, b.lat!!, b.lon!!) <= LEFT

        /** Returns once [positions], which may be rough ones, have been away from [f] for a while. */
        suspend fun left(positions: Flow<Location>, f: Facility, from: Long = System.currentTimeMillis(), forMs: Long = LEFT_MS) {
            var since: Long? = null
            // The first ones may be of long before
            positions.filter { it.time >= from }.first { at ->
                val metres = metres(at, f)
                if (metres <= LEFT) since = null
                else if (metres - at.accuracy > LEFT && since == null) since = at.time
                metres - at.accuracy > LEFT && at.time - since!! >= forMs
            }
        }

        /**
         * Whether [positions] are away from [f] right now, for when one asks. The network's only count
         * if GPS says nothing for a while, and if they're farther. False if nothing tells.
         */
        suspend fun away(positions: Flow<Location>, f: Facility, from: Long = System.currentTimeMillis(), wait: Long = CHECK_MS): Boolean {
            var rough = false
            return withTimeoutOrNull(wait) {
                positions.filter { it.time >= from }.mapNotNull { at ->
                    val metres = metres(at, f) - at.accuracy
                    if (at.provider == LocationManager.GPS_PROVIDER && at.accuracy <= VAGUE) metres > AWAY
                    else null.also { rough = metres > LEFT }
                }.first()
            } ?: rough
        }

        fun metres(at: Location, f: Facility) = Geo.distance(at.latitude, at.longitude, f.lat!!, f.lon!!)
        private fun metres(a: Location, b: Location) = Geo.distance(a.latitude, a.longitude, b.latitude, b.longitude)
    }
}
