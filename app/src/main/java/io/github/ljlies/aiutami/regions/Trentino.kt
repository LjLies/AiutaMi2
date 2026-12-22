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
import org.json.JSONException

/** The open data of Trentino's health service. It has no positions: the catalogue has them. */
object Trentino : Region {
    override val id = "trentino"
    override val publisher = "Azienda sanitaria universitaria integrata del Trentino"
    override val website = "https://www.asuit.tn.it/"

    private const val DATA = "https://servizi.apss.tn.it/opendata/STATOPS001.json"
    private val CODES = mapOf("rosso" to NationalTriage.RED, "arancio" to NationalTriage.ORANGE, "azzurro" to NationalTriage.AZURE,
        "verde" to NationalTriage.GREEN, "bianco" to NationalTriage.WHITE)

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA))

    fun parse(json: String): List<Live> {
        val rows = try { JSONArray(json) } catch (e: JSONException) { Read.unexpected("not a list") }
        return (0 until rows.length()).mapNotNull { rows.getJSONObject(it).optJSONObject("risposta") }.mapNotNull { r ->
            val d = r.optJSONObject("pronto_soccorso")?.optJSONObject("reparto") ?: return@mapNotNull null
            val name = Read.tidy(d.text("ospedale")).replace("soccorso", "Soccorso").replace("generale", "Generale")
            val counts = CODES.map { (colour, code) ->
                Count(code, d.optJSONObject("attesa")?.int(colour), d.optJSONObject("ambulatorio")?.int(colour), d.optJSONObject("osservazione")?.int(colour))
            }.filter { it.total != null }
            val kinds = Kind.guess(name)
            Live(
                Facility("$id:" + d.text("codice"), name, kinds),
                Reading(
                    Read.time(r.text("timestamp"), "yyyyMMdd HHmmss"), Estimate.of(counts, kinds), counts,
                    notices = listOf(Read.tidy(d.text("messaggio"))).filter { it.isNotEmpty() },
                ),
            )
        }
    }
}
