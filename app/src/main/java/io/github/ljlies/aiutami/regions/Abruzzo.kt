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

/**
 * The portals of two of Abruzzo's health services (ASL), made with the same program. They have who's
 * waiting by code, but only the number of those in care, and no time. They don't answer outside
 * Italy. ([Pescara] and [Teramo] have services of their own.)
 */
class Abruzzo private constructor(override val id: String, override val publisher: String, override val website: String, private val data: String) : Region {
    override fun fetch(wanted: List<Facility>, http: Http): List<Live> = parse(http.send(Request(data, FORM, mapOf("Content-Type" to "multipart/form-data; boundary=$BOUNDARY"))))

    fun parse(json: String): List<Live> {
        val rows = JSONObject(json).getJSONArray("dataResult")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map { r ->
            val name = r.text("descrizionePS")
            val code = r.text("codicePS")
            val total = r.int("inAttesaTotale") ?: Read.unexpected("nobody counted at $name")
            val waiting = COLOURS.map { r.int("inAttesa$it") ?: Read.unexpected("$name without $it") }
            val counts = NationalTriage.codes.zip(waiting) { c, n -> Count(c, n) } + listOfNotNull(
                // Now and then the total is more than the codes
                (total - waiting.sum()).takeIf { it > 0 }?.let { Count(NationalTriage.UNASSIGNED, it) },
                r.int("inVisita")?.let { Count(NationalTriage.UNSTATED, treated = it) },
            )
            val kinds = when {
                code in FIRST_AID -> setOf(Kind.FIRST_AID)
                else -> Kind.guess(name)
            }
            Live(Facility("$id:$code", kinds = kinds), Reading(null, Estimate.of(counts, kinds), counts))
        }.ifEmpty { Read.unexpected("no emergency rooms") }
    }

    companion object {
        private val COLOURS = listOf("Rosso", "Arancione", "Azzurro", "Verde", "Bianco")
        /** Of Chieti's, which are listed by town: Guardiagrele, Gissi and Casoli */
        private val FIRST_AID = setOf("130031-PS", "130033-PS", "130034-PS")

        private const val BOUNDARY = "AiutaMi-form"
        private val FORM = mapOf("serviceName" to "PortaleAslService", "methodName" to "getSituazionePS", "parametri" to "{}").entries.joinToString("") { (name, value) ->
            "--$BOUNDARY\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n"
        } + "--$BOUNDARY--\r\n"

        val LAquila = Abruzzo("laquila", "ASL Avezzano Sulmona L'Aquila", "https://cup.asl1abruzzo.it/IasiSmart/", "https://cup.asl1abruzzo.it/IasiSmartControl/sisweb/dataServiceLoad.action")
        /** Its server leaves a certificate out: res/xml/network_security.xml has it */
        val Chieti = Abruzzo("chieti", "ASL Lanciano Vasto Chieti", "https://cup.asl2abruzzo.it/IasiSmartPortaleServizi/", "https://cup.asl2abruzzo.it/IasiSmartPortaleServiziControl/sisweb/dataServiceLoad.action")
    }
}
