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
import org.json.JSONArray
import org.json.JSONObject

/**
 * All of Lazio's emergency rooms. The region shows them in a public Power BI report, whose data is
 * asked for as the report itself does. (The data set of the same name on dati.lazio.it stopped in
 * 2021.)
 */
object Lazio : Region {
    override val id = "lazio"
    override val publisher = "Regione Lazio"
    override val website = "https://salutelazio.it/it/servizi/emergenza"

    /** The public report's id, from the address of the page that shows it */
    private const val REPORT = "7912cef6-a620-4e18-af0d-771dcb9d5a42"
    private const val MODEL = 2250073
    private const val TABLE = "prontoSoccorsoAffollamento"
    private const val SERVICE = "https://wabi-west-europe-f-primary-api.analysis.windows.net/public/reports/querydata?synchronous=true"

    private val COLOURS = listOf("ROSSO", "ARANCIONE", "AZZURRO", "VERDE", "BIANCO", "NONESEG")
    private val CODES = NationalTriage.codes + NationalTriage.UNASSIGNED
    private val COLUMNS = listOf("CODICE", "ISTITUTO", "DATA", "TOT_RT") +
        COLOURS.map { "${it}_ATT" } + COLOURS.map { "${it}_TRATT" } + (COLOURS - "NONESEG").map { "${it}_OB" }

    /** What the names don't tell of the specialised ones: Latina's I.C.O.T. is an orthopaedic hospital */
    private val KINDS = mapOf("21200" to setOf(Kind.TRAUMA))

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> =
        parse(http.send(Request(SERVICE, query(), mapOf("Content-Type" to "application/json", "X-PowerBI-ResourceKey" to REPORT))))

    private fun query(): String {
        fun obj(vararg pairs: Pair<String, Any>) = JSONObject(mapOf(*pairs))
        val select = COLUMNS.map { obj("Column" to obj("Expression" to obj("SourceRef" to obj("Source" to "p")), "Property" to it), "Name" to it) }
        val command = obj(
            "Query" to obj("Version" to 2, "From" to JSONArray(listOf(obj("Name" to "p", "Entity" to TABLE, "Type" to 0))), "Select" to JSONArray(select)),
            "Binding" to obj(
                "Version" to 1, "Primary" to obj("Groupings" to JSONArray(listOf(obj("Projections" to JSONArray(COLUMNS.indices.toList()))))),
                "DataReduction" to obj("DataVolume" to 3, "Primary" to obj("Window" to obj("Count" to 500))),
            ),
        )
        val commands = obj("Commands" to JSONArray(listOf(obj("SemanticQueryDataShapeCommand" to command))))
        return obj("version" to "1.0.0", "modelId" to MODEL, "queries" to JSONArray(listOf(obj("Query" to commands)))).toString()
    }

    fun parse(json: String): List<Live> = rows(json).map { row ->
        fun number(name: String) = row[name]?.toString()?.toDoubleOrNull()?.toInt()
        fun text(name: String) = row[name]?.toString().orEmpty().trim()
        val code = text("CODICE").ifEmpty { Read.unexpected("a row without a code") }
        val kinds = KINDS[code] ?: Kind.guess(text("ISTITUTO").replace(".", ""))
        val counts = CODES.zip(COLOURS) { c, colour -> Count(c, number("${colour}_ATT"), number("${colour}_TRATT"), number("${colour}_OB")) }
            .filter { it.code != NationalTriage.UNASSIGNED || it.total != 0 }
        val leaving = number("TOT_RT")
        Live(
            // The catalogue has better names, and positions: some of the report's are a kilometre off
            Facility("$id:$code", kinds = kinds),
            Reading(Read.time(text("DATA"), "dd/MM/yyyy HH:mm"), Estimate.of(counts, kinds, leaving ?: 0), counts, leaving = leaving),
        )
    }

    /**
     * The rows, by column name. Power BI leaves out of each row the values that are the same as in
     * the row before (the bits of R) or null (those of Ø), and texts may be numbers in a dictionary.
     */
    private fun rows(json: String): List<Map<String, Any?>> {
        val data = JSONObject(json).getJSONArray("results").getJSONObject(0).getJSONObject("result").getJSONObject("data")
            .getJSONObject("dsr").getJSONArray("DS").getJSONObject(0)
        val texts = data.optJSONObject("ValueDicts")
        val rows = data.getJSONArray("PH").getJSONObject(0).getJSONArray("DM0")
        if (rows.length() == 0) Read.unexpected("no rows")
        val schema = rows.getJSONObject(0).getJSONArray("S")
        var before: List<Any?> = emptyList()
        return (0 until rows.length()).map { r ->
            val row = rows.getJSONObject(r)
            val same = row.optLong("R")
            val none = row.optLong("Ø")
            val values = row.optJSONArray("C") ?: JSONArray()
            var next = 0
            before = COLUMNS.indices.map { i ->
                if (same shr i and 1L == 1L) before[i]
                else if (none shr i and 1L == 1L) null
                else values.get(next++).let { v ->
                    val dictionary = schema.getJSONObject(i).optString("DN")
                    if (dictionary.isNotEmpty() && v is Int) texts!!.getJSONArray(dictionary).get(v) else v
                }
            }
            COLUMNS.zip(before).toMap()
        }
    }
}
