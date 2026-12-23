// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Label
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.TriageCode
import org.json.JSONArray
import org.json.JSONException

/**
 * The open data of South Tyrol's health service. One number per code, without saying whether those
 * people are waiting or being treated, and no positions. The colours are its own: the third is
 * yellow and the last, least urgent, is blue.
 */
object AltoAdige : Region {
    override val id = "altoadige"
    override val publisher = "Azienda sanitaria dell'Alto Adige"
    override val website = "https://www.asdaa.it/it"

    private const val DATA = "https://dati.retecivica.bz.it/services/PS_Queue/json"
    private val BLUE = TriageCode("blue", 0xFF1E63C4, Label.NOT_URGENT)
    internal val CODES = listOf(NationalTriage.RED, NationalTriage.ORANGE, NationalTriage.YELLOW, NationalTriage.GREEN, BLUE)

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA))

    fun parse(json: String): List<Live> {
        val rows = try { JSONArray(json) } catch (e: JSONException) { Read.unexpected("not a list") }
        val kinds = setOf(Kind.GENERAL)
        return (0 until rows.length()).map { rows.getJSONObject(it) }.groupBy { it.text("HOSPITAL_CODE") }.map { (hospital, r) ->
            val counts = r.mapNotNull { row ->
                CODES.getOrNull((row.int("TRIAGE_CODE") ?: 0) - 1)?.let { Count(it, present = row.int("QUEUE_LENGTH")) }
            }.filter { it.total != null }.sortedBy { CODES.indexOf(it.code) }
            Live(
                Facility("$id:$hospital"),
                Reading(Read.time(r.maxOf { it.text("LAST_UPDATE_TIME") }.take(19), "yyyy-MM-dd'T'HH:mm:ss"), Estimate.of(counts, kinds), counts),
            )
        }
    }
}
