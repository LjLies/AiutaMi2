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
 * The web page of the health service of Florence, Empoli, Prato and Pistoia. The university
 * hospitals of Florence (Careggi, Meyer) aren't its own, nor on the page.
 */
object ToscanaCentro : Region {
    override val id = "toscanacentro"
    override val publisher = "Azienda USL Toscana centro"
    override val website = "https://www.uslcentro.toscana.it/psstat/pronto-soccorso.php"

    private val HOSPITAL = Regex("<h3[^>]*>\\s*Utenti Presenti\\s*([^<]*)</h3>")
    private val PROVINCE = Regex("\\s*\\([A-Z]{2}\\)$")
    private val TIME = Regex("aggiornato il\\s*([\\d/]+ [\\d:]+)")
    private val CELL = Regex("<td>\\s*(\\d+)\\s*</td>")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website))

    fun parse(html: String): List<Live> {
        val heads = HOSPITAL.findAll(html).toList().ifEmpty { Read.unexpected("no hospitals") }
        return heads.mapIndexed { i, m ->
            val block = html.substring(m.range.last, heads.getOrNull(i + 1)?.range?.first ?: html.length)
            fun row(title: String): List<Int> {
                val from = block.indexOf("<th scope=\"row\">$title</th>").takeIf { it >= 0 } ?: Read.unexpected("no $title")
                return CELL.findAll(block.substring(from, block.indexOf("</tr>", from))).map { it.groupValues[1].toInt() }.toList()
                    .also { if (it.size != NationalTriage.codes.size) Read.unexpected("$title with ${it.size} numbers") }
            }
            val waiting = row("In attesa")
            val visited = row("In visita")
            // Sent straight to a specialist
            val specialist = row("In percorsi spec")
            val observed = row("In osservazione")
            val counts = NationalTriage.codes.mapIndexed { c, code -> Count(code, waiting[c], visited[c] + specialist[c], observed[c]) }
            Live(
                Facility("$id:" + Read.tidy(m.groupValues[1]).replace(PROVINCE, "")),
                Reading(Read.time(TIME.find(block)?.groupValues?.get(1), "dd/MM/yyyy HH:mm:ss"), Estimate.of(counts, setOf(Kind.GENERAL)), counts),
            )
        }
    }
}
