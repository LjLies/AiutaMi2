// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

/** What the region's page and app get their figures from. It doesn't answer outside Italy. */
object Friuli : Region {
    override val id = "friuli"
    override val publisher = "Regione Friuli Venezia Giulia"
    override val website = "https://servizionline.sanita.fvg.it/psonline/"

    private const val DATA = "https://servizionline.sanita.fvg.it/tempiAttesaService/tempiAttesaPs"
    private val COLOURS = mapOf("Rosso" to NationalTriage.RED, "Arancione" to NationalTriage.ORANGE, "Azzurro" to NationalTriage.AZURE,
        "Verde" to NationalTriage.GREEN, "Bianco" to NationalTriage.WHITE)

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.get(DATA + "?datetime=" + System.currentTimeMillis()))

    fun parse(json: String): List<Live> {
        val all = JSONObject(json)
        val at = all.optLong("dataAggiornamento").takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        return all.getJSONArray("aziende").objects().flatMap { it.getJSONArray("prontoSoccorsi").objects() }.flatMap { unit ->
            unit.getJSONArray("dipartimenti").objects().map { room ->
                val counts = room.getJSONArray("codiciColore").objects().map { c ->
                    val code = COLOURS[c.text("descrizione")] ?: Read.unexpected("code " + c.text("descrizione"))
                    val people = c.getJSONObject("situazionePazienti")
                    Count(code, people.int("numeroPazientiInAttesa"), people.int("numeroPazientiInVisita"))
                }
                val kinds = Kind.guess(room.text("descrizione") + " " + unit.text("descrizione"))
                Live(
                    Facility("$id:" + room.getInt("id"), kinds = kinds),
                    // Opening hours, or that it's only open in summer
                    Reading(at, Estimate.of(counts, kinds), counts, notices = listOf(Read.tidy(room.text("info"))).filter { it.isNotEmpty() }),
                )
            }
        }.ifEmpty { Read.unexpected("no emergency rooms") }
    }

    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
}
