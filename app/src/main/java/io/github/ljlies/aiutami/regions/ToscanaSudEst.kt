// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import java.time.Duration
import java.time.Instant

/**
 * The web page of the health service of Arezzo, Grosseto and Siena (Azienda USL Toscana sud est):
 * how many people are there, by code. No ids nor positions: the catalogue goes by the names.
 */
object ToscanaSudEst : Region {
    override val id = "toscanasudest"
    override val publisher = "Azienda USL Toscana sud est"
    override val website = "https://indicatori.uslsudest.toscana.it/presenze-pronto-soccorso/"

    private val HOSPITAL = Regex("class=\"hospital-name\"><strong>([^<]*)</strong>")
    private val NUMBER = Regex("class=\"patient-number[^>]*>\\s*(\\d+)\\s*<")
    private val AGO = Regex("Ultimo aggiornamento:\\s*</span>\\s*<b>\\s*(\\d+|un|una|pochi) (second|minut|or)")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website))

    fun parse(html: String, now: Instant = Instant.now()): List<Live> {
        val at = AGO.find(html)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: 1
            now - when (m.groupValues[2]) { "or" -> Duration.ofHours(n); "minut" -> Duration.ofMinutes(n); else -> Duration.ZERO }
        }
        val names = HOSPITAL.findAll(html).toList().ifEmpty { Read.unexpected("no hospitals") }
        return names.mapIndexed { i, m ->
            val row = html.substring(m.range.last, names.getOrNull(i + 1)?.range?.first ?: html.length)
            val numbers = NUMBER.findAll(row).map { it.groupValues[1].toInt() }.toList()
            if (numbers.size < NationalTriage.codes.size) Read.unexpected("a row without numbers")
            val counts = NationalTriage.codes.zip(numbers) { code, n -> Count(code, present = n) }
            Live(Facility("$id:" + Read.tidy(m.groupValues[1])), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
        }
    }
}
