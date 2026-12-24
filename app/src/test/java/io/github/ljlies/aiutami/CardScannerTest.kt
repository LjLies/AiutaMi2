// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.app.Activity
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Looper
import io.github.ljlies.aiutami.medical.CardScanner
import io.github.ljlies.aiutami.medical.Scans
import org.junit.Assert.assertFalse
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [CardScannerTest.HangingNfc::class])
class CardScannerTest {
    /** Switching the reader on can hang until the system kills the NFC service. The app has to go on, and try again. */
    @Test
    fun nfcServiceHangs() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_NFC, true)
        val scanner = CardScanner(activity, Scans())
        val start = System.nanoTime()
        scanner.resume()
        while (HangingNfc.calls.get() == 0 && System.nanoTime() - start < 5e9) Thread.sleep(10)
        val pausing = System.nanoTime()
        scanner.pause()
        assertTrue("not waited for", System.nanoTime() - pausing < 1e9)
        scanner.resume()
        while (HangingNfc.calls.get() < 3 && System.nanoTime() - start < 15e9) Thread.sleep(10)
        scanner.pause()
        scanner.close()
        assertTrue("tried again", HangingNfc.calls.get() >= 3)
        assertFalse("never on the main thread", HangingNfc.onMain)
    }

    @Implements(NfcAdapter::class)
    class HangingNfc : ShadowNfcAdapter() {
        @Implementation
        override fun enableReaderMode(activity: Activity?, callback: NfcAdapter.ReaderCallback?, flags: Int, extras: Bundle?) {
            if (Looper.myLooper() == Looper.getMainLooper()) onMain = true
            calls.incrementAndGet()
            Thread.sleep(2_000)
            throw RuntimeException(DeadObjectException())
        }

        companion object {
            val calls = AtomicInteger()
            @Volatile var onMain = false
        }
    }
}
