// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading

/** The hospital of Caserta says how many people are in care, by code, and not who's waiting. It doesn't answer outside Italy. */
object Caserta : Region {
    override val id = "caserta"
    override val publisher = "Ospedale di Caserta"
    override val website = "http://www.ospedalecaserta.it:8833/ps/triage.html"

    private const val DATA = "https://servizi.ospedale.caserta.it:9843/ps/Codici"
    private val LINE = Regex("(\\d+) (\\p{L}+) (\\d{4}) - alle ore: (\\d\\d:\\d\\d):\\d\\d,(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA))

    fun parse(text: String): List<Live> {
        val m = LINE.find(text)?.groupValues ?: Read.unexpected("not the usual line")
        val counts = NationalTriage.codes.mapIndexed { i, code -> Count(code, treated = m[5 + i].toInt()) }
        val at = Read.time("${m[1]} ${Read.month(m[2])} ${m[3]} ${m[4]}", "d M yyyy HH:mm")
        return listOf(Live(Facility("$id:ospedale"), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts)))
    }
}
