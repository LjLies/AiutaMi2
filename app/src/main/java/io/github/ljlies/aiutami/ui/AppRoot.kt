// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ljlies.aiutami.AppViewModel
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Compass
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.MedicalInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class Screen {
    MAIN, EMERGENCY, SETTINGS, ABOUT;

    /** Where back leads from here */
    val parent get() = when (this) { MAIN, EMERGENCY, SETTINGS -> MAIN; ABOUT -> SETTINGS }
}

private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

@Composable
fun AppRoot(vm: AppViewModel) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    fun granted() = LOCATION.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var hasPermission by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasPermission = granted() }

    // Arriving has to be told precisely, and shown with a notification if the app isn't on screen
    var goingTo by rememberSaveable { mutableStateOf<String?>(null) }
    val askArrival = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPermission = granted()
        val f = goingTo?.let(Catalogue::parse)
        goingTo = null
        if (f != null && ArrivalService.allowed(context)) ArrivalService.follow(context, f)
        else if (f != null) Toast.makeText(context, R.string.arrival_needs_precise, Toast.LENGTH_LONG).show()
    }
    val destination by ArrivalService.destination.collectAsStateWithLifecycle()
    val medicalInfo = remember { MedicalInfo.screen(context) != null }
    fun arrival(f: Facility) {
        if (f.key == ArrivalService.destination.value) return ArrivalService.stop(context)
        goingTo = Catalogue.format(f)
        askArrival.launch(if (Build.VERSION.SDK_INT >= 33) LOCATION + Manifest.permission.POST_NOTIFICATIONS else LOCATION)
    }

    // Position, live data and compass only while the app is actually seen
    LifecycleStartEffect(hasPermission) {
        // It may have been granted meanwhile, in the system's settings
        hasPermission = granted()
        vm.start(hasPermission)
        onStopOrDispose { vm.stop() }
    }
    val query by vm.query.collectAsStateWithLifecycle()
    val state = vm.state.collectAsStateWithLifecycle().value.copy(query = query, medicalInfo = medicalInfo, destination = destination)
    val heading by remember { Compass.headings(context) }.collectAsStateWithLifecycle(initialValue = null)
    val declination = remember(state.location?.latitude?.roundToInt(), state.location?.longitude?.roundToInt()) {
        state.location?.let(Compass::declination) ?: 0f
    }
    val list = rememberLazyListState()
    WatchList(vm, list)

    ScreenHost(screen, { screen = screen.parent }) { s ->
        when (s) {
            Screen.MAIN -> ListScreen(
                state, hasPermission, heading?.let { it + declination }, list,
                remember(vm) {
                    ListActions(
                        onEmergency = { screen = Screen.EMERGENCY }, onSettings = { screen = Screen.SETTINGS }, onAskPermission = { ask.launch(LOCATION) },
                        onSort = vm::setSort, onFilter = vm::setFilter, onSaved = vm::setSaved, onQuery = vm::search,
                        onToggle = vm::toggle, onOpen = vm::open, onBookmark = vm::bookmark, onRefresh = vm::refresh, onFurther = vm::setFurther,
                        onArrival = { arrival(it.facility) },
                    )
                },
            )
            Screen.EMERGENCY -> EmergencyScreen(onBack = { screen = Screen.MAIN })
            Screen.SETTINGS -> SettingsScreen(
                state.worthChoice, vm::setWorth, onBack = { screen = Screen.MAIN }, onAbout = { screen = Screen.ABOUT },
                onTryArrival = if (medicalInfo) ({ ArrivalService.tryOut(context) }) else null,
            )
            Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
        }
    }
}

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
