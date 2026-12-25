// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Intent
import android.app.PendingIntent
import android.graphics.Bitmap
import android.location.Location
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Geo
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Listing
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Service
import io.github.ljlies.aiutami.er.Sort
import io.github.ljlies.aiutami.regions.Abruzzo
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.Scan
import io.github.ljlies.aiutami.regions.AltoAdige
import io.github.ljlies.aiutami.regions.Friuli
import io.github.ljlies.aiutami.regions.Live
import io.github.ljlies.aiutami.regions.Lazio
import io.github.ljlies.aiutami.regions.Lombardia
import io.github.ljlies.aiutami.regions.Regions
import io.github.ljlies.aiutami.regions.Trentino
import io.github.ljlies.aiutami.ui.ArrivedCard
import io.github.ljlies.aiutami.ui.AboutScreen
import io.github.ljlies.aiutami.ui.AiutaMiTheme
import io.github.ljlies.aiutami.ui.ArrivalSettings
import io.github.ljlies.aiutami.ui.CardList
import io.github.ljlies.aiutami.ui.EmergencyScreen
import io.github.ljlies.aiutami.ui.ListScreen
import io.github.ljlies.aiutami.ui.SettingsScreen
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
import java.time.LocalDate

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
        val entries = Listing.arrange(Listing.nearby(all.filter { it.placed && filter.shows(it) }.map { f ->
            val region = Regions.of(f)
            Entry(
                f, Geo.distance(lat, lon, f.lat!!, f.lon!!), Geo.bearing(lat, lon, f.lat!!, f.lon!!), readings[f.key],
                if (region == null) Service.NONE else if (f.key in readings) Service.READY else Service.LOADING,
                region?.publisher, region?.website, filter.minor(f), f.key == "lombardia:33700900",
            )
        }), sort, 10)
        return ListState(
            entries, location = Location("test"), sort = sort, filter = filter, expanded = setOfNotNull(expanded?.let { entries[it].key }), ready = true,
        )
    }

    // Piazza del Duomo, and the station of Trento
    private fun milan(sort: Sort = Sort.CLOSEST, filter: Filter = Filter(), expanded: Int? = null, details: Live? = null) = state(
        45.4642, 9.1900, Lombardia.parseList(fixture("lombardia_milano.json")).map { if (it.facility.key == details?.facility?.key) details else it }, sort, filter, expanded,
    )

    private fun trento(expanded: Int?) = state(46.0720, 11.1195, Trentino.parse(fixture("trentino.json")) + AltoAdige.parse(fixture("altoadige.json")), expanded = expanded)

    @Composable
    private fun List(state: ListState, heading: Float? = 25f, scroll: Int = 0) =
        ListScreen(state, true, heading, rememberLazyListState(scroll))

    private fun rome(expanded: Int? = null, sort: Sort = Sort.CLOSEST) = state(41.9028, 12.4964, Lazio.parse(fixture("lazio.json")), sort, expanded = expanded)
    /** As after some hours without an answer */
    private fun old(s: ListState) = s.copy(silent = listOf("Regione Lombardia"), entries = s.entries.mapIndexed { i, e ->
        e.copy(service = Service.FAILED, reading = e.reading?.takeIf { i != 2 }?.copy(at = Instant.now().minusSeconds(if (i == 0) 2 * 3600L + 60 else 5 * 3600L)), suggestion = null)
    })
    private fun saved(s: ListState) = s.copy(saved = true, entries = s.entries.filter { it.reading != null && it.facility.general }.take(3).map { it.copy(bookmarked = true, suggestion = null) })

    @Test fun nearby() = shoot("nearby") { List(milan()) }
    @Test fun nearbyDark() = shoot("nearby-dark", dark = true) { List(milan(), scroll = 2) }
    @Test @Config(qualifiers = "it-rIT-w360dp-h740dp-xhdpi")
    fun nearbyItalianSmall() = shoot("nearby-it-small") { List(milan()) }
    @Test fun balance() = shoot("balance") { List(milan(Sort.BALANCE), heading = null) }
    @Test fun pediatric() = shoot("pediatric") { List(milan(filter = Filter(general = false, kinds = setOf(Kind.PEDIATRIC)))) }
    /** As drawn by the app; the system puts its own header above and the button to repeat below */
    @Test @Config(qualifiers = "it-rIT-w360dp-h400dp-xhdpi")
    fun notification() = shoot("notification") {
        Column(Modifier.background(Color.White).padding(16.dp), Arrangement.spacedBy(24.dp)) {
            for (l in listOf(R.layout.arrived_small, R.layout.arrived_big)) AndroidView({ ArrivalService.arrivedViews(it, l).apply(it, null) })
        }
    }
    @Test @Config(qualifiers = "it-rIT-w360dp-h740dp-xhdpi")
    fun arrivedList() = shoot("arrived-list") { List(milan().copy(arrived = true)) }
    @Test fun medicalInfoAsked() = shoot("medical-info-asked") { List(rome(0).let { it.copy(destination = it.entries[0].key) }) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun settingsArrival() = shoot("settings-arrival") { SettingsScreen(Balance.AUTOMATIC, {}, {}, {}, ArrivalSettings(Patient.ASK, {}) {}) }
    private val cards = listOf(
        HealthCard("ROSSI", "MARIA", "RSSMRA80A41F205X", LocalDate.of(1980, 1, 1), "F", "80380000301234567890", LocalDate.of(2031, 2, 1), true, "Dott. Bianchi", "02 1234567", "333 1234567"),
        HealthCard("VERDI", "UGO", "VRDGUO50A01F205X", LocalDate.of(1950, 1, 1), "M", "80380000309876543210", LocalDate.of(2024, 2, 1)),
    )
    @Test @Config(qualifiers = "it-rIT-w360dp-h1100dp-xhdpi")
    fun cardsItalian() = shoot("cards-it") { CardList(cards, false, false, true, true, Scan.WAITING, {}, first = true) }
    @Test fun cardsNone() = shoot("cards-none") { CardList(emptyList(), false, false, true, true, Scan.WAITING, {}) }
    @Test @Config(qualifiers = "it-rIT-w360dp-h700dp-xhdpi")
    fun notificationCard() = shoot("notification-card") {
        Column(Modifier.background(Color.White).padding(16.dp), Arrangement.spacedBy(24.dp)) {
            for (card in listOf(null, cards[0])) for (l in listOf(R.layout.arrived_small, R.layout.arrived_big)) AndroidView({
                ArrivalService.arrivedViews(it, l, PendingIntent.getService(it, 0, Intent(), PendingIntent.FLAG_IMMUTABLE), card).apply(it, null)
                // What a narrow phone leaves beside the icon and the arrow
            }, Modifier.width(if (l == R.layout.arrived_small) 240.dp else 270.dp))
        }
    }
    @Test @Config(qualifiers = "it-rIT-w360dp-h740dp-xhdpi")
    fun cardArrived() = shoot("card-arrived") { ArrivedCard(cards[0], false) {} }
    @Test fun trentoOpen() = shoot("trento-open") { List(trento(0)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xhdpi")
    fun trentoItalian() = shoot("altoadige-open-it", dark = true) { List(trento(8), scroll = 8) }
    /** Two websites on a narrow phone */
    @Test @Config(qualifiers = "it-rIT-w360dp-h1000dp-xhdpi")
    fun trentoItalianSmall() = shoot("trento-open-it-small") { List(trento(0)) }
    @Test fun bookmarks() = shoot("bookmarks") { List(saved(milan())) }
    @Test fun noPermission() = shoot("no-permission") { ListScreen(ListState(ready = true), false, null, cardScan = Scan.WAITING) }
    @Test fun search() = shoot("search") { List(milan().let { s -> s.copy(query = "Milano", entries = s.entries.take(4)) }) }
    @Test fun settings() = shoot("settings") { SettingsScreen(Balance.AUTOMATIC, {}, {}, {}) }
    @Test fun romeOpen() = shoot("rome-open") { List(rome(0)) }
    @Test @Config(qualifiers = "it-rIT-w360dp-h740dp-xhdpi")
    fun romeItalian() = shoot("rome-it") { List(rome()) }
    /** Through another site: Udine */
    @Test fun abruzzoOpen() = shoot("abruzzo-open") {
        List(state(42.3498, 13.3995, Abruzzo.LAquila.parse(fixture("laquila.json")), expanded = 0))
    }

    @Test fun friuliOpen() = shoot("friuli-open") {
        List(state(46.0637, 13.2360, Friuli.parse(fixture("friuli.json")), expanded = 0))
    }
    @Test fun outdated() = shoot("outdated") { List(old(milan())) }
    /** Not recent, but not too old yet; and the end of the list, with a bookmark that the filter leaves out */
    @Test fun end() = shoot("end") {
        val s = milan(filter = Filter(special = false))
        val aged = s.entries.map { it.copy(reading = it.reading?.copy(at = Instant.now().minusSeconds(3600), aging = 45)) }
        val other = milan().entries.first { it.minor && it.reading != null }.copy(bookmarked = true)
        List(s.copy(entries = aged + other, further = true), scroll = aged.size)
    }
    @Test @Config(qualifiers = "it-rIT-w411dp-h1500dp-xhdpi")
    fun emergencyItalian() = shoot("emergency-it") { EmergencyScreen(onBack = {}) }
    @Test fun emergency() = shoot("emergency", dark = true) { EmergencyScreen(onBack = {}) }
    @Test fun about() = shoot("about") { AboutScreen {} }
    @Test @Config(qualifiers = "it-rIT-w411dp-h2400dp-xhdpi")
    fun aboutItalian() = shoot("about-it") { AboutScreen {} }
    @Test @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.6f)
    fun largeText() = shoot("large-text") { List(milan(), scroll = 1) }

    private val policlinico get() = Lombardia.parseDetail("lombardia:156301", fixture("lombardia_milano_detail.json"))
    @Test fun milanOpen() = shoot("milan-open") { List(milan(expanded = 0, details = policlinico)) }

    // Each in a test of its own: a test has one screen
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store1() = shoot("store/en-US/1") { List(rome()) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store2() = shoot("store/en-US/2") { List(rome(0)) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store3() = shoot("store/en-US/3") { List(rome(sort = Sort.BALANCE)) }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun store4() = shoot("store/en-US/4", dark = true) { List(milan(expanded = 0, details = policlinico)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store1Italian() = shoot("store/it-IT/1") { List(rome()) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store2Italian() = shoot("store/it-IT/2") { List(rome(0)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store3Italian() = shoot("store/it-IT/3") { List(rome(sort = Sort.BALANCE)) }
    @Test @Config(qualifiers = "it-rIT-w411dp-h891dp-xxhdpi") fun store4Italian() = shoot("store/it-IT/4", dark = true) { List(milan(expanded = 0, details = policlinico)) }
}
