// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Reading
import kotlin.math.roundToInt

/**
 * The web page of Palermo's provincial health service (ASP), which runs five of the emergency rooms
 * there; the city's large hospitals aren't among them. Its overcrowding index is simply people
 * over treatment places, in percent.
 */
object Palermo : Region {
    override val id = "palermo"
    override val publisher = "ASP Palermo"
    override val website = "https://www.asppalermo.org/attese_ps/"

    private val HEAD = Regex("PRONTO SOCCORSO - [^<]*</h5>")
    private val TIME = Regex("Aggiornato al:\\s*<span[^>]*>\\s*([^<]*)<")
    private val INDEX = Regex("Indice di Sovraffollamento:\\s*<span[^>]*>\\s*([\\d.,]+)\\s*%")
    private val NAME = Regex("<th scope=\"col\"[^>]*>\\s*([^<]*)<")
    private val CELL = Regex("<td[^>]*>\\s*(\\d+)\\s*<")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website))

    fun parse(html: String): List<Live> {
        val heads = HEAD.findAll(html).toList().ifEmpty { Read.unexpected("no hospitals") }
        return heads.mapIndexed { i, m ->
            val block = html.substring(m.range.last, heads.getOrNull(i + 1)?.range?.first ?: html.length)
            fun row(title: String): List<Int> {
                val from = block.indexOf(title).takeIf { it >= 0 } ?: Read.unexpected("no $title")
                return CELL.findAll(block.substring(from, block.indexOf("</tr>", from))).map { it.groupValues[1].toInt() }.toList()
            }
            val waiting = row("Attesa</th>")
            val treated = row("Trattam.</th>")
            val observed = row("Osservaz.</th>")
            val counts = NationalTriage.codes.mapIndexed { c, code -> Count(code, waiting.getOrNull(c), treated.getOrNull(c), observed.getOrNull(c)) }
            val index = INDEX.find(block)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
            Live(
                Facility("$id:" + Read.tidy(NAME.find(block)?.groupValues?.get(1) ?: Read.unexpected("no name"))),
                Reading(
                    Read.time(TIME.find(block)?.groupValues?.get(1), "dd/MM/yy - HH:mm:ss"),
                    // Full at 100%, very crowded at twice that
                    index?.let { Crowding((it * 0.65).roundToInt(), "${it.roundToInt()}%") }, counts,
                ),
            )
        }
    }
}
