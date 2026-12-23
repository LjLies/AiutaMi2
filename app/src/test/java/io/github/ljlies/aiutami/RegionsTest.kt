// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.HttpError
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.regions.AltoAdige
import io.github.ljlies.aiutami.regions.Backup
import io.github.ljlies.aiutami.regions.Liguria
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.Lombardia
import io.github.ljlies.aiutami.regions.Bologna
import io.github.ljlies.aiutami.regions.Fatebenefratelli
import io.github.ljlies.aiutami.regions.Ferrara
import io.github.ljlies.aiutami.regions.Lazio
import io.github.ljlies.aiutami.regions.PalermoTrapani
import io.github.ljlies.aiutami.regions.ProntoSoccorsi
import io.github.ljlies.aiutami.regions.Romagna
import io.github.ljlies.aiutami.regions.Siena
import io.github.ljlies.aiutami.regions.Teramo
import io.github.ljlies.aiutami.regions.ToscanaCentro
import io.github.ljlies.aiutami.regions.ValleDAosta
import io.github.ljlies.aiutami.regions.ToscanaSudEst
import io.github.ljlies.aiutami.regions.Trentino
import io.github.ljlies.aiutami.regions.Veneto
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

fun fixture(name: String): String = object {}.javaClass.classLoader!!.getResource("live/$name")!!.readText()

