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

/** The web site of Romagna's health service: how many people are there, and how many of them wait to be seen. */
object Romagna : Region {
    override val id = "romagna"
    override val publisher = "AUSL della Romagna"
    override val website = "https://www.auslromagna.it/luoghi/pronto-soccorso/tempi-di-attesa"

    private val HOSPITALS = listOf("114-RA", "114-FA", "114-LU", "114-FO", "114-CE", "114-RN", "114-RC")
    private val CODES = mapOf(
        "R" to NationalTriage.RED, "A" to NationalTriage.ORANGE, "Z" to NationalTriage.AZURE, "V" to NationalTriage.GREEN, "B" to NationalTriage.WHITE,
        "0" to NationalTriage.UNASSIGNED,
    )

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.send(Request(
        "https://www.auslromagna.it/++api++/@get-triage-data", JSONObject(mapOf("ps_id_list" to JSONArray(HOSPITALS))).toString(),
        mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
    )))

    fun parse(json: String): List<Live> {
        val all = JSONArray(json)
        if (all.length() == 0) Read.unexpected("no hospitals")
        return (0 until all.length()).map { i ->
            val h = all.getJSONObject(i)
            val status = h.getJSONObject("encountersStatus")
            // Only the codes that someone has are mentioned
            fun people(name: String) = status.getJSONArray(name).let { a -> (0 until a.length()).map(a::getJSONObject) }.associate { it.text("code") to (it.int("count") ?: 0) }
            val present = people("opening")
            val waiting = people("openingWait")
            val counts = CODES.filter { (key, code) -> code != NationalTriage.UNASSIGNED || key in present }.map { (key, code) ->
                val w = waiting[key] ?: 0
                Count(code, w, ((present[key] ?: 0) - w).coerceAtLeast(0))
            }
            Live(Facility("$id:" + h.text("id")), Reading(null, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
        }
    }
}
