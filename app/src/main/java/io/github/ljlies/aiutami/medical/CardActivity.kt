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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import io.github.ljlies.aiutami.ui.AiutaMiTheme
import io.github.ljlies.aiutami.ui.ArrivedCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The owner's health card, over the lock screen too: only while [ArrivalService] says that this is
 * an emergency room, and nobody else's card.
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
        var card by mutableStateOf<HealthCard?>(null)
        lifecycleScope.launch {
            ArrivalService.card.collect { shown ->
                card = when (shown) {
                    CardShown.MINE -> withContext(Dispatchers.IO) { CardStore(this@CardActivity).load() }?.find { it.mine }
                    CardShown.EXAMPLE -> ArrivalService.EXAMPLE
                    CardShown.NONE -> null
                }
                if (card == null) finish()
            }
        }
        setContent { AiutaMiTheme { card?.let { ArrivedCard(it, example = it === ArrivalService.EXAMPLE, onClose = ::finish) } } }
    }

    override fun onStart() {
        super.onStart()
        ArrivalService.cardOpen.value = true
    }

    override fun onStop() {
        ArrivalService.cardOpen.value = false
        super.onStop()
    }

    companion object {
        fun intent(context: Context) = Intent(context, CardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}
