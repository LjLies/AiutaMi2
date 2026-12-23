// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.location.Location
import android.location.LocationManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Geo
import io.github.ljlies.aiutami.er.WebHttp
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.MedicalInfo
import io.github.ljlies.aiutami.regions.Backup
import io.github.ljlies.aiutami.regions.Lombardia
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The whole app, in the middle of Milan, with a service that answers what Lombardy's did. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        Lombardia.client = "test"
        Backup.reset()
        WebHttp.current = io.github.ljlies.aiutami.er.Http { q ->
            when {
                "token" in q.url -> """{"access_token":"t","expires_in":1611}"""
                "lista" in q.url -> recent(fixture("lombardia_milano.json"))
                "156301" in q.body.orEmpty() -> recent(fixture("lombardia_milano_detail.json"))
                else -> throw IOException("no network in tests")
            }
        }
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val lm = app.getSystemService(LocationManager::class.java)
        shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        shadowOf(lm).setLastKnownLocation(LocationManager.GPS_PROVIDER, Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 45.4642
            longitude = 9.19
            accuracy = 5f
            time = System.currentTimeMillis()
        })
    }

    /** With the time of now: figures some hours old are shown as such, without the index. */
    private fun recent(json: String) =
        json.replace(Regex("(\"ultimoAgg\": \")[^\"]*"), "$1" + LocalDateTime.now(ZoneId.of("Europe/Rome")).withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + ".000Z")

    /**
     * Where the app keeps its settings. Each test gets an Application of its own, but view models
     * keep the first one that there was, in a static variable.
     */
    private lateinit var kept: Application

    private lateinit var back: () -> Unit
    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun run(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        this.scenario = scenario
        back = { scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } }
        scenario.onActivity { kept = ViewModelProvider(it)[AppViewModel::class.java].getApplication() }
        test()
    }

    @After
    fun tearDown() {
        WebHttp.current = WebHttp
        Lombardia.client = BuildConfig.LOMBARDY_CLIENT
        if (::kept.isInitialized) kept.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** The list is worked out in the background. */
    private fun waitFor(what: SemanticsMatcher) = compose.waitUntil(20_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
    /** The list keeps some cards that have scrolled away, and those may come last, so it goes by the position. */
    private fun lowestSuggestion() = compose.onAllNodesWithText("Less crowded", substring = true).let { all ->
        all[all.fetchSemanticsNodes().let { nodes -> nodes.indices.maxBy { nodes[it].boundsInRoot.top } }]
    }
    private fun waitFor(text: String) = waitFor(hasText(text, substring = true))

    @Test
    fun nearbyToNavigation() {
        run {
            waitFor("157%")
            // How many are waiting is there before opening it, and the same afterwards
            waitFor("11 waiting")
            compose.onNodeWithText("Policlinico Milano").performClick()
            waitFor("Orange: urgent")
            compose.onNodeWithText("11 waiting").assertExists()

            compose.onNodeWithContentDescription("Navigate to Policlinico Milano").performClick()
            val intent = shadowOf(app).nextStartedActivity
            // So does the address
            compose.onNodeWithText("Milano (MI)", substring = true).performClick()
            assertEquals(intent.dataString, shadowOf(app).nextStartedActivity.dataString)
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("geo:45.459225,9.196419?q=45.459225,9.196419(Policlinico%20Milano)", intent.dataString)
        }
    }

    @Test
    fun searchAndBookmark() {
        run {
            waitFor("157%")
            compose.onNodeWithContentDescription("Search emergency rooms").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("cardarelli napoli")
            waitFor("Cardarelli")
            compose.onNodeWithText("cardarelli napoli").assertExists()
            waitFor(hasContentDescription("Add to bookmarks"))
            compose.onNodeWithContentDescription("Add to bookmarks").performClick()
            waitFor(hasContentDescription("Remove from bookmarks"))
            compose.onNodeWithContentDescription("Close search").performClick()
            waitFor("Bookmarks")
            compose.onNodeWithText("Bookmarks").performClick()
            waitFor("Cardarelli")
            compose.onNodeWithText("No live data here").assertExists()
        }
        // And it's still there next time
        assertEquals(1, Settings(kept).bookmarks.size)
    }

    /** Far from here, the service is asked all the same; and if it doesn't answer, the card says that, not that there's none. */
    @Test
    fun searchAsksFarServices() {
        val others = WebHttp.current
        WebHttp.current = io.github.ljlies.aiutami.er.Http { q -> if ("sardegnasalute" in q.url) recentSardinia() else others.send(q) }
        run {
            waitFor("157%")
            compose.onNodeWithContentDescription("Search emergency rooms").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("annunziata sassari")
            waitFor("30 waiting")
            compose.onNode(hasSetTextAction()).performTextReplacement("cardarelli campobasso")
            waitFor("No answer")
            compose.onAllNodesWithText("No live data here").assertCountEquals(0)
        }
    }

    private fun recentSardinia() = fixture("sardegna.html").replace(Regex("alle ore [\\d:]+ del [\\d/]+"),
        LocalDateTime.now(ZoneId.of("Europe/Rome")).format(DateTimeFormatter.ofPattern("'alle ore' HH:mm:ss 'del' dd/MM/yyyy")))

    @Test
    fun emergencyNumbers() {
        run {
            waitFor("112 Emergency")
            compose.onNodeWithText("112 Emergency").performClick()
            waitFor("Call 112")
            compose.onNodeWithText("Call 112").performClick()
            val intent = shadowOf(app).nextStartedActivity
            // It only fills in the number: calling is up to the person
            assertEquals(Intent.ACTION_DIAL, intent.action)
            assertEquals("tel:112", intent.dataString)
        }
    }

    @Test
    fun medicalInfoOnArrival() {
        val name = ComponentName("com.android.emergency", "com.android.emergency.view.ViewInfoActivity")
        shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
            packageName = name.packageName
            this.name = name.className
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = name.packageName; flags = ApplicationInfo.FLAG_SYSTEM }
        })
        shadowOf(app.packageManager).addIntentFilterForActivity(name, IntentFilter(MedicalInfo.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        run {
            waitFor("157%")
            compose.onNodeWithText("Policlinico Milano").performClick()
            val go = compose.onNodeWithContentDescription("Navigate to Policlinico Milano")
            go.performClick()
            compose.onNodeWithText("No").performClick()
            assertEquals(Intent.ACTION_VIEW, shadowOf(app).nextStartedActivity.action)
            assertNull(shadowOf(app).nextStartedService)

            go.performClick()
            compose.onNodeWithText("Yes, it's me").performClick()
            compose.waitForIdle()
            assertEquals(ArrivalService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
            assertEquals(Intent.ACTION_VIEW, shadowOf(app).nextStartedActivity.action)

            // An ambulance may go anywhere
            compose.onNodeWithText("112 Emergency").performClick()
            waitFor("Call 112")
            compose.onNodeWithText("Call 112").performClick()
            assertEquals(Intent.ACTION_DIAL, shadowOf(app).nextStartedActivity.action)
            assertNull(shadowOf(app).nextStartedService)
            compose.onNodeWithText("Yes, it's me").performClick()
            compose.waitForIdle()
            assertEquals(ArrivalService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
            assertNull(shadowOf(app).nextStartedActivity)
            back()
            waitFor(hasContentDescription("Settings"))

            compose.onNodeWithContentDescription("Settings").performClick()
            waitFor("Try the medical info on arrival")
            compose.onNodeWithText("Try the medical info on arrival").performClick()
            compose.waitForIdle()
            assertEquals(ArrivalService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        }
    }

    /** The controls make room for the list, and are back at the first scroll up, wherever that is. */
    @Test
    fun controlsComeAndGo() {
        run {
            waitFor("157%")
            val list = compose.onNode(hasScrollToIndexAction())
            compose.onNodeWithText("Best balance").assertIsDisplayed()
            repeat(3) { list.performTouchInput { swipeUp() } }
            compose.onNodeWithText("Best balance").assertIsNotDisplayed()
            compose.onNodeWithText("Policlinico Milano").assertDoesNotExist()
            compose.onNodeWithText("112 Emergency").assertIsDisplayed()
            list.performTouchInput { swipeDown(startY = centerY, endY = centerY + height / 3) }
            compose.onNodeWithText("Best balance").assertIsDisplayed()
            compose.onNodeWithText("Policlinico Milano").assertDoesNotExist()
        }
    }

    /** Even from the end of the list, where there's nowhere to scroll until the card has unfolded. */
    @Test
    fun suggestionLeadsToItsCard() {
        val fresh = WebHttp.current
        lateinit var last: JSONObject
        WebHttp.current = io.github.ljlies.aiutami.er.Http { q ->
            if ("lista" !in q.url) return@Http fresh.send(q)
            val json = JSONObject(fresh.send(q))
            val rooms = json.getJSONArray("output").let { a -> (0 until a.length()).map(a::getJSONObject) }
            fun far(r: JSONObject) = Geo.distance(45.4642, 9.19, r.getString("lat").toDouble(), r.getString("lon").toDouble())
            // All full, but for the last one in the list
            last = rooms.filter { it.getString("nome").endsWith("PS Generale") && far(it) < 10_000 }.maxBy(::far)
            for (r in rooms) r.put("indAff", if (r === last) "10" else "313")
            json.toString()
        }
        run {
            waitFor("157%")
            compose.onNodeWithText("Specialised").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("Paediatric").fetchSemanticsNodes().isEmpty() }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("More distant"))
            val address = hasText(last.getString("indirizzo"), substring = true)
            compose.onAllNodes(address).assertCountEquals(0)
            lowestSuggestion().performClick()
            waitFor(address)
            compose.mainClock.advanceTimeBy(3_000)
            compose.onNode(address).assertIsDisplayed()
            compose.onAllNodesWithText(last.getString("nome").removeSuffix(" PS Generale")).onLast().assertIsDisplayed()
            // Going back leads to the card that suggested it, and the app stays open
            back()
            compose.mainClock.advanceTimeBy(3_000)
            lowestSuggestion().assertIsDisplayed()
        }
    }

    /** Further ones only when asked for, and back to the start. */
    @Test
    fun moreDistantAndBack() {
        run {
            waitFor("157%")
            val list = compose.onNode(hasScrollToIndexAction())
            val end = hasText("These are the emergency rooms within 10 km.")
            list.performScrollToNode(end)
            list.performScrollToNode(hasText("More distant"))
            compose.onNodeWithText("More distant").performClick()
            compose.waitUntil(20_000) { compose.onAllNodes(end).fetchSemanticsNodes().isEmpty() }
            list.performScrollToNode(hasText("Nearby"))
            compose.onNodeWithText("Nearby").performClick()
            waitFor("Policlinico Milano")
            compose.onNodeWithText("Policlinico Milano").assertIsDisplayed()
            compose.onNodeWithText("Best balance").assertIsDisplayed()
            list.performScrollToNode(end)
        }
    }

    /** A bookmarked one doesn't disappear for a filter, and the list for another language stays where it was. */
    @Test
    fun bookmarkOutsideFilter() {
        run {
            waitFor("157%")
            val list = compose.onNode(hasScrollToIndexAction())
            compose.onAllNodesWithContentDescription("Add to bookmarks").onFirst().performClick()
            waitFor(hasContentDescription("Remove from bookmarks"))
            val name = Settings(kept).bookmarks.single().name
            compose.onNodeWithText("General").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("157%").fetchSemanticsNodes().isEmpty() }
            list.performScrollToNode(hasText(name))
            compose.onNodeWithContentDescription("Remove from bookmarks").assertIsDisplayed()
            scenario.recreate()
            waitFor(hasText(name))
            compose.onNodeWithText(name).assertIsDisplayed()
        }
    }

    /** The service stops answering, or its hospitals stop sending: either way it's said. */
    @Test
    fun oldFigures() {
        val fresh = WebHttp.current
        WebHttp.current = io.github.ljlies.aiutami.er.Http { q -> if ("lista" in q.url) fixture("lombardia_milano.json").replace("2026-", "2025-") else fresh.send(q) }
        run { waitFor("Outdated: data from") }
    }

    @Test
    fun noAnswer() {
        WebHttp.current = io.github.ljlies.aiutami.er.Http { throw IOException("no network in tests") }
        run { waitFor("No answer from: Regione Lombardia") }
    }

    @Test
    fun filterAndScroll() {
        run {
            waitFor("157%")
            compose.onNodeWithText("Best balance").performClick()
            waitFor("Distance and crowding together")
            compose.onNodeWithText("Specialised").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("Paediatric").fetchSemanticsNodes().isEmpty() }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("These are the emergency rooms within", substring = true))
        }
        assertEquals(false, Settings(kept).filter.special)
    }
}
