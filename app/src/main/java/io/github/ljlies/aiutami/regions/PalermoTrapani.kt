// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Reading
import org.json.JSONObject

/** The emergency rooms of the provinces of Palermo and Trapani, as gathered by their 118 operations centre. */
object PalermoTrapani : Region {
    override val id = "palermotrapani"
    override val publisher = "Centrale operativa 118 Palermo-Trapani"
    override val website = "https://www.centrale118patp.it/prontosoccorso"

    private val COLOURS = listOf("rosso", "arancione", "azzurro", "verde", "bianco")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get("https://www.centrale118patp.it/api/ps"))

    fun parse(json: String): List<Live> {
        val all = JSONObject(json).getJSONArray("dettaglio")
        if (all.length() == 0) Read.unexpected("no hospitals")
        return (0 until all.length()).map { i ->
            val h = all.getJSONObject(i)
            val (waiting, treated, observed) = listOf("attesa", "trattamento", "osservazione").map { h.optJSONObject(it) }
            val counts = NationalTriage.codes.zip(COLOURS) { code, c -> Count(code, waiting?.int(c), treated?.int(c), observed?.int(c)) }
            Live(
                // The catalogue has better names than these
                Facility("$id:" + h.text("id")),
                Reading(Read.time(h.text("last_update"), "dd/MM/yyyy HH:mm:ss"), Read.occupancy(h.text("indice")), counts),
            )
        }
    }
}
