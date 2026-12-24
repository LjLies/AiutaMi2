// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.er

import android.content.Context

/**
 * Italy's emergency rooms, offline: the ones the live services list, and OpenStreetMap's elsewhere.
 * Made by tools/catalogue.
 */
object Catalogue {
    @Volatile private var loaded: List<Facility>? = null

    fun get(context: Context): List<Facility> = loaded ?: synchronized(this) {
        loaded ?: listOf("catalogue_live.tsv", "catalogue_osm.tsv").flatMap { name ->
            context.assets.open(name).bufferedReader().useLines { lines -> lines.map(::parse).toList() }
        }.also { loaded = it }
    }

    fun parse(line: String): Facility {
        val c = line.split('\t')
        return Facility(
            c[0], c[1], c[2].split(',').map(Kind::valueOf).toSet(), c[3].toDoubleOrNull(), c[4].toDoubleOrNull(),
            c[5], c[6], c[7], c[8], c.getOrElse(9) { "" }, // bookmarks of older versions have no website
        )
    }

    fun format(f: Facility): String = listOf(
        f.key, f.name, f.kinds.joinToString(",") { it.name }, f.lat ?: "", f.lon ?: "", f.address, f.municipality, f.province, f.phone, f.website,
    ).joinToString("\t")

    /** The one in [facilities] that [saved] is: by key, or by place if it got another one. */
    fun resolve(saved: Facility, facilities: Map<String, Facility>): Facility = facilities[saved.key] ?: facilities.values
        .filter { samePlace(it, saved) }.minByOrNull { Geo.distance(it.lat!!, it.lon!!, saved.lat!!, saved.lon!!) } ?: saved

    private fun samePlace(a: Facility, b: Facility) =
        a.placed && b.placed && a.kinds.any(b.kinds::contains) && Geo.distance(a.lat!!, a.lon!!, b.lat!!, b.lon!!) < SAME_PLACE

    /**
     * The catalogue with what the live services say, which always wins. An emergency room that only
     * they know is added, in place of what the catalogue has in the same spot: the same one, under
     * an older name or from OpenStreetMap. What the service leaves out is kept from that one.
     */
    fun merge(catalogue: List<Facility>, live: Collection<Facility>): List<Facility> {
        if (live.isEmpty()) return catalogue
        val fresh = live.associateBy { it.key }
        val known = catalogue.mapTo(HashSet()) { it.key }
        val added = live.filter { it.key !in known }.map { new ->
            val named = new.copy(name = new.name.ifBlank { new.key.substringAfter(':') }, kinds = new.kinds.ifEmpty { setOf(Kind.GENERAL) })
            val old = catalogue.filter { it.key !in fresh && samePlace(it, named) }
            named.copy(
                address = named.address.ifBlank { old.known { it.address } }, municipality = named.municipality.ifBlank { old.known { it.municipality } },
                province = named.province.ifBlank { old.known { it.province } }, phone = named.phone.ifBlank { old.known { it.phone } },
                website = named.website.ifBlank { old.known { it.website } },
            )
        }
        return catalogue.mapNotNull { f ->
            val now = fresh[f.key]
            when {
                now != null -> f.updated(now)
                added.any { samePlace(it, f) } -> null
                else -> f
            }
        } + added
    }

    private fun List<Facility>.known(field: (Facility) -> String) = map(field).firstOrNull { it.isNotBlank() }.orEmpty()

    private const val SAME_PLACE = 400.0
}
