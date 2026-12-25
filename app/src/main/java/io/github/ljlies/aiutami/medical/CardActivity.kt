// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.ljlies.aiutami.ui.AiutaMiTheme
import io.github.ljlies.aiutami.ui.ArrivedScreen
import kotlinx.coroutines.launch

/**
 * On arrival, over the lock screen too: the way to Android's medical information, and the owner's health
 * card. Only while [ArrivalService] says that this is an emergency room, and nobody else's card.
 */
class CardActivity : ComponentActivity() {
    /** In Italian, as it's for the staff. AppCompatActivity would put the app's language back, before Android 13. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(ArrivalService.ITALIAN)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        lifecycleScope.launch { ArrivalService.card.collect { if (it == null) finish() } }
        setContent {
            val card by ArrivalService.card.collectAsStateWithLifecycle()
            AiutaMiTheme {
                card?.let {
                    ArrivedScreen(it, example = it === ArrivalService.EXAMPLE, onInfo = { MedicalInfo.open(this, back = true) }, onSay = { ArrivalService.sayAgain(this) }, onClose = ::finish)
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        ArrivalService.onPageLeft()
    }

    companion object {
        fun intent(context: Context) = Intent(context, CardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
