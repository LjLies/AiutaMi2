// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.graphics.Bitmap
import android.location.Location
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Geo
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Listing
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Service
import io.github.ljlies.aiutami.er.Sort
import io.github.ljlies.aiutami.regions.AltoAdige
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.Lombardia
import io.github.ljlies.aiutami.regions.Regions
import io.github.ljlies.aiutami.regions.Trentino
import io.github.ljlies.aiutami.ui.AboutScreen
import io.github.ljlies.aiutami.ui.AiutaMiTheme
import io.github.ljlies.aiutami.ui.ListScreen
import io.github.ljlies.aiutami.ui.SettingsScreen
import io.github.ljlies.aiutami.ui.Tab
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/** Renders the screens to PNGs for a look and for the store; only when -Pscreenshots=DIR is given. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun onlyIfAsked() = assumeTrue(System.getProperty("screenshots") != null)

    private fun shoot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = false
        compose.setContent { AiutaMiTheme(dark = dark) { Box { content() } } }
        compose.mainClock.advanceTimeBy(1000)
        compose.waitForIdle()
        val file = File(System.getProperty("screenshots")!!, "$name.png").apply { parentFile!!.mkdirs() }
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** As if seen a couple of minutes after the services answered. */
    private fun recent(r: Reading) = r.copy(at = Instant.now().minusSeconds(130))

    private fun state(lat: Double, lon: Double, live: List<Live>, sort: Sort = Sort.CLOSEST, filter: Filter = Filter(), expanded: Int? = null): ListState {
        val readings = live.associate { it.facility.key to recent(it.reading) }
        val all = Catalogue.merge(Catalogue.get(RuntimeEnvironment.getApplication()), live.map { it.facility })
        val entries = Listing.arrange(all.filter { it.placed && filter.shows(it) }.map { f ->
            val region = Regions.of(f)
            Entry(
                f, Geo.distance(lat, lon, f.lat!!, f.lon!!), Geo.bearing(lat, lon, f.lat!!, f.lon!!), readings[f.key],
                if (region == null) Service.NONE else if (f.key in readings) Service.READY else Service.LOADING,
                region?.publisher, region?.website, filter.minor(f), f.key == "lombardia:33700900",
            )
        }, sort, 20).take(30)
        return ListState(
            entries, entries.filter { it.reading != null && it.facility.general }.take(3).map { it.copy(bookmarked = true, suggestion = null) },
            Location("test"), sort, filter, expanded = setOfNotNull(expanded?.let { entries[it].key }), ready = true,
        )
    }

    // Piazza del Duomo, and the station of Trento
    private fun milan(sort: Sort = Sort.CLOSEST, filter: Filter = Filter(), expanded: Int? = null, details: Live? = null) = state(
        45.4642, 9.1900, Lombardia.parseList(fixture("lombardia_milano.json")).map { if (it.facility.key == details?.facility?.key) details else it }, sort, filter, expanded,
    )

    private fun trento(expanded: Int?) = state(46.0720, 11.1195, Trentino.parse(fixture("trentino.json")) + AltoAdige.parse(fixture("altoadige.json")), expanded = expanded)

    @Composable
    private fun List(state: ListState, tab: Tab = Tab.NEARBY, heading: Float? = 25f, scroll: Int = 0) =
        ListScreen(state, tab, true, heading, WindowInsets(0), rememberLazyListState(scroll))

    @Test fun nearby() = shoot("nearby") { List(milan()) }
    @Test fun nearbyDark() = shoot("nearby-dark", dark = true) { List(milan(), scroll = 2) }
    @Test @Config(qualifiers = "it-rIT-w360dp-h740dp-xhdpi")
    fun nearbyItalianSmall() = shoot("nearby-it-small") { List(milan()) }
    @Test fun balance() = shoot("balance") { List(milan(Sort.BALANCE), heading = null) }
    @Test fun pediatric() = shoot("pediatric") { List(milan(filter = Filter(general = false, kinds = setOf(Kind.PEDIATRIC)))) }
    @Test fun trentoOpen() = shoot("trento-open") { List(trento(0)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun trentoItalian() = shoot("altoadige-open-it", dark = true) { List(trento(8), scroll = 9) }
    @Test fun bookmarks() = shoot("bookmarks") { List(milan(), Tab.BOOKMARKS) }
    @Test fun noPermission() = shoot("no-permission") { ListScreen(ListState(ready = true), Tab.NEARBY, false, null, WindowInsets(0)) }
    @Test fun search() = shoot("search") { List(milan().let { s -> s.copy(query = "Milano", entries = s.entries.take(4)) }) }
    @Test fun settings() = shoot("settings") { SettingsScreen(20, {}, {}, {}) }
    @Test fun about() = shoot("about") { AboutScreen {} }
    @Test @Config(qualifiers = "it-rIT-w411dp-h2400dp-xhdpi")
    fun aboutItalian() = shoot("about-it") { AboutScreen {} }
    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.6f)
    fun largeText() = shoot("large-text") { List(milan(), scroll = 1) }

    private val policlinico get() = Lombardia.parseDetail("lombardia:156301", fixture("lombardia_milano_detail.json"))
    @Test fun milanOpen() = shoot("milan-open") { List(milan(expanded = 0, details = policlinico)) }

    // Each in a test of its own: a test has one screen
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store1() = shoot("store/en-US/1") { List(milan()) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store2() = shoot("store/en-US/2") { List(milan(expanded = 0, details = policlinico)) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store3() = shoot("store/en-US/3") { List(milan(Sort.BALANCE)) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store4() = shoot("store/en-US/4", dark = true) { List(trento(5), scroll = 6) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store1Italian() = shoot("store/it-IT/1") { List(milan()) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store2Italian() = shoot("store/it-IT/2") { List(milan(expanded = 0, details = policlinico)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store3Italian() = shoot("store/it-IT/3") { List(milan(Sort.BALANCE)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store4Italian() = shoot("store/it-IT/4", dark = true) { List(trento(5), scroll = 6) }
}
