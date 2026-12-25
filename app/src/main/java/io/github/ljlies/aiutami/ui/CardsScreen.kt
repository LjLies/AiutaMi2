// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.nfc.NfcAdapter
import android.os.Build
import android.os.CancellationSignal
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.HealthCard
import io.github.ljlies.aiutami.medical.Scan
import io.github.ljlies.aiutami.medical.Scans
import io.github.ljlies.aiutami.medical.replaced
import io.github.ljlies.aiutami.medical.with
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** The family's health cards, after the phone's own unlocking. With [arrival], this phone can show its owner's at the emergency room. */
@Composable
fun CardsScreen(store: CardStore, scans: Scans, arrival: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    /** null while locked */
    var cards by remember { mutableStateOf(if (store.any) null else emptyList<HealthCard>()) }
    var unreadable by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val scan by scans.state.collectAsStateWithLifecycle()
    val waiting by scans.cards.collectAsStateWithLifecycle()
    val read = waiting.firstOrNull()
    val count by scans.count.collectAsStateWithLifecycle()
    val saving = remember { Mutex() }
    /** The first card has just been read */
    var first by remember { mutableStateOf(false) }
    val on by scans.on.collectAsStateWithLifecycle()

    Secret()
    fun load() {
        scope.launch {
            val all = withContext(Dispatchers.IO) { store.load() }
            // Unlocked twice, for two cards: a late answer must not undo what has changed since
            if (cards != null) return@launch
            unreadable = all == null
            cards = all
        }
    }
    fun save(all: List<HealthCard>) {
        // Shown at once, as another change can come before it's saved
        val before = cards
        cards = all
        scope.launch {
            saving.withLock { failed = !withContext(Dispatchers.IO) { store.save(all) } }
            if (failed && cards != null) cards = before
        }
    }
    val unlock = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) load() }
    val title = stringResource(R.string.cards_unlock_title)
    val done = if (read == null) null else stringResource(R.string.cards_unlock_read)
    fun unlock() {
        @Suppress("DEPRECATION") // The replacement needs a library before Android 11; this shows the same screen
        val ask = context.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, done)
        when {
            // Without a screen lock there's nothing to ask for
            ask == null -> load()
            // It stays above this page, instead of taking its place
            Build.VERSION.SDK_INT >= 30 -> if (!asking) {
                asking = true
                BiometricPrompt.Builder(context).setTitle(title).apply { done?.let(::setSubtitle) }
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build().authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            asking = false
                            load()
                        }

                        override fun onAuthenticationError(code: Int, message: CharSequence) { asking = false }
                    })
            }
            else -> unlock.launch(ask)
        }
    }
    // Not while reading: touching the phone could move the card. If that fails, it's for another try first.
    LaunchedEffect(count, scan) { if (cards == null && !unreadable && scan == Scan.WAITING) unlock() }
    fun keep(card: HealthCard) {
        val all = cards ?: return
        read?.let(scans::done)
        if (all.isEmpty()) first = true
        save(all.with(card))
        // It may be there already, or out of sight
        Toast.makeText(context, resources.getString(R.string.card_kept, card.name + " " + card.surname), Toast.LENGTH_SHORT).show()
    }
    val known = read?.let { card -> cards.orEmpty().any { it.taxCode == card.taxCode } } == true
    LaunchedEffect(read, cards != null) { read?.let { if (!arrival || known) keep(it) } }
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            if (store.any) cards = null
        }
    }

    CardList(
        cards, unreadable, failed, arrival, if (NfcAdapter.getDefaultAdapter(context) == null) null else on != false, scan, onBack,
        CardActions(
            onUnlock = ::unlock,
            onForget = {
                unreadable = false
                save(emptyList())
            },
            onChange = { before, now -> cards?.let { save(it.replaced(before, now)) } },
            onRemove = { card -> cards?.let { save(it - card) } },
        ),
        first,
    )
    read?.takeIf { cards != null && arrival && !known }?.let { card ->
        AlertDialog(
            onDismissRequest = { scans.done(card) },
            title = { Text(stringResource(R.string.card_whose, card.name + " " + card.surname)) },
            text = { Text(stringResource(R.string.card_whose_text)) },
            confirmButton = { Button(onClick = { keep(card.copy(mine = true)) }) { Text(stringResource(R.string.patient_yes)) } },
            dismissButton = { FilledTonalButton(onClick = { keep(card) }) { Text(stringResource(R.string.patient_no)) } },
        )
    }
}

