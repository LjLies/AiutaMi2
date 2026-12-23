// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.R

/** For the staff: the patient's medical information is on this phone. */
@Composable
fun ArrivalScreen(words: Resources, onOpen: () -> Unit, onSay: () -> Unit) = Surface(Modifier.fillMaxSize()) {
    Column(
        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.MedicalInformation, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Text(words.getString(R.string.arrived_title), style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
        Text(words.getString(R.string.arrived_for_staff), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
            Text(words.getString(R.string.arrived_open), Modifier.padding(8.dp), style = MaterialTheme.typography.titleLarge)
        }
        FilledTonalButton(onClick = onSay) { Text(words.getString(R.string.arrived_say)) }
    }
}
