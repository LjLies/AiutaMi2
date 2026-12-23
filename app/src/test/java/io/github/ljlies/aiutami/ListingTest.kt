// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Estimate
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Level
import io.github.ljlies.aiutami.er.Listing
import io.github.ljlies.aiutami.er.LiveStore
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Sort
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.NationalTriage
import io.github.ljlies.aiutami.regions.Region
import io.github.ljlies.aiutami.regions.Regions
import io.github.ljlies.aiutami.ui.navigationUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ListingTest {
    private val general = setOf(Kind.GENERAL)
    private val now = Instant.parse("2026-12-22T15:00:00Z")

    private fun entry(key: String, km: Double, load: Int?, kinds: Set<Kind> = general, open: Boolean = true, at: Instant = now) =
        Entry(Facility(key, key, kinds, 45.0, 9.0), km * 1000, 0.0, Reading(at, load?.let { Crowding(it, "$it") }, open = open))

    @Test
    fun catalogue() {
        val all = Catalogue.get(ApplicationProvider.getApplicationContext<Context>())
        assertTrue("${all.size}", all.size > 600)
        assertEquals(all.size, all.map { it.key }.toSet().size)
        for (f in all) {
            assertTrue(f.key, f.placed && f.lat!! in 35.4..47.1 && f.lon!! in 6.6..18.6)
            assertTrue(f.key, f.name.isNotBlank())
            assertTrue("${f.key} ${f.phone}", f.phone.isEmpty() || f.phone.matches(Regex("(0\\d{1,3}|3\\d\\d|8\\d\\d|1\\d+) \\d{4,9}|1\\d{2,4}")))
            assertTrue("${f.key} ${f.website}", f.website.isEmpty() || f.website.matches(Regex("https?://\\S+")))
            assertEquals(f, Catalogue.parse(Catalogue.format(f)))
        }
        // Most can be called, and found, without a network
        assertTrue(all.count { it.phone.isNotEmpty() } > 400)
        assertTrue(all.count { it.address.isNotEmpty() } > 500)
        // Every live service has its facilities in the catalogue
        for (r in Regions.all) assertTrue(r.id, all.any { it.source == r.id })
    }

    @Test
    fun liveDataWins() {
        val old = Facility("veneto:Old name", "Old name", general, 45.0, 9.0)
        val same = Facility("veneto:B", "B", general, 45.5, 9.5, "Via Roma", "Padova", "PD")
        val osm = Facility("osm:n1", "From the map", general, 45.001, 9.001)
        val eye = Facility("osm:n2", "Eyes", setOf(Kind.EYE), 45.001, 9.001)
        val merged = Catalogue.merge(listOf(old, same, osm, eye), listOf(Facility("veneto:New name", "New name", general, 45.0, 9.0), Facility("veneto:B", "Better", lat = 45.6, lon = 9.6)))
        assertEquals(listOf("veneto:B", "osm:n2", "veneto:New name"), merged.map { it.key })
        assertEquals(Facility("veneto:B", "Better", general, 45.6, 9.6, "Via Roma", "Padova", "PD"), merged[0])
        // What the service doesn't say is kept, also from one that it replaces
        val phoned = same.copy(phone = "049 1", website = "https://b.example")
        assertEquals("049 1" to "https://b.example", Catalogue.merge(listOf(phoned), listOf(Facility("veneto:B", "B")))[0].let { it.phone to it.website })
        assertEquals("049 2", Catalogue.merge(listOf(phoned), listOf(Facility("veneto:B", "B", phone = "049 2")))[0].phone)
        val replaced = Catalogue.merge(listOf(osm.copy(phone = "041 1", address = "Via Po")), listOf(Facility("veneto:C", "C", general, 45.0, 9.0, "Via Adda")))
        assertEquals(listOf(Facility("veneto:C", "C", general, 45.0, 9.0, "Via Adda", phone = "041 1")), replaced)
        // One that the catalogue doesn't know and the service gives no position for
        val lost = Catalogue.merge(listOf(osm), listOf(Facility("toscanasudest:Sansepolcro")))[1]
        assertEquals("Sansepolcro", lost.name)
        assertFalse(lost.placed)
    }

    @Test
    fun bookmarksOutliveKeys() {
        val old = Catalogue.parse("osm:n1\tFrom the map\tGENERAL\t45.0\t9.0\t\tMilano\tMI\t02 1")
        assertEquals("02 1" to "", old.phone to old.website)
        val saved = Facility("osm:n1", "From the map", general, 45.0, 9.0)
        val now = Facility("puglia:7", "Live", general, 45.001, 9.001)
        assertEquals(now, Catalogue.resolve(saved, mapOf(now.key to now)))
        assertEquals(saved, Catalogue.resolve(saved, emptyMap()))
    }

    @Test
    fun suggestsOnlyFurtherOnes() {
        val list = Listing.arrange(listOf(entry("empty", 1.0, 20), entry("full", 2.0, 210), entry("half", 5.0, 120), entry("quiet", 6.0, 30), entry("far", 90.0, 0)), Sort.CLOSEST, 20, now)
        assertEquals(listOf("empty", "full", "half", "quiet", "far"), list.map { it.key })
        assertNull(list[0].suggestion)
        // Not the emptier one that comes before it, nor the one too far away
        assertEquals("quiet", list[1].suggestion!!.key)
        assertEquals("quiet", list[2].suggestion!!.key)
        assertEquals(6000.0, list[1].suggestion!!.metres, 0.01)
        assertNull(list[3].suggestion)
    }

    /** An estimate is too rough to make much of a small difference from a published index. */
    @Test
    fun suggestsAcrossMeasures() {
        fun suggested(load: Int) = Listing.arrange(listOf(
            entry("index", 1.0, 200), entry("estimate", 3.0, null).copy(reading = Reading(now, Crowding(load, null))),
        ), Sort.CLOSEST, 20, now)[0].suggestion?.key
        assertNull(suggested(130))
        assertEquals("estimate", suggested(110))
    }

    @Test
    fun suggestsLikeForLike() {
        val eyes = setOf(Kind.EYE)
        val list = Listing.arrange(listOf(
            entry("full", 1.0, 210), entry("eyes", 2.0, 0, eyes), entry("closed", 2.5, 0, open = false),
            entry("old", 3.0, 0, at = now.minusSeconds(4 * 3600)), entry("unknown", 3.5, null), entry("barely", 4.0, 190),
        ), Sort.CLOSEST, 35, now)
        assertNull(list[0].suggestion)
    }

    @Test
    fun balance() {
        val all = listOf(entry("full", 1.0, 400), entry("unknown", 1.5, null), entry("quiet", 4.0, 10), entry("quiet far", 60.0, 0), entry("closed", 0.5, 0, open = false))
        assertEquals(listOf("quiet", "unknown", "full", "quiet far", "closed"), Listing.arrange(all, Sort.BALANCE, 20, now).map { it.key })
        // A specialised one that wasn't asked for doesn't come first for being empty
        val eyes = entry("eyes", 2.0, 0, setOf(Kind.EYE)).copy(minor = true)
        assertEquals("quiet", Listing.arrange(all + eyes, Sort.BALANCE, 20, now).first().key)
        // Valuing emptiness at next to nothing leaves only distance
        assertEquals(listOf("full", "unknown", "quiet"), Listing.arrange(all, Sort.BALANCE, 1, now).map { it.key }.take(3))
        assertEquals(Balance(20).cost(Balance.Option(5.0, Crowding(400, ""), general)), 25.0, 0.001)
    }

    /** Milan, Crema, and the mountains */
    @Test
    fun worthDependsOnDensity() {
        assertEquals(5, Balance.worth(listOf(3000.0, 1300.0, 1600.0)))
        assertEquals(18, Balance.worth(listOf(500.0, 17_600.0, 16_000.0, 30_000.0)))
        assertEquals(20, Balance.worth(listOf(1000.0, 34_000.0, 60_000.0)))
        assertEquals(20, Balance.worth(listOf(1000.0)))
    }

    /** As many as are of use, wherever one is: a city's within 10 km, the country's nearest ones, never an endless list. */
    @Test
    fun nearbyDependsOnDensity() {
        val eyes = setOf(Kind.EYE)
        fun shown(vararg km: Double) = Listing.nearby(km.mapIndexed { i, d -> entry("$i", d, null) }).size
        assertEquals(12, shown(*DoubleArray(12) { 0.5 * it }, 15.0, 20.0))
        assertEquals(8, shown(*DoubleArray(20) { 5.0 * it }))
        assertEquals(4, shown(20.0, 30.0, 40.0, 59.0, 61.0, 80.0))
        assertEquals(3, shown(50.0, 90.0, 120.0, 130.0))
        assertEquals(1, shown(300.0))
        assertEquals(0, shown())
        assertEquals(Listing.MOST, shown(*DoubleArray(80) { 0.1 * it }))
        // Further ones only when asked for
        val sparse = List(40) { entry("$it", 5.0 * it, null) }
        assertEquals(18, Listing.nearby(sparse, 1).size)
        assertEquals(40, Listing.nearby(sparse, 9).size)
        // Specialised ones that weren't asked for don't make up the number
        val mixed = List(10) { entry("e$it", 11.0 + it, null, eyes).copy(minor = true) } + entry("g1", 12.0, null) + entry("g2", 25.0, null) + entry("g3", 40.0, null)
        assertTrue(Listing.nearby(mixed).any { it.key == "g3" })
    }

    @Test
    fun oldData() {
        fun reading(minutes: Long) = Reading(null, received = now.minusSeconds(minutes * 60))
        assertEquals(listOf(false, true, true), listOf(80L, 100L, 200L).map { reading(it).aged(now) })
        assertEquals(listOf(false, false, true), listOf(80L, 100L, 200L).map { reading(it).stale(now) })
        // Sooner for the services that update every few minutes
        assertTrue(reading(50).copy(aging = 45).aged(now))
        assertTrue(reading(100).copy(aging = 45).stale(now))
        // What the service says goes before when it was received
        assertTrue(Reading(now.minusSeconds(5 * 3600), received = now).stale(now))
        assertFalse(Reading(null).stale(now))
    }

    @Test
    fun filters() {
        val g = Facility("a", kinds = general)
        val p = Facility("b", kinds = setOf(Kind.PEDIATRIC))
        val e = Facility("c", kinds = setOf(Kind.EYE))
        fun shown(f: Filter) = listOf(g, p, e).filter(f::shows).map { it.key + if (f.minor(it)) "-" else "" }
        assertEquals(listOf("a", "b-", "c-"), shown(Filter()))
        assertEquals(listOf("a"), shown(Filter(special = false)))
        assertEquals(listOf("b", "c"), shown(Filter(general = false)))
        assertEquals(listOf("a", "b"), shown(Filter(kinds = setOf(Kind.PEDIATRIC))))
    }

    @Test
    fun orderHeld() {
        val fresh = listOf(entry("c", 1.0, 1), entry("a", 2.0, 1), entry("new", 3.0, 1), entry("b", 4.0, 1))
        assertEquals(listOf("a", "b", "c", "new"), Listing.held(fresh, listOf("a", "b", "c")).map { it.key })
    }

    @Test
    fun search() {
        val f = Facility("a", "Ospedale Niguarda Ca' Granda", municipality = "Cantù", province = "MI")
        assertTrue(Listing.matches(f, "niguarda"))
        assertTrue(Listing.matches(f, "cantu ca granda"))
        assertFalse(Listing.matches(f, "niguarda roma"))
    }

    @Test
    fun estimates() {
        val counts = listOf(Count(NationalTriage.RED, 1, 3), Count(NationalTriage.GREEN, 12, null))
        assertEquals(108, Estimate.of(counts, general)!!.load)
        assertNull(Estimate.of(counts, setOf(Kind.EYE)))
        assertNull(Estimate.of(emptyList(), general))
        assertEquals(listOf(Level.QUIET, Level.CROWDED, Level.CROWDED, Level.VERY_CROWDED, Level.EXTREME), listOf(50, 51, 140, 141, 201).map(Level::of))
        assertEquals(listOf(25, 50, 140, 220, 380), listOf(30.0, 60.0, 150.0, 225.0, 375.0).map { Estimate.scaled(it, 0 to 0, 60 to 50, 150 to 140, 300 to 300) })
    }

    @Test
    fun navigation() {
        val f = Facility("a", "Ospedale (Civile) & figli", lat = 45.1, lon = 9.2)
        assertEquals("geo:45.1,9.2?q=45.1,9.2(Ospedale%20(Civile)%20%26%20figli)", navigationUri(f).toString())
        assertEquals("geo:0,0?q=Sansepolcro", navigationUri(Facility("b", "Sansepolcro")).toString())
    }

    private class Fake : Region {
        override val id = "fake"
        override val publisher = ""
        override val website = ""
        override val hasDetails = true
        var requests = 0
        var broken = false
        override fun fetch(wanted: List<Facility>, http: Http): List<Live> {
            requests++
            if (broken) throw IOException("down")
            return listOf(Live(Facility("fake:1", "One"), Reading(Instant.ofEpochSecond(100L * requests), Crowding(10 * requests, ""))))
        }
        override fun details(key: String, http: Http) = Live(
            Facility(key, "One", phone = "112"), Reading(Instant.ofEpochSecond(150), Crowding(15, ""), listOf(Count(NationalTriage.RED, 1, 2))),
        )
    }

    @Test
    fun storeAsksOnlyWhenDue() {
        var time = 1_000_000L
        val store = LiveStore(CoroutineScope(Dispatchers.Unconfined), { "" }, { time })
        val region = Fake()
        val one = listOf(Facility("fake:1"))
        store.refresh(region, one)
        store.refresh(region, one)
        assertEquals(1, region.requests)
        store.details(region, "fake:1")
        // The details are the newer ones here
        assertEquals(15, store.data.value.reading("fake:1")!!.crowding!!.load)
        time += LiveStore.MAX_AGE
        store.refresh(region, one)
        // And now the list, but the people counted by the details stay
        val r = store.data.value.reading("fake:1")!!
        assertEquals(20, r.crowding!!.load)
        assertEquals(3, r.total)
        assertEquals("112", store.data.value.facilities["fake:1"]!!.phone)
        // A failure keeps what was known, and is tried again sooner
        region.broken = true
        time += LiveStore.MAX_AGE
        store.refresh(region, one)
        assertEquals(setOf("fake:1"), store.data.value.failed)
        assertNotNull(store.data.value.reading("fake:1"))
        region.broken = false
        time += 31_000
        store.refresh(region, one)
        assertEquals(4, region.requests)
        assertTrue(store.data.value.failed.isEmpty() && store.data.value.loading.isEmpty())
    }
}
