// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.TriageCode
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.OffsetDateTime

/**
 * prontosoccorsi.it, an independent site that collects what many health services publish and offers it
 * in one format, as a public API (https://prontosoccorsi.it/llms.txt). It samples them every ten minutes.
 *
 * It's for the areas whose own service can't be used directly, and for when one doesn't
 * answer ([Backup]): a service's own answer is fresher and says more. A plugin for one of these areas can replace it here at any
 * time: bookmarks find their emergency room again by its place.
 */
object ProntoSoccorsi {
    const val NAME = "prontosoccorsi.it"

    /** The site calls the third code yellow, also where it's azure */
    internal val YELLOW = listOf(NationalTriage.RED, NationalTriage.ORANGE, NationalTriage.YELLOW, NationalTriage.GREEN, NationalTriage.WHITE)
    private val COLOURS = listOf("rosso", "arancione", "giallo", "verde", "bianco")

    /** One of the site's areas. Names and positions are the catalogue's, as the site often has none. */
    class Area(
        override val id: String,
        private val area: String,
        override val publisher: String,
        override val website: String,
        /** What the specialised ones treat, by the site's id, if their name doesn't say it */
        private val kinds: Map<String, Set<Kind>> = emptyMap(),
    ) : Region {
        override val aging get() = AGING

        override fun fetch(wanted: List<Facility>, http: Http) = parse(ask(area, http))

        fun parse(json: String) = read(json) { room, name -> "$id:$room" to (kinds[room] ?: Kind.guess(name)) }
    }

    val areas = listOf(
        Area("friuli", "friuli-venezia-giulia", "Regione Friuli Venezia Giulia", "https://servizionline.sanita.fvg.it/psonline/", mapOf("114" to setOf(Kind.PEDIATRIC))),
        Area("cosenza", "calabria-cosenza", "ASP di Cosenza", "https://www.aspcs.it/ps/"),
        Area("caserta", "campania-caserta", "Ospedale di Caserta", "http://www.ospedalecaserta.it:8833/ps/triage.html"),
        // The ASL's own service has a record for each patient, more than the app should fetch: here they are only numbers
        Area("vercelli", "piemonte-vercelli", "ASL di Vercelli", "https://psmonitor-verc.hitech-sanita.it/#/ps-stats/home"),
    )

    const val AGING = 45L

    fun ask(area: String, http: Http) = http.get("https://prontosoccorsi.it/api/v1/regioni/$area/presidi")

    /**
     * [identify] gives the key and the kinds of an emergency room from its id and name there, or null
     * to leave it out; [codes] are the triage codes of the area, from the most urgent.
     */
    fun read(json: String, codes: List<TriageCode> = YELLOW, identify: (String, String) -> Pair<String, Set<Kind>>?): List<Live> {
        val rows = JSONObject(json).getJSONArray("presidi")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { r ->
            val (key, kinds) = identify(r.getString("id"), r.text("nome")) ?: return@mapNotNull null
            // What it calls stale hasn't changed for over an hour, which its time shows as well
            if (!r.optBoolean("ha_dati", true)) return@mapNotNull null
            val waiting = r.optJSONObject("attesa")
            val treated = r.optJSONObject("in_visita")
            val counts = codes.zip(COLOURS) { code, name -> Count(code, waiting?.int(name), treated?.int(name)) }.filter { it.total != null }
            Live(Facility(key), Reading(
                time(r.text("aggiornato_fonte")) ?: time(r.text("rilevato_il")), Estimate.of(counts, kinds), counts,
                usual = r.int("tipico_ora_tutti"), via = NAME,
            ))
        }.ifEmpty { Read.unexpected("no emergency rooms") }
    }

    private fun time(text: String): Instant? = try {
        OffsetDateTime.parse(text).toInstant()
    } catch (e: DateTimeException) {
        null
    }
}
