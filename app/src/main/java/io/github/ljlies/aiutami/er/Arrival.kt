// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import android.location.Location
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.transformLatest

/** Tells when an emergency room has been reached. */
object Arrival {
    /** Hospitals are large, and the catalogue's point may be the middle of the grounds or another entrance */
    private const val NEAR = 200.0
    private const val AWAY = 300.0
    private const val VAGUE = 100f
    private const val OLD_MS = 120_000L
    /** Long enough not to take driving past for arriving */
    const val STAY_MS = 20_000L

    /** null if the position doesn't tell: too vague, too old, or in between */
    fun there(at: Location, f: Facility, now: Long = System.currentTimeMillis()): Boolean? {
        if (at.accuracy > VAGUE || now - at.time > OLD_MS) return null
        val metres = Geo.distance(at.latitude, at.longitude, f.lat!!, f.lon!!)
        return if (metres <= NEAR) true else if (metres > AWAY) false else null
    }

    /**
     * Returns once [f] has been reached: [stay] after getting near, unless a later position is away
     * from it. It doesn't take a second one nearby, since indoors there may be no more. [onNear] is
     * called as the wait begins.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun await(positions: Flow<Location>, f: Facility, stay: Long = STAY_MS, onNear: () -> Unit = {}) {
        positions.mapNotNull { there(it, f) }.distinctUntilChanged().transformLatest { near ->
            if (near) {
                onNear()
                delay(stay)
                emit(Unit)
            }
        }.first()
    }
}
