// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.TriageCode
import java.util.concurrent.ConcurrentHashMap

/**
 * Asks a service, and [ProntoSoccorsi] in its place when it doesn't answer or leaves out some of the
 * emergency rooms that the site knows. That says how many people there are, under the same keys, but not a
 * service's own index, notices or closures.
 */
object Backup {
    /** How the site has what a region's service publishes. */
    private class Site(
        val area: String,
        /** The service's id of each emergency room, by the site's; null if the site's names are the ids */
        val ids: Map<String, String>?,
        val codes: List<TriageCode> = NationalTriage.codes,
        /** The site gives as waiting everyone who is there */
        val everyone: Boolean = false,
    )

    private fun ids(table: String) = table.split('|').associate { it.substringBefore(':') to it.substringAfter(':') }

    /** Matched by name and place on 23 December 2026 */
    private val SITES: Map<Region, Site> = mapOf(
        Lombardia to Site("lombardia", ids(
            "149:70421|150:29832461|151:11948794|152:16383631|153:33718774|154:33703487|155:16430585|156:6613973|157:16294510|" +
            "158:2229|159:4283681478|160:11957471|161:2977693286|162:33697437|163:33697226|164:16789318|165:3562|166:6202724|" +
            "167:33720437|168:16060589|169:33696961|170:33722698|171:33700804|172:33701305|173:17983788|174:33703589|175:8032493|" +
            "176:33701024|177:29576546|178:33700337|179:34057012|180:10176|181:7941145587|182:33717925|183:29699199|184:29814041|" +
            "185:33700075|186:29819445|187:33716680|188:33716774|189:12329009|190:33718497|191:6810156572|192:29833565|193:33703129|" +
            "194:9429231|195:16872652|196:16872669|197:34439327|198:16940347|199:4979|200:33811441|201:12328049|202:29714041|" +
            "203:29814381|204:3229|205:33703346|206:33701460|207:9428399|208:33696802|209:33699841|210:33703255|211:33696356|" +
            "212:33717662|213:33717544|214:17027922|215:33701190|216:33718062|217:2505067838|218:33700501|219:11109320|220:16937445|" +
            "221:29576434|222:17066223|223:17066311|224:17066305|225:6354|226:33702067|227:16454399|228:12177021|229:6662480582|" +
            "230:3059|231:6506226927|232:6506298137|233:17691455|234:33701714|235:33717036|236:9428651|237:33717327|238:33701580|" +
            "239:11227870|240:33702303|241:33702199|242:16759654|243:11396589|244:6662471407|245:33696624|246:156301|247:5662954|" +
            "248:1075821|249:16206101|250:33697583|251:33719863|252:33719882|253:33719871|254:33719894|255:33700204|256:33718606|" +
            "257:9429921|258:33700670|259:6309491972|260:70135|261:12124946|262:33718334|263:33718384|264:33702910|265:33718229|" +
            "266:33703043|267:29814247|268:12131256|269:33695892|270:12125014|271:33696137"
        )),
        // Here the names are the same
        Veneto to Site("veneto", null, ProntoSoccorsi.YELLOW),
        ValleDAosta to Site("valle-d-aosta", ids("345:parini")),
        Trentino to Site("trento", ids(
            "56:014-PS-PS|57:010-PS-PS|58:004-PS-PS|59:005-PS-PS|60:001-PS-PSO|61:001-PS-PS|62:001-PS-PSG|63:001-PS-PSC|" +
            "64:001-PS-PSP|65:007-PS-PS|66:006-PS-PS"
        )),
        AltoAdige to Site("bolzano", ids(
            "107:041001|108:041004|109:041005|110:041002|111:041007|112:041011|113:041006"
        ), AltoAdige.CODES, everyone = true),
        Friuli to Site("friuli-venezia-giulia", ids(
            "114:63576|115:61857|116:54932|117:38341|118:61860|119:54960|120:38825|121:46978|122:52857|123:32487|124:51221|125:68693|" +
            "126:68692|127:37219|128:52858"
        )),
        Liguria to Site("liguria", ids(
            "90:07002500|91:07094000|92:07005102|93:07090100|94:07021204|95:07003901|96:07005801|97:07005804|98:07030104|99:07000103|" +
            "100:07000101|101:07000102|102:07021102"
        )),
        Bologna to Site("emilia-romagna-bologna", ids(
            "67:1|68:26|69:19|70:2|71:12|72:7|73:3|74:8|75:4|76:6|77:11|78:9|79:10|80:5|81:24|82:20"
        )),
        Ferrara to Site("emilia-romagna-ferrara", ids(
            "103:argenta|104:cento|105:cona|106:delta"
        )),
        Romagna to Site("emilia-romagna-romagna", ids(
            "83:114-CE|84:114-FA|85:114-FO|86:114-LU|87:114-RA|88:114-RC|89:114-RN"
        ), everyone = true),
        ToscanaCentro to Site("toscana-centro", ids(
            "129:L.Pacini S.Marcello P.se|130:Nuovo Ospedale Borgo S.Lorenzo|131:Nuovo Ospedale di Prato S.Stefano|" +
            "132:Ospedale S. Giuseppe Empoli|133:Ospedale San Jacopo|134:S. Maria Nuova Firenze|135:S.Giovanni Di Dio-Torregalli|" +
            "136:S.M. Annunziata Bagno a Ripoli|137:SS. Cosimo e Damiano Pescia"
        )),
        Lazio to Site("lazio", ids(
            "272:05200|273:20401|274:00300|275:30700|276:90401|277:90402|278:27100|279:06602|280:91500|281:21500|282:05100|283:07400|" +
            "284:20600|285:21601|286:30500|287:06100|288:21200|289:04600|290:07600|291:03000|292:00200|293:00700|294:29200|295:04300|" +
            "296:05400|297:05900|298:90501|299:92400|300:90600|301:30800|302:21602|303:01901|304:90100|305:07300|306:28501|307:90200|" +
            "308:05300|309:20402|310:04500|311:07100|312:04700|313:26700|314:91900|315:13400|316:06601|317:20000|318:22800|319:22600|" +
            "320:04900|321:02601"
        )),
        Caserta to Site("campania-caserta", ids("343:ospedale")),
        Fatebenefratelli to Site("campania-fbf", ids(
            "341:napoli|342:benevento"
        )),
        PalermoTrapani to Site("palermo-trapani", ids(
            "322:civico|323:civico_ped|324:mazara|325:pantelleria|326:buccheri|327:cervello|328:cervello_ped|329:termini|" +
            "330:partinico|331:corleone|332:giglio|333:ingrassia|334:petralia|335:marsala|336:policlinico|337:trapani|338:alcamo|" +
            "339:castelvetrano|340:villa_sofia"
        )),
    )

