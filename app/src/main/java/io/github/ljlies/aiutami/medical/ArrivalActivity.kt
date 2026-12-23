// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import io.github.ljlies.aiutami.ui.AiutaMiTheme
import io.github.ljlies.aiutami.ui.ArrivalScreen
import java.util.Locale

/**
 * Opens the phone's medical information, also over the lock screen and with the screen off. It stays
 * behind it, for the staff to open it again or if it can't be shown there.
 */
class ArrivalActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        // It's the staff who read it, so in Italian, like the announcement
        val words = createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.ITALIAN) })
        setContent { AiutaMiTheme { ArrivalScreen(words.resources, ::openMedicalInfo) { ArrivalService.say(this) } } }
        if (savedInstanceState == null) openMedicalInfo()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openMedicalInfo()
    }

    override fun onStart() {
        super.onStart()
        ArrivalService.seen.value = true
    }

    private fun openMedicalInfo() {
        try {
            MedicalInfo.screen(this)?.let(::startActivity)
        } catch (e: ActivityNotFoundException) {
            // It was there a moment ago
        } catch (e: SecurityException) {
            // Nor may this maker's be opened, whatever it declares
        }
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, ArrivalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
