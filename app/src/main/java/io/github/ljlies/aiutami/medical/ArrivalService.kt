// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.Manifest
import android.app.ActivityManager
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
import android.net.Uri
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Follows the way to an emergency room, while another app navigates or the screen is off, and on
 * arrival shows the phone's medical information ([ArrivalActivity]) and says so aloud. Started from
 * the app each time, by the patient: on somebody else's phone it would show the wrong person's.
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
        seen.value = false
        _destination.value = f?.key
        following?.cancel()
        following = scope.launch {
            // Every position, even without moving: the first ones may be too vague
            val arrived = withTimeoutOrNull(LONGEST_MS) {
                if (f == null) {
                    awake.acquire(AWAKE_MS)
                    delay(TRIAL_MS)
                } else Arrival.await(Locations.updates(this@ArrivalService, minMetres = 0f), f) { awake.acquire(AWAKE_MS) }
            }
            _destination.value = null
            if (arrived != null) {
                say()
                showUntilSeen()
                speaking?.join()
            }
            following = null
            ServiceCompat.stopForeground(this@ArrivalService, if (arrived != null) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
            endIfIdle()
        }
    }

    /**
     * With the phone locked or the screen off, the notification opens the medical information by
     * itself; in use, it shows on top of the other app, to be tapped: Android doesn't let an app
     * that isn't on screen do more. If it hasn't been by the time the screen goes off, it's posted
     * again, as a new one, and this time it opens.
     */
    private suspend fun showUntilSeen() {
        foreground(ARRIVED_ID, arrivedNotification())
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) startActivity(ArrivalActivity.intent(this))
        val screenOff = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                awake.acquire(AWAKE_MS)
                screenOff.complete(Unit)
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            withTimeoutOrNull(UNSEEN_MS) {
                val again = launch {
                    screenOff.await()
                    // Until the system considers it off
                    delay(SCREEN_OFF_MS)
                    foreground(AGAIN_ID, arrivedNotification())
                }
                seen.first { it }
                again.cancel()
            }
        } finally {
            unregisterReceiver(receiver)
        }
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

    private fun followingNotification(f: Facility?): Notification = builder(FOLLOWING)
        .setContentTitle(words.getString(if (f == null) R.string.settings_arrival else R.string.following_title))
        .setContentText(f?.name ?: words.getString(R.string.trial_soon))
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        ))
        .addAction(0, words.getString(R.string.cancel), action(STOP, 1))
        .build()

    private fun arrivedNotification(): Notification {
        val open = PendingIntent.getActivity(this, 2, ArrivalActivity.intent(this), PendingIntent.FLAG_IMMUTABLE)
        return builder(ARRIVED)
            .setContentTitle(words.getString(R.string.arrived_title))
            .setContentText(words.getString(R.string.arrived_text))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .setTimeoutAfter(LONGEST_MS)
            .setDeleteIntent(action(STOP, 4))
            // The staff may only come later, and the patient may not be able to speak
            .addAction(0, words.getString(R.string.arrived_say), action(SAY, 3))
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
        private const val UNSEEN_MS = 3600_000L
        private const val SCREEN_OFF_MS = 1_000L
        const val TRIAL_MS = 10_000L

        /** Whether [ArrivalActivity] has been on screen since the last arrival */
        val seen = MutableStateFlow(false)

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

        /** Announces it, now. */
        fun say(context: Context) {
            context.startService(Intent(context, ArrivalService::class.java).setAction(SAY))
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
