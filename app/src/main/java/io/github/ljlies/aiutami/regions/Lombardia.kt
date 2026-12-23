// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.BuildConfig
import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.HttpError
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * The service behind Regione Lombardia's app (SALUTILE Pronto Soccorso).
 *
 * One request lists every emergency room with its crowding index; how many people there are, by
 * code, takes a request for each. Both need a token, obtained with the app's own client credentials
 * rather than anyone's account. Those aren't in the source code. A build without them
 * (LOMBARDY_CLIENT, see docs/REGIONS.md) gets how many people there are from [LombardiaBackup], and so
 * does any other while this service doesn't answer.
 *
 * The index is worked out like NEDOCS. The official app says not crowded up to 50, crowded up to
 * 140, extremely crowded above, and stops at 180; the service doesn't, and more than 300 isn't rare.
 */
object Lombardia : Region {
    override val id = "lombardia"
    override val publisher = "Regione Lombardia"
    override val website = "https://www.fascicolosanitario.regione.lombardia.it/"
    override val aging = 45L
    /** Tests put one of their own here, to go through all this in builds without it. */
    @Volatile internal var client: String = BuildConfig.LOMBARDY_CLIENT
    private val direct get() = client.isNotEmpty()
    override val hasDetails get() = direct

    private const val HOST = "https://api.servizirl.it"
    private const val LIST = "/c/servizi.rl/siss/euol/v2.0.0/v2/lista-pronto-soccorso"
    private const val DETAIL = "/c/servizi.rl/siss/euol/v3.0.0/v3/dettaglio-pronto-soccorso"
    private const val TOKEN = "/oauth2/token?grant_type=client_credentials&scope=ref_euol%20gp_app"

    // What "specialita" lists besides notices: true of most general ones, and no news to anyone
    private val DEPARTMENTS = setOf("uo pediatria", "punto nascita")

    @Volatile private var token: Pair<String, Long>? = null

    // Known for having the wrong position, that of another hospital 3.7 km away: the catalogue's is right
    private val MISPLACED = setOf("33697437")

    /** Until when to leave the service alone, after it didn't answer and the backup did */
    @Volatile internal var pausedUntil = 0L

    override fun fetch(wanted: List<Facility>, http: Http): List<Live> {
        if (!direct || paused()) return LombardiaBackup.fetch(http)
        return try {
            parseList(call(LIST, JSONObject().put("sigla", "").put("lat", "0").put("lon", "0").put("distance", "false"), http))
        } catch (e: Exception) {
            // Whatever is wrong with it. Its own error is the one to report if there's no backup either.
            val backup = try { LombardiaBackup.fetch(http) } catch (_: Exception) { throw e }
            pausedUntil = seconds() + PAUSE
            backup
        }
    }

    override fun details(key: String, http: Http): Live {
        // Or each card on screen would wait for it in vain
        if (paused()) throw IOException("Not answering a moment ago")
        return parseDetail(key, call(DETAIL, JSONObject().put("id", key.substringAfter(':')), http))
    }

    private const val PAUSE = 5 * 60L
    private fun seconds() = System.nanoTime() / 1_000_000_000
    private fun paused() = pausedUntil != 0L && seconds() < pausedUntil

    private fun call(path: String, body: JSONObject, http: Http): String {
        val headers = { fresh: Boolean -> mapOf("Authorization" to "Bearer " + token(http, fresh), "Content-Type" to "application/json") }
        return try {
            http.send(Request(HOST + path, body.toString(), headers(false)))
        } catch (e: HttpError) {
            if (e.code != 401) throw e
            http.send(Request(HOST + path, body.toString(), headers(true)))
        }
    }

    @Synchronized
    private fun token(http: Http, fresh: Boolean): String {
        val now = seconds()
        token?.let { (t, until) -> if (!fresh && now < until) return t }
        val answer = JSONObject(http.send(Request(HOST + TOKEN, "", mapOf(
            "Authorization" to "Basic " + client, "Content-Type" to "application/x-www-form-urlencoded",
        ))))
        val t = answer.text("access_token").ifEmpty { Read.unexpected("no token") }
        token = t to now + answer.optLong("expires_in", 300) - 60
        return t
    }

    fun parseList(json: String): List<Live> {
        val rows = output(json) as? JSONArray ?: Read.unexpected("no list")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.map { r ->
            val name = r.text("nome")
            Live(
                Facility(
                    "$id:" + r.text("id"), Read.tidy(name.removeSuffix("PS Generale")), Kind.guess(name),
                    position(r, "lat"), position(r, "lon"), Read.tidy(r.text("indirizzo")),
                    Read.tidy(r.text("comune")),
                ),
                Reading(time(r), index(r), open = r.text("aperto") != "false"),
            )
        }
    }

    fun parseDetail(key: String, json: String): Live {
        val r = output(json) as? JSONObject ?: Read.unexpected("no detail")
        val name = r.text("nomeStrut") + " " + r.text("nomePs")
        val levels = r.optJSONArray("livelli") ?: JSONArray()
        val counts = (0 until levels.length()).map { levels.getJSONObject(it) }.mapNotNull { l ->
            val code = NationalTriage.codes.getOrNull((l.int("livello") ?: 0) - 1) ?: return@mapNotNull null
            Count(code, l.int("attesa"), l.int("trat"))
        }.filter { it.total != null }
        return Live(
            Facility(
                key, Read.tidy(name.removeSuffix("PS Generale")), Kind.guess(name),
                position(r, "lat", key.substringAfter(':')), position(r, "lon", key.substringAfter(':')), Read.tidy(r.text("indirizzo")),
                Read.tidy(r.text("comune")), phone = r.text("telefono"),
            ),
            Reading(time(r), index(r), counts, r.text("aperto") != "false", notices(r)),
        )
    }

    /** Closures, opening hours and the like come among the departments, between asterisks, long ones in pieces. */
    private fun notices(r: JSONObject): List<String> {
        val words = r.optJSONArray("specialita") ?: JSONArray()
        val found = mutableListOf<String>()
        for (i in 0 until words.length()) {
            val w = Read.tidy(words.optString(i).replace('*', ' '))
            if (w.isEmpty() || w.lowercase() in DEPARTMENTS) continue
            if (found.isNotEmpty() && w[0].isLowerCase()) found[found.lastIndex] += " $w" else found += w
        }
        return found + listOf(Read.tidy(r.text("messaggioApp"))).filter { it.isNotEmpty() }
    }

    private fun output(json: String): Any? = try {
        JSONObject(json).opt("output")
    } catch (e: JSONException) {
        Read.unexpected("not JSON")
    }

    private fun position(r: JSONObject, axis: String, room: String = r.text("id")) = if (room in MISPLACED) null else r.text(axis).toDoubleOrNull()

    private fun index(r: JSONObject) = r.int("indAff")?.let { Crowding(it.coerceAtLeast(0), it.toString()) }

    /** Ends in Z, as if it were UTC, but it's the time in Italy. */
    private fun time(r: JSONObject) = Read.time(r.text("ultimoAgg").take(19), "yyyy-MM-dd'T'HH:mm:ss")
}
