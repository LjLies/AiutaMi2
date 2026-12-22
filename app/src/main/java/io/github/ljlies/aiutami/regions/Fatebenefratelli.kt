// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Request
import org.json.JSONObject
import java.io.IOException
import kotlin.math.roundToInt

/** The Fatebenefratelli hospitals of Naples and Benevento, which have a page each. */
object Fatebenefratelli : Region {
    override val id = "fatebenefratelli"
    override val publisher = "Fatebenefratelli Napoli e Benevento"
    private const val SERVICE = "https://servizionline.provinciaromanafbf.it/"
    override val website = SERVICE + "napoli/monitorps/portal-view/01/G"

    private val HOSPITALS = listOf("napoli", "benevento")
    private val COLOURS = listOf("Rossi", "Arancioni", "Azzurri", "Verdi", "Bianchi")

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> {
        val answers = HOSPITALS.filter { h -> wanted.any { it.key == "$id:$h" } }
            .map { h -> runCatching { parse(h, http.send(Request("$SERVICE$h/monitorps/ajax/dati-monitor-ps/01/G", ""))) } }
        // One may answer without the other
        return answers.mapNotNull { it.getOrNull() }.ifEmpty { throw answers.firstOrNull()?.exceptionOrNull() ?: IOException("Nothing to ask for") }
    }

    fun parse(hospital: String, json: String): Live {
        val d = JSONObject(json)
        val waiting = d.getJSONObject("pazientiInAttesa")
        val treated = d.getJSONObject("pazientiInTrattamento")
        val counts = NationalTriage.codes.zip(COLOURS) { code, c -> Count(code, waiting.int("totaleCodici$c"), treated.int("totaleCodici$c")) }
        val index = d.optJSONObject("indicatoreSovraffollamento")
        val value = index?.text("valore").orEmpty()
        // Benevento has NEDOCS itself, Naples people over places
        val crowding = if (index?.text("tipo") == "NEDOCS") value.toDoubleOrNull()?.let { Crowding(it.roundToInt(), value) } else Read.occupancy(value)
        // The time they give is only that of the answer, and Benevento's clock is late
        return Live(Facility("$id:$hospital"), Reading(null, crowding, counts))
    }
}
