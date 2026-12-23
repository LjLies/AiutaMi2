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
 * The page with the four hospitals of the health service of Teramo (ASL Teramo): two tables, then the
 * same again for small screens. Only the second has a title, "in Visita". The first can only be who is
 * waiting: its numbers are too small to be everyone. It doesn't answer outside Italy.
 */
object Teramo : Region {
    override val id = "teramo"
    override val publisher = "ASL Teramo"
    override val website = "https://pss.aslteramo.it/pss/#/portaleasl/prontosoccorsoext"

    private const val PAGE = "https://pss.aslteramo.it/wtfa"
    private const val TREATED = "Situazione Pazienti in Visita"
    private val HOSPITAL = Regex("<th scope=\"row\"[^>]*>([^<]*)</th>")
    private val CELL = Regex("<td[^>]*>\\s*(\\d+)\\s*</td>")
    private val TIME = Regex("\\d\\d/\\d\\d/\\d{4} \\d\\d:\\d\\d:\\d\\d")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(PAGE))

    fun parse(html: String): List<Live> {
        val parts = html.split(TREATED)
        if (parts.size < 2) Read.unexpected("no title")
        val waiting = rows(parts[0])
        val treated = rows(parts[1].substringBefore("</tbody>"))
        if (waiting.isEmpty() || waiting.keys != treated.keys) Read.unexpected("not two tables of the same hospitals")
        val at = Read.time(TIME.find(html)?.value, "dd/MM/yyyy HH:mm:ss")
        return waiting.map { (name, numbers) ->
            val counts = NationalTriage.codes.mapIndexed { i, code -> Count(code, numbers[i], treated.getValue(name)[i]) }
            Live(Facility("$id:$name"), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
        }
    }

    private fun rows(table: String): Map<String, List<Int>> = table.split("</tr>").mapNotNull { row ->
        val name = HOSPITAL.find(row)?.groupValues?.get(1)?.let(Read::tidy) ?: return@mapNotNull null
        val numbers = CELL.findAll(row).map { it.groupValues[1].toInt() }.toList()
        if (numbers.size != NationalTriage.codes.size) Read.unexpected("$name with ${numbers.size} numbers")
        name to numbers
    }.toMap()
}
