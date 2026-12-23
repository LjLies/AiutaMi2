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
 * Puglia's health portal: a page of cards, ten at a time unless asked for more. No ids, positions nor
 * time: the catalogue goes by the names. It doesn't answer outside Italy.
 */
object Puglia : Region {
    override val id = "puglia"
    override val publisher = "Regione Puglia"
    override val website = "https://www.sanita.puglia.it/web/guest/pronto-soccorso-e-tempi-di-attesa"

    private const val PORTLET = "it_linksmt_pugliasalute_tempiattesa_prontosoccorso_TempiattesaProntosoccorsoPortlet_INSTANCE_CSoLzmrZInpV"
    /** Those of the whole region in one page: they are 31 */
    private const val EVERYTHING = "?p_p_id=$PORTLET&p_p_lifecycle=0&p_p_state=normal&p_p_mode=view&_${PORTLET}_provincia=&_${PORTLET}_delta=100&_${PORTLET}_cur=1"

    private val NAME = Regex("<h2 class=\"h4 text-secondary\">([^<]*)</h2>")
    private val COLOURS = listOf("danger", "warning", "info", "success", "secondary")
    private val NUMBER = Regex("chip-(${COLOURS.joinToString("|")}) chip-size\">\\s*(\\d+)\\s*<")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website + EVERYTHING))

    fun parse(html: String): List<Live> {
        val names = NAME.findAll(html).toList().ifEmpty { Read.unexpected("no hospitals") }
        return names.mapIndexed { i, m ->
            val name = Read.tidy(m.groupValues[1])
            val card = html.substring(m.range.last, names.getOrNull(i + 1)?.range?.first ?: html.length)
            fun row(title: String): List<Int> {
                val found = NUMBER.findAll(card.substringAfter("<strong>$title</strong>", "").substringBefore("<strong>")).toList()
                if (found.map { it.groupValues[1] } != COLOURS) Read.unexpected("$name without $title")
                return found.map { it.groupValues[2].toInt() }
            }
            val waiting = row("N. Pazienti in attesa")
            val treated = row("N. Pazienti in visita")
            val counts = NationalTriage.codes.mapIndexed { c, code -> Count(code, waiting[c], treated[c]) }
            val kinds = Kind.guess(name)
            Live(Facility("$id:$name", kinds = kinds), Reading(null, Estimate.of(counts, kinds), counts))
        }
    }
}
