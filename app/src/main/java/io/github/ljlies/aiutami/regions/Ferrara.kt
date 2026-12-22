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
import org.json.JSONObject

/** The web site of Ferrara's health service, for the four emergency rooms of the province. */
object Ferrara : Region {
    override val id = "ferrara"
    override val publisher = "AUSL Ferrara"
    override val website = "https://www.ausl.fe.it/servizi-e-prestazioni/pronto-soccorso/triage"

    private val HOSPITALS = listOf("cona", "argenta", "delta", "cento")
    private val CODES = mapOf(
        "R" to NationalTriage.RED, "A" to NationalTriage.ORANGE, "Z" to NationalTriage.AZURE, "V" to NationalTriage.GREEN, "B" to NationalTriage.WHITE,
    )

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.send(Request(
        "https://www.ausl.fe.it/++api++/@ps-triage", JSONObject(mapOf("ps_id_list" to JSONArray(HOSPITALS))).toString(),
        mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
    )))

    fun parse(json: String): List<Live> {
        val all = JSONArray(json)
        if (all.length() == 0) Read.unexpected("no hospitals")
        return (0 until all.length()).map { i ->
            val h = all.getJSONObject(i)
            fun people(name: String) = h.getJSONObject(name).getJSONArray("priorities").let { a -> (0 until a.length()).map(a::getJSONObject) }.associate { it.text("code") to it.int("count") }
            val waiting = people("attesa")
            val treated = people("visita")
            val counts = CODES.map { (key, code) -> Count(code, waiting[key], treated[key]) }
            Live(
                Facility("$id:" + h.text("id")),
                Reading(Read.time(h.text("lastUpdate"), "dd/MM/yyyy HH:mm:ss"), Estimate.of(counts, setOf(Kind.GENERAL)), counts),
            )
        }
    }
}
