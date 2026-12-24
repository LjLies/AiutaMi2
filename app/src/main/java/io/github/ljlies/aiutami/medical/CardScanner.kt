// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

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
 * All the while and not just when a card is expected, so that Android never offers its list of apps
 * for the card. Also, switching the reader on or off with a card on it can hang Android's NFC service
 * for seconds, until the system kills it; so that's never done on the main thread, and it may fail.
 */
class CardScanner(private val activity: Activity, private val scans: Scans) {
    private val nfc: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private val worker = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var resumed = false

    fun resume() {
        resumed = true
        worker.execute { listen(RETRIES) }
    }

    private fun listen(retries: Int) {
        if (nfc == null || !resumed) return
        try {
            scans.on.value = nfc.isEnabled
            nfc.enableReaderMode(activity, ::read, FLAGS, null)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The NFC service isn't answering", e)
            // It's restarted by the system
            if (retries > 0) worker.schedule({ listen(retries - 1) }, RETRY_MS, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * To be called before the activity's own onPause(), where Android switches the reader off on the
     * main thread, unless it has been already.
     */
    fun pause() {
        resumed = false
        if (nfc == null) return
        val off = worker.submit {
            try {
                nfc.disableReaderMode(activity)
            } catch (e: RuntimeException) {
                Log.w(TAG, "The NFC service isn't answering", e)
            }
        }
        // Enough for it to be marked as off, without waiting for a service that hangs
        try { off.get(PAUSE_MS, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) { }
    }

    fun close() = worker.shutdown()

    /** Reads the card that opened the app; false if it wasn't one. Before [resume], as the reader is only switched on after reading it. */
    fun open(intent: Intent?): Boolean {
        if (intent?.action != NfcAdapter.ACTION_TECH_DISCOVERED || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return false
        val tag = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        if (tag == null) return false
        scans.wanted.value = true
        worker.execute { read(tag) }
        return true
    }

    private fun read(tag: Tag) {
        // The one before is still waiting for an answer
        if (scans.card.value != null) return
        scans.state.value = Scan.READING
        scans.state.value = try {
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
        // Done with it: Android too should leave it alone until it's taken away
        if (scans.state.value != Scan.LOST) try { nfc?.ignore(tag, IGNORE_MS, null, null) } catch (e: RuntimeException) { }
    }

    private companion object {
        const val TAG = "CardScanner"
        const val FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        const val RETRIES = 3
        const val RETRY_MS = 2_000L
        const val PAUSE_MS = 100L
        const val IGNORE_MS = 1_000
    }
}
