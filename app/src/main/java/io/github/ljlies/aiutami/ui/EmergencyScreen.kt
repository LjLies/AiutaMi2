// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.R

/** Whom to call in Italy, and that they know better than the app. */
@Composable
fun EmergencyScreen(onBack: () -> Unit, onAmbulance: () -> Unit = {}, onCards: (() -> Unit)? = null) {
    val context = LocalContext.current
    Scaffold(topBar = { BackTopBar(stringResource(R.string.emergency_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SoftCard(container = MaterialTheme.colorScheme.errorContainer) {
                Text(stringResource(R.string.emergency_112_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.emergency_112))
                Button(
                    onClick = {
                        onAmbulance()
                        context.dial("112")
                    }, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                ) {
                    Icon(Icons.Filled.Call, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.emergency_call_112), style = MaterialTheme.typography.titleMedium)
                }
            }
            SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
                Text(stringResource(R.string.emergency_heed_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.emergency_heed))
            }
            onCards?.let {
                FilledTonalButton(onClick = it, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Badge, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cards))
                }
            }
            Numbers(stringResource(R.string.emergency_116117_title), stringResource(R.string.emergency_116117), listOf("116117"), "https://www.salute.gov.it/new/it/tema/nuova-assistenza-distrettuale/numero-europeo-cure-non-urgenti-116117/")
            Numbers(stringResource(R.string.emergency_118_title), stringResource(R.string.emergency_118), listOf("118"), onCall = onAmbulance)
            Numbers(stringResource(R.string.emergency_poison_title), stringResource(R.string.emergency_poison), listOf("02 66101029", "06 3054343"))
            Numbers(stringResource(R.string.emergency_1522_title), stringResource(R.string.emergency_1522), listOf("1522"), "https://www.1522.eu/")
            Numbers(stringResource(R.string.emergency_114_title), stringResource(R.string.emergency_114), listOf("114"))
        }
    }
}

@Composable
private fun Numbers(title: String, text: String, numbers: List<String>, website: String? = null, onCall: () -> Unit = {}) = SoftCard {
    val context = LocalContext.current
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(text)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (n in numbers) FilledTonalButton(onClick = {
            onCall()
            context.dial(n)
        }) {
            Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(n)
        }
        website?.let { TextButton(onClick = { context.browse(it) }) { Text(stringResource(R.string.emergency_more)) } }
    }
}
