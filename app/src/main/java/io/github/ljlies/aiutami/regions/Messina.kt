// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * What the page of Messina's health service (ASP) gets its figures from. The ASP runs the hospitals of
 * the province but none of the city's. It doesn't answer outside Italy.
 */
object Messina : Region {
    override val id = "messina"
    override val publisher = "ASP Messina"
    override val website = "https://www.asp.messina.it/accessi-pronto-soccorso"

    private const val DATA = "https://www.asp.messina.it/api/pronto-soccorso"

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA))

    fun parse(json: String): List<Live> {
        val data = JSONObject(json).getJSONObject("data")
        val at = Instant.parse(data.getString("rilevato"))
        val rows = data.getJSONArray("ospedali")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { r ->
            // Nulls when a hospital doesn't send its own
            val waiting = r.optJSONArray("attesa")?.numbers() ?: return@mapNotNull null
            val treated = r.optJSONArray("cura")?.numbers() ?: return@mapNotNull null
            val counts = NationalTriage.codes.mapIndexed { i, code -> Count(code, waiting[i], treated[i]) }
            Live(Facility("$id:" + r.getString("codice")), Reading(at, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
        }.ifEmpty { Read.unexpected("no hospitals") }
    }

    private fun JSONArray.numbers(): List<Int> {
        if (length() != NationalTriage.codes.size) Read.unexpected("${length()} codes")
        return (0 until length()).map { getInt(it) }
    }
}
