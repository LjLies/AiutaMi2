// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.HttpError
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.regions.AltoAdige
import io.github.ljlies.aiutami.regions.Liguria
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.Lombardia
import io.github.ljlies.aiutami.regions.Palermo
import io.github.ljlies.aiutami.regions.ToscanaSudEst
import io.github.ljlies.aiutami.regions.Trentino
import io.github.ljlies.aiutami.regions.Veneto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

fun fixture(name: String): String = object {}.javaClass.classLoader!!.getResource("live/$name")!!.readText()

/** Each live service's parser, against what the service really answered on 22 December 2026. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegionsTest {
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

    @Test
    fun palermo() {
        val all = Palermo.parse(fixture("palermo.html"))
        assertEquals(listOf("palermo:Ingrassia", "palermo:Partinico"), all.map { it.facility.key })
        val r = all[0].reading
        assertEquals(listOf(0, 1, 12, 1, 0), waiting(r))
        assertEquals(listOf(2, 9, 4, 0, 0), treated(r))
        assertEquals(30, r.total)
        assertEquals("231%", r.crowding!!.reported)
        assertEquals(Instant.parse("2026-12-22T14:43:12Z"), r.at)
    }

    /** A page that says something else (maintenance, a new layout) is a failure, not an empty region. */
    @Test
    fun unexpectedAnswers() {
        val page = "<html><body>Sito in manutenzione</body></html>"
        for (parse in listOf<(String) -> Any>(Lombardia::parseList, Liguria::parse, Trentino::parse, AltoAdige::parse, { ToscanaSudEst.parse(it) }, Palermo::parse,
            { Veneto.fetch(emptyList()) { page } })) {
            try {
                parse(page)
            } catch (e: IOException) {
                continue
            }
            throw AssertionError("accepted")
        }
    }
}