class CardActions(
    val onUnlock: () -> Unit = {},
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

/** [cards] is null while they're locked, or if they're [unreadable]; [nfc] if there's none, and false if it's off. */
@Composable
internal fun CardList(
    cards: List<HealthCard>?, unreadable: Boolean, failed: Boolean, arrival: Boolean, nfc: Boolean?, scan: Scan, onBack: () -> Unit, actions: CardActions = CardActions(),
    first: Boolean = false,
) {
    var editing by remember { mutableStateOf<HealthCard?>(null) }
    var removing by remember { mutableStateOf<HealthCard?>(null) }
    Scaffold(topBar = { BackTopBar(stringResource(R.string.cards), onBack) }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val none = cards?.isEmpty() == true
            if (none) ScanPrompt(nfc, scan, big = true)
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
                    else if (first) SoftCard(container = MaterialTheme.colorScheme.primaryContainer) { Text(stringResource(R.string.cards_where)) }
                    for (card in cards) CardView(card) {
                        if (arrival) Row(
                            Modifier.fillMaxWidth().toggleable(card.mine, role = Role.Switch) { actions.onChange(card, card.copy(mine = it)) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.card_mine), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(12.dp))
                            Switch(card.mine, onCheckedChange = null)
                        }
                        if (arrival && card.mine) LockedHint(MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { editing = card }) { Text(stringResource(if (card.hasDoctor) R.string.card_doctor_edit else R.string.card_doctor_add)) }
                            TextButton(onClick = { removing = card }) { Text(stringResource(R.string.arrived_remove)) }
                        }
                    }
                }
            }
            if (!none) ScanPrompt(nfc, scan, big = false)
            Text(stringResource(R.string.cards_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    if (card.hasDoctor) Labelled(stringResource(R.string.card_doctor)) {
        if (card.doctor.isNotEmpty()) Text(card.doctor)
        if (!dial) for (phone in card.doctorPhones) Text(phone, style = MaterialTheme.typography.titleMedium)
        else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (phone in card.doctorPhones) FilledTonalButton(onClick = { context.dial(phone) }) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(phone)
            }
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

@Composable
private fun DoctorDialog(card: HealthCard, onDismiss: () -> Unit, onDone: (HealthCard) -> Unit) {
    var name by remember { mutableStateOf(card.doctor) }
    var phone by remember { mutableStateOf(card.doctorPhone) }
    var phone2 by remember { mutableStateOf(card.doctorPhone2) }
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
                OutlinedTextField(
                    phone2, { phone2 = it }, singleLine = true, label = { Text(stringResource(R.string.card_doctor_phone2)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = { Button(onClick = { onDone(card.copy(doctor = name.trim(), doctorPhone = phone.trim(), doctorPhone2 = phone2.trim())) }) { Text(stringResource(R.string.card_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Cards are read as long as the page is open, so there's nothing to tap. [big], with a circle that breathes, if none has been read yet. */
@Composable
internal fun ScanPrompt(nfc: Boolean?, scan: Scan, big: Boolean, title: Int = R.string.card_scan, hint: Int = R.string.card_hold) = SoftCard {
    val context = LocalContext.current
    val text = stringResource(when {
        nfc == null -> R.string.card_no_nfc
        !nfc -> R.string.card_nfc_off
        scan == Scan.READING -> R.string.card_reading
        scan == Scan.LOST -> R.string.card_lost
        scan == Scan.OTHER_CARD -> R.string.card_other
        else -> hint
    })
    val spoken = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    if (big && nfc == true) Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val breath by rememberInfiniteTransition(label = "breath").animateFloat(1f, 1.08f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "size")
        Box(
            // Only drawn again, not laid out
            Modifier.size(140.dp).graphicsLayer {
                scaleX = breath
                scaleY = breath
            }.background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Contactless, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(text, spoken, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Contactless, null, tint = MaterialTheme.colorScheme.primary)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(text, spoken)
        }
    }
    if (nfc == false) FilledTonalButton(onClick = { context.open(Intent(Settings.ACTION_NFC_SETTINGS), R.string.settings_locked_none) }) { Text(stringResource(R.string.card_nfc_settings)) }
    else if (nfc == true && scan == Scan.READING) LinearProgressIndicator(Modifier.fillMaxWidth())
}
