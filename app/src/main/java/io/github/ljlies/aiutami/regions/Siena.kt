// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading

/**
 * The page of Siena's university hospital, which isn't among those of [ToscanaSudEst]. It doesn't
 * answer outside Italy.
 */
object Siena : Region {
    override val id = "siena"
    override val publisher = "Azienda ospedaliero-universitaria Senese"
    override val website = "https://www.ao-siena.toscana.it/pronto-soccorso/"

    private val CELL = Regex("<td>\\s*(\\d+)\\s*</td>")
    private val TIME = Regex("aggiornato alle\\s+(\\d\\d:\\d\\d)\\s+del\\s+(\\d\\d/\\d\\d/\\d{4})")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website))

    fun parse(html: String): List<Live> {
        fun row(title: String): List<Int> {
            val from = html.indexOf("<th scope=\"row\">$title</th>").takeIf { it >= 0 } ?: Read.unexpected("no $title")
            return CELL.findAll(html.substring(from).substringBefore("</tr>")).map { it.groupValues[1].toInt() }.toList()
                .also { if (it.size != NationalTriage.codes.size) Read.unexpected("$title with ${it.size} numbers") }
        }
        val waiting = row("In attesa")
        val treated = row("In visita")
        val counts = NationalTriage.codes.mapIndexed { i, code -> Count(code, waiting[i], treated[i]) }
        val at = TIME.find(html)?.let { Read.time(it.groupValues[2] + " " + it.groupValues[1], "dd/MM/yyyy HH:mm") }
        return listOf(Live(Facility("$id:scotte"), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts)))
    }
}
