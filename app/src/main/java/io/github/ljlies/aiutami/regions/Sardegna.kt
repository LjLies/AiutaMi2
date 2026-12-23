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
 * The page of Sardinia's monitor that compares all the emergency rooms. It has no positions: the
 * catalogue has them. It doesn't answer outside Italy.
 */
object Sardegna : Region {
    override val id = "sardegna"
    override val publisher = "Regione Sardegna"
    override val website = "https://monitorps.sardegnasalute.it/monitorps/MonitorServlet?page=carLavoroMain"

    private const val ALL = "https://monitorps.sardegnasalute.it/monitorps/MonitorServlet?page=carLavoroPresidi&user_id=public&tipoProntoSoccorso=TUTTI&vicini=false"

    private val ID = Regex("data-ps-details=\"(\\d+)\"")
    private val NOTE = Regex("<p class=\"ps-card-note\">([^<]*)</p>")
    private val NUMBER = Regex("<td data-triage-level=\"(\\d)\"[^>]*>\\s*(\\d+)\\s*</td>")
    private val TIME = Regex("Aggiornato alle ore (\\d\\d:\\d\\d:\\d\\d) del (\\d\\d/\\d\\d/\\d{4})")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(ALL))

    fun parse(html: String): List<Live> {
        val at = TIME.find(html)?.let { Read.time(it.groupValues[2] + " " + it.groupValues[1], "dd/MM/yyyy HH:mm:ss") }
        return html.split("<article").drop(1).map { card ->
            val room = ID.find(card)?.groupValues?.get(1) ?: Read.unexpected("no id")
            fun row(title: String): List<Int> {
                val found = NUMBER.findAll(card.substringAfter("<th scope=\"row\">$title</th>", "").substringBefore("</tr>")).toList()
                if (found.map { it.groupValues[1] } != listOf("1", "2", "3", "4", "5")) Read.unexpected("$room without $title")
                return found.map { it.groupValues[2].toInt() }
            }
            val waiting = row("In attesa di visita")
            val treated = row("In visita")
            val counts = NationalTriage.codes.mapIndexed { i, code -> Count(code, waiting[i], treated[i]) }
            val kinds = Kind.guess(NOTE.find(card)?.groupValues?.get(1).orEmpty())
            Live(Facility("$id:$room", kinds = kinds), Reading(at, Estimate.of(counts, kinds), counts))
        }.ifEmpty { Read.unexpected("no hospitals") }
    }
}
