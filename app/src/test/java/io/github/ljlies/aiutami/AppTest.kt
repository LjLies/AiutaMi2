// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.WebHttp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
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
        // Without its credentials the build leaves Lombardy's service out
        assumeTrue(BuildConfig.LOMBARDY_CLIENT.isNotEmpty())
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

    private fun run(test: () -> Unit) = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
        scenario.onActivity { kept = ViewModelProvider(it)[AppViewModel::class.java].getApplication() }
        test()
    }

    @After
    fun tearDown() {
        WebHttp.current = WebHttp
        if (::kept.isInitialized) kept.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** The list is worked out in the background. */
    private fun waitFor(what: SemanticsMatcher) = compose.waitUntil(20_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
    private fun waitFor(text: String) = waitFor(hasText(text, substring = true))

    @Test
    fun nearbyToNavigation() {
        run {
            waitFor("index 313")
            // Unfolded, it asks for the people by code
            compose.onNodeWithText("Policlinico Milano").performClick()
            waitFor("11 people waiting")
            compose.onNodeWithText("Orange: urgent").assertExists()

            compose.onNodeWithContentDescription("Navigate to Policlinico Milano").performClick()
            val intent = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals("geo:45.459225,9.196419?q=45.459225,9.196419(Policlinico%20Milano)", intent.dataString)
        }
    }

    @Test
    fun searchAndBookmark() {
        run {
            waitFor("index 313")
            compose.onNodeWithContentDescription("Search emergency rooms").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("cardarelli napoli")
            waitFor("Cardarelli")
            compose.onNodeWithText("cardarelli napoli").assertExists()
            waitFor(hasContentDescription("Add to bookmarks"))
            compose.onNodeWithContentDescription("Add to bookmarks").performClick()
            waitFor(hasContentDescription("Remove from bookmarks"))
            compose.onNodeWithText("Bookmarks").performClick()
            waitFor("Cardarelli")
            compose.onNodeWithText("No live data here").assertExists()
        }
        // And it's still there next time
        assertEquals(1, Settings(kept).bookmarks.size)
    }

    @Test
    fun filterAndScroll() {
        run {
            waitFor("index 313")
            compose.onNodeWithText("Best balance").performClick()
            waitFor("Travel time and crowding together")
            compose.onNodeWithText("Specialised").performClick()
            compose.waitUntil(20_000) { compose.onAllNodesWithText("Paediatric").fetchSemanticsNodes().isEmpty() }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Niguarda", substring = true))
        }
        assertEquals(false, Settings(kept).filter.special)
    }
}
