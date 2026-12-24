// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.util.concurrent.Executors

enum class Scan { WAITING, READING, LOST, OTHER_CARD }

/** Where reading a card is at. It outlives the activity, but isn't saved anywhere. */
class Scans : ViewModel() {
    val state = MutableStateFlow(Scan.WAITING)
    /** The cards just read, until each is kept or left alone: there can be several before unlocking */
    val cards = MutableStateFlow(emptyList<HealthCard>())
    /** How many have been read: the same one again changes nothing else */
    val count = MutableStateFlow(0)
    /** The app was opened by holding a card to the phone, so the cards' page is wanted at once. */
    val wanted = MutableStateFlow(false)
    /** Whether NFC is on; null if it isn't known yet */
    val on = MutableStateFlow<Boolean?>(null)

    fun add(card: HealthCard) {
        cards.update { all -> all.filter { it.taxCode != card.taxCode } + card }
        count.update { it + 1 }
    }

    fun done(card: HealthCard) = cards.update { it - card }

    fun clear() {
        cards.value = emptyList()
        state.value = Scan.WAITING
    }
}

/**
 * Reads the cards held to the phone while [activity] is in front, or that opened it.
 *
 * In front, it asks Android to hand it the chip cards before any other app, and leaves the rest alone:
 * a transport ticket goes to the app for those. It doesn't use the reader mode, where every tag comes
 * here, and which has to be switched on and off: with a card there, that can hang Android's NFC service
 * for seconds, until the system kills it, or have it find the same card again.
 */
class CardScanner(private val activity: Activity, private val scans: Scans) {
    private val nfc: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private val worker = Executors.newSingleThreadExecutor()
    private var pending: PendingIntent? = null

    /** From the activity's onResume() */
    fun resume() {
        if (nfc == null) return
        // It waits for the NFC service, if that's busy
        worker.execute { service { scans.on.value = nfc.isEnabled } }
        // Android adds the card to the intent
        val intent = Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(IN_FRONT, true)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getActivity(activity, 0, intent, flags, allowed())
        this.pending = pending
        service { nfc.enableForegroundDispatch(activity, pending, null, arrayOf(arrayOf(IsoDep::class.java.name))) }
    }

    /**
     * It's the NFC service that opens this activity, in the background. Apps for Android 15 have to agree
     * to that, or it's blocked, unless the activity is on top of the task that would be used.
     */
    @Suppress("DEPRECATION") // The newer mode is only there from Android 16
    private fun allowed(): Bundle? = if (Build.VERSION.SDK_INT < 34) null else ActivityOptions.makeBasic().setPendingIntentCreatorBackgroundActivityStartMode(
        if (Build.VERSION.SDK_INT >= 36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
        else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
    ).toBundle()

    /** From the activity's onPause() */
    fun pause() {
        if (nfc == null) return
        service { nfc.disableForegroundDispatch(activity) }
        // The NFC service can miss that, if it already takes the app for one in the background. It then goes on
        // sending the cards here, where nothing may open any more; if it can't, they go their usual way.
        pending?.cancel()
        pending = null
    }

    fun close() = worker.shutdown()

    /** The NFC service can be gone; the system restarts it. Without it, cards just aren't read. */
    private fun service(call: () -> Unit) = try {
        call()
    } catch (e: RuntimeException) {
        Log.w(TAG, "The NFC service isn't answering", e)
        Unit
    }

    /** Reads the card that comes with an [intent]; false if there's none. */
    fun open(intent: Intent?): Boolean {
        if (intent?.action != NfcAdapter.ACTION_TECH_DISCOVERED || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val tag = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        if (tag == null) return false
        // At once, so that the cards' page waits for it before asking to unlock
        scans.state.value = Scan.READING
        if (!intent.getBooleanExtra(IN_FRONT, false)) scans.wanted.value = true
        worker.execute {
            val result = read(tag)
            Log.i(TAG, "Read: $result")
            scans.state.value = result
        }
        return true
    }

    private fun read(tag: Tag) = try {
        scans.add(CardReader.read(tag))
        Scan.WAITING
    } catch (e: CardReader.NotAHealthCard) {
        Scan.OTHER_CARD
    } catch (e: IOException) {
        Scan.LOST
    } catch (e: RuntimeException) {
        // Taken away while another one came, or the NFC service is gone. Only its kind is logged: it could quote the card.
        Log.w(TAG, e.javaClass.name)
        Scan.LOST
    }

    companion object {
        private const val TAG = "CardScanner"
        /** The card came while the app was in front, maybe on another page */
        const val IN_FRONT = "inFront"
    }
}
