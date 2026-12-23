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
import org.json.JSONObject
import java.io.IOException

/**
 * The screens in the waiting rooms of Molise's hospitals, which the health service (ASReM) also has on its
 * site: a request for each hospital, and no time. They don't answer outside Italy. The same system
 * has a list of the patients, which isn't for an app to ask for.
 */
object Molise : Region {
    override val id = "molise"
    override val publisher = "ASReM Molise"
    override val website = "https://www.asrem.molise.it/servizi-per-il-cittadino/i-video-soccorso/"

    /** Its server leaves a certificate out: res/xml/network_security.xml has it */
    private const val DATA = "https://caio.asrem.molise.it/AppPsMonitor/api/psmonitorgenerale?codiceStruttura="
    /** What the page itself sends, for everyone */
    private val HEADERS = mapOf("Authorization" to "Sisto")
    private val COLOURS = listOf("Rossi", "Arancioni", "Azzurri", "Verdi", "Bianchi")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> {
        val answers = wanted.map { f -> runCatching { parse(http.send(Request(DATA + f.key.substringAfter(':'), headers = HEADERS))) } }
        // One may answer without the others
        return answers.mapNotNull { it.getOrNull() }.ifEmpty { throw answers.firstOrNull()?.exceptionOrNull() ?: IOException("Nothing to ask for") }
    }

    fun parse(json: String): Live {
        val r = JSONObject(json)
        fun number(name: String) = r.int(name) ?: Read.unexpected("no $name")
        // The three states are waiting, being seen, and waiting for the results of tests
        val counts = NationalTriage.codes.zip(COLOURS) { code, c -> Count(code, number("statoUno$c"), number("statoDue$c"), number("statoTre$c")) }
        return Live(Facility("$id:" + r.getString("codiceStruttura")), Reading(null, Estimate.of(counts, setOf(Kind.GENERAL)), counts))
    }
}
