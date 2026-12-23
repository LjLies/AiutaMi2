// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import java.time.Duration
import java.time.Instant

/** What an emergency room treats. */
enum class Kind(private val pattern: String) {
    GENERAL(""),
    PEDIATRIC("pediatr|bambin[oi]|infantile|meyer|gaslini|santobono"),
    OBSTETRIC("ostetri|ginecolog|maternit|materno"),
    TRAUMA("traumatolog|ortoped|\\bcto\\b"),
    EYE("oculist|oftalm"),
    CARDIAC("cardiolog"),
    DENTAL("odontoiatr|eastman"),
    /** Minor problems only, often not around the clock (punti di primo intervento) */
    FIRST_AID("primo intervento|\\bppi\\b|bassa complessit");

    companion object {
        private val patterns = entries.filter { it != GENERAL }.associateWith { Regex(it.pattern, RegexOption.IGNORE_CASE) }

        /** From a [name] or description; general if nothing says otherwise. The catalogue's tools do the same. */
        fun guess(name: String): Set<Kind> =
            patterns.filterValues { it.containsMatchIn(name) }.keys.ifEmpty { setOf(GENERAL) }
    }
}

/**
 * An emergency room. The [key] is the id of its source, a colon, and its id there. From a live
 * service, [name], [kinds] and the rest may be empty: the catalogue's then stand.
 */
data class Facility(
    val key: String,
    val name: String = "",
    val kinds: Set<Kind> = emptySet(),
    val lat: Double? = null,
    val lon: Double? = null,
    val address: String = "",
    val municipality: String = "",
    val province: String = "",
    val phone: String = "",
    /** The hospital's own */
    val website: String = "",
) {
    val source get() = key.substringBefore(':')
    val general get() = Kind.GENERAL in kinds
    val placed get() = lat != null && lon != null

    /** This one with what a live service says of it instead, where it does. */
    fun updated(live: Facility) = Facility(
        key, live.name.ifBlank { name }, live.kinds.ifEmpty { kinds },
        if (live.placed) live.lat else lat, if (live.placed) live.lon else lon,
        live.address.ifBlank { address }, live.municipality.ifBlank { municipality },
        live.province.ifBlank { province }, live.phone.ifBlank { phone },
        live.website.ifBlank { website },
    )
}

/** A colour given at triage. Regions differ in colours and in how many they use. */
data class TriageCode(val id: String, val colour: Long, val label: Label)

/** What a triage code means, in words the app can translate. */
enum class Label { EMERGENCY, URGENT, DEFERRABLE, MINOR, NOT_URGENT, UNASSIGNED, UNSTATED }

/**
 * How many people have a triage code. Services that don't tell the ones waiting from the others
 * only give [present].
 */
data class Count(val code: TriageCode, val waiting: Int? = null, val treated: Int? = null, val observed: Int? = null, private val present: Int? = null) {
    val total: Int? get() = present ?: listOfNotNull(waiting, treated, observed).takeIf { it.isNotEmpty() }?.sum()
}

/** How crowded a place is, from [load] up. */
enum class Level(val from: Int) {
    QUIET(0), CROWDED(51), VERY_CROWDED(141), EXTREME(201);

    companion object {
        fun of(load: Int) = entries.last { load >= it.from }
    }
}

/**
 * Crowding on the app's own scale, whatever the region: NEDOCS's, which goes from 0 to 200 and can
 * exceed it. [reported] is the service's own figure, as it gives it; without one, the app
 * estimated the crowding.
 */
data class Crowding(val load: Int, val reported: String?) {
    val level get() = Level.of(load)
    val estimated get() = reported == null
}

/** What a live service says of an emergency room at some moment. */
data class Reading(
    val at: Instant?,
    val crowding: Crowding? = null,
    val counts: List<Count> = emptyList(),
    val open: Boolean = true,
    /** The service's own words: closures, opening hours, what's treated there */
    val notices: List<String> = emptyList(),
    /** People who have been seen and wait for a bed in a ward, or to be moved elsewhere */
    val leaving: Int? = null,
    /** When this was received, for the services that give no time */
    val received: Instant? = null,
    /** How many are usually waiting there at this time of the week, if the service says so */
    val usual: Int? = null,
    /** Who passed the service's data on, if it didn't come from there directly */
    val via: String? = null,
    /** [Region.aging][io.github.ljlies.aiutami.regions.Region.aging] */
    val aging: Long = AGING,
) {
    val waiting: Int? get() = counts.mapNotNull { it.waiting }.takeIf { it.isNotEmpty() }?.sum()
    val total: Int? get() = counts.mapNotNull { it.total }.takeIf { it.isNotEmpty() }?.sum()?.plus(leaving ?: 0)

    fun age(now: Instant): Duration? = (at ?: received)?.let { Duration.between(it, now) }

    /** Old enough to say so. */
    fun aged(now: Instant = Instant.now()) = age(now).let { it != null && it > Duration.ofMinutes(aging) }

    /** Too old to compare with others: the hospital has stopped sending its data. */
    fun stale(now: Instant = Instant.now()) = age(now).let { it != null && it > Duration.ofMinutes(2 * aging) }

    companion object {
        /** Some services only update every hour */
        const val AGING = 90L
    }
}
