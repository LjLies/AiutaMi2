// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.Manifest
import android.annotation.SuppressLint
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
import android.content.res.Configuration
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.widget.RemoteViews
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/**
 * Follows the way to an emergency room, while another app navigates or the screen is off, and on
 * arrival shows the phone's medical information and says so aloud. Only the patient's own phone has
 * the right one, so it's up to them to start it.
 */
class ArrivalService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var following: Job? = null
    private var speaking: Job? = null
    /** The notification with the medical information */
    private var shown = ARRIVED_ID
    private val swiped = Channel<Unit>(Channel.CONFLATED)
    private val notifications get() = getSystemService(NotificationManager::class.java)
    private val awake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aiutami:arrival").apply { setReferenceCounted(false) }
    }
    /** In the app's language, which services don't get by themselves before Android 13 */
    private val words by lazy { ContextCompat.getContextForLanguage(this) }
    /** What's for the hospital's staff is in their language */
    private val staffWords by lazy { createConfigurationContext(ITALIAN) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            FOLLOW -> follow(intent.getStringExtra(FACILITY)?.let(Catalogue::parse), trial = false)
            TRY -> follow(null, trial = true)
            KEEP -> if (_kept.value) swiped.trySend(Unit) else endIfIdle()
            SAY -> {
                say()
                speaking?.invokeOnCompletion { endIfIdle() }
            }
            else -> {
                following?.cancel()
                following = null
                _card.value = null
                _destination.value = null
                _kept.value = false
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

    /** To [f], or to any emergency room without it. A [trial] arrives by itself after a moment. */
    private fun follow(f: Facility?, trial: Boolean) {
        createChannels()
        try {
            foreground(FOLLOWING_ID, followingNotification(f, trial))
        } catch (e: RuntimeException) {
            // The permission was withdrawn, or the app went to the background meanwhile
            _destination.value = null
            stopSelf()
            return
        }
        for (id in listOf(ARRIVED_ID, AGAIN_ID)) notifications.cancel(id)
        _kept.value = false
        _destination.value = if (trial) null else f?.key ?: ANYWHERE
        following?.cancel()
        following = scope.launch {
            if (trial) {
                awake.acquire(AWAKE_MS)
                delay(TRIAL_MS)
                say()
                val showing = launch { show(trial = true) }
                speaking?.join()
                // Asleep, the wait would be longer
                awake.acquire(TRIAL_KEPT_MS + POST_AWAKE_MS)
                delay(TRIAL_KEPT_MS)
                showing.cancel()
            } else arrivals(f)
            _destination.value = null
            following = null
            _kept.value = false
            if (awake.isHeld) awake.release()
            ServiceCompat.stopForeground(this@ArrivalService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            endIfIdle()
        }
    }

    /**
     * To [f], or any without it. Another one on the way may be a false alarm, for instance in a queue
     * of cars, so after moving on [f] still counts. Until then it costs nothing more: it only listens
     * to what the navigation app, or the check whether one has left, ask for anyway.
     */
    private suspend fun arrivals(f: Facility?) {
        val until = SystemClock.elapsedRealtime() + LONGEST_MS
        val all = withContext(Dispatchers.IO) { Catalogue.get(this@ArrivalService) }.filter { it.placed }
        var others = all
        suspend fun next() = withTimeoutOrNull(until - SystemClock.elapsedRealtime()) {
            Arrival(f, others).await(positions(f, all)) { awake.acquire(NEAR_AWAKE_MS) }
        }

        var reached = next()
        while (reached != null) {
            val at = reached
            others = others.filter { !Arrival.sameArea(it, at) }
            _destination.value = null
            _kept.value = true
            swiped.tryReceive()
            say()
            coroutineScope {
                val showing = launch { show(trial = false) }
                speaking?.join()
                // As long as one is there: more people may have to see it
                val gone = launch { withTimeoutOrNull(KEPT_MS) { Arrival.left(roughPositions(), at) } }
                val moved = launch {
                    if (f == null || f.key == at.key) awaitCancellation()
                    withTimeoutOrNull(until - SystemClock.elapsedRealtime()) { Arrival.left(passivePositions(), at, forMs = MOVED_MS) } ?: awaitCancellation()
                }
                // Swiped away, it's back as soon as it's clear that one is still there, or if nothing tells
                val dismissed = launch {
                    for (swipe in swiped) {
                        if (!awake.isHeld) awake.acquire(Arrival.CHECK_MS + POST_AWAKE_MS)
                        if (Arrival.away(checkedPositions(), at)) break
                        foreground(shown, arrivedNotification(again = true))
                    }
                }
                select {
                    gone.onJoin { reached = null }
                    moved.onJoin {}
                    dismissed.onJoin { if (f == null || f.key == at.key) reached = null }
                }
                for (job in listOf(gone, moved, dismissed, showing)) job.cancel()
            }
            if (reached == null) return
            _kept.value = false
            _destination.value = f?.key
            foreground(FOLLOWING_ID, followingNotification(f))
            for (id in listOf(ARRIVED_ID, AGAIN_ID)) notifications.cancel(id)
            reached = next()
        }
    }

    /** Now and then, without GPS: from the network, or whatever other apps ask for */
    private fun roughPositions() =
        Locations.updates(this, ROUGH_INTERVAL_MS, 0f, listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER))

    /** With GPS too, for a moment */
    private fun checkedPositions() =
        Locations.updates(this, CHECK_INTERVAL_MS, 0f, listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER))

    private fun passivePositions() = Locations.updates(this, MOVED_MS, 0f, listOf(LocationManager.PASSIVE_PROVIDER))

    /** More often when closer, and less with a low battery: the patient may have no charger in hospital. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun positions(f: Facility?, all: List<Facility>): Flow<Location> {
        val interval = MutableStateFlow(NEAR_INTERVAL_MS)
        var told: String? = null
        // Every position, even without moving: the first ones may be too vague
        return interval.flatMapLatest { Locations.updates(this, it, 0f) }.onEach { at ->
            val metres = if (f != null) Arrival.metres(at, f) else all.minOf { Arrival.metres(at, it) }
            val battery = getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            val low = getSystemService(PowerManager::class.java).isPowerSaveMode || battery in 1..LOW_BATTERY
            interval.value = (if (metres > FAR) FAR_INTERVAL_MS else NEAR_INTERVAL_MS) * if (low) 2 else 1
            val distance = distanceText(metres)
            if (f != null && distance != told) try {
                told = distance
                notifications.notify(FOLLOWING_ID, followingNotification(f, distance = distance))
            } catch (e: SecurityException) {
                // Notifications aren't allowed
            }
        }
    }

    /**
     * The notification opens Android's screen with the medical information or, if there's the owner's
     * health card, [CardActivity] with both. Either is declared to show when locked, which is what
     * makes it work without unlocking. If Android allows it (a permission, from 14), on a locked phone
     * it also opens by itself; in use, it shows on top of the other app, to be tapped. Then it opens by
     * itself as soon as the screen goes off, posted as a new one.
     *
     * Later on it's posted again, quietly, when the screen goes off and while the lock screen may be
     * showing: Android can hide from it what it takes as already seen, until it's updated, and nothing
     * tells when the medical information has been closed.
     */
    private suspend fun show(trial: Boolean) {
        // The medical information matters more: it doesn't wait for long
        val owners = scope.async { ownersCard() }
        val card = withTimeoutOrNull(CARD_WAIT_MS) { owners.await() }
        // Trying out needs no unlocking, so it doesn't show the real one
        _card.value = if (card != null && trial) EXAMPLE else card
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        val inUse = screenOn && !locked
        var opens = inUse
        shown = ARRIVED_ID
        foreground(shown, arrivedNotification(trial))
        val state = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (inUse && state.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
            if (card != null) startActivity(CardActivity.intent(this)) else MedicalInfo.open(this)
            opens = false
        }
        val since = SystemClock.elapsedRealtime()
        try {
            coroutineScope {
                val calling = if (screenOn || opensWhenLocked(this@ArrivalService)) null else launch { callAgain(trial) }
                screens().onStart { if (screenOn) emit(true) }.collectLatest { on ->
                    if (on) {
                        calling?.cancel()
                        while (true) {
                            delay(LOCK_SCREEN_MS)
                            if (!locked) break
                            // If it was swiped away, that's for the delete intent
                            if (notifications.activeNotifications.any { it.id == shown }) foreground(shown, arrivedNotification(trial, again = true))
                        }
                    } else {
                        // Until the system considers it off
                        delay(SCREEN_OFF_MS)
                        val open = opens && SystemClock.elapsedRealtime() - since < SCREEN_ON_MS && opensWhenLocked(this@ArrivalService)
                        opens = false
                        if (open) shown = AGAIN_ID
                        foreground(shown, arrivedNotification(trial, again = !open))
                    }
                }
            }
        } finally {
            _card.value = null
        }
    }

    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /**
     * Without the permission to open by itself, an app can't turn the screen on: at most Android does,
     * for a moment, for a new notification, if it's set to and the phone isn't covered. So there are a
     * few, one in place of the other, after the voice has made someone look for the phone.
     */
    private suspend fun callAgain(trial: Boolean) {
        speaking?.join()
        repeat(CALLS) {
            val before = shown
            shown = if (before == ARRIVED_ID) AGAIN_ID else ARRIVED_ID
            foreground(shown, arrivedNotification(trial))
            notifications.cancel(before)
            delay(CALLS_MS)
        }
    }

    /** The phone owner's, and nobody else's */
    private suspend fun ownersCard() = CardStore(this).run { if (any) withContext(Dispatchers.IO) { load() } else null }?.find { it.mine }

    /** Whether it's on, when that changes */
    private fun screens(): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val on = intent.action == Intent.ACTION_SCREEN_ON
                // Not to shorten a longer one, for the voice
                if (!on && !awake.isHeld) awake.acquire(POST_AWAKE_MS)
                trySend(on)
            }
        }
        ContextCompat.registerReceiver(this@ArrivalService, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitClose { unregisterReceiver(receiver) }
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

    private fun followingNotification(f: Facility?, trial: Boolean = false, distance: String? = null): Notification = builder(FOLLOWING)
        .setContentTitle(words.getString(if (trial) R.string.settings_arrival else if (f == null) R.string.settings_patient else R.string.following_title))
        .setContentText(if (trial) words.getString(R.string.trial_soon) else if (f == null) words.getString(R.string.following_any) else f.name + " · " + (distance ?: words.getString(R.string.following_wait)))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE,
        ))
        .addAction(0, words.getString(R.string.cancel), action(STOP, 1))
        .build()

    /** [again] if it was there already: back, quietly */
    private fun arrivedNotification(trial: Boolean = false, again: Boolean = false): Notification {
        val card = _card.value
        val screen = if (card != null) CardActivity.intent(this) else MedicalInfo.screen(this)
        val open = screen?.let { PendingIntent.getActivity(this, if (card != null) 5 else 2, it, PendingIntent.FLAG_IMMUTABLE) }
        return builder(ARRIVED)
            .setContentTitle(staffWords.getString(R.string.arrived_title))
            .setContentText(staffWords.getString(R.string.arrived_text))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(arrivedViews(staffWords, R.layout.arrived_small, card))
            .setCustomBigContentView(arrivedViews(staffWords, R.layout.arrived_big, card))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            // The patient may not be able to speak. The card needs the room, and its page has this too.
            .apply { if (card == null) addAction(0, staffWords.getString(R.string.arrived_say), action(SAY, 3)) }
            .setSilent(again)
            .apply { if (!again) setFullScreenIntent(open, true) }
            .setOngoing(true)
            // From Android 14 it can be swiped away nonetheless
            .setDeleteIntent(if (trial) action(STOP, 1) else action(KEEP, 4))
            .build()
    }

    override fun onDestroy() {
        // Puts the volume back too, if it's still speaking
        scope.cancel()
        _destination.value = null
        _kept.value = false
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
        private const val TRY = "try"
        private const val KEEP = "keep"
        private const val SAY = "say"
        private const val STOP = "stop"
        private const val FACILITY = "facility"
        private const val LONGEST_MS = 4 * 3600_000L
        private const val AWAKE_MS = 60_000L
        private const val NEAR_AWAKE_MS = 3 * 60_000L
        /** At most, if there's no position to tell that one has left */
        private const val KEPT_MS = 3 * 24 * 3600_000L
        private const val TRIAL_KEPT_MS = 5 * 60_000L
        private const val ROUGH_INTERVAL_MS = 15 * 60_000L
        /** Not a single position: the network's can be wrong */
        private const val MOVED_MS = 60_000L
        private const val CHECK_INTERVAL_MS = 1_000L
        private const val SCREEN_ON_MS = 30 * 60_000L
        private const val SCREEN_OFF_MS = 1_000L
        private const val LOCK_SCREEN_MS = 3_000L
        private const val CALLS = 3
        private const val CALLS_MS = 15_000L
        private const val CARD_WAIT_MS = 2_000L
        private const val POST_AWAKE_MS = 5_000L
        const val TRIAL_MS = 10_000L
        private const val NEAR_INTERVAL_MS = 10_000L
        private const val FAR_INTERVAL_MS = 30_000L
        private const val FAR = 5_000.0
        private const val LOW_BATTERY = 20

        private val _destination = MutableStateFlow<String?>(null)
        /** Key of the emergency room being followed, or [ANYWHERE] */
        val destination: StateFlow<String?> = _destination
        const val ANYWHERE = "anywhere"

        private val _kept = MutableStateFlow(false)
        /** Whether one has arrived, and the notification is there to stay */
        val kept: StateFlow<Boolean> = _kept

        private val _card = MutableStateFlow<HealthCard?>(null)
        /** What [CardActivity] may show without unlocking; [EXAMPLE] when only trying out */
        val card: StateFlow<HealthCard?> = _card

        val EXAMPLE = HealthCard(
            "ROSSI", "MARIA", "AAABBB00A00A000A", null, "F", "80380000000000000000", null, mine = true,
            doctor = "Dott. Bianchi", doctorPhone = "00 0000000", doctorPhone2 = "000 0000000",
        )

        @SuppressLint("AppBundleLocaleChanges") // It's published as an APK, with all the languages
        val ITALIAN = Configuration().apply { setLocale(Locale.ITALIAN) }

        /**
         * The notification on arrival, with what's on the [card] if there's one. The button is only drawn, and a tap on it is one on
         * the notification: Android asks to unlock the phone for a real one, even if it opens something that can show over the lock screen.
         */
        fun arrivedViews(words: Context, layout: Int, card: HealthCard? = null) = RemoteViews(words.packageName, layout).apply {
            val big = layout == R.layout.arrived_big
            fun show(id: Int, shown: Boolean) = setViewVisibility(id, if (shown) View.VISIBLE else View.GONE)
            val name = card?.run { "$surname $name" }
            setTextViewText(R.id.title, if (card == null) words.getString(R.string.arrived_title) else if (big) name else name + "\n" + card.taxCode)
            setTextViewText(R.id.button, words.getString(if (!big) R.string.arrived_show_short else if (card == null) R.string.arrived_show else R.string.arrived_show_both))
            show(R.id.code, big && card != null)
            if (card != null) setTextViewText(R.id.code, card.taxCode)
            setTextViewText(R.id.text, when {
                card == null -> words.getString(R.string.arrived_otherwise)
                card === EXAMPLE -> words.getString(R.string.card_example)
                else -> listOfNotNull(
                    card.number.takeIf { it.isNotEmpty() }?.let { words.getString(R.string.arrived_card_number, it) },
                    listOfNotNull(
                        card.born?.let { words.getString(R.string.arrived_card_born, it.format(DATE)) },
                        card.expires?.let { words.getString(if (it < LocalDate.now()) R.string.arrived_card_expired else R.string.arrived_card_expires, it.format(DATE)) },
                    ).takeIf { it.isNotEmpty() }?.joinToString(" · "),
                    if (card.hasDoctor) words.getString(R.string.arrived_card_doctor, (listOf(card.doctor) + card.doctorPhones.map { it.replace(' ', '\u00A0') }).filter { it.isNotEmpty() }.joinToString(" · ")) else null,
                ).joinToString("\n")
            })
        }

        /** Whether the position is allowed, and precise enough to tell an arrival. */
        fun allowed(context: Context) =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Without [f], to any emergency room. */
        fun follow(context: Context, f: Facility?) = ContextCompat.startForegroundService(
            context, Intent(context, ArrivalService::class.java).setAction(FOLLOW).putExtra(FACILITY, f?.let(Catalogue::format)),
        )

        /** From [CardActivity] */
        fun sayAgain(context: Context) {
            context.startService(Intent(context, ArrivalService::class.java).setAction(SAY))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, ArrivalService::class.java).setAction(STOP))
        }

        /** The same as on arrival, in a moment: there's time to lock the phone. */
        fun tryOut(context: Context) = ContextCompat.startForegroundService(context, Intent(context, ArrivalService::class.java).setAction(TRY))

        /** Whether Android lets the app open the information by itself on a locked phone; from Android 14 it may not. */
        fun opensWhenLocked(context: Context) =
            Build.VERSION.SDK_INT < 34 || context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

        /** The system's setting for it */
        @RequiresApi(34)
        fun lockedSetting(context: Context) =
            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.fromParts("package", context.packageName, null))
    }
}
