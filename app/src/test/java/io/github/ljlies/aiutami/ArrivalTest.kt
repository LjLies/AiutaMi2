// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import org.junit.Assert.assertSame
import android.widget.TextView
import android.view.View
import android.Manifest
import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.os.Looper
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Arrival
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.CardActivity
import io.github.ljlies.aiutami.medical.CardShown
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.MedicalInfo
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArrivalTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val hospital = Facility("test:1", "Policlinico", setOf(Kind.GENERAL), 45.459225, 9.196419, "", "Milano", "MI", "")
    private val other = hospital.copy(key = "test:2", lat = hospital.lat!! + 5_000 / 111_195.0)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun quiet() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0)
        // Another app is on screen
        shadowOf(app.getSystemService(ActivityManager::class.java)).setProcesses(listOf(RunningAppProcessInfo(app.packageName, Process.myPid(), null).apply {
            uid = Process.myUid()
            importance = RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        }))
    }

    /** So many metres north of the hospital */
    private fun at(metres: Double, accuracy: Float = 10f, age: Long = 0) = Location(LocationManager.GPS_PROVIDER).also {
        it.latitude = hospital.lat!! + metres / 111_195
        it.longitude = hospital.lon!!
        it.accuracy = accuracy
        it.time = System.currentTimeMillis() - age
    }

    private fun installMedicalInfo(system: Boolean = true, pack: String = "com.android.emergency") {
        val name = ComponentName(pack, "$pack.view.ViewInfoActivity")
        shadowOf(app.packageManager).addOrUpdateActivity(ActivityInfo().apply {
            packageName = name.packageName
            this.name = name.className
            exported = true
            applicationInfo = ApplicationInfo().apply { packageName = name.packageName; flags = if (system) ApplicationInfo.FLAG_SYSTEM else 0 }
        })
        shadowOf(app.packageManager).addIntentFilterForActivity(name, IntentFilter(MedicalInfo.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
    }

    /** Metres north of the hospital, by seconds; true if it was reached within a second of the last one. */
    private fun arrives(vararg way: Pair<Int, Double>, to: Facility? = hospital, provider: String = LocationManager.GPS_PROVIDER, accuracy: Float = 10f): Boolean = runBlocking {
        val positions = Channel<Location>(Channel.UNLIMITED)
        val last = way.last().first
        for ((second, metres) in way) positions.send(at(metres, accuracy, age = (last - second) * 1000L).also { it.provider = provider })
        withTimeoutOrNull(1_000) { Arrival(to, listOf(hospital, other), stay = if (way.size > 2 || to == null) 60_000 else 100).await(positions.receiveAsFlow()) } != null
    }

    @Test
    fun staysToArrive() {
        assertTrue("a single position, then indoors", arrives(0 to 2_000.0, 30 to 100.0))
        assertFalse("driving past", arrives(0 to 2_000.0, 10 to 100.0, 30 to 900.0))
        assertFalse(arrives(0 to 2_000.0))
        assertFalse("vague", arrives(0 to 0.0, accuracy = 800f))
        assertFalse("old", arrives(0 to 100.0, 900 to 250.0))
        assertTrue("already there", arrives(0 to 100.0, 500 to 250.0))
    }

    /** Already there, with a last position of some time ago */
    @Test
    fun networkAfterGps() = runBlocking {
        fun arrives(age: Long) = runBlocking {
            val positions = Channel<Location>(Channel.UNLIMITED)
            positions.send(at(50.0, age = age))
            positions.send(at(3_000.0).also { it.provider = LocationManager.NETWORK_PROVIDER })
            withTimeoutOrNull(1_000) { Arrival(hospital, emptyList(), stay = 100).await(positions.receiveAsFlow()) } != null
        }
        assertTrue(arrives(110_000))
        assertFalse("elsewhere by now", arrives(500_000))
    }

    @Test
    fun anotherOne() {
        assertTrue("standing still", arrives(0 to 2_000.0, 10 to 5_010.0, 45 to 5_000.0, 70 to 5_005.0))
        assertFalse("where one started from", arrives(0 to 5_010.0, 35 to 5_000.0, 60 to 5_005.0))
        assertFalse("a single position", arrives(0 to 2_000.0, 5 to 2_100.0, 10 to 5_000.0))
        assertFalse("in a queue of cars", arrives(0 to 2_000.0, 10 to 4_850.0, 40 to 4_950.0, 70 to 5_050.0))
    }

    /** After calling 112, with none chosen */
    @Test
    fun anyOfThem() {
        assertTrue(arrives(0 to 2_000.0, 10 to 20.0, 45 to 30.0, 70 to 20.0, to = null))
        assertFalse("next door to where one called", arrives(0 to 20.0, 35 to 30.0, 70 to 20.0, to = null))
    }

    @Test
    fun leaving() {
        fun leaves(vararg way: Pair<Double, Float>) = runBlocking {
            val positions = Channel<Location>(Channel.UNLIMITED)
            way.forEachIndexed { i, (metres, accuracy) -> positions.send(at(metres, accuracy, age = (way.size - i) * 900_000L)) }
            withTimeoutOrNull(200) { Arrival.left(positions.receiveAsFlow(), hospital, from = 0) } != null
        }
        assertTrue(leaves(300.0 to 500f, 5_000.0 to 1_500f, 5_200.0 to 800f))
        assertFalse("only once", leaves(300.0 to 500f, 5_000.0 to 1_500f, 200.0 to 50f, 5_000.0 to 500f))
        assertFalse("too vague to tell", leaves(2_500.0 to 2_000f, 2_500.0 to 2_000f, 2_500.0 to 2_000f))
    }

    /** With GPS, a network position elsewhere doesn't call off an arrival. */
    @Test
    fun networkIsLessTrusted() = runBlocking {
        val positions = Channel<Location>(Channel.UNLIMITED)
        positions.send(at(50.0, age = 5_000))
        positions.send(at(3_000.0).also { it.provider = LocationManager.NETWORK_PROVIDER })
        assertNotNull(withTimeoutOrNull(1_000) { Arrival(hospital, emptyList(), stay = 100).await(positions.receiveAsFlow()) })
    }

    @Test
    fun onlyTheSystemsScreen() {
        assertNull(MedicalInfo.screen(app))
        installMedicalInfo(system = false, pack = "com.example.fake")
        assertNull(MedicalInfo.screen(app))
        installMedicalInfo()
        assertEquals("com.android.emergency", MedicalInfo.screen(app)!!.component!!.packageName)
    }

    private fun follow() = Robolectric.buildService(ArrivalService::class.java).create().also {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        ArrivalService.follow(app, hospital)
        it.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
        // The catalogue is read in the background, first
        val lm = shadowOf(app.getSystemService(LocationManager::class.java))
        for (i in 1..500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (lm.getLocationRequests(LocationManager.GPS_PROVIDER).isNotEmpty()) break
            Thread.sleep(20)
        }
    }

    private fun arrive() {
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(at(50.0))
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Arrival.STAY_MS + 100))
    }

    /** On Android 13, where full-screen notifications need no further permission */
    @Test
    @Config(sdk = [33])
    fun arrival() {
        installMedicalInfo()
        val service = follow()
        assertEquals(hospital.key, ArrivalService.destination.value)
        assertNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))

        arrive()
        val n: Notification = shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID)
        assertNotNull(n.fullScreenIntent)
        // Straight to the system's screen, or a locked phone would ask to be unlocked
        for (i in listOf(n.contentIntent, n.fullScreenIntent)) assertEquals("com.android.emergency", shadowOf(i).savedIntent.component!!.packageName)
        assertEquals("stays after a tap", 0, n.flags and Notification.FLAG_AUTO_CANCEL)
        // Loud while speaking, then as it was
        assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        assertEquals(1, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertNull(ArrivalService.destination.value)
        assertTrue(ArrivalService.kept.value)

        // Nobody tapped it: when the screen goes off there's a new one, which can open by itself
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        assertNull(shadowOf(notifications).getNotification(ArrivalService.AGAIN_ID))
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNotNull(shadowOf(service.get()).lastForegroundNotification.fullScreenIntent)
        assertEquals(ArrivalService.AGAIN_ID, shadowOf(service.get()).lastForegroundNotificationId)

        // Later on it's only updated, or Android may hide it from the lock screen once seen
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNull(shadowOf(service.get()).lastForegroundNotification.fullScreenIntent)
        assertEquals(ArrivalService.AGAIN_ID, shadowOf(service.get()).lastForegroundNotificationId)

        // Swiped away, it's back if no position tells, but doesn't open by itself again
        notifications.cancel(ArrivalService.AGAIN_ID)
        shadowOf(n.deleteIntent).savedIntent.let { service.get().onStartCommand(it, 0, 2) }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5))
        assertNull(shadowOf(notifications).getNotification(ArrivalService.AGAIN_ID))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Arrival.CHECK_MS))
        assertNotNull(shadowOf(notifications).getNotification(ArrivalService.AGAIN_ID))
        assertNull(shadowOf(service.get()).lastForegroundNotification.fullScreenIntent)
        assertNotNull(shadowOf(service.get()).lastForegroundNotification.contentIntent)
        // Until it's removed from the app
        ArrivalService.stop(app)
        service.get().onStartCommand(shadowOf(app).nextStartedService, 0, 3)
        assertFalse(ArrivalService.kept.value)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    /** Swiped away, the position decides whether the notification comes back. */
    @Test
    fun swipedAway() {
        installMedicalInfo()
        val service = follow()
        arrive()
        val main = shadowOf(Looper.getMainLooper())
        val lm = shadowOf(app.getSystemService(LocationManager::class.java))
        main.idleFor(Duration.ofSeconds(60))
        val swipe = shadowOf(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID).deleteIntent).savedIntent
        fun swipeAt(metres: Double, ahead: Long) {
            notifications.cancel(ArrivalService.ARRIVED_ID)
            service.get().onStartCommand(swipe, 0, 2)
            main.idle()
            assertFalse("checks", lm.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
            lm.simulateLocation(at(metres).also { it.elapsedRealtimeNanos = (ahead + 1_000) * 1_000_000_000 })
            main.idle()
            assertTrue("only once", lm.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        }
        swipeAt(150.0, 10)
        assertNotNull("still there", shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
        assertTrue(ArrivalService.kept.value)
        swipeAt(500.0, 30)
        assertNull("left", shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
        assertFalse(ArrivalService.kept.value)
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }

    @Test
    fun awayNow() {
        fun away(vararg way: Pair<Double, String>) = runBlocking {
            val positions = Channel<Location>(Channel.UNLIMITED)
            for ((metres, provider) in way) positions.send(at(metres).also { it.provider = provider })
            Arrival.away(positions.receiveAsFlow(), hospital, from = 0, wait = 100)
        }
        val gps = LocationManager.GPS_PROVIDER
        val network = LocationManager.NETWORK_PROVIDER
        assertTrue(away(500.0 to gps))
        assertFalse("GPS counts more", away(5_000.0 to network, 100.0 to gps))
        assertTrue(away(5_000.0 to network))
        assertFalse("not clear", away(800.0 to network))
        assertFalse(away())
    }

    /** Without that permission, there's still the notification to tap, posted again when the screen goes off. */
    @Test
    fun arrivalWithoutFullScreen() {
        installMedicalInfo()
        val service = follow()
        arrive()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        val n = shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID)
        assertEquals("com.android.emergency", shadowOf(n.contentIntent).savedIntent.component!!.packageName)
        repeat(2) {
            notifications.cancel(ArrivalService.ARRIVED_ID)
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertNotNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
        }
    }

    @Test
    fun lockedArrival() {
        installMedicalInfo()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val service = follow()
        arrive()
        assertNotNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID).fullScreenIntent)
        // Shown already: nothing more when the screen goes off
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        assertEquals(ArrivalService.ARRIVED_ID, shadowOf(service.get()).lastForegroundNotificationId)
        assertNotNull("stays", shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
    }

    /** Another one on the way may be a false alarm: the chosen one still counts. */
    @Test
    fun falseAlarmOnTheWay() {
        installMedicalInfo()
        val service = follow()
        val main = shadowOf(Looper.getMainLooper())
        val lm = shadowOf(app.getSystemService(LocationManager::class.java))
        val onTheWay = runBlocking { Catalogue.get(app) }.filter { it.placed }.first { Arrival.metres(at(0.0), it) in 5_000.0..20_000.0 }
        fun move(to: Facility, north: Double, ahead: Long, provider: String = LocationManager.GPS_PROVIDER) {
            lm.simulateLocation(at(0.0, age = -ahead * 1000).also {
                it.provider = provider
                it.latitude = to.lat!! + north / 111_195
                it.longitude = to.lon!!
                it.elapsedRealtimeNanos = (ahead + 1_000) * 1_000_000_000
            })
            main.idle()
        }
        fun following() = lm.getLocationRequests(LocationManager.GPS_PROVIDER).isNotEmpty()
        move(hospital, 1_500.0, 0)
        move(onTheWay, 20.0, 30)
        move(onTheWay, 20.0, 80)
        main.idleFor(Duration.ofSeconds(200))
        assertTrue(ArrivalService.kept.value)
        assertFalse("no GPS while there", following())

        move(onTheWay, 1_500.0, 300, LocationManager.NETWORK_PROVIDER)
        assertFalse(following())
        move(onTheWay, 1_600.0, 365, LocationManager.NETWORK_PROVIDER)
        assertTrue(following())
        assertFalse(ArrivalService.kept.value)
        assertEquals(hospital.key, ArrivalService.destination.value)
        assertEquals(ArrivalService.FOLLOWING_ID, shadowOf(service.get()).lastForegroundNotificationId)

        move(hospital, 20.0, 600)
        main.idleFor(Duration.ofMillis(Arrival.STAY_MS + 100))
        assertEquals("aloud again", audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        main.idleFor(Duration.ofSeconds(60))
        assertTrue(ArrivalService.kept.value)
        assertFalse(following())
        // That was the chosen one: whatever comes next isn't followed
        move(onTheWay, 1_500.0, 700, LocationManager.NETWORK_PROVIDER)
        move(onTheWay, 1_500.0, 800, LocationManager.NETWORK_PROVIDER)
        assertFalse(following())
        service.destroy()
    }

    /** The owner's health card too, until one leaves or removes it */
    @Test
    fun healthCard() {
        installMedicalInfo()
        val key = CardStore.key
        CardStore.key = { SecretKeySpec(ByteArray(32), "AES") }
        try {
            CardStore(app).save(listOf(HealthCard("ROSSI", "ANNA", "RSSNNA80A41F205X", null, "F", "", null, mine = true)))
            val service = follow()
            arrive()
            @Suppress("DEPRECATION")
            fun code() = shadowOf(service.get()).lastForegroundNotification.bigContentView.apply(app, null).findViewById<TextView>(R.id.card_code)
            fun waitUntil(what: () -> Boolean) = assertTrue((1..200).any {
                shadowOf(Looper.getMainLooper()).idle()
                what().also { done -> if (!done) Thread.sleep(10) }
            })
            waitUntil { shadowOf(service.get()).lastForegroundNotificationId == ArrivalService.ARRIVED_ID }
            assertEquals("only when tapped", View.GONE, code().visibility)
            val tap = Intent(app, ArrivalService::class.java).setAction("card")
            service.get().onStartCommand(tap, 0, 2)
            waitUntil { code().visibility == View.VISIBLE }
            assertEquals("RSSNNA80A41F205X", code().text)
            // Folded away with the screen
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            assertEquals(View.GONE, code().visibility)
            ArrivalService.stop(app)
            service.get().onStartCommand(shadowOf(app).nextStartedService, 0, 3)
            val posted = shadowOf(service.get()).lastForegroundNotification
            service.get().onStartCommand(tap, 0, 4)
            shadowOf(Looper.getMainLooper()).idle()
            assertSame("not once it's over", posted, shadowOf(service.get()).lastForegroundNotification)
        } finally {
            CardStore.key = key
        }
    }

    /** On a locked phone where the medical information opens by itself: the card is offered on top of it, and has its page. */
    @Test
    @Config(sdk = [33])
    fun healthCardWhenLocked() {
        installMedicalInfo()
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        val key = CardStore.key
        CardStore.key = { SecretKeySpec(ByteArray(32), "AES") }
        val service = follow()
        val main = shadowOf(Looper.getMainLooper())
        fun posted(id: Int) = shadowOf(notifications).getNotification(id)
        fun waitFor(ms: Long, what: () -> Boolean) {
            main.idleFor(Duration.ofMillis(ms))
            assertTrue((1..200).any {
                main.idle()
                what().also { done -> if (!done) Thread.sleep(10) }
            })
        }
        fun page(n: Notification) = assertEquals(CardActivity::class.java.name, shadowOf(n.contentIntent).savedIntent.component!!.className)
        try {
            CardStore(app).save(listOf(HealthCard("ROSSI", "ANNA", "RSSNNA80A41F205X", null, "F", "", null, mine = true)))
            arrive()
            waitFor(0) { posted(ArrivalService.ARRIVED_ID) != null }
            assertNull("not before the medical information", posted(ArrivalService.OFFER_ID))
            waitFor(ArrivalService.OFFER_MS + 100) { posted(ArrivalService.OFFER_ID) != null }
            val offer = posted(ArrivalService.OFFER_ID)
            page(offer)
            assertEquals("never the card by itself", "com.android.emergency", shadowOf(offer.fullScreenIntent).savedIntent.component!!.packageName)
            assertEquals("RSSNNA80A41F205X · Tocca per la tessera", offer.extras.getString(Notification.EXTRA_TEXT))

            // Gone with the screen, and back with it
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            waitFor(2_000) { posted(ArrivalService.OFFER_ID) == null }
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            waitFor(1_100) { posted(ArrivalService.OFFER_ID) != null }
            assertNull(posted(ArrivalService.OFFER_ID).fullScreenIntent)

            // The button: the page if that opens, or else in the notification
            val tap = Intent(app, ArrivalService::class.java).setAction("card")
            @Suppress("DEPRECATION")
            fun code() = shadowOf(service.get()).lastForegroundNotification.bigContentView.apply(app, null).findViewById<TextView>(R.id.card_code).visibility
            service.get().onStartCommand(tap, 0, 2)
            waitFor(0) { posted(ArrivalService.CARD_ID) != null }
            assertNull(posted(ArrivalService.OFFER_ID))
            page(posted(ArrivalService.CARD_ID))
            assertNotNull(posted(ArrivalService.CARD_ID).fullScreenIntent)
            ArrivalService.cardOpen.value = true
            waitFor(3_000) { posted(ArrivalService.CARD_ID) == null }
            assertEquals(View.GONE, code())
            ArrivalService.cardOpen.value = false
            service.get().onStartCommand(tap, 0, 3)
            waitFor(3_000) { code() == View.VISIBLE }
            assertNull(posted(ArrivalService.CARD_ID))

            // Seen already
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
            app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
            waitFor(4_000) { posted(ArrivalService.OFFER_ID) == null }
        } finally {
            ArrivalService.cardOpen.value = false
            CardStore.key = key
            service.destroy()
        }
        assertEquals(CardShown.NONE, ArrivalService.card.value)
    }

    @Test
    fun volumeIsBackIfStoppedMeanwhile() {
        installMedicalInfo()
        val service = follow()
        arrive()
        assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        service.destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, audio.getStreamVolume(AudioManager.STREAM_ALARM))
    }

    @Test
    fun trial() {
        installMedicalInfo()
        val service = Robolectric.buildService(ArrivalService::class.java).create()
        ArrivalService.tryOut(app)
        service.get().onStartCommand(shadowOf(app).nextStartedService, 0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ArrivalService.TRIAL_MS + 100))
        assertEquals(ArrivalService.ARRIVED_ID, shadowOf(service.get()).lastForegroundNotificationId)
        assertFalse("not at a hospital", ArrivalService.kept.value)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(4))
        assertNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
        service.destroy()
    }

    @Test
    fun calledOff() {
        installMedicalInfo()
        val service = follow()
        ArrivalService.stop(app)
        service.get().onStartCommand(shadowOf(app).nextStartedService, 0, 2)
        assertNull(ArrivalService.destination.value)
        arrive()
        assertNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
    }
}
