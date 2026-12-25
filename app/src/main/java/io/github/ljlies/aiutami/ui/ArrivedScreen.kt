// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.medical.HealthCard

/** On arrival, for the staff */
@Composable
fun ArrivedScreen(card: HealthCard, example: Boolean, onInfo: () -> Unit, onSay: () -> Unit, onClose: () -> Unit) =
    Scaffold(topBar = { BackTopBar(stringResource(R.string.arrived_staff), onClose) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Button(onClick = onInfo, Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.arrived_info), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.arrived_info_what), textAlign = TextAlign.Center)
                }
            }
            Text(stringResource(if (example) R.string.card_example else R.string.arrived_card), style = MaterialTheme.typography.titleMedium)
            CardView(card, dial = false)
            TextButton(onClick = onSay, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.arrived_say)) }
        }
    }
