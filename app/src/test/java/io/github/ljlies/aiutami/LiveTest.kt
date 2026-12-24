// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.WebHttp
import io.github.ljlies.aiutami.regions.Backup
import io.github.ljlies.aiutami.regions.Regions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant

/** Asks the real services, to see if they still answer as expected; only when -Plive is given. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [35])
class LiveTest(private val id: String) {
    @Test
    fun answers() {
        assumeTrue(System.getProperty("live") != null)
        val region = Regions.all.first { it.id == id }
        val known = Catalogue.get(ApplicationProvider.getApplicationContext<Context>()).filter { it.source == id }
        val live = region.fetch(known, WebHttp)
        val now = Instant.now()
        println("$id: ${live.size} of ${known.size}, ${live.count { it.reading.crowding != null }} with crowding, ${live.count { it.reading.stale(now) }} stale")
        println("  not in the catalogue: " + live.filter { l -> known.none { it.key == l.facility.key } }.map { it.facility.key + " " + it.facility.lat })
        println("  only in the catalogue: " + known.filter { k -> live.none { it.facility.key == k.key } }.map { it.key })
        assertTrue(live.isNotEmpty() && live.all { it.reading.crowding != null || it.reading.at != null || !it.facility.general })
        if (region.hasDetails) {
            val d = region.details(live.first().facility.key, WebHttp)
            println("  $d")
            assertTrue(d.reading.counts.isNotEmpty())
        }
    }

    /** What the backup says, next to the service itself: the keys must be those of the same places. */
    @Test
    fun backup() {
        assumeTrue(System.getProperty("live") != null)
        val region = Regions.all.first { it.id == id }
        assumeTrue(Backup.covers(region))
        val known = Catalogue.get(ApplicationProvider.getApplicationContext<Context>()).filter { it.source == id }
        val own = runCatching { region.fetch(known, WebHttp) }.getOrDefault(emptyList()).associateBy { it.facility.key }
        var json = ""
        Backup.reset()
        val live = Backup.fetch(region, known) { q -> if ("prontosoccorsi.it" in q.url) WebHttp.send(q).also { json = it } else throw IOException("down") }
        Backup.reset()
        println("$id backup: ${live.size} of ${known.size}, ${live.count { it.reading.stale(Instant.now()) }} stale")
        for (l in live) {
            val o = own[l.facility.key]?.reading
            println("  ${l.facility.key}: ${l.reading.waiting}/${l.reading.total} ${l.reading.crowding?.load} instead of ${o?.waiting}/${o?.total} ${o?.crowding?.load}  ${l.reading.counts.map { it.waiting to it.treated }}")
        }
        assertEquals(emptyList<String>(), live.map { it.facility.key }.filter { k -> known.none { it.key == k } })
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun regions() = Regions.all.map { arrayOf(it.id) }
    }
}
