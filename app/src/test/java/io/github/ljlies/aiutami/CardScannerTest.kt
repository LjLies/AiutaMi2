// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.DeadObjectException
import io.github.ljlies.aiutami.medical.CardScanner
import io.github.ljlies.aiutami.medical.Scans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowNfcAdapter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [CardScannerTest.Nfc::class])
class CardScannerTest {
    private val scans = Scans()

    private fun scanner(): CardScanner {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        return CardScanner(activity, scans)
    }

    /** Transport tickets are left to their app: they have no IsoDep. */
    @Test
    fun onlyChipCards() {
        Nfc.dead = false
        val scanner = scanner()
        scanner.resume()
        assertNull(Nfc.filters)
        assertEquals(listOf(listOf("android.nfc.tech.IsoDep")), Nfc.techs!!.map { it.toList() })
        // What Android does with it
        val intent = Intent(shadowOf(Nfc.intent).savedIntent)
        assertNull(intent.action)
        intent.fillIn(Intent(NfcAdapter.ACTION_TECH_DISCOVERED).putExtra(NfcAdapter.EXTRA_TAG, ShadowNfcAdapter.createMockTag()), 0)
        assertTrue(scanner.open(intent))
        assertFalse("in front already", scans.wanted.value)
        scanner.pause()
        assertNull(Nfc.techs)
        assertThrows("even if the service keeps it", PendingIntent.CanceledException::class.java) { Nfc.intent!!.send() }
        assertFalse(scanner.open(Intent(Intent.ACTION_MAIN)))
        scanner.close()
    }

    /** The system may have just killed the NFC service. */
    @Test
    fun serviceGone() {
        Nfc.dead = true
        scanner().run {
            resume()
            pause()
            close()
        }
    }

    @Implements(NfcAdapter::class)
    class Nfc : ShadowNfcAdapter() {
        @Implementation
        override fun enableForegroundDispatch(activity: Activity?, intent: PendingIntent?, filters: Array<IntentFilter>?, techLists: Array<Array<String>>?) {
            if (dead) throw RuntimeException(DeadObjectException())
            Nfc.intent = intent
            Nfc.filters = filters
            techs = techLists
        }

        @Implementation
        override fun disableForegroundDispatch(activity: Activity?) {
            if (dead) throw RuntimeException(DeadObjectException())
            techs = null
        }

        companion object {
            var dead = false
            var intent: PendingIntent? = null
            var filters: Array<IntentFilter>? = null
            var techs: Array<Array<String>>? = null
        }
    }
}