/** Each live service's parser, against what the service really answered on 22 December 2026. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegionsTest {
    @Before
    fun setUp() {
        Lombardia.client = "test"
        Backup.reset()
    }

    @After
    fun tearDown() { Lombardia.client = BuildConfig.LOMBARDY_CLIENT }

    private fun List<Live>.at(key: String) = first { it.facility.key == key }
    private fun waiting(r: Reading) = r.counts.map { it.waiting }
    private fun treated(r: Reading) = r.counts.map { it.treated }
    private fun total(r: Reading) = r.counts.map { it.total }

    @Test
    fun lombardyList() {
        val all = Lombardia.parseList(fixture("lombardia_list.json"))
        assertEquals(6, all.size)
        val castellanza = all.at("lombardia:29832461")
        assertEquals("Casa Cura Mater D. Castellanza", castellanza.facility.name)
        assertEquals(setOf(Kind.GENERAL), castellanza.facility.kinds)
        assertEquals(163, castellanza.reading.crowding!!.load)
        assertEquals("163", castellanza.reading.crowding.reported)
        // Italian time, although it says UTC
        assertEquals(Instant.parse("2026-12-22T14:42:01Z"), castellanza.reading.at)
        assertEquals(setOf(Kind.CARDIAC), all.at("lombardia:11948794").facility.kinds)
        assertEquals(setOf(Kind.FIRST_AID), all.at("lombardia:33722698").facility.kinds)
        assertNull(all.at("lombardia:4283681478").reading.crowding)
    }

    @Test
    fun lombardyDetail() {
        val (f, r) = Lombardia.parseDetail("lombardia:33718606", fixture("lombardia_detail.json"))
        assertEquals("lombardia:33718606", f.key)
        assertTrue(f.phone.isNotEmpty())
        assertEquals(listOf("red", "orange", "azure", "green", "white"), r.counts.map { it.code.id })
        assertEquals(listOf(0, 0, 0, 0, 0), waiting(r))
        assertEquals(listOf(0, 1, 6, 4, 0), treated(r))
        assertEquals(130, r.crowding!!.load)
        // One notice, though it comes in two pieces
        assertEquals(1, r.notices.size)
        assertTrue(r.notices[0], r.notices[0].startsWith("Il PS è attualmente") && r.notices[0].contains("adeguamento alla normativa"))
    }

    @Test
    fun lombardyRenewsItsToken() {
        val asked = mutableListOf<String>()
        var refusals = 1
        val http = Http { q ->
            asked += q.url.substringAfterLast('/').substringBefore('?')
            when {
                "token" in q.url -> """{"access_token":"t${asked.size}","expires_in":1611}"""
                refusals-- > 0 -> throw HttpError(401)
                else -> fixture("lombardia_list.json")
            }
        }
        assertEquals(6, Lombardia.fetch(emptyList(), http).size)
        // (The first may have been obtained by another test)
        assertEquals(listOf("lista-pronto-soccorso", "token", "lista-pronto-soccorso"), asked.takeLast(3))
    }

    /** Another site's figures, while the region's own service is down. */
    @Test
    fun backup() {
        val asked = mutableListOf<String>()
        var backup = fixture("prontosoccorsi_lombardia.json")
        val http = Http { q ->
            asked += q.url
            if ("prontosoccorsi.it" in q.url) backup else throw HttpError(503)
        }
        val all = Backup.fetch(Lombardia, emptyList(), http)
        // The same key as from the region, so the same card and bookmark
        val policlinico = all.at("lombardia:156301").reading
        assertEquals("prontosoccorsi.it", policlinico.via)
        assertTrue(policlinico.crowding!!.estimated)
        assertEquals(listOf("red", "orange", "azure", "green", "white"), policlinico.counts.map { it.code.id })
        assertNull(all.at("lombardia:33697437").facility.lat)
        // The region's isn't waited for again at once
        assertTrue(Backup.replaces(Lombardia))
        asked.clear()
        Backup.fetch(Lombardia, emptyList(), http)
        assertEquals(1, asked.size)
        // Nor ever, by a build without its credentials
        Backup.reset()
        Lombardia.client = ""
        asked.clear()
        Backup.fetch(Lombardia, emptyList(), http)
        assertEquals(1, asked.size)
        Lombardia.client = "test"
        // Without a backup either, it's a failure, and the region's is tried the next time
        Backup.reset()
        backup = "{}"
        assertThrows(HttpError::class.java) { Backup.fetch(Lombardia, emptyList(), http) }
        assertEquals(false, Backup.replaces(Lombardia))
    }

    /** One hospital's service is down, the other's isn't. */
    @Test
    fun backupForTheMissing() {
        val both = listOf("napoli", "benevento").map { Facility("fatebenefratelli:$it") }
        val all = Backup.fetch(Fatebenefratelli, both) { q ->
            when {
                "prontosoccorsi.it" in q.url -> fixture("prontosoccorsi_campania-caserta.json").replace(Regex("\"id\": *343"), "\"id\": 341")
                "napoli" in q.url -> throw HttpError(500)
                else -> fixture("fatebenefratelli_benevento.json")
            }
        }
        assertEquals(2, all.size)
        assertEquals("prontosoccorsi.it", all.at("fatebenefratelli:napoli").reading.via)
        assertNull(all.at("fatebenefratelli:benevento").reading.via)
        assertEquals(false, Backup.replaces(Fatebenefratelli))
        // Here the site takes everyone for waiting
        val bolzano = Backup.parse(AltoAdige, fixture("prontosoccorsi_lombardia.json").replace(Regex("\"id\": *246,"), "\"id\": 107,")).at("altoadige:041001").reading
        assertNull(bolzano.waiting)
        assertEquals(58, bolzano.total)
    }

    /** The region's service has this one where another hospital is. */
    @Test
    fun lombardyMisplaced() {
        val json = """{"output":[{"id":"33697437","nome":"Ist. Clinico S. Anna Brescia PS Generale","lat":"45.55383","lon":"10.22774","indAff":"90"}]}"""
        assertNull(Lombardia.parseList(json).single().facility.lat)
    }

    @Test
    fun prontoSoccorsi() {
        val friuli = ProntoSoccorsi.areas.first { it.id == "friuli" }
        val all = friuli.parse(fixture("prontosoccorsi_friuli-venezia-giulia.json"))
        assertEquals(15, all.size)
        val cattinara = all.at("friuli:115").reading
        assertEquals(listOf(0, 6, 18, 4, 0), waiting(cattinara))
        assertEquals(listOf(0, 28, 26, 1, 0), treated(cattinara))
        assertEquals(20, cattinara.usual)
        assertEquals(Instant.parse("2026-12-22T23:50:20Z"), cattinara.at)
        assertTrue(cattinara.crowding!!.estimated)
        // Specialised, though its name doesn't say it: no estimate
        assertNull(all.at("friuli:114").reading.crowding)
        // Only those in care are known
        val caserta = ProntoSoccorsi.areas.first { it.id == "caserta" }.parse(fixture("prontosoccorsi_campania-caserta.json")).single().reading
        assertNull(caserta.waiting)
        assertEquals(65, caserta.total)
        assertNull(caserta.usual)
    }

    @Test
    fun veneto() {
        val all = Veneto.parse(fixture("veneto.html"))
        val feltre = all.first { "Feltre" in it.facility.name }
        assertEquals("BL", feltre.facility.province)
        assertEquals("Feltre", feltre.facility.municipality)
        assertEquals(46.02, feltre.facility.lat!!, 0.01)
        assertEquals(11.91, feltre.facility.lon!!, 0.01)
        assertEquals(listOf("red", "orange", "yellow", "green", "white"), feltre.reading.counts.map { it.code.id })
        assertTrue(feltre.reading.crowding!!.estimated)
        assertEquals("2026-12-22", feltre.reading.at.toString().take(10))
    }

    /** Only the provinces of the facilities asked for, all their pages. */
    @Test
    fun venetoPages() {
        val asked = mutableListOf<String>()
        val http = Http { q -> asked += q.body!!.substringAfter("provincia=").take(2) + q.url.substringAfterLast('='); "<p>6 elementi trovati</p>" }
        Veneto.fetch(listOf(Facility("veneto:a", province = "PD"), Facility("veneto:b", province = "PD"), Facility("veneto:c", province = "VE")), http)
        assertEquals(listOf("PD1", "PD2", "VE1", "VE2"), asked)
    }

    @Test
    fun liguria() {
        val all = Liguria.parse(fixture("liguria.json"))
        val martino = all.at("liguria:07090100")
        assertEquals(listOf(0, 1, 15, 13, 9), waiting(martino.reading))
        assertEquals(listOf(5, 28, 30, 13, 1), treated(martino.reading))
        // 117 on a scale where crowded is 90 to 150
        assertEquals("117", martino.reading.crowding!!.reported)
        assertEquals(107, martino.reading.crowding.load)
        val minor = all.first { it.facility.kinds == setOf(Kind.FIRST_AID) }
        assertTrue(minor.reading.notices.single().contains("bassa complessità"))
    }

    @Test
    fun trentino() {
        val borgo = Trentino.parse(fixture("trentino.json")).at("trentino:004-PS-PS")
        assertEquals(listOf(0, 0, 0, 1, 1), waiting(borgo.reading))
        assertEquals(listOf(1, 6, 3, 2, 0), treated(borgo.reading))
        assertEquals(listOf(1, 5, 0, 1, 0), borgo.reading.counts.map { it.observed })
        assertEquals(Instant.parse("2026-12-22T14:45:01Z"), borgo.reading.at)
    }

    @Test
    fun altoAdige() {
        val bolzano = AltoAdige.parse(fixture("altoadige.json")).at("altoadige:041001")
        assertEquals(listOf(1, 6, 17, 35, 3), total(bolzano.reading))
        assertEquals("blue", bolzano.reading.counts.last().code.id)
        assertNull(bolzano.reading.waiting)
        assertEquals(62, bolzano.reading.total)
        assertEquals(213, bolzano.reading.crowding!!.load)
    }

    @Test
    fun toscanaSudEst() {
        val now = Instant.parse("2026-12-22T15:00:00Z")
        val all = ToscanaSudEst.parse(fixture("toscanasudest.html"), now)
        assertEquals(listOf("toscanasudest:Casentino Bibbiena", "toscanasudest:La Fratta Cortona"), all.map { it.facility.key })
        assertEquals(listOf(0, 2, 12, 1, 2), total(all[1].reading))
        assertEquals(now.minusSeconds(180), all[1].reading.at)
    }

    /** A column that repeats the row before, or is null, isn't in the row: the figures must still end up in place. */
    @Test
    fun lazio() {
        val all = Lazio.parse(fixture("lazio.json"))
        assertEquals(50, all.size)
        assertEquals(50, all.map { it.facility.key }.toSet().size)
        for (l in all) assertEquals(l.facility.key, "2026-12-22", l.reading.at.toString().take(10))
        assertEquals(setOf(Kind.EYE), all.at("lazio:03000").facility.kinds)
        assertEquals(setOf(Kind.TRAUMA), all.at("lazio:06602").facility.kinds)
        assertEquals(setOf(Kind.PEDIATRIC), all.at("lazio:90401").facility.kinds)
        assertNull(all.at("lazio:03000").reading.crowding)
        val gemelli = all.at("lazio:90501").reading
        assertEquals(listOf(0, 4, 13, 9, 1), waiting(gemelli))
        assertEquals(listOf(6, 27, 28, 10, 1), treated(gemelli))
        assertEquals(34, gemelli.leaving)
        assertEquals(139, gemelli.total)
        val last = all.at("lazio:92400").reading
        assertEquals(listOf(0, 1, 10, 4, 0), waiting(last))
        assertEquals(listOf(7, 11, 17, 4, 0), treated(last))
        assertEquals(36, last.leaving)
        assertEquals(99, last.total)
    }

    @Test
    fun bologna() {
        val all = Bologna.parse(fixture("bologna.json"))
        assertEquals(16, all.size)
        val orsola = all.at("bologna:1")
        assertEquals(listOf(0, 4, 12, 10, 0), waiting(orsola.reading))
        assertEquals(listOf(3, 19, 20, 2, 0), treated(orsola.reading))
        assertEquals(listOf(4, 8, 13, 5, 0), orsola.reading.counts.map { it.observed })
        // Its index was twenty hours old
        assertTrue(orsola.reading.crowding!!.estimated)
        assertEquals("60", all.at("bologna:20").reading.crowding!!.reported)
        assertEquals(setOf(Kind.PEDIATRIC), all.at("bologna:20").facility.kinds)
    }

    @Test
    fun romagna() {
        val ravenna = Romagna.parse(fixture("romagna.json")).at("romagna:114-RA").reading
        assertEquals(listOf("red", "orange", "azure", "green", "white", "unassigned"), ravenna.counts.map { it.code.id })
        assertEquals(listOf(0, 0, 21, 8, 2, 5), waiting(ravenna))
        assertEquals(listOf(6, 23, 27, 3, 0, 0), treated(ravenna))
        assertEquals(95, ravenna.total)
    }

    @Test
    fun ferrara() {
        val delta = Ferrara.parse(fixture("ferrara.json")).at("ferrara:delta").reading
        assertEquals(listOf(0, 0, 1, 4, 1), waiting(delta))
        assertEquals(listOf(1, 2, 6, 5, 0), treated(delta))
        assertEquals(Instant.parse("2026-12-22T22:00:00Z"), delta.at)
    }

    @Test
    fun toscanaCentro() {
        val all = ToscanaCentro.parse(fixture("toscanacentro.html"))
        assertEquals(listOf("toscanacentro:Ospedale San Jacopo", "toscanacentro:L.Pacini S.Marcello P.se"), all.map { it.facility.key })
        assertEquals(listOf(0, 0, 2, 1, 0), waiting(all[0].reading))
        assertEquals(listOf(1, 10, 29, 1, 0), treated(all[0].reading))
        assertEquals(Instant.parse("2026-12-22T22:40:02Z"), all[0].reading.at)
    }

    @Test
    fun valleDAosta() {
        val r = ValleDAosta.parse(fixture("valledaosta.html")).single().reading
        assertEquals(listOf(1, 0, 3, 11, 0, 3), waiting(r))
        assertEquals(listOf(1, 4, 3, 2, 0, null), treated(r))
        assertEquals(28, r.total)
    }

    @Test
    fun palermoTrapani() {
        val r = PalermoTrapani.parse(fixture("palermotrapani.json")).at("palermotrapani:civico").reading
        assertEquals(listOf(0, 6, 14, 8, 0), waiting(r))
        assertEquals(listOf(2, 11, 11, 1, 0), treated(r))
        assertEquals(77, r.total)
        assertEquals("183%", r.crowding!!.reported)
        assertEquals(119, r.crowding.load)
        assertEquals(Instant.parse("2026-12-22T22:38:48Z"), r.at)
    }

    /** One index is people over places, the other NEDOCS; and one hospital still shows when the other doesn't answer. */
    @Test
    fun fatebenefratelli() {
        val both = listOf(Facility("fatebenefratelli:napoli"), Facility("fatebenefratelli:benevento"))
        val http = Http { q -> fixture(if ("napoli" in q.url) "fatebenefratelli_napoli.json" else "fatebenefratelli_benevento.json") }
        val all = Fatebenefratelli.fetch(both, http)
        assertEquals(listOf(0, 5, 6, 8, 1), waiting(all[0].reading))
        assertEquals(216, all[0].reading.crowding!!.load)
        assertEquals("333%", all[0].reading.crowding!!.reported)
        assertEquals(40, all[1].reading.crowding!!.load)
        assertEquals(1, Fatebenefratelli.fetch(both) { q -> if ("napoli" in q.url) throw HttpError(500) else http.send(q) }.size)
    }

    @Test
    fun teramo() {
        val all = Teramo.parse(fixture("teramo.html"))
        assertEquals(listOf("TERAMO", "GIULIANOVA", "ATRI", "SANT'OMERO").map { "teramo:$it" }, all.map { it.facility.key })
        val r = all[0].reading
        assertEquals(listOf(0, 5, 9, 3, 1), waiting(r))
        assertEquals(listOf(1, 12, 9, 2, 0), treated(r))
        assertEquals(Instant.parse("2026-12-23T18:59:44Z"), r.at)
    }

    @Test
    fun siena() {
        val r = Siena.parse(fixture("siena.html")).single().reading
        assertEquals(listOf(0, 0, 2, 2, 1), waiting(r))
        assertEquals(listOf(4, 5, 27, 10, 1), treated(r))
        assertEquals(Instant.parse("2026-12-23T18:55:00Z"), r.at)
    }

    /** A page that says something else (maintenance, a new layout) is a failure, not an empty region. */
    @Test
    fun unexpectedAnswers() {
        val page = "<html><body>Sito in manutenzione</body></html>"
        for (parse in listOf<(String) -> Any>(Lombardia::parseList, Liguria::parse, Trentino::parse, AltoAdige::parse, { ToscanaSudEst.parse(it) }, Lazio::parse, Bologna::parse, Romagna::parse, Ferrara::parse,
            ToscanaCentro::parse, ValleDAosta::parse, PalermoTrapani::parse, { Fatebenefratelli.fetch(listOf(Facility("fatebenefratelli:napoli"))) { page } },
            { Veneto.fetch(emptyList()) { page } }, { Backup.parse(Lombardia, it) }, ProntoSoccorsi.areas[0]::parse, Teramo::parse, Siena::parse)) {
            try {
                parse(page)
            } catch (e: Exception) {
                continue
            }
            throw AssertionError("accepted")
        }
    }
}
