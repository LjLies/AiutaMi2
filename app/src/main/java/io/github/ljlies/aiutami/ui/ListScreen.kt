// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.ListState
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Sort
import io.github.ljlies.aiutami.medical.ArrivalService
import io.github.ljlies.aiutami.medical.Scan
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

class ListActions(
    val onEmergency: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onAskPermission: () -> Unit = {},
    val onSort: (Sort) -> Unit = {},
    val onFilter: (Filter) -> Unit = {},
    val onSaved: (Boolean) -> Unit = {},
    val onQuery: (String?) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onOpen: (String) -> Unit = {},
    val onBookmark: (Entry) -> Unit = {},
    val onRefresh: () -> Unit = {},
    /** Show further ones, or only the nearby ones again */
    val onFurther: (Boolean) -> Unit = {},
    val onNavigate: (Entry) -> Unit = {},
    /** No longer show the medical information on arrival */
    val onNoArrival: () -> Unit = {},
)

private const val UNFOLDING_MS = 450L
private const val POINTED_OUT_MS = 1200L

/**
 * The emergency rooms nearby, or the bookmarked ones. The bar on top always stays, for the emergency
 * numbers; what orders and filters the list makes room while scrolling down, and is back as soon
 * as one scrolls up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    state: ListState,
    hasPermission: Boolean,
    heading: Float?,
    listState: LazyListState = rememberLazyListState(),
    actions: ListActions = ListActions(),
    /** While asking for the location, also tell that health cards can be read: null if that isn't of use */
    cardScan: Scan? = null,
) {
    val searching = state.query != null
    BackHandler(searching) { actions.onQuery(null) }
    BackHandler(!searching && state.saved) { actions.onSaved(false) }
    val scope = rememberCoroutineScope()
    var jump by remember { mutableStateOf<Job?>(null) }
    var pointedOut by remember { mutableStateOf<String?>(null) }
    /** The card whose suggestion was followed: going back leads there */
    var cameFrom by rememberSaveable(state.saved, searching, state.sort, state.filter) { mutableStateOf<String?>(null) }
    val warned = isReady(state, hasPermission) && state.silent.isNotEmpty()
    fun place(key: String?) = state.entries.indexOfFirst { it.key == key }.takeIf { it >= 0 }?.plus(if (warned) 1 else 0)
    BackHandler(place(cameFrom) != null) {
        val origin = cameFrom
        cameFrom = null
        jump?.cancel()
        jump = scope.launch {
            pointedOut = origin
            place(origin)?.let { listState.animateScrollToItem(it) }
            delay(POINTED_OUT_MS)
            pointedOut = null
        }
    }
    val controls = rememberTopAppBarState()
    val behavior = TopAppBarDefaults.enterAlwaysScrollBehavior(controls, canScroll = {
        controls.heightOffset < 0 || listState.canScrollForward || listState.canScrollBackward
    })
    // Another list starts from its top, but the same one stays where it was when the app changes
    // language or one comes back from another screen
    val which = "${state.saved} $searching ${state.sort} ${state.filter}"
    var shown by rememberSaveable { mutableStateOf(which) }
    LaunchedEffect(which, state.ready) {
        if (state.ready && shown != which) {
            shown = which
            listState.scrollToItem(0)
            controls.heightOffset = 0f
        }
    }
    // The list follows its first card when others get before it. At the top, that would hide them
    // instead: a warning, or the closest ones as soon as there's a position.
    DisposableEffect(warned, state.entries.firstOrNull()?.key) {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) listState.requestScrollToItem(0)
        onDispose {}
    }
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TopBar(state, searching, actions) },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        Column(
            Modifier.padding(start = padding.calculateStartPadding(direction), top = padding.calculateTopPadding(), end = padding.calculateEndPadding(direction))
                .fillMaxSize().nestedScroll(behavior.nestedScrollConnection),
        ) {
            val medical = if (state.arrived) R.string.arrived_kept else if (state.destination == ArrivalService.ANYWHERE) R.string.arrival_any else null
            if (medical != null) Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                MedicalInfoStrip(stringResource(medical), stringResource(if (state.arrived) R.string.arrived_remove else R.string.cancel), actions.onNoArrival)
            }
            if (!searching) Collapsing(controls) { Controls(state, actions) }
            PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.weight(1f).fillMaxWidth()) {
                val ready = isReady(state, hasPermission)
                LazyColumn(
                    Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp + padding.calculateBottomPadding()),
                ) {
                    if (warned) item(key = 0) {
                        SoftCard(container = MaterialTheme.colorScheme.errorContainer) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    stringResource(R.string.silent, state.silent.joinToString(", ")),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }
                    when {
                        !state.ready -> {}
                        searching -> if (state.query.isNotBlank() && state.entries.isEmpty()) item(key = 1) { Hint(Icons.Filled.Search, stringResource(R.string.search_none)) }
                        state.saved -> if (state.entries.isEmpty()) item(key = 1) { Hint(Icons.Outlined.StarBorder, stringResource(R.string.no_bookmarks)) }
                        !hasPermission -> item(key = 1) {
                            SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
                                Text(stringResource(R.string.location_needed))
                                FilledTonalButton(onClick = actions.onAskPermission) { Text(stringResource(R.string.location_allow)) }
                            }
                            if (cardScan != null) {
                                Spacer(Modifier.height(12.dp))
                                ScanPrompt(nfc = true, cardScan, big = true, R.string.card_first, R.string.card_first_text)
                            }
                        }
                        state.location == null -> item(key = 1) { Hint(Icons.Filled.LocationOn, stringResource(R.string.locating)) }
                        state.entries.isEmpty() -> item(key = 1) { Hint(Icons.Filled.LocationOn, stringResource(R.string.no_facilities)) }
                    }
                    items(state.entries, key = { it.key }) { e ->
                        FacilityCard(
                            e, heading, e.key in state.expanded,
                            onToggle = { actions.onToggle(e.key) }, onBookmark = { actions.onBookmark(e) },
                            onNavigate = { actions.onNavigate(e) }, arrival = e.key == state.destination, onNoArrival = actions.onNoArrival,
                            onSuggestion = { key ->
                                place(key)?.let { item ->
                                    cameFrom = e.key
                                    actions.onOpen(key)
                                    jump?.cancel()
                                    jump = scope.launch {
                                        pointedOut = key
                                        listState.animateScrollToItem(item)
                                        // At the end of the list there's only room to go there once it has unfolded
                                        delay(UNFOLDING_MS)
                                        if (listState.firstVisibleItemIndex != item) listState.animateScrollToItem(item)
                                        delay(POINTED_OUT_MS)
                                        pointedOut = null
                                    }
                                }
                            },
                            modifier = Modifier.animateItem(), highlighted = e.key == pointedOut,
                        )
                    }
                    if (ready && !searching && !state.saved && state.entries.isNotEmpty()) item(key = 2) {
                        val km = ceil(state.entries.maxOf { it.metres ?: 0.0 } / 1000).toInt()
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(R.string.end_of_list, km), textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        jump?.cancel()
                                        jump = scope.launch {
                                            pointedOut = null
                                            listState.animateScrollToItem(0)
                                            controls.heightOffset = 0f
                                            actions.onFurther(false)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Filled.Navigation, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.list_nearby))
                                }
                                if (state.further) FilledTonalButton(onClick = { actions.onFurther(true) }, modifier = Modifier.weight(1f)) {
                                    Text(stringResource(R.string.list_further))
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Filled.Navigation, null, Modifier.size(18.dp).rotate(180f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Whether there's what it takes to show a list. */
private fun isReady(s: ListState, hasPermission: Boolean) = s.ready && (s.saved || s.query != null || hasPermission && s.location != null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(state: ListState, searching: Boolean, actions: ListActions) = TopAppBar(
    title = {
        if (searching) {
            val focus = remember { FocusRequester() }
            OutlinedTextField(
                value = state.query.orEmpty(), onValueChange = actions.onQuery, singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus), shape = RoundedCornerShape(28.dp),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else Text(stringResource(R.string.app_name), maxLines = 1, overflow = TextOverflow.Ellipsis)
    },
    actions = {
        if (searching) IconButton(onClick = { actions.onQuery(null) }) { Icon(Icons.Filled.Close, stringResource(R.string.search_close)) }
        else {
            val emergency = stringResource(R.string.emergency_button)
            TextButton(onClick = actions.onEmergency, modifier = Modifier.semantics { contentDescription = emergency }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                // With very large text there's only room for the number
                Text(if (LocalDensity.current.fontScale > 1.3f) "112" else emergency, maxLines = 1)
            }
            IconButton(onClick = { actions.onQuery("") }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
        }
        IconButton(onClick = actions.onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
    },
    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
)

/** Slides [content] up and away by the offset in [state], giving its room to what's below. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Collapsing(state: TopAppBarState, content: @Composable () -> Unit) = Box(
    Modifier.clipToBounds().layout { measurable, constraints ->
        val all = measurable.measure(constraints)
        val height = (all.height + state.heightOffset).roundToInt().coerceIn(0, all.height)
        layout(all.width, height) { all.place(0, height - all.height) }
    }.onSizeChanged { state.heightOffsetLimit = -it.height.toFloat() },
) { content() }

@Composable
private fun Controls(state: ListState, actions: ListActions) {
    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 4.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(state.sort == Sort.CLOSEST, { actions.onSort(Sort.CLOSEST) }, SegmentedButtonDefaults.itemShape(0, 2)) {
                Text(stringResource(R.string.sort_closest))
            }
            SegmentedButton(state.sort == Sort.BALANCE, { actions.onSort(Sort.BALANCE) }, SegmentedButtonDefaults.itemShape(1, 2)) {
                Text(stringResource(R.string.sort_balance))
            }
        }
        val f = state.filter
        Row(Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.saved, onClick = { actions.onSaved(!state.saved) }, label = { Text(stringResource(R.string.bookmarks)) },
                leadingIcon = { Icon(if (state.saved) Icons.Filled.Star else Icons.Outlined.StarBorder, null, Modifier.size(18.dp)) },
            )
            // The bookmarked ones are all shown: there's nothing to filter
            if (!state.saved) {
                // At least one stays on: a list of nothing is no use
                Chip(stringResource(R.string.filter_general), f.general) { actions.onFilter(f.copy(general = !f.general, special = f.special || f.general)) }
                Chip(stringResource(R.string.filter_special), f.special) {
                    actions.onFilter(f.copy(special = !f.special, general = f.general || f.special, kinds = emptySet()))
                }
            }
        }
        if (f.special && !state.saved) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in Kind.entries) if (k != Kind.GENERAL) Chip(stringResource(kindName(k)), k in f.kinds) {
                actions.onFilter(f.copy(kinds = if (k in f.kinds) f.kinds - k else f.kinds + k))
            }
        }
        Text(
            if (state.sort == Sort.CLOSEST) stringResource(R.string.legend_closest) else stringResource(R.string.legend_balance, state.worth),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp),
        )
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(text) },
        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
    )
}

@Composable
private fun Hint(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

fun kindName(k: Kind): Int = when (k) {
    Kind.GENERAL -> R.string.filter_general
    Kind.PEDIATRIC -> R.string.kind_pediatric
    Kind.OBSTETRIC -> R.string.kind_obstetric
    Kind.TRAUMA -> R.string.kind_trauma
    Kind.EYE -> R.string.kind_eye
    Kind.CARDIAC -> R.string.kind_cardiac
    Kind.DENTAL -> R.string.kind_dental
    Kind.FIRST_AID -> R.string.kind_first_aid
}
