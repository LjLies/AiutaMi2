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
import org.json.JSONArray
import org.json.JSONException
import kotlin.math.roundToInt

/**
 * Regione Liguria's "PS live" site. It has a crowding index of its own: normal up to 60, slightly
 * crowded up to 90, crowded up to 150, overcrowded above.
 */
object Liguria : Region {
    override val id = "liguria"
    override val publisher = "Regione Liguria"
    override val website = "https://pslive.regione.liguria.it/"
    override val aging = 45L

    private val CODES = mapOf("Ros" to NationalTriage.RED, "Ara" to NationalTriage.ORANGE, "Azz" to NationalTriage.AZURE,
        "Ver" to NationalTriage.GREEN, "Bia" to NationalTriage.WHITE)

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get("${website}api/prontosoccorso/all"))

    fun parse(json: String): List<Live> {
        val rows = try { JSONArray(json) } catch (e: JSONException) { Read.unexpected("not a list") }
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map { r ->
            val full = Read.tidy(r.text("descOsp"))
            val name = if (full.startsWith("Ospedale")) full else "Ospedale " + Read.tidy(r.text("breveOsp"))
            val now = r.optJSONObject("prontoSoccorsoAffollamento")
            val counts = if (now == null) emptyList() else CODES.map { (suffix, code) ->
                Count(code, now.int("numAtt$suffix"), now.int("numTra$suffix"))
            }.filter { it.total != null }
            val index = now?.text("indGda")?.toDoubleOrNull()
            Live(
                Facility(
                    "$id:" + r.text("codOsp"), name, Kind.guess(name + " " + r.text("classificazione")),
                    r.optDouble("latitudine").takeIf { !it.isNaN() }, r.optDouble("longitudine").takeIf { !it.isNaN() },
                    Read.tidy(r.text("indirizzo") + " " + r.text("civico")), Read.tidy(r.text("comune")), r.text("provincia"),
                ),
                Reading(
                    Read.time(now?.text("dataRil")?.take(19), "yyyy-MM-dd'T'HH:mm:ss"),
                    index?.let { Crowding(Estimate.scaled(it, 0 to 0, 60 to 50, 150 to 140, 300 to 300), it.roundToInt().toString()) },
                    counts, !r.optBoolean("nowClosed"), listOf(Read.tidy(r.text("note"))).filter { it.isNotEmpty() },
                ),
            )
        }
    }
}
