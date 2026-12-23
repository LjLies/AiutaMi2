// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import android.location.Location
import android.location.LocationManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.transformLatest

/**
 * Tells when an emergency room has been reached: the chosen one ([to]) shortly after getting near,
 * or any of the [others] after standing still there, as an ambulance may go elsewhere. The times
 * are only changed in tests.
 */
class Arrival(private val to: Facility, others: List<Facility>, private val stay: Long = STAY_MS, private val stand: Long = STAND_MS) {
    private val others = others.filter { it.placed }

    private enum class Place { CHOSEN, OTHER, AWAY }

    /** [since] and [confirmed] only matter at an emergency room that isn't the chosen one. */
    private data class State(val place: Place, val since: Long = 0, val confirmed: Boolean = false)

    private var anchor: Location? = null
    private var satellites = 0L

    /** null if the position doesn't tell: too vague, too old, or in between */
    private fun state(at: Location, now: Long): State? {
        if (at.accuracy > VAGUE || now - at.time > OLD_MS) return null
        // The network's may be far off, whatever accuracy it claims, and jumps even if one doesn't move
        if (at.provider == LocationManager.GPS_PROVIDER) satellites = at.time
        else if (at.time - satellites < TRUSTED_MS) return null
        val metres = metres(at, to)
        if (metres <= NEAR) return State(Place.CHOSEN)
        if (others.any { metres(at, it) <= NEAR }) {
            val still = anchor?.takeIf { metres(it, at) <= STILL } ?: at.also { anchor = it }
            // One position isn't enough here: it may be the last before a tunnel
            return State(Place.OTHER, still.time, at.time - still.time >= stand / 2)
        }
        anchor = null
        return if (metres > AWAY) State(Place.AWAY) else null
    }

    /**
     * Returns once there. At the chosen one, it doesn't take a second position nearby, since indoors
     * there may be no more. [onNear] is called as a wait begins.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun await(positions: Flow<Location>, onNear: () -> Unit = {}) {
        positions.mapNotNull { state(it, System.currentTimeMillis()) }.distinctUntilChanged().transformLatest { s ->
            if (s.place == Place.AWAY) return@transformLatest
            onNear()
            if (s.place == Place.OTHER && !s.confirmed) return@transformLatest
            delay(if (s.place == Place.CHOSEN) stay else s.since + stand - System.currentTimeMillis())
            emit(Unit)
        }.first()
    }

    companion object {
        /** Hospitals are large, and the catalogue's point may be the middle of the grounds or another entrance */
        private const val NEAR = 200.0
        private const val AWAY = 300.0
        private const val STILL = 60.0
        private const val VAGUE = 100f
        private const val OLD_MS = 120_000L
        /** For how long GPS counts more than the network */
        private const val TRUSTED_MS = 90_000L
        /** Long enough not to take driving past for arriving */
        const val STAY_MS = 20_000L
        const val STAND_MS = 90_000L

        fun metres(at: Location, f: Facility) = Geo.distance(at.latitude, at.longitude, f.lat!!, f.lon!!)
        private fun metres(a: Location, b: Location) = Geo.distance(a.latitude, a.longitude, b.latitude, b.longitude)
    }
}
