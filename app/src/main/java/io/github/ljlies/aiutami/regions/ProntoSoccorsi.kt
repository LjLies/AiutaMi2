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
 * It's for the areas whose own service can't be used directly, and stands in for Lombardy's: a service's
 * own answer is fresher and says more. A plugin for one of these areas can replace it here at any
 * time: bookmarks find their emergency room again by its place.
 */
object ProntoSoccorsi {
    const val NAME = "prontosoccorsi.it"

    private val CODES = listOf("rosso" to NationalTriage.RED, "arancione" to NationalTriage.ORANGE, "azzurro" to NationalTriage.AZURE,
        "giallo" to NationalTriage.YELLOW, "verde" to NationalTriage.GREEN, "bianco" to NationalTriage.WHITE)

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

    /** [identify] gives the key and the kinds of an emergency room from its id and name there, or null to leave it out. */
    fun read(json: String, third: Pair<String, TriageCode>? = null, identify: (String, String) -> Pair<String, Set<Kind>>?): List<Live> {
        val rows = JSONObject(json).getJSONArray("presidi")
        return (0 until rows.length()).map { rows.getJSONObject(it) }.mapNotNull { r ->
            val (key, kinds) = identify(r.getString("id"), r.text("nome")) ?: return@mapNotNull null
            // What it calls stale hasn't changed for over an hour, which its time shows as well
            if (!r.optBoolean("ha_dati", true)) return@mapNotNull null
            val waiting = r.optJSONObject("attesa")
            val treated = r.optJSONObject("in_visita")
            val counts = CODES.map { (name, code) -> Count(if (name == third?.first) third.second else code, waiting?.int(name), treated?.int(name)) }.filter { it.total != null }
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

/** Lombardy's figures from [ProntoSoccorsi]: how many people, but not the region's index, notices or closures. */
internal object LombardiaBackup {
    /** The site's id and the region's for each emergency room, matched by name on 23 December 2026 */
    private val IDS = (
        "149:70421 150:29832461 151:11948794 152:16383631 153:33718774 154:33703487 155:16430585 156:6613973 157:16294510 158:2229 159:4283681478 160:11957471 " +
        "161:2977693286 162:33697437 163:33697226 164:16789318 165:3562 166:6202724 167:33720437 168:16060589 169:33696961 170:33722698 171:33700804 " +
        "172:33701305 173:17983788 174:33703589 175:8032493 176:33701024 177:29576546 178:33700337 179:34057012 180:10176 181:7941145587 182:33717925 " +
        "183:29699199 184:29814041 185:33700075 186:29819445 187:33716680 188:33716774 189:12329009 190:33718497 191:6810156572 192:29833565 193:33703129 " +
        "194:9429231 195:16872652 196:16872669 197:34439327 198:16940347 199:4979 200:33811441 201:12328049 202:29714041 203:29814381 204:3229 205:33703346 " +
        "206:33701460 207:9428399 208:33696802 209:33699841 210:33703255 211:33696356 212:33717662 213:33717544 214:17027922 215:33701190 216:33718062 " +
        "217:2505067838 218:33700501 219:11109320 220:16937445 221:29576434 222:17066223 223:17066311 224:17066305 225:6354 226:33702067 227:16454399 " +
        "228:12177021 229:6662480582 230:3059 231:6506226927 232:6506298137 233:17691455 234:33701714 235:33717036 236:9428651 237:33717327 238:33701580 " +
        "239:11227870 240:33702303 241:33702199 242:16759654 243:11396589 244:6662471407 245:33696624 246:156301 247:5662954 248:1075821 249:16206101 " +
        "250:33697583 251:33719863 252:33719882 253:33719871 254:33719894 255:33700204 256:33718606 257:9429921 258:33700670 259:6309491972 260:70135 " +
        "261:12124946 262:33718334 263:33718384 264:33702910 265:33718229 266:33703043 267:29814247 268:12131256 269:33695892 270:12125014 271:33696137"
    ).split(' ').associate { it.substringBefore(':') to it.substringAfter(':') }

    fun fetch(http: Http) = parse(ProntoSoccorsi.ask("lombardia", http))

    // The site calls Lombardy's third code yellow, but there it's azure
    fun parse(json: String) = ProntoSoccorsi.read(json, "giallo" to NationalTriage.AZURE) { room, name ->
        IDS[room]?.let { "${Lombardia.id}:$it" to Kind.guess(name) }
    }
}