    /** Until when to leave a service alone, after it didn't answer and the site did */
    private val paused = ConcurrentHashMap<String, Long>()
    private const val PAUSE = 5 * 60L
    private fun seconds() = System.nanoTime() / 1_000_000_000

    fun covers(region: Region) = region in SITES

    /** Whether [region]'s service is being left alone, as it didn't answer a moment ago. */
    fun replaces(region: Region) = paused[region.id]?.let { seconds() < it } == true

    fun reset() = paused.clear()

    /** What [Region.fetch] says, or else the site. */
    fun fetch(region: Region, wanted: List<Facility>, http: Http): List<Live> {
        val site = SITES[region] ?: return region.fetch(wanted, http)
        if (replaces(region)) try {
            return ask(region, site, wanted, http)
        } catch (_: Exception) {
            // Then the service may be back
            paused.remove(region.id)
        }
        val live = try {
            region.fetch(wanted, http)
        } catch (e: Exception) {
            // Whatever is wrong with it. Its own error is the one to report if the site doesn't answer either.
            val backup = try { ask(region, site, wanted, http) } catch (_: Exception) { throw e }
            paused[region.id] = seconds() + PAUSE
            return backup
        }
        val found = live.mapTo(HashSet()) { it.facility.key }
        val missing = wanted.filter { it.key !in found && site.knows(it) }.mapTo(HashSet()) { it.key }
        if (missing.isEmpty()) return live
        return live + try { ask(region, site, wanted, http).filter { it.facility.key in missing } } catch (_: Exception) { emptyList() }
    }

    private fun Site.knows(f: Facility) = ids != null && f.key.substringAfter(':') in ids.values

    private fun ask(region: Region, site: Site, wanted: List<Facility>, http: Http) = parse(region, site, ProntoSoccorsi.ask(site.area, http), wanted)

    fun parse(region: Region, json: String, wanted: List<Facility> = emptyList()) = parse(region, SITES.getValue(region), json, wanted)

    private fun parse(region: Region, site: Site, json: String, wanted: List<Facility>): List<Live> {
        // The catalogue knows better than the site's names what the specialised ones treat
        val kinds = wanted.associate { it.key to it.kinds }
        return ProntoSoccorsi.read(json, site.codes) { room, name ->
            val id = if (site.ids == null) name else site.ids[room] ?: return@read null
            "${region.id}:$id".let { key -> key to (kinds[key] ?: Kind.guess(name)) }
        }.map { l ->
            if (!site.everyone) l else l.copy(reading = l.reading.copy(counts = l.reading.counts.map { Count(it.code, present = it.total) }))
        }
    }
}
