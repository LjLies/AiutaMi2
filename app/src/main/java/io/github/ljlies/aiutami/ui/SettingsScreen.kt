// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.ljlies.aiutami.Patient
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.MedicalInfo

/** Only on phones whose medical information can be shown */
class ArrivalSettings(val patient: Patient, val onTry: () -> Unit, val onPatient: (Patient) -> Unit)

private fun patientName(p: Patient) = when (p) {
    Patient.ASK -> R.string.patient_ask
    Patient.ALWAYS -> R.string.patient_always
    Patient.NEVER -> R.string.patient_never
}

@Composable
fun SettingsScreen(worth: Int, onWorth: (Int) -> Unit, onBack: () -> Unit, onAbout: () -> Unit, arrival: ArrivalSettings? = null, onCards: (() -> Unit)? = null) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<String?>(null) }
    val language = AppCompatDelegate.getApplicationLocales().toLanguageTags().take(2)
    Scaffold(topBar = { BackTopBar(stringResource(R.string.settings), onBack) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            Row2(stringResource(R.string.settings_worth), worthText(worth) + "\n" + stringResource(R.string.settings_worth_desc)) { dialog = "worth" }
            arrival?.let {
                Row2(stringResource(R.string.settings_patient), stringResource(patientName(it.patient)) + "\n" + stringResource(R.string.settings_patient_desc)) { dialog = "patient" }
                remember { MedicalInfo.editor(context) }?.let { editor ->
                    Row2(stringResource(R.string.settings_fill), stringResource(R.string.settings_fill_desc)) { context.open(editor, R.string.settings_locked_none) }
                }
                Row2(stringResource(R.string.settings_arrival), stringResource(R.string.settings_arrival_desc), it.onTry)
                if (Build.VERSION.SDK_INT >= 34) Row2(
                    stringResource(R.string.settings_locked), stringResource(if (opensWhenLocked()) R.string.settings_locked_on else R.string.settings_locked_desc),
                ) {
                    context.open(ArrivalService.lockedSetting(context), R.string.settings_locked_none)
                }
            }
            onCards?.let { Row2(stringResource(R.string.cards), stringResource(R.string.settings_cards_desc), it) }
            Row2(stringResource(R.string.settings_language), languageName(language)) { dialog = "language" }
            Row2(stringResource(R.string.about_title), stringResource(R.string.settings_about_desc), onAbout)
        }
    }
    when (dialog) {
        "worth" -> ChoiceDialog(stringResource(R.string.settings_worth), Balance.WORTH_CHOICES, worth, { worthText(it) }) {
            onWorth(it)
            dialog = null
        }
        "patient" -> ChoiceDialog(stringResource(R.string.settings_patient), Patient.entries, arrival!!.patient, { stringResource(patientName(it)) }) {
            arrival.onPatient(it)
            dialog = null
        }
        "language" -> ChoiceDialog(stringResource(R.string.settings_language), listOf("", "en", "it"), language, { languageName(it) }) {
            dialog = null
            AppCompatDelegate.setApplicationLocales(if (it.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(it))
        }
    }
}

/** Looked at again on coming back from the system's settings */
@Composable
internal fun opensWhenLocked(): Boolean {
    val context = LocalContext.current
    var opens by remember { mutableStateOf(ArrivalService.opensWhenLocked(context)) }
    LifecycleResumeEffect(Unit) {
        opens = ArrivalService.opensWhenLocked(context)
        onPauseOrDispose {}
    }
    return opens
}

/** On a locked phone the screen may stay off on arrival, unless Android's permission is given: a tap opens its setting. Nothing if it is. */
@Composable
internal fun LockedHint(color: Color, modifier: Modifier = Modifier) {
    if (Build.VERSION.SDK_INT < 34 || opensWhenLocked()) return
    val context = LocalContext.current
    Text(
        stringResource(R.string.locked_hint),
        modifier.fillMaxWidth().clickable { context.open(ArrivalService.lockedSetting(context), R.string.settings_locked_none) }.padding(vertical = 12.dp),
        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = color,
    )
}

@Composable
private fun worthText(km: Int): String =
    if (km == Balance.AUTOMATIC) stringResource(R.string.settings_worth_auto) else stringResource(R.string.settings_worth_value, km)

@Composable
private fun languageName(tag: String): String = when (tag) {
    "en" -> "English"
    "it" -> "Italiano"
    else -> stringResource(R.string.language_system)
}

@Composable
private fun Row2(title: String, desc: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) }, supportingContent = { Text(desc) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent), modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<T>, selected: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = { onPick(selected) },
        title = { Text(title) },
        text = {
            Column {
                for (o in options) Row(
                    Modifier.fillMaxWidth().selectable(selected = o == selected, onClick = { onPick(o) }).padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = o == selected, onClick = { onPick(o) })
                    Text(label(o), style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        confirmButton = {},
    )
}
