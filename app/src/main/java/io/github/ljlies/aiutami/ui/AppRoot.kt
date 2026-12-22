// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ljlies.aiutami.AppViewModel
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Compass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

enum class Screen {
    MAIN, SETTINGS, ABOUT;

    /** Where back leads from here */
    val parent get() = when (this) { MAIN, SETTINGS -> MAIN; ABOUT -> SETTINGS }
}

enum class Tab { NEARBY, BOOKMARKS }

private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

@Composable
fun AppRoot(vm: AppViewModel) {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    var tab by rememberSaveable { mutableStateOf(Tab.NEARBY) }
    fun granted() = LOCATION.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    var hasPermission by remember { mutableStateOf(granted()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { hasPermission = granted() }

    // Position, live data and compass only while the app is actually seen
    LifecycleStartEffect(hasPermission) {
        // It may have been granted meanwhile, in the system's settings
        hasPermission = granted()
        vm.start(hasPermission)
        onStopOrDispose { vm.stop() }
    }
    val query by vm.query.collectAsStateWithLifecycle()
    val state = vm.state.collectAsStateWithLifecycle().value.copy(query = query)
    val heading by remember { Compass.headings(context) }.collectAsStateWithLifecycle(initialValue = null)
    val declination = remember(state.location?.latitude?.roundToInt(), state.location?.longitude?.roundToInt()) {
        state.location?.let(Compass::declination) ?: 0f
    }
    val nearbyList = rememberLazyListState()
    val bookmarkList = rememberLazyListState()
    WatchList(vm, if (tab == Tab.NEARBY) nearbyList else bookmarkList, tab)

    ScreenHost(screen, { screen = screen.parent }) { s ->
        when (s) {
            Screen.MAIN -> Scaffold(
                bottomBar = {
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == Tab.NEARBY, onClick = { tab = Tab.NEARBY },
                            icon = { Icon(Icons.Filled.NearMe, null) }, label = { Text(stringResource(R.string.tab_nearby)) },
                        )
                        NavigationBarItem(
                            selected = tab == Tab.BOOKMARKS, onClick = { tab = Tab.BOOKMARKS },
                            icon = { Icon(Icons.Filled.Star, null) }, label = { Text(stringResource(R.string.tab_bookmarks)) },
                        )
                    }
                },
            ) { padding ->
                val bottom = padding.calculateBottomPadding()
                Box(Modifier.padding(bottom = bottom).consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))) {
                    ListScreen(
                        state, tab, hasPermission, heading?.let { it + declination },
                        insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        listState = if (tab == Tab.NEARBY) nearbyList else bookmarkList,
                        actions = remember(vm) {
                            ListActions(
                                onSettings = { screen = Screen.SETTINGS }, onAskPermission = { ask.launch(LOCATION) },
                                onSort = vm::setSort, onFilter = vm::setFilter, onQuery = vm::search,
                                onToggle = vm::toggle, onBookmark = vm::bookmark, onRefresh = vm::refresh,
                            )
                        },
                    )
                }
            }
            Screen.SETTINGS -> SettingsScreen(state.worth, vm::setWorth, onBack = { screen = Screen.MAIN }, onAbout = { screen = Screen.ABOUT })
            Screen.ABOUT -> AboutScreen(onBack = { screen = Screen.SETTINGS })
        }
    }
}

/** Tells the model which cards are on screen, when to keep still and when to add more. */
@OptIn(FlowPreview::class)
@Composable
private fun WatchList(vm: AppViewModel, list: LazyListState, tab: Tab) {
    LaunchedEffect(list, tab) {
        // Only cards that stay on screen for a moment: a quick fling asks for nothing
        snapshotFlow { list.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }.toSet() }
            .distinctUntilChanged().debounce(500).collect { vm.setVisible(it, tab == Tab.BOOKMARKS) }
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collect { if (it) vm.hold() }
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            info.totalItemsCount > 0 && (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 8
        }.distinctUntilChanged().filter { it }.collect { vm.loadMore() }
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
