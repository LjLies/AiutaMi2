// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.medical.CardReader
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.replaced
import io.github.ljlies.aiutami.medical.with
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** The family's health cards, after the phone's own unlocking. With [arrival], this phone can show its owner's at the emergency room. */
@Composable
fun CardsScreen(store: CardStore, arrival: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    /** null while locked */
    var cards by remember { mutableStateOf(if (store.any) null else emptyList<HealthCard>()) }
    var unreadable by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    Secret()
    fun load() {
        scope.launch {
            val all = withContext(Dispatchers.IO) { store.load() }
            unreadable = all == null
            cards = all
        }
    }
    fun save(all: List<HealthCard>) {
        scope.launch {
            failed = !withContext(Dispatchers.IO) { store.save(all) }
            if (!failed) cards = all
        }
    }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) load() }
    val title = stringResource(R.string.cards_unlock_title)
    fun unlock() {
        @Suppress("DEPRECATION") // The replacement needs a library before Android 11; this shows the same screen
        val ask = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, null)
        // Without a screen lock there's nothing to ask for
        if (ask == null) load() else unlock.launch(ask)
    }
    LaunchedEffect(Unit) { if (cards == null) unlock() }
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            scanning = false
            if (store.any) cards = null
        }
    }

    CardList(
        cards, unreadable, failed, arrival, NfcAdapter.getDefaultAdapter(context) != null, onBack,
        CardActions(
            onUnlock = ::unlock, onScan = { scanning = true },
            onForget = {
                unreadable = false
                save(emptyList())
            },
            onChange = { before, now -> cards?.let { save(it.replaced(before, now)) } },
            onRemove = { card -> cards?.let { save(it - card) } },
        ),
    )
    if (scanning) ScanDialog(arrival, onDone = { card ->
        scanning = false
        cards?.let { save(it.with(card)) }
    }, known = { card -> cards.orEmpty().any { it.taxCode == card.taxCode } }, onDismiss = { scanning = false })
}

class CardActions(
    val onUnlock: () -> Unit = {},
    val onScan: () -> Unit = {},
    /** Remove cards that can no longer be read */
    val onForget: () -> Unit = {},
    val onChange: (HealthCard, HealthCard) -> Unit = { _, _ -> },
    val onRemove: (HealthCard) -> Unit = {},
)

