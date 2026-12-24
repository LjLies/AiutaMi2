// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import android.util.Log
import io.github.ljlies.aiutami.regions.Backup
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.ProntoSoccorsi
import io.github.ljlies.aiutami.regions.Region
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.time.Instant

/** What the live services have said so far. */
data class LiveData(
    val facilities: Map<String, Facility> = emptyMap(),
    /** As listed with all the others */
    val listed: Map<String, Reading> = emptyMap(),
    /** As told by a request about that one alone */
    val detailed: Map<String, Reading> = emptyMap(),
    /** Being asked for, by facility or, for its details, "+" and the facility */
    val loading: Set<String> = emptySet(),
    /** Asked for without success the last time */
    val failed: Set<String> = emptySet(),
) {
    /** The latest crowding, with whatever else is known: the details have more, the list may be newer. */
    fun reading(key: String): Reading? {
        val l = listed[key]
        val d = detailed[key] ?: return l
        if (l == null || l.at == null || d.at == null || l.at <= d.at) return d
        return l.copy(counts = l.counts.ifEmpty { d.counts }, notices = l.notices.ifEmpty { d.notices }, leaving = l.leaving ?: d.leaving)
    }
}

/** Asks the live services, each no more often than needed, and keeps the answers. */
class LiveStore(private val scope: CoroutineScope, private val http: Http, private val clock: () -> Long = System::currentTimeMillis) {
    private val _data = MutableStateFlow(LiveData())
    val data: StateFlow<LiveData> = _data
    private val asked = HashMap<String, Long>()

    /** Refreshes the readings of [wanted], all of [region], that weren't asked for in the last [maxAge] ms. */
    fun refresh(region: Region, wanted: List<Facility>, maxAge: Long = MAX_AGE) {
        val due = wanted.filter { due(it.key, maxAge) }
        if (due.isEmpty()) return
        val keys = start(due.map { it.key })
        scope.launch {
            ask(region, keys) {
                val live = Backup.fetch(region, due, http).map { received(region, it) }
                synchronized(asked) { live.forEach { asked[it.facility.key] = clock() } }
                _data.update { d ->
                    d.copy(facilities = d.facilities + live.associate { it.facility.key to known(d, it) }, listed = d.listed + live.associate { it.facility.key to it.reading })
                }
            }
        }
    }

    /** Refreshes the details of the facility [key] if they are older than [maxAge] ms. */
    fun details(region: Region, key: String, maxAge: Long = MAX_AGE) {
        val request = "+$key"
        if (!due(request, maxAge)) return
        val keys = start(listOf(request))
        scope.launch {
            ask(region, keys) {
                // Or each card on screen would wait for it in vain
                if (Backup.replaces(region)) throw IOException("Not answering a moment ago")
                val live = received(region, region.details(key, http))
                _data.update { d -> d.copy(facilities = d.facilities + (key to known(d, live)), detailed = d.detailed + (key to live.reading)) }
            }
        }
    }

    private fun received(region: Region, live: Live) = live.copy(reading = live.reading.copy(received = Instant.ofEpochMilli(clock()), aging = if (live.reading.via == null) region.aging else ProntoSoccorsi.AGING))

    /** Details say more of a facility (its phone number) than the list: that isn't to be lost. */
    private fun known(d: LiveData, live: Live) = d.facilities[live.facility.key]?.updated(live.facility) ?: live.facility

    private fun due(key: String, maxAge: Long): Boolean {
        val d = _data.value
        if (key in d.loading) return false
        val last = synchronized(asked) { asked[key] } ?: return true
        return clock() - last >= if (key in d.failed) minOf(maxAge, RETRY) else maxAge
    }

    private fun start(keys: List<String>): Set<String> {
        synchronized(asked) { keys.forEach { asked[it] = clock() } }
        return keys.toSet().also { k -> _data.update { it.copy(loading = it.loading + k) } }
    }

    private inline fun ask(region: Region, keys: Set<String>, request: () -> Unit) {
        val ok = try {
            request()
            true
        } catch (e: Exception) {
            // No network, the service is down, or it changed its format (which org.json objects to)
            Log.w("LiveStore", "${region.id}: $e")
            false
        }
        _data.update { it.copy(loading = it.loading - keys, failed = if (ok) it.failed - keys else it.failed + keys) }
    }

    companion object {
        /** The services themselves update every few minutes */
        const val MAX_AGE = 3 * 60_000L
        private const val RETRY = 30_000L
    }
}
