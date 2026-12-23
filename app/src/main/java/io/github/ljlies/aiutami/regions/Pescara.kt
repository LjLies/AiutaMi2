// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import org.json.JSONObject

/** What the page of Pescara's health service (ASL) gets its figures from. It doesn't answer outside Italy. */
object Pescara : Region {
    override val id = "pescara"
    override val publisher = "ASL Pescara"
    override val website = "https://www.asl.pe.it/"

    private const val DATA = "https://serviziweb.asl.pe.it/ps/situazioneps/"
    private val HOSPITALS = listOf("Pescara", "Popoli", "Penne")
    private val COLOURS = listOf("Rosso", "Arancione", "Azzurro", "Verde", "Bianco")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA))

    fun parse(json: String): List<Live> {
        val r = JSONObject(json)
        val at = Read.time(r.text("Update"), "dd/MM/yyyy HH:mm")
        return HOSPITALS.map { name ->
            val counts = NationalTriage.codes.zip(COLOURS) { code, c -> Count(code, r.int("$name${c}InAttesa"), r.int("$name${c}InCarico")) }
            if (counts.any { it.waiting == null || it.treated == null }) Read.unexpected("figures of $name missing")
            Live(Facility("$id:$name"), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
        }
    }
}
