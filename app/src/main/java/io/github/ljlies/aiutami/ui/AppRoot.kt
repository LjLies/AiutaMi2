// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.Manifest
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ljlies.aiutami.AppViewModel
import io.github.ljlies.aiutami.Patient
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.Settings
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Compass
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.CardStore
import io.github.ljlies.aiutami.medical.MedicalInfo
import io.github.ljlies.aiutami.medical.Scan
import io.github.ljlies.aiutami.medical.Scans
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class Screen {
    MAIN, EMERGENCY, SETTINGS, ABOUT, CARDS, EMERGENCY_CARDS;

    /** Where back leads from here */
    val parent get() = when (this) { MAIN, EMERGENCY, SETTINGS -> MAIN; ABOUT, CARDS -> SETTINGS; EMERGENCY_CARDS -> EMERGENCY }
}

private const val TRIAL = "trial"
private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

@Composable
fun AppRoot(vm: AppViewModel, scans: Scans) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    fun granted() = LOCATION.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var hasPermission by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasPermission = granted() }

    val destination by ArrivalService.destination.collectAsStateWithLifecycle()
    val arrived by ArrivalService.kept.collectAsStateWithLifecycle()
    val medicalInfo = remember { MedicalInfo.screen(context) != null }
    /** Where one is about to go, while asking who the patient is; then, while asking for permissions, [TRIAL] too. [ArrivalService.ANYWHERE] if an ambulance decides. */
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    var goingTo by rememberSaveable { mutableStateOf<String?>(null) }
    // Arriving has to be told precisely, and shown with a notification
    val askArrival = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = granted()
        val f = goingTo?.takeIf { it != TRIAL && it != ArrivalService.ANYWHERE }?.let(Catalogue::parse)
        if (!ArrivalService.allowed(context)) Toast.makeText(context, R.string.arrival_needs_precise, Toast.LENGTH_LONG).show()
        else if (goingTo == TRIAL) ArrivalService.tryOut(context)
        else if (goingTo != null) ArrivalService.follow(context, f)
        goingTo = null
        f?.let(context::navigateTo)
    }
    fun askArrival(where: String) {
        goingTo = where
        askArrival.launch(if (Build.VERSION.SDK_INT >= 33) LOCATION + Manifest.permission.POST_NOTIFICATIONS else LOCATION)
    }
    val settings = remember { Settings(context) }
    val cards = remember { CardStore(context) }
    var patient by remember { mutableStateOf(settings.patient) }
    fun navigate(f: Facility) = when {
        !medicalInfo || !f.placed || f.key == destination || patient == Patient.NEVER -> context.navigateTo(f)
        patient == Patient.ALWAYS -> askArrival(Catalogue.format(f))
        else -> asking = Catalogue.format(f)
    }
    /** Just before a call for an ambulance: the question waits behind the phone app, for when the call is over. */
    fun ambulance() {
        if (!medicalInfo || patient == Patient.NEVER || destination != null) return
        if (patient == Patient.ALWAYS && ArrivalService.allowed(context)) ArrivalService.follow(context, null)
        else asking = ArrivalService.ANYWHERE
    }
    asking?.let { where ->
        PatientDialog(
            stringResource(if (where == ArrivalService.ANYWHERE) R.string.patient_text_any else R.string.patient_text),
            onYes = {
                asking = null
                askArrival(where)
            },
            onNo = {
                asking = null
                // It was for another emergency room
                if (destination != null) ArrivalService.stop(context)
                if (where != ArrivalService.ANYWHERE) context.navigateTo(Catalogue.parse(where))
            },
            onDismiss = { asking = null },
        )
    }

    // Position, live data and compass only while the app is actually seen
    LifecycleStartEffect(hasPermission) {
        // It may have been granted meanwhile, in the system's settings
        hasPermission = granted()
        vm.start(hasPermission)
        onStopOrDispose { vm.stop() }
    }
    val query by vm.query.collectAsStateWithLifecycle()
    val state = vm.state.collectAsStateWithLifecycle().value.copy(query = query, destination = destination, arrived = arrived)
    val heading by remember { Compass.headings(context) }.collectAsStateWithLifecycle(initialValue = null)
    val declination = remember(state.location?.latitude?.roundToInt(), state.location?.longitude?.roundToInt()) {
        state.location?.let(Compass::declination) ?: 0f
    }
    val list = rememberLazyListState()
    WatchList(vm, list)

    // A health card can be held to the phone on any screen
    val onCards = screen == Screen.CARDS || screen == Screen.EMERGENCY_CARDS
    val scanned by scans.count.collectAsStateWithLifecycle()
    val wanted by scans.wanted.collectAsStateWithLifecycle()
    val scan by scans.state.collectAsStateWithLifecycle()
    val nfcOn by scans.on.collectAsStateWithLifecycle()
    LaunchedEffect(scanned, wanted) {
        if ((scans.cards.value.isNotEmpty() || wanted) && !onCards) screen = Screen.CARDS
        scans.wanted.value = false
    }
    LaunchedEffect(scan) {
        // The cards' page says it by itself
        if (!onCards && !scans.wanted.value) when (scan) {
            Scan.LOST -> R.string.card_lost
            Scan.OTHER_CARD -> R.string.card_other
            else -> null
        }?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    ScreenHost(screen, {
        if (onCards) scans.clear()
        screen = screen.parent
    }) { s ->
        when (s) {
            Screen.MAIN -> ListScreen(
                state, hasPermission, heading?.let { it + declination }, list,
                remember(vm, destination) {
                    ListActions(
                        onEmergency = { screen = Screen.EMERGENCY }, onSettings = { screen = Screen.SETTINGS }, onAskPermission = { ask.launch(LOCATION) },
                        onSort = vm::setSort, onFilter = vm::setFilter, onSaved = vm::setSaved, onQuery = vm::search,
                        onToggle = vm::toggle, onOpen = vm::open, onBookmark = vm::bookmark, onRefresh = vm::refresh, onFurther = vm::setFurther,
                        onNavigate = { navigate(it.facility) }, onNoArrival = { ArrivalService.stop(context) },
                    )
                },
                cardScan = if (nfcOn == true && !cards.any) scan else null,
            )
            Screen.EMERGENCY -> EmergencyScreen(
                onBack = { screen = Screen.MAIN }, onAmbulance = { ambulance() },
                onCards = if (cards.any) ({ screen = Screen.EMERGENCY_CARDS }) else null,
            )
            Screen.SETTINGS -> SettingsScreen(
                state.worthChoice, vm::setWorth, onBack = { screen = Screen.MAIN }, onAbout = { screen = Screen.ABOUT },
                arrival = if (!medicalInfo) null else ArrivalSettings(patient, onTry = { askArrival(TRIAL) }) {
                    settings.patient = it
                    patient = it
                },
                onCards = if (cards.any || NfcAdapter.getDefaultAdapter(context) != null) ({ screen = Screen.CARDS }) else null,
            )
            Screen.CARDS, Screen.EMERGENCY_CARDS -> CardsScreen(cards, scans, arrival = medicalInfo, onBack = {
                scans.clear()
                screen = s.parent
            })
            Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
        }
    }
}

