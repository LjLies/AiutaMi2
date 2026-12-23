// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Geo
import io.github.ljlies.aiutami.er.Listing
import io.github.ljlies.aiutami.er.LiveData
import io.github.ljlies.aiutami.er.LiveStore
import io.github.ljlies.aiutami.er.Locations
import io.github.ljlies.aiutami.er.Service
import io.github.ljlies.aiutami.er.Sort
import io.github.ljlies.aiutami.er.WebHttp
import io.github.ljlies.aiutami.regions.Region
import io.github.ljlies.aiutami.regions.Regions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

data class ListState(
    val entries: List<Entry> = emptyList(),
    /** Only the bookmarked ones, wherever they are */
    val saved: Boolean = false,
    /** Who didn't answer the last time, among those asked about [entries] */
    val silent: List<String> = emptyList(),
    val location: Location? = null,
    val sort: Sort = Sort.CLOSEST,
    val filter: Filter = Filter(),
    /** In kilometres, whether chosen or worked out */
    val worth: Int = 10,
    /** As in the settings, where it may be [Balance.AUTOMATIC] */
    val worthChoice: Int = Balance.AUTOMATIC,
    /** Whether there are more, beyond the ones nearby */
    val further: Boolean = false,
    /** null when not searching */
    val query: String? = null,
    val expanded: Set<String> = emptySet(),
    val refreshing: Boolean = false,
    val ready: Boolean = false,
    /** Key of the emergency room where the phone's medical information will be shown on arrival */
    val destination: String? = null,
    /** Whether it has been reached, and the information is in a notification */
    val arrived: Boolean = false,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val settings = Settings(app)
    private val background = Dispatchers.IO.limitedParallelism(6)
    private val store = LiveStore(viewModelScope + background, WebHttp.current)

    /** What the user has chosen; [now] only changes to have the list worked out again. */
    private data class Choice(
        val sort: Sort, val filter: Filter, val worth: Int, val bookmarks: List<Facility>, val saved: Boolean = false, val query: String? = null,
        val expanded: Set<String> = emptySet(), val further: Int = 0, val now: Long = 0,
    )

    private val choice = MutableStateFlow(Choice(settings.sort, settings.filter, settings.worth, settings.bookmarks))
    private val location = MutableStateFlow<Location?>(null)
    private val refreshing = MutableStateFlow(false)
    private val _state = MutableStateFlow(ListState())
    val state: StateFlow<ListState> = _state

    /** What is being typed, at once: [state] takes a moment, and the text field can't wait for it. */
    private val _query = MutableStateFlow<String?>(null)
    val query: StateFlow<String?> = _query

    private var visible: Set<String> = emptySet()
    @Volatile private var holdUntil = 0L
    private var running: Job? = null
    private var locating: Job? = null

    init {
        viewModelScope.launch(Dispatchers.Default) {
            combine(choice, location, store.data, refreshing, ::build).collectLatest { fresh ->
                val shown = _state.value
                val same = shown.query == fresh.query && shown.sort == fresh.sort && shown.filter == fresh.filter && shown.saved == fresh.saved
                val wait = holdUntil - System.currentTimeMillis()
                if (same && wait > 0) {
                    _state.value = fresh.copy(entries = Listing.held(fresh.entries, shown.entries.map { it.key }))
                    delay(wait)
                    choice.update { it.copy(now = System.currentTimeMillis()) }
                } else _state.value = fresh
            }
        }
    }

    private fun build(c: Choice, here: Location?, live: LiveData, refreshing: Boolean): ListState {
        val facilities = Catalogue.merge(Catalogue.get(getApplication()), live.facilities.values)
        val byKey = facilities.associateBy { it.key }
        val saved = c.bookmarks.map { Catalogue.resolve(it, byKey) }.distinctBy { it.key }
        val savedKeys = saved.mapTo(HashSet()) { it.key }
        fun entry(f: Facility, minor: Boolean): Entry {
            val region = Regions.of(f)
            val reading = live.reading(f.key)
            return Entry(
                f,
                if (here != null && f.placed) Geo.distance(here.latitude, here.longitude, f.lat!!, f.lon!!) else null,
                if (here != null && f.placed) Geo.bearing(here.latitude, here.longitude, f.lat!!, f.lon!!) else null,
                reading,
                when {
                    region == null -> Service.NONE
                    f.key in live.failed && f.key !in live.loading -> Service.FAILED
                    reading != null -> Service.READY
                    // Asked for, and the service didn't mention it
                    f.key !in live.loading && live.listed.keys.any { it.startsWith(region.id + ":") } && f.key !in live.facilities -> Service.NONE
                    else -> Service.LOADING
                },
                region?.publisher, region?.website, minor, f.key in savedKeys,
            )
        }
        val shown = if (here == null) emptyList() else facilities.filter { it.placed && c.filter.shows(it) }
        // Whatever the filter, or it would change with it
        val worth = when {
            c.worth != Balance.AUTOMATIC -> c.worth
            here == null -> 10
            else -> Balance.worth(facilities.filter { it.placed && it.general }.map { Geo.distance(here.latitude, here.longitude, it.lat!!, it.lon!!) })
        }
        val listed = when {
            c.query != null -> if (c.query.isBlank()) emptyList() else
                Listing.closest(facilities.filter { Listing.matches(it, c.query) }.map { entry(it, false) }).take(Listing.MOST)
            c.saved -> saved.sortedBy { it.name }.map { entry(it, false) }.let { if (here == null) it else Listing.arrange(it, c.sort, worth) }
            here == null -> emptyList()
            else -> {
                val near = Listing.nearby(shown.map { entry(it, c.filter.minor(it)) }, c.further)
                val radius = near.maxOfOrNull { it.metres!! } ?: 0.0
                // The bookmarked ones that the filter leaves out may have been left out by mistake
                val others = Listing.closest(saved.filter { !c.filter.shows(it) }.map { entry(it, true) }.filter { it.metres != null && it.metres <= radius })
                Listing.arrange(near, c.sort, worth) + others
            }
        }
        val silent = listed.filter { it.service == Service.FAILED }.mapNotNull { it.publisher }.distinct()
        val further = !c.saved && c.query == null && listed.count { c.filter.shows(it.facility) } < shown.size
        return ListState(listed, c.saved, silent, here, c.sort, c.filter, worth, c.worth, further, c.query, c.expanded, refreshing, true)
    }

    /** While the app is on screen: follows the position, if allowed, and keeps the live data fresh. */
    fun start(located: Boolean) {
        if (located && locating == null) locating = viewModelScope.launch {
            Locations.updates(getApplication()).collect { location.value = it }
        }
        if (running == null) running = viewModelScope.launch {
            launch { state.collectLatest { delay(150); ask() } }
            while (true) {
                delay(30_000)
                choice.update { it.copy(now = System.currentTimeMillis()) }
            }
        }
    }

    fun stop() {
        running?.cancel()
        locating?.cancel()
        running = null
        locating = null
    }

    private fun ask(maxAge: Long = LiveStore.MAX_AGE) {
        val s = _state.value
        // Searching finds places all over Italy: only the ones on screen are worth a request
        val wanted = if (s.query == null) s.entries else s.entries.filter { it.key in visible }
        wanted.mapNotNull { e -> Regions.of(e.facility)?.let { it to e.facility } }.groupBy({ it.first }, { it.second })
            .forEach { (region, facilities) -> store.refresh(region, facilities, maxAge) }
        for (e in wanted) {
            val region: Region = Regions.of(e.facility)?.takeIf { it.hasDetails } ?: continue
            // Only the details say how many people there are: needed as soon as a card is seen, but
            // not as often if it isn't open
            if (e.key in s.expanded) store.details(region, e.key, maxAge)
            else if (e.key in visible) store.details(region, e.key, maxOf(maxAge, GLANCE_AGE))
        }
    }

    fun refresh() {
        ask(maxAge = 10_000)
        viewModelScope.launch {
            refreshing.value = true
            delay(600)
            while (store.data.value.loading.isNotEmpty()) delay(200)
            refreshing.value = false
        }
    }

    fun setVisible(keys: Set<String>) {
        visible = keys
        ask()
    }

    /** Keeps the order still for a while: something is being read, or scrolled. */
    fun hold(ms: Long = 5_000) { holdUntil = maxOf(holdUntil, System.currentTimeMillis() + ms) }

    fun toggle(key: String) {
        hold(20_000)
        choice.update { it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key) }
    }

    /** Unfolds a card that something else led to. */
    fun open(key: String) {
        hold(20_000)
        choice.update { it.copy(expanded = it.expanded + key) }
    }

    fun setSort(sort: Sort) { settings.sort = sort; choice.update { it.copy(sort = sort) } }
    fun setFilter(filter: Filter) { settings.filter = filter; choice.update { it.copy(filter = filter, further = 0) } }
    /** Shows further ones, or only the nearby ones again. */
    fun setFurther(more: Boolean) = choice.update { it.copy(further = if (more) it.further + 1 else 0) }
    fun setSaved(saved: Boolean) = choice.update { it.copy(saved = saved) }
    fun setWorth(km: Int) { settings.worth = km; choice.update { it.copy(worth = km) } }
    fun search(query: String?) {
        _query.value = query
        choice.update { it.copy(query = query) }
    }

    fun bookmark(entry: Entry) {
        // Whichever key it was saved under
        val others = choice.value.bookmarks.filter { Catalogue.resolve(it, mapOf(entry.key to entry.facility)).key != entry.key }
        val now = if (entry.bookmarked) others else others + entry.facility
        settings.bookmarks = now
        choice.update { it.copy(bookmarks = now) }
    }

    private companion object { const val GLANCE_AGE = 6 * 60_000L }
}
