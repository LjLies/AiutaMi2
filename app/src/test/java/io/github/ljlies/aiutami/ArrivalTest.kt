// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.Manifest
import android.app.Application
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
import androidx.test.core.app.ApplicationProvider
import io.github.ljlies.aiutami.er.Arrival
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.medical.ArrivalActivity
import io.github.ljlies.aiutami.medical.ArrivalService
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArrivalTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val hospital = Facility("test:1", "Policlinico", setOf(Kind.GENERAL), 45.459225, 9.196419, "", "Milano", "MI", "")
    private val audio = app.getSystemService(AudioManager::class.java)
    private val notifications = app.getSystemService(NotificationManager::class.java)

    @Before
    fun quiet() = audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0)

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

    @Test
    fun there() {
        assertEquals(true, Arrival.there(at(150.0), hospital))
        assertEquals(false, Arrival.there(at(400.0), hospital))
        assertNull("in between", Arrival.there(at(250.0), hospital))
        assertNull("vague", Arrival.there(at(0.0, accuracy = 800f), hospital))
        assertNull("old", Arrival.there(at(0.0, age = 600_000), hospital))
    }

    private fun arrives(vararg metres: Double): Boolean = runBlocking {
        val positions = Channel<Location>(Channel.UNLIMITED)
        metres.forEach { positions.send(at(it)) }
        withTimeoutOrNull(1_000) { Arrival.await(positions.receiveAsFlow(), hospital, stay = 100) } != null
    }

    @Test
    fun staysToArrive() {
        assertTrue("a single position, then indoors", arrives(2_000.0, 100.0))
        assertFalse("driving past", arrives(2_000.0, 100.0, 900.0))
        assertFalse(arrives(2_000.0))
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
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun arrive() {
        shadowOf(app.getSystemService(LocationManager::class.java)).simulateLocation(at(50.0))
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Arrival.STAY_MS + 100))
    }

    @Test
    fun arrival() {
        installMedicalInfo()
        val service = follow()
        assertEquals(hospital.key, ArrivalService.destination.value)
        assertNull(shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID))

        arrive()
        val n: Notification = shadowOf(notifications).getNotification(ArrivalService.ARRIVED_ID)
        assertNotNull(n.fullScreenIntent)
        assertEquals(ArrivalActivity::class.java.name, shadowOf(n.fullScreenIntent).savedIntent.component!!.className)
        // Loud while speaking, then as it was
        assertEquals(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(60))
        assertEquals(1, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertNull(ArrivalService.destination.value)

        // Nobody tapped it: when the screen goes off there's a new one, which can open by itself
        assertFalse(shadowOf(service.get()).isStoppedBySelf)
        assertNull(shadowOf(notifications).getNotification(ArrivalService.AGAIN_ID))
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNotNull(shadowOf(service.get()).lastForegroundNotification.fullScreenIntent)
        assertEquals(ArrivalService.AGAIN_ID, shadowOf(service.get()).lastForegroundNotificationId)

        Robolectric.buildActivity(ArrivalActivity::class.java).setup()
        assertEquals("com.android.emergency", shadowOf(app).nextStartedActivity.component!!.packageName)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(shadowOf(service.get()).isStoppedBySelf)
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
