// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading

/** The home page of Aosta Valley's health service, for the only emergency room of the region. */
object ValleDAosta : Region {
    override val id = "valledaosta"
    override val publisher = "Azienda USL Valle d'Aosta"
    override val website = "https://www.ausl.vda.it/"

    private val COLOURS = listOf("Rosso", "Arancione", "Azzurro", "Verde", "Bianco")
    private val UNASSIGNED = Regex("Senza colore:\\s*(\\d+)")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website))

    fun parse(html: String): List<Live> {
        val counts = NationalTriage.codes.zip(COLOURS) { code, colour ->
            val m = Regex("<td>\\s*$colour\\s*</td>\\s*<td>\\s*(\\d+)\\s*</td>\\s*<td>\\s*(\\d+)\\s*</td>").find(html) ?: Read.unexpected("no $colour")
            Count(code, m.groupValues[1].toInt(), m.groupValues[2].toInt())
        } + listOfNotNull(UNASSIGNED.find(html)?.groupValues?.get(1)?.toInt()?.takeIf { it > 0 }?.let { Count(NationalTriage.UNASSIGNED, it) })
        return listOf(Live(Facility("$id:parini"), Reading(null, Estimate.of(counts, setOf(Kind.GENERAL)), counts)))
    }
}
