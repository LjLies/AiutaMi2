// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.WebHttp
import io.github.ljlies.aiutami.regions.Regions
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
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

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun regions() = Regions.all.map { arrayOf(it.id) }
    }
}
