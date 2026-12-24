// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Request
import org.json.JSONArray
import java.net.URLEncoder

/**
 * Regione Veneto's web page. It shows five emergency rooms at a time, so only the provinces of
 * interest are asked for. No ids: the names have to do. The third triage code is still yellow.
 */
object Veneto : Region {
    override val id = "veneto"
    override val publisher = "Regione del Veneto"
    override val website = "https://salute.regione.veneto.it/servizi/situazione-nei-pronto-soccorso"
    override val aging = 45L

    private const val PER_PAGE = 5
    private const val QUERY = "?p_p_id=PRONTOSOCCORSO_WAR_portalprontosoccorso_INSTANCE_o0QZ&p_p_lifecycle=1&p_p_state=normal&p_p_mode=view&p_p_col_id=column-1&p_p_col_count=1&page="
    private val PROVINCES = setOf("BL", "PD", "RO", "TV", "VE", "VI", "VR")

    private val CODES = listOf("psRosso" to NationalTriage.RED, "psArancione" to NationalTriage.ORANGE, "psGiallo" to NationalTriage.YELLOW,
        "psVerde" to NationalTriage.GREEN, "psBianco" to NationalTriage.WHITE)
    private val CELLS = CODES.associate { (css, code) -> code to Regex("class=\"$css\"[^>]*>\\s*([^<]*)") }
    private val ROW = Regex("<tr class=\"(?:pari|dispari)\">")
    private val FOUND = Regex("(\\d+) element\\w+ trovat")
    private val POSITIONS = Regex("parseJSON\\('(.*?)'\\)", RegexOption.DOT_MATCHES_ALL)
    // Then the municipality, the postcode and the province
    private val STREET = Regex("^(.*?)[ ,]*, ([^,]*), \\d{5}, (\\w\\w)$")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> =
        wanted.map { it.province }.filter { it in PROVINCES }.distinct().ifEmpty { PROVINCES }.flatMap { province ->
            val first = page(province, 1, http)
            val found = FOUND.find(first)?.groupValues?.get(1)?.toInt() ?: Read.unexpected("no total")
            (listOf(first) + (2..(found + PER_PAGE - 1) / PER_PAGE).map { page(province, it, http) }).flatMap(::parse)
        }.distinctBy { it.facility.key }

    private fun page(province: String, page: Int, http: Http) = http.send(Request(
        "$website$QUERY$page", "ulss=&provincia=${URLEncoder.encode(province, "UTF-8")}&nomePs=&cerca=",
        mapOf("Content-Type" to "application/x-www-form-urlencoded"),
    ))

    fun parse(html: String): List<Live> {
        val rows = html.split(ROW).drop(1)
        val positions = POSITIONS.find(html)?.let { JSONArray(it.groupValues[1].replace("\\'", "'")) }
        return rows.mapIndexed { i, row ->
            fun span(css: String) = Read.tidy(Regex("class=\"$css\">([^<]*)").find(row)?.groupValues?.get(1).orEmpty())
            val name = span("psNomePs").ifEmpty { Read.unexpected("no name") }
            val where = STREET.find(span("psIndirizzo"))?.groupValues
            // Positions are in the order of the rows, if they are all there
            val p = positions?.takeIf { it.length() == rows.size }?.getJSONObject(i)
            val counts = CELLS.map { (code, cell) ->
                val (waiting, treated) = cell.findAll(row).map { it.groupValues[1].trim().toIntOrNull() }.toList().let { it.getOrNull(0) to it.getOrNull(1) }
                Count(code, waiting, treated)
            }.filter { it.total != null }
            val kinds = Kind.guess(name)
            Live(
                Facility("$id:$name", name, kinds, p?.optDouble("lat"), p?.optDouble("lng"), where?.get(1).orEmpty(), where?.get(2).orEmpty(), where?.get(3).orEmpty()),
                Reading(Read.time(span("psUltimoAggiornamento"), "yyyy-MM-dd HH:mm:ss"), Estimate.of(counts, kinds), counts),
            )
        }
    }
}
