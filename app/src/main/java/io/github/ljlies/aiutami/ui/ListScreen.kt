// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.StarBorder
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.ListState
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Sort
import kotlinx.coroutines.launch

class ListActions(
    val onSettings: () -> Unit = {},
    val onAskPermission: () -> Unit = {},
    val onSort: (Sort) -> Unit = {},
    val onFilter: (Filter) -> Unit = {},
    val onQuery: (String?) -> Unit = {},
    val onToggle: (String) -> Unit = {},
    val onBookmark: (Entry) -> Unit = {},
    val onRefresh: () -> Unit = {},
)

/** The emergency rooms nearby, or the bookmarked ones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    state: ListState,
    tab: Tab,
    hasPermission: Boolean,
    heading: Float?,
    insets: WindowInsets,
    listState: LazyListState = rememberLazyListState(),
    actions: ListActions = ListActions(),
) {
    val searching = tab == Tab.NEARBY && state.query != null
    BackHandler(searching) { actions.onQuery(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Scaffold(
        contentWindowInsets = insets,
        topBar = {
            TopAppBar(
                title = {
                    if (searching) {
                        val focus = remember { FocusRequester() }
                        OutlinedTextField(
                            value = state.query.orEmpty(), onValueChange = actions.onQuery, singleLine = true,
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            modifier = Modifier.fillMaxWidth().focusRequester(focus), shape = RoundedCornerShape(28.dp),
                        )
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    } else Text(stringResource(if (tab == Tab.NEARBY) R.string.nearby_title else R.string.tab_bookmarks))
                },
                actions = {
                    if (searching) IconButton(onClick = { actions.onQuery(null) }) { Icon(Icons.Filled.Close, stringResource(R.string.search_close)) }
                    else {
                        val call = stringResource(R.string.emergency_call)
                        TextButton(onClick = { context.dial("112") }, modifier = Modifier.semantics { contentDescription = call }) {
                            Icon(Icons.Filled.Call, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(4.dp))
                            Text("112", color = MaterialTheme.colorScheme.error)
                        }
                        if (tab == Tab.NEARBY) IconButton(onClick = { actions.onQuery("") }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
                    }
                    IconButton(onClick = actions.onSettings) { Icon(Icons.Filled.Settings, stringResource(R.string.settings)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                windowInsets = insets,
            )
        },
    ) { padding ->
        val entries = if (tab == Tab.NEARBY) state.entries else state.bookmarks
        PullToRefreshBox(state.refreshing, actions.onRefresh, Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(), state = listState,
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (tab == Tab.NEARBY && !searching) item(key = 0) { Controls(state, actions) }
                when {
                    !state.ready -> {}
                    tab == Tab.BOOKMARKS -> if (entries.isEmpty()) item(key = 1) { Hint(Icons.Outlined.StarBorder, stringResource(R.string.no_bookmarks)) }
                    searching -> if (state.query.isNotBlank() && entries.isEmpty()) item(key = 1) { Hint(Icons.Filled.Search, stringResource(R.string.search_none)) }
                    !hasPermission -> item(key = 1) {
                        SoftCard(container = MaterialTheme.colorScheme.primaryContainer) {
                            Text(stringResource(R.string.location_needed))
                            FilledTonalButton(onClick = actions.onAskPermission) { Text(stringResource(R.string.location_allow)) }
                        }
                    }
                    state.location == null -> item(key = 1) { Hint(Icons.Filled.LocationOn, stringResource(R.string.locating)) }
                    entries.isEmpty() -> item(key = 1) { Hint(Icons.Filled.LocationOn, stringResource(R.string.no_facilities)) }
                }
                items(entries, key = { it.key }) { e ->
                    FacilityCard(
                        e, heading, e.key in state.expanded,
                        onToggle = { actions.onToggle(e.key) }, onBookmark = { actions.onBookmark(e) },
                        onSuggestion = { key ->
                            val i = entries.indexOfFirst { it.key == key }
                            // After the controls, the only thing above the cards whenever there are suggestions
                            if (i >= 0) scope.launch { listState.animateScrollToItem(i + 1) }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Controls(state: ListState, actions: ListActions) {
    Column {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(state.sort == Sort.CLOSEST, { actions.onSort(Sort.CLOSEST) }, SegmentedButtonDefaults.itemShape(0, 2)) {
                Text(stringResource(R.string.sort_closest))
            }
            SegmentedButton(state.sort == Sort.BALANCE, { actions.onSort(Sort.BALANCE) }, SegmentedButtonDefaults.itemShape(1, 2)) {
                Text(stringResource(R.string.sort_balance))
            }
        }
        val f = state.filter
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // At least one stays on: a list of nothing is no use
            Chip(stringResource(R.string.filter_general), f.general) { actions.onFilter(f.copy(general = !f.general, special = f.special || f.general)) }
            Chip(stringResource(R.string.filter_special), f.special) {
                actions.onFilter(f.copy(special = !f.special, general = f.general || f.special, kinds = emptySet()))
            }
        }
        if (f.special) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
