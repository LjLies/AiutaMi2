// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.BuildConfig
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.regions.ProntoSoccorsi
import io.github.ljlies.aiutami.regions.Regions

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    Scaffold(topBar = { BackTopBar(stringResource(R.string.about_title), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME))
                Text(stringResource(R.string.about_summary))
            }
            Section(stringResource(R.string.about_crowding_title), stringResource(R.string.about_crowding))
            Section(stringResource(R.string.about_live_title), stringResource(R.string.about_live) + "\n" + Regions.all.joinToString("\n") { "• " + it.publisher + if (it is ProntoSoccorsi.Area) " (${ProntoSoccorsi.NAME})" else "" })
            Section(stringResource(R.string.about_data_title), stringResource(R.string.about_data))
            Section(stringResource(R.string.about_privacy_title), stringResource(R.string.about_privacy))
            Section(stringResource(R.string.about_independent_title), stringResource(R.string.about_independent))
            SoftCard {
                Text(stringResource(R.string.about_license_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.about_license))
                FilledTonalButton(onClick = { context.browse(BuildConfig.SOURCE_URL) }) { Text(stringResource(R.string.about_source)) }
            }
        }
    }
}

@Composable
private fun Section(title: String, text: String) = SoftCard {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(text)
}
