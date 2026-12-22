// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.TriageCode
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import kotlin.math.roundToInt

/**
 * InfoPS, for the emergency rooms of Bologna and its province. Only the Sant'Orsola hospital sends
 * a crowding index, and not always a recent one.
 */
object Bologna : Region {
    override val id = "bologna"
    override val publisher = "InfoPS Bologna"
    override val website = "https://infops.aosp.bo.it/"

    private val CODES: Map<String, TriageCode> = mapOf(
        "RED" to NationalTriage.RED, "ORANGE" to NationalTriage.ORANGE, "AZURE" to NationalTriage.AZURE,
        "GREEN" to NationalTriage.GREEN, "WHITE" to NationalTriage.WHITE,
    )

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(website + "er/v1/stats"))

    fun parse(json: String): List<Live> {
        val results = JSONObject(json).getJSONArray("results")
        return (0 until results.length()).map { i ->
            val r = results.getJSONObject(i)
            val name = r.text("name")
            val kinds = Kind.guess(name)
            val totals = r.getJSONArray("totals").let { a -> (0 until a.length()).map(a::getJSONObject) }.associate { it.text("type") to it.getJSONObject("codes") }
            if ("ACCEPTED" !in totals) Read.unexpected("no one accepted")
            val counts = CODES.map { (key, code) -> Count(code, totals["ACCEPTED"]?.int(key), totals["VISITING"]?.int(key), totals["ISTO"]?.int(key)) }
            val at = instant(r.text("modifiedOn"))
            val index = r.text("crowdingDegree").toDoubleOrNull()?.takeIf {
                val measured = instant(r.text("crowdingDegreeTimestamp"))
                at != null && measured != null && Duration.between(measured, at) < Duration.ofHours(3)
            }
            Live(
                // The catalogue has better names than these
                Facility("$id:" + r.text("id"), kinds = kinds),
                Reading(at, index?.let { Crowding(it.roundToInt(), it.roundToInt().toString()) } ?: Estimate.of(counts, kinds), counts),
            )
        }
    }

    private fun instant(text: String): Instant? = runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
}