/** Not in screenshots, nor in the list of recent apps */
@Composable
private fun Secret() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** [cards] is null while they're locked, or if they're [unreadable]. */
@Composable
internal fun CardList(
    cards: List<HealthCard>?, unreadable: Boolean, failed: Boolean, arrival: Boolean, nfc: Boolean, onBack: () -> Unit, actions: CardActions = CardActions(),
) {
    var editing by remember { mutableStateOf<HealthCard?>(null) }
    var removing by remember { mutableStateOf<HealthCard?>(null) }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.cards), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (failed) SoftCard(container = MaterialTheme.colorScheme.errorContainer) { Text(stringResource(R.string.cards_not_saved)) }
            when {
                unreadable -> SoftCard(container = MaterialTheme.colorScheme.errorContainer) {
                    Text(stringResource(R.string.cards_unreadable))
                    FilledTonalButton(onClick = actions.onForget) { Text(stringResource(R.string.cards_forget)) }
                }
                cards == null -> Button(onClick = actions.onUnlock, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cards_unlock))
                }
                else -> {
                    if (cards.isEmpty()) Text(stringResource(R.string.cards_intro))
                    for (card in cards) CardView(card) {
                        if (arrival) Row(
                            Modifier.fillMaxWidth().toggleable(card.mine, role = Role.Switch) { actions.onChange(card, card.copy(mine = it)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.card_mine), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(12.dp))
                            Switch(card.mine, onCheckedChange = null)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editing = card }) { Text(stringResource(if (card.doctor.isEmpty() && card.doctorPhone.isEmpty()) R.string.card_doctor_add else R.string.card_doctor_edit)) }
                            TextButton(onClick = { removing = card }) { Text(stringResource(R.string.arrived_remove)) }
                        }
                    }
                    if (nfc) FilledTonalButton(onClick = actions.onScan, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Contactless, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.card_scan))
                    } else Text(stringResource(R.string.card_no_nfc))
                    Text(stringResource(R.string.cards_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    editing?.let { card ->
        DoctorDialog(card, onDismiss = { editing = null }) {
            editing = null
            actions.onChange(card, it)
        }
    }
    removing?.let { card ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.card_remove_title, card.name + " " + card.surname)) },
            text = { Text(stringResource(R.string.card_remove_text)) },
            confirmButton = {
                Button(onClick = {
                    removing = null
                    actions.onRemove(card)
                }) { Text(stringResource(R.string.arrived_remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What's on [card], large enough to be copied by somebody else. [dial] where the phone is unlocked. */
@Composable
private fun CardView(card: HealthCard, dial: Boolean = true, more: @Composable () -> Unit = {}) = SoftCard {
    val context = LocalContext.current
    Text(card.surname + " " + card.name, style = MaterialTheme.typography.titleLarge)
    Labelled(stringResource(R.string.card_tax_code)) {
        Text(card.taxCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
    }
    card.born?.let { Labelled(stringResource(R.string.card_born)) { Text(it.format(DATE) + if (card.sex.isEmpty()) "" else " · " + card.sex) } }
    if (card.number.isNotEmpty()) Labelled(stringResource(R.string.card_number)) { Text(card.number, fontFamily = FontFamily.Monospace) }
    card.expires?.let {
        val expired = it < LocalDate.now()
        Labelled(stringResource(if (expired) R.string.card_expired else R.string.card_expires)) {
            Text(it.format(DATE), color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
    if (card.doctor.isNotEmpty() || card.doctorPhone.isNotEmpty()) Labelled(stringResource(R.string.card_doctor)) {
        if (card.doctor.isNotEmpty()) Text(card.doctor)
        if (card.doctorPhone.isNotEmpty()) {
            if (dial) FilledTonalButton(onClick = { context.dial(card.doctorPhone) }) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(card.doctorPhone)
            } else Text(card.doctorPhone)
        }
    }
    more()
}

@Composable
private fun Labelled(label: String, content: @Composable () -> Unit) = Column {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    content()
}

/** On arrival, for the staff */
@Composable
fun ArrivedCard(card: HealthCard, example: Boolean, onClose: () -> Unit) = Scaffold(topBar = { BackTopBar(stringResource(R.string.card_notification), onClose) }) { padding ->
    Column(
        Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (example) Text(stringResource(R.string.card_example))
        CardView(card, dial = false)
    }
}

@Composable
private fun DoctorDialog(card: HealthCard, onDismiss: () -> Unit, onDone: (HealthCard) -> Unit) {
    var name by remember { mutableStateOf(card.doctor) }
    var phone by remember { mutableStateOf(card.doctorPhone) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.card_doctor)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_name)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                )
                OutlinedTextField(
                    phone, { phone = it }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_phone)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = { Button(onClick = { onDone(card.copy(doctor = name.trim(), doctorPhone = phone.trim())) }) { Text(stringResource(R.string.card_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private enum class Scan { WAITING, READING, LOST, OTHER_CARD }

/** Waits for a card. Of one that isn't [known] yet it asks whose it is, if this phone can show it on [arrival]. */
@Composable
private fun ScanDialog(arrival: Boolean, known: (HealthCard) -> Boolean, onDone: (HealthCard) -> Unit, onDismiss: () -> Unit) {
    val activity = LocalActivity.current ?: return
    val context = LocalContext.current
    val nfc = NfcAdapter.getDefaultAdapter(context) ?: return
    var on by remember { mutableStateOf(nfc.isEnabled) }
    var scan by remember { mutableStateOf(Scan.WAITING) }
    var read by remember { mutableStateOf<HealthCard?>(null) }
    LifecycleResumeEffect(Unit) {
        on = nfc.isEnabled
        nfc.enableReaderMode(activity, { tag: Tag ->
            // On a thread of its own
            if (read == null) {
                scan = Scan.READING
                try {
                    val card = CardReader.read(tag)
                    activity.runOnUiThread { if (!arrival || known(card)) onDone(card) else read = card }
                } catch (e: CardReader.NotAHealthCard) {
                    scan = Scan.OTHER_CARD
                } catch (e: IOException) {
                    scan = Scan.LOST
                } catch (e: SecurityException) {
                    // The card was taken away and another one came
                    scan = Scan.LOST
                }
            }
        }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, Bundle())
        onPauseOrDispose { nfc.disableReaderMode(activity) }
    }
    read?.let { card ->
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.card_whose, card.name + " " + card.surname)) },
            text = { Text(stringResource(R.string.card_whose_text)) },
            confirmButton = { Button(onClick = { onDone(card.copy(mine = true)) }) { Text(stringResource(R.string.patient_yes)) } },
            dismissButton = { FilledTonalButton(onClick = { onDone(card) }) { Text(stringResource(R.string.patient_no)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Contactless, null) },
        title = { Text(stringResource(R.string.card_scan)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(when {
                    !on -> R.string.card_nfc_off
                    scan == Scan.READING -> R.string.card_reading
                    scan == Scan.LOST -> R.string.card_lost
                    scan == Scan.OTHER_CARD -> R.string.card_other
                    else -> R.string.card_hold
                }))
                if (on && scan == Scan.READING) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            if (!on) Button(onClick = { context.open(Intent(Settings.ACTION_NFC_SETTINGS), R.string.settings_locked_none) }) { Text(stringResource(R.string.card_nfc_settings)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
