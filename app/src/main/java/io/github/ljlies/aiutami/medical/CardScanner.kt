// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.util.concurrent.Executors

enum class Scan { WAITING, READING, LOST, OTHER_CARD }

/** Where reading a card is at. It outlives the activity, but isn't saved anywhere. */
class Scans : ViewModel() {
    val state = MutableStateFlow(Scan.WAITING)
    /** The card just read, until it's kept or left alone */
    val card = MutableStateFlow<HealthCard?>(null)
    /** The app was opened by holding a card to the phone, so the cards' page is wanted at once. */
    val wanted = MutableStateFlow(false)
    /** Whether NFC is on; null if it isn't known yet */
    val on = MutableStateFlow<Boolean?>(null)

    fun clear() {
        card.value = null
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

    /** From the activity's onResume() */
    fun resume() {
        if (nfc == null) return
        // It waits for the NFC service, if that's busy
        worker.execute { service { scans.on.value = nfc.isEnabled } }
        // Android adds the card to the intent
        val intent = Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(IN_FRONT, true)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pending = PendingIntent.getActivity(activity, 0, intent, flags)
        service { nfc.enableForegroundDispatch(activity, pending, null, arrayOf(arrayOf(IsoDep::class.java.name))) }
    }

    /** From the activity's onPause() */
    fun pause() {
        if (nfc != null) service { nfc.disableForegroundDispatch(activity) }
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
        worker.execute { scans.state.value = read(tag) }
        return true
    }

    private fun read(tag: Tag): Scan {
        // The one before is still waiting for an answer
        if (scans.card.value != null) return Scan.WAITING
        return try {
            scans.card.value = CardReader.read(tag)
            Scan.WAITING
        } catch (e: CardReader.NotAHealthCard) {
            Scan.OTHER_CARD
        } catch (e: IOException) {
            Scan.LOST
        } catch (e: RuntimeException) {
            // Taken away while another one came, or the NFC service is gone. Not logged: it could quote the card.
            Scan.LOST
        }
    }

    companion object {
        private const val TAG = "CardScanner"
        /** The card came while the app was in front, maybe on another page */
        const val IN_FRONT = "inFront"
    }
}
