// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.Manifest
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.ljlies.aiutami.MainActivity
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Arrival
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Locations
import io.github.ljlies.aiutami.ui.distanceText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Follows the way to an emergency room, while another app navigates or the screen is off, and on
 * arrival shows the phone's medical information and says so aloud. Only the patient's own phone has
 * the right one, so it's up to them to start it.
 */
class ArrivalService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var following: Job? = null
    private var speaking: Job? = null
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aiutami:arrival").apply { setReferenceCounted(false) }
    }
    /** In the app's language, which services don't get by themselves before Android 13 */
    private val words by lazy { ContextCompat.getContextForLanguage(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FOLLOW -> follow(intent.getStringExtra(FACILITY)?.let(Catalogue::parse))
            SAY -> {
                say()
                speaking?.invokeOnCompletion { endIfIdle() }
            }
            else -> {
                following?.cancel()
                following = null
                _destination.value = null
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                for (id in listOf(ARRIVED_ID, AGAIN_ID)) notifications.cancel(id)
                endIfIdle()
            }
        }
        // Android wouldn't give the position to a service that it restarted by itself
        return START_NOT_STICKY
    }

    private fun foreground(id: Int, n: Notification) =
        ServiceCompat.startForeground(this, id, n, if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)

    /** Without an emergency room it's a trial, which arrives by itself after a moment. */
    private fun follow(f: Facility?) {
        createChannels()
        try {
            foreground(FOLLOWING_ID, followingNotification(f))
        } catch (e: RuntimeException) {
            // The permission was withdrawn, or the app went to the background meanwhile
            _destination.value = null
            stopSelf()
            return
        }
        for (id in listOf(ARRIVED_ID, AGAIN_ID)) notifications.cancel(id)
        _destination.value = f?.key
        following?.cancel()
        following = scope.launch {
            val arrived = withTimeoutOrNull(LONGEST_MS) {
                if (f == null) {
                    awake.acquire(AWAKE_MS)
                    delay(TRIAL_MS)
                } else {
                    val all = withContext(Dispatchers.IO) { Catalogue.get(this@ArrivalService) }
                    Arrival(f, all).await(positions(f)) { awake.acquire(AWAKE_MS) }
                }
            }
            _destination.value = null
            if (arrived != null) {
                say()
                show()
                speaking?.join()
            }
            following = null
            ServiceCompat.stopForeground(this@ArrivalService, if (arrived != null) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
            endIfIdle()
        }
    }

    /** More often when closer, and less with a low battery: the patient may have no charger in hospital. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun positions(f: Facility): Flow<Location> {
        val interval = MutableStateFlow(NEAR_INTERVAL_MS)
        var shown: String? = null
        // Every position, even without moving: the first ones may be too vague
        return interval.flatMapLatest { Locations.updates(this, it, 0f) }.onEach { at ->
            val metres = Arrival.metres(at, f)
            val battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val low = getSystemService(PowerManager::class.java).isPowerSaveMode || battery in 1..LOW_BATTERY
            interval.value = (if (metres > FAR) FAR_INTERVAL_MS else NEAR_INTERVAL_MS) * if (low) 2 else 1
            val distance = distanceText(metres)
            if (distance != shown) try {
                shown = distance
                notifications.notify(FOLLOWING_ID, followingNotification(f, distance))
            } catch (e: SecurityException) {
                // Notifications aren't allowed
            }
        }
    }

    /**
     * The notification opens Android's screen directly, with nothing of the app's in between: that's
     * what makes it work on a locked phone without unlocking. If Android allows it (a permission,
     * from 14), on a locked phone it also opens by itself; in use, it shows on top of the other app,
     * to be tapped. Then it opens by itself as soon as the screen goes off, posted as a new one.
     */
    private suspend fun show() {
        val inUse = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        foreground(ARRIVED_ID, arrivedNotification())
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (inUse && state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return MedicalInfo.open(this)
        if (!inUse || !opensWhenLocked(this)) return
        val screenOff = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                awake.acquire(AWAKE_MS)
                screenOff.complete(Unit)
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            if (withTimeoutOrNull(SCREEN_ON_MS) { screenOff.await() } == null) return
        } finally {
            unregisterReceiver(receiver)
        }
        // Until the system considers it off
        delay(SCREEN_OFF_MS)
        foreground(AGAIN_ID, arrivedNotification())
    }

    private fun say() {
        if (speaking?.isActive == true) return
        awake.acquire(AWAKE_MS)
        speaking = scope.launch { Announcer.say(this@ArrivalService) }
    }

    private fun endIfIdle() {
        if (following == null && speaking?.isActive != true) stopSelf()
    }

    private fun createChannels() = notifications.createNotificationChannels(listOf(
        NotificationChannel(FOLLOWING, words.getString(R.string.channel_following), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        // Silent, or its sound would cover the voice
        NotificationChannel(ARRIVED, words.getString(R.string.channel_arrived), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        },
    ))

    private fun builder(channel: String) = NotificationCompat.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_medical)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    private fun action(name: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, ArrivalService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    private fun followingNotification(f: Facility?, distance: String? = null): Notification = builder(FOLLOWING)
        .setContentTitle(words.getString(if (f == null) R.string.settings_arrival else R.string.following_title))
        .setContentText(if (f == null) words.getString(R.string.trial_soon) else f.name + " · " + (distance ?: words.getString(R.string.following_wait)))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        ))
        .addAction(0, words.getString(R.string.cancel), action(STOP, 1))
        .build()

    private fun arrivedNotification(): Notification {
        val open = MedicalInfo.screen(this)?.let { PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_IMMUTABLE) }
        return builder(ARRIVED)
            .setContentTitle(words.getString(R.string.arrived_title))
            .setContentText(words.getString(R.string.arrived_text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(words.getString(R.string.arrived_text) + "\n" + words.getString(R.string.arrived_otherwise)))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            // It stays after a tap, for whoever comes next, until it's called off
            .setOngoing(true)
            .setTimeoutAfter(KEPT_MS)
            // The patient may not be able to speak
            .addAction(0, words.getString(R.string.arrived_say), action(SAY, 3))
            .addAction(0, words.getString(R.string.arrived_remove), action(STOP, 1))
            .build()
    }

    override fun onDestroy() {
        // Puts the volume back too, if it's still speaking
        scope.cancel()
        _destination.value = null
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    companion object {
        const val FOLLOWING_ID = 1
        const val ARRIVED_ID = 2
        const val AGAIN_ID = 3
        private const val FOLLOWING = "following"
        private const val ARRIVED = "arrived"
        private const val FOLLOW = "follow"
        private const val SAY = "say"
        private const val STOP = "stop"
        private const val FACILITY = "facility"
        private const val LONGEST_MS = 4 * 3600_000L
        private const val AWAKE_MS = 60_000L
        private const val KEPT_MS = 12 * 3600_000L
        private const val SCREEN_ON_MS = 30 * 60_000L
        private const val SCREEN_OFF_MS = 1_000L
        const val TRIAL_MS = 10_000L
        private const val NEAR_INTERVAL_MS = 10_000L
        private const val FAR_INTERVAL_MS = 30_000L
        private const val FAR = 5_000.0
        private const val LOW_BATTERY = 20

        private val _destination = MutableStateFlow<String?>(null)
        /** Key of the emergency room being followed */
        val destination: StateFlow<String?> = _destination

        /** Whether the position is allowed, and precise enough to tell an arrival. */
        fun allowed(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun follow(context: Context, f: Facility) = ContextCompat.startForegroundService(
            context, Intent(context, ArrivalService::class.java).setAction(FOLLOW).putExtra(FACILITY, Catalogue.format(f)),
        )

        fun stop(context: Context) {
            context.startService(Intent(context, ArrivalService::class.java).setAction(STOP))
        }

        /** The same as on arrival, in a moment: there's time to lock the phone. */
        fun tryOut(context: Context) = ContextCompat.startForegroundService(context, Intent(context, ArrivalService::class.java).setAction(FOLLOW))

        /** Whether Android lets the app open the information by itself on a locked phone; from Android 14 it may not. */
        fun opensWhenLocked(context: Context) =
            Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

        /** The system's setting for it */
        @RequiresApi(34)
        fun lockedSetting(context: Context) =
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null))
    }
}