/** Asked on the way out, when it's of use: only the patient's own phone has the right medical information. */
@Composable
internal fun PatientDialog(text: String, onYes: () -> Unit, onNo: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Outlined.MedicalInformation, null) },
    title = { Text(stringResource(R.string.patient_title)) },
    text = { Text(text) },
    confirmButton = { Button(onClick = onYes) { Text(stringResource(R.string.patient_yes)) } },
    dismissButton = { FilledTonalButton(onClick = onNo) { Text(stringResource(R.string.patient_no)) } },
)

/** Tells the model which cards are on screen, and when to keep still. */
@OptIn(FlowPreview::class)
@Composable
private fun WatchList(vm: AppViewModel, list: LazyListState) {
    LaunchedEffect(list) {
        // Only cards that stay on screen for a moment: a quick fling asks for nothing
        snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet() }
            .distinctUntilChanged().debounce(500).collect { vm.setVisible(it) }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { if (it) vm.hold() }
    }
}

private const val BACK_MS = 300

/**
 * Shows [screen], with predictive back: while the back gesture is held, the screen shrinks and
 * fades towards the one behind it, following the finger. Letting go completes it ([onBack]),
 * cancelling puts it back. Forward moves just cross-fade.
 */
@Composable
internal fun ScreenHost(screen: Screen, onBack: () -> Unit, content: @Composable (Screen) -> Unit) {
    val screens = remember { SeekableTransitionState(screen) }
    LaunchedEffect(screen) { screens.animateTo(screen) }
    PredictiveBackHandler(enabled = screen != Screen.MAIN) { progress ->
        try {
            progress.collect { screens.seekTo(it.progress, screen.parent) }
            onBack()
        } catch (e: CancellationException) {
            // The gesture was cancelled, and so is this coroutine: the way back must not be
            withContext(NonCancellable) { screens.animateTo(screen) }
            throw e
        }
    }
    rememberTransition(screens, label = "screen").AnimatedContent(
        transitionSpec = {
            // Back: the screen behind is already there, underneath; this one shrinks, staying
            // solid until near the end, so mid-gesture it reads as a card being pulled away
            if (targetState.ordinal < initialState.ordinal) ContentTransform(
                EnterTransition.None,
                scaleOut(tween(BACK_MS, easing = LinearEasing), targetScale = 0.9f) +
                    fadeOut(tween(BACK_MS / 3, delayMillis = BACK_MS * 2 / 3, easing = LinearEasing)),
                targetContentZIndex = -1f,
            )
            else fadeIn() togetherWith fadeOut()
        },
    ) { content(it) }
}
