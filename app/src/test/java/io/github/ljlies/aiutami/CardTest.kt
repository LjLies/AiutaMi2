// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.CardActivity
import io.github.ljlies.aiutami.medical.CardReader
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.MedicalInfo
import io.github.ljlies.aiutami.medical.Scan
import io.github.ljlies.aiutami.medical.Scans
import io.github.ljlies.aiutami.medical.replaced
import io.github.ljlies.aiutami.medical.with
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNfcAdapter
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Health cards of invented people */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class CardTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val file get() = File(app.noBackupFilesDir, "cards")
    private lateinit var hardware: (Context) -> SecretKey

    private val id = "6030123456789008"
    private val anna = HealthCard("ROSSI", "ANNA", "RSSNNA80A41F205X", LocalDate.of(1980, 1, 1), "F", "80380000301234567890", LocalDate.of(2031, 2, 1), mine = true)
    private val ugo = HealthCard("VERDI", "UGO", "VRDGUO50A01F205X", LocalDate.of(1950, 1, 1), "M", "", LocalDate.of(2020, 1, 1))

    @Before
    fun softwareKey() {
        hardware = CardStore.key
        CardStore.key = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
    }

    @After
    fun hardwareKey() { CardStore.key = hardware }

    private fun personal(vararg fields: String) = fields.joinToString("") { "%02X".format(it.length) + it }
        .let { "%06X".format(it.length + 6) + it }.toByteArray(Charsets.ISO_8859_1).copyOf(400)

    private val data = personal("6030", "01022025", "01022031", "ROSSI", "ANNA", "01011980", "F", "", "RSSNNA80A41F205X", "", "F205", "", "", "F205", "VIA ROMA 1", "")

    /** Answers like the cards that were tried: files are selected one step at a time from the root. */
    private fun card(files: Map<Int, ByteArray>, lostAfter: Int = 100): (ByteArray) -> ByteArray {
        var at = 0
        var sent = 0
        return { c ->
            if (sent++ == lostAfter) throw IOException()
            fun status(s: Int) = byteArrayOf((s shr 8).toByte(), s.toByte())
            val p = (c[2].toInt() and 0xFF shl 8) or (c[3].toInt() and 0xFF)
            when (c[1].toInt() and 0xFF) {
                0xA4 -> {
                    at = (c[5].toInt() and 0xFF shl 8) or (c[6].toInt() and 0xFF)
                    status(if (at in files || at in listOf(0x3F00, 0x1000, 0x1100)) 0x9000 else 0x6A82)
                }
                0xB0 -> files.getValue(at).let { it.copyOfRange(p, minOf(it.size, p + (c[4].toInt() and 0xFF))) } + status(0x9000)
                else -> throw AssertionError("Only reading: " + c.joinToString(" "))
            }
        }
    }

    @Test
    fun reads() {
        val files = mapOf(0x1003 to id.toByteArray(), 0x1102 to data)
        assertEquals(anna.copy(mine = false), CardReader.read(card(files)))
        // Long names, in more than one piece
        val long = "MARIA ANTONIETTA".padEnd(86, 'A')
        val more = personal("6030", "01022025", "01022031", "B".repeat(80), long, "01011980", "F", "", "RSSNNA80A41F205X", "", "", "", "", "", "", "")
        assertEquals(long, CardReader.read(card(files + (0x1102 to more))).name)
        assertThrows(IOException::class.java) { CardReader.read(card(files, lostAfter = 5)) }
        assertThrows("a bank card", CardReader.NotAHealthCard::class.java) { CardReader.read(card(emptyMap())) }
        assertThrows("blank", CardReader.NotAHealthCard::class.java) { CardReader.read(card(files + (0x1102 to ByteArray(400)))) }
    }

    @Test
    fun printedNumber() {
        val number = HealthCard.printedNumber(id)
        assertEquals(20, number.length)
        assertEquals("8038000" + id.substring(1, 13), number.dropLast(1))
        // Luhn's sum, all the digits included
        assertEquals(0, number.reversed().mapIndexed { i, c -> (c - '0').let { if (i % 2 == 1) (it * 2).let { d -> d / 10 + d % 10 } else it } }.sum() % 10)
        for (other in listOf("6030123456789009", "5030123456789008", "", "603012345678900X")) assertEquals("", HealthCard.printedNumber(other))
    }

    @Test
    fun kept() {
        val store = CardStore(app)
        assertEquals(emptyList<HealthCard>(), store.load())
        val all = listOf(anna.copy(doctor = "Dott. Bianchi", doctorPhone = "02 1234", doctorPhone2 = "333 1234"), ugo)
        assertTrue(store.save(all))
        assertEquals(all, CardStore(app).load())
        val saved = String(file.readBytes(), Charsets.ISO_8859_1)
        for (word in listOf("ROSSI", anna.taxCode, "Bianchi")) assertFalse(word in saved)
        // With another key, as if the phone had lost it
        CardStore.key = { SecretKeySpec(ByteArray(32) { 8 }, "AES") }
        assertNull(store.load())
        assertTrue(store.any)
        store.save(emptyList())
        assertFalse(store.any)
    }

    /** Before the doctor could have a second number */
    @Test
    fun savedByFirstVersions() {
        val before = anna.copy(doctorPhone = "02 1234")
        assertEquals(listOf(before), HealthCard.parse(HealthCard.format(listOf(before)).replace(",\"doctorPhone2\":\"\"", "").also { assertFalse("doctorPhone2" in it) }))
    }

    @Test
    fun scannedAgain() {
        val before = listOf(anna.copy(doctor = "Bianchi"), ugo)
        val renewed = anna.copy(mine = false, expires = LocalDate.of(2037, 1, 1))
        assertEquals(listOf(renewed.copy(mine = true, doctor = "Bianchi"), ugo), before.with(renewed))
        assertEquals("only one owner", listOf(false, true), before.replaced(ugo, ugo.copy(mine = true)).map { it.mine })
        assertEquals(listOf(false, true), listOf(anna).with(ugo.copy(mine = true)).map { it.mine })
    }

    /** Told while asking for the location; then, once a card has been read, where it is. */
    @Test
    fun advertised() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        shadowOf(NfcAdapter.getDefaultAdapter(app)).setEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Scan your health card too")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Allow location").assertIsDisplayed()
            scenario.scans { it.add(anna) }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("find it again in Settings", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        }
    }

    private fun trial() = Robolectric.buildService(ArrivalService::class.java).create().also {
        ArrivalService.tryOut(app)
        it.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ArrivalService.TRIAL_MS + 100))
        waitUntil { shadowOf(it.get()).lastForegroundNotificationId == ArrivalService.ARRIVED_ID }
    }

    private fun waitUntil(what: () -> Boolean) {
        for (i in 1..200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (what()) return
            Thread.sleep(10)
        }
        throw AssertionError("Not in time")
    }

    /** What the notification shows, unfolded */
    private fun texts(service: ArrivalService): List<String> {
        fun visible(v: View): List<String> = when {
            v.visibility != View.VISIBLE -> emptyList()
            v is ViewGroup -> (0 until v.childCount).flatMap { visible(v.getChildAt(it)) }
            else -> listOf((v as TextView).text.toString())
        }
        @Suppress("DEPRECATION")
        return visible(shadowOf(service).lastForegroundNotification.bigContentView.apply(app, null))
    }

    /** Trying out doesn't show the real card, as it asks for no unlocking. */
    @Test
    fun onTrial() {
        CardStore(app).save(listOf(ugo, anna))
        val service = trial()
        assertTrue(ArrivalService.EXAMPLE.taxCode in texts(service.get()))
        assertFalse(anna.taxCode in texts(service.get()))
        assertEquals(CardActivity::class.java.name, shadowOf(shadowOf(service.get()).lastForegroundNotification.contentIntent).savedIntent.component!!.className)
        service.destroy()
    }

    @Test
    fun nobodysCard() {
        CardStore(app).save(listOf(ugo))
        val service = trial()
        assertNull(ArrivalService.card.value)
        assertFalse(ugo.taxCode in texts(service.get()))
        assertTrue("Mostra i dati medici" in texts(service.get()))
        service.destroy()
    }

    private fun installMedicalInfo() {
        val name = ComponentName("com.android.emergency", "com.android.emergency.view.ViewInfoActivity")
        shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
            packageName = name.packageName
            this.name = name.className
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = name.packageName; flags = ApplicationInfo.FLAG_SYSTEM }
        })
        shadowOf(app.packageManager).addIntentFilterForActivity(name, IntentFilter(MedicalInfo.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    /** The page is in Italian even if the app isn't, and closes once it's over. */
    @Test
    @Config(sdk = [30, 35])
    fun cardPage() {
        CardStore(app).save(listOf(ugo, anna))
        // The library's own, for receivers before Android 13: on a phone it's granted with the manifest
        shadowOf(app).grantPermissions(app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val service = trial()
        ActivityScenario.launch<CardActivity>(CardActivity.intent(app)).use { scenario ->
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(ArrivalService.EXAMPLE.taxCode)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Per il personale sanitario").assertIsDisplayed()
            installMedicalInfo()
            compose.onNodeWithText("Dati medici").performClick()
            compose.waitForIdle()
            val info = shadowOf(app).nextStartedActivity
            assertEquals("com.android.emergency", info.component!!.packageName)
            assertTrue("nothing else under it", info.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
            scenario.onActivity { assertFalse("still there when that closes", it.isFinishing) }
            assertTrue(compose.onAllNodesWithText(anna.taxCode).fetchSemanticsNodes().isEmpty())
            service.destroy()
            shadowOf(Looper.getMainLooper()).idle()
            scenario.onActivity { assertTrue(it.isFinishing) }
        }
    }

    /** Nothing opens it elsewhere. */
    @Test
    fun notAtTheHospital() {
        CardStore(app).save(listOf(anna))
        ActivityScenario.launch<CardActivity>(CardActivity.intent(app)).use { assertEquals(Lifecycle.State.DESTROYED, it.state) }
    }

    private fun openCards() {
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("112 Emergency", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("112 Emergency").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Health cards")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Health cards").performClick()
    }

    /** Before Android 11 another screen asks; from then on Android's own prompt, above this one. */
    @Test
    @Config(sdk = [29, 35])
    fun lockedInTheApp() {
        CardStore(app).save(listOf(anna))
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsKeyguardSecure(true)
        ActivityScenario.launch(MainActivity::class.java).use {
            openCards()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Unlock")).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(compose.onAllNodesWithText(anna.taxCode).fetchSemanticsNodes().isEmpty())
            assertEquals("asked at once", Build.VERSION.SDK_INT < 30, shadowOf(app).nextStartedActivity != null)
        }
    }

    /** Reaching for the fingerprint sensor would move the card. */
    @Test
    @Config(sdk = [29])
    fun readBeforeUnlocking() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        shadowOf(NfcAdapter.getDefaultAdapter(app)).setEnabled(true)
        CardStore(app).save(listOf(anna))
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsKeyguardSecure(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.scans {
                it.state.value = Scan.READING
                it.wanted.value = true
            }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Reading", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            assertNull(shadowOf(app).nextStartedActivity)
            scenario.scans {
                it.add(ugo)
                it.state.value = Scan.WAITING
            }
            compose.waitForIdle()
            assertNotNull(shadowOf(app).nextStartedActivity)
            assertNull("asked once", shadowOf(app).nextStartedActivity)
            // Another one before unlocking: both are kept
            scenario.scans { it.add(anna) }
            compose.waitForIdle()
            assertNotNull("asked again", shadowOf(app).nextStartedActivity)
            assertEquals(listOf(ugo, anna), scenario.scans { it.cards.value })
        }
    }

    @Test
    fun shownInTheApp() {
        CardStore(app).save(listOf(anna))
        ActivityScenario.launch(MainActivity::class.java).use {
            openCards()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText(anna.taxCode)).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(anna.number).assertIsDisplayed()
        }
    }

    private fun <T> ActivityScenario<MainActivity>.scans(use: (Scans) -> T): T {
        var result: T? = null
        onActivity { result = use(ViewModelProvider(it)[Scans::class.java]) }
        return result!!
    }

    /** A card held to the phone on any screen, of somebody already there and then of somebody new */
    @Test
    fun heldToThePhone() {
        CardStore(app).save(listOf(anna.copy(expires = null)))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.scans { it.add(anna.copy(mine = false)) }
            compose.waitUntil(10_000) { CardStore(app).load() == listOf(anna) }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText(anna.taxCode)).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(scenario.scans { it.cards.value }.isEmpty())
        }
    }

    /** One after the other, quicker than they're saved, whatever the time that the keystore takes */
    @Test
    fun twoAtOnce() = repeat(12) { round ->
        CardStore.key = {
            Thread.sleep(round * 3L)
            SecretKeySpec(ByteArray(32) { 7 }, "AES")
        }
        CardStore(app).save(listOf(anna.copy(expires = null), ugo.copy(expires = null)))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.scans {
                it.add(anna)
                it.add(ugo)
            }
            compose.waitUntil(10_000) { CardStore(app).load() == listOf(anna, ugo) }
            assertTrue(scenario.scans { it.cards.value }.isEmpty())
        }
    }

    @Test
    fun openedByACard() {
        val intent = Intent(app, MainActivity::class.java).setAction(NfcAdapter.ACTION_TECH_DISCOVERED)
            .putExtra(NfcAdapter.EXTRA_TAG, ShadowNfcAdapter.createMockTag())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }
            // Not a chip card at all
            compose.waitUntil(10_000) { scenario.scans { it.state.value } == Scan.OTHER_CARD }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("Health cards")).fetchSemanticsNodes().isNotEmpty() }
            scenario.onActivity { assertEquals("not again", Intent.ACTION_MAIN, it.intent.action) }
        }
        assertTrue(app.packageManager.queryIntentActivities(Intent(NfcAdapter.ACTION_TECH_DISCOVERED), 0).any { it.activityInfo.name == MainActivity::class.java.name })
    }
}
