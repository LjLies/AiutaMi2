// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.MedicalInformation
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.er.Count
import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Entry
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Label
import io.github.ljlies.aiutami.er.Level
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.Service
import io.github.ljlies.aiutami.er.Suggestion
import java.time.Duration
import java.time.Instant
import kotlin.math.floor
import kotlin.math.roundToInt

/** An emergency room; tapping it unfolds how many people there are by triage code, and its contacts. */
@Composable
fun FacilityCard(
    e: Entry,
    heading: Float?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onBookmark: () -> Unit,
    onSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** For a moment, to show that this is the one */
    highlighted: Boolean = false,
    onNavigate: () -> Unit = {},
    /** Whether the medical information will be shown on arrival here */
    arrival: Boolean = false,
    onNoArrival: () -> Unit = {},
    now: Instant = Instant.now(),
) {
    val colors = MaterialTheme.colorScheme
    val quiet = e.minor && !expanded
    val container by animateColorAsState(
        if (highlighted) colors.secondaryContainer else if (quiet) colors.surfaceContainerLow else colors.surfaceContainer, tween(400), label = "card",
    )
    Card(
        onClick = onToggle, modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(
            // Everything is in the same place on all cards: the smaller ones are only lower and lighter
            Modifier.padding(start = 20.dp, top = if (quiet) 6.dp else 12.dp, end = 8.dp, bottom = if (quiet) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (quiet) 2.dp else 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        e.facility.name, maxLines = if (expanded) 5 else 2, overflow = TextOverflow.Ellipsis,
                        style = if (quiet) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                        color = if (quiet) colors.onSurfaceVariant else colors.onSurface,
                    )
                    Text(where(e), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                if (!quiet || e.bookmarked) IconButton(onClick = onBookmark) {
                    Icon(
                        if (e.bookmarked) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        stringResource(if (e.bookmarked) R.string.bookmark_remove else R.string.bookmark_add),
                        tint = if (e.bookmarked) colors.tertiary else colors.outline,
                    )
                }
                Arrow(e, heading, quiet, onNavigate)
            }
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!quiet) e.reading?.crowding?.let { Meter(it, e.reading.aged(now)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Status(e, now, percent = !quiet) }
                    Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(20.dp), tint = colors.outline)
                }
                Age(e, now)
                if (!quiet) e.reading?.notices?.takeIf { !expanded }?.firstOrNull()?.let { Notice(it, maxLines = 1) }
            }
            if (!quiet) e.suggestion?.let { SuggestionRow(it) { onSuggestion(it.key) } }
            AnimatedVisibility(expanded) { Details(e, onNavigate, arrival, onNoArrival, now) }
        }
    }
}

/** Points at the place, turning with the phone, and opens a navigation app to go there. */
@Composable
private fun Arrow(e: Entry, heading: Float?, quiet: Boolean, onNavigate: () -> Unit) {
    val container = if (quiet) Color.Transparent else MaterialTheme.colorScheme.primaryContainer
    val content = if (quiet) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
    FilledTonalIconButton(
        onClick = onNavigate, modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(container, content),
    ) {
        val description = stringResource(R.string.navigate_to, e.facility.name)
        val bearing = e.bearing
        if (heading == null || bearing == null) Icon(Icons.Filled.Directions, description)
        else {
            // Kept from wrapping around, or the arrow would spin the long way at north
            var turned by remember { mutableFloatStateOf((bearing - heading).toFloat()) }
            val target = (bearing - heading).toFloat().let { it - 360 * floor((it - turned + 180) / 360) }
            turned = target
            val angle by animateFloatAsState(target, label = "arrow")
            Icon(Icons.Filled.Navigation, description, Modifier.rotate(angle))
        }
    }
}

@Composable
private fun where(e: Entry): String {
    // What it treats, unless it's in its name already
    val kinds = e.facility.kinds.filter { it != Kind.GENERAL && it !in Kind.guess(e.facility.name) }.map { stringResource(kindName(it)) }
    val town = e.facility.municipality.takeIf { it.isNotEmpty() && !e.facility.name.contains(it, ignoreCase = true) }
    return (listOf(e.metres?.let(::distanceText), town) + kinds).filterNotNull().joinToString(" · ")
}

internal fun distanceText(metres: Double) = if (metres < 995) "${(metres / 10).roundToInt() * 10} m" else "%.1f km".format(metres / 1000)

/**
 * The level in words and how many people are waiting, the same whether the card is open or not; or
 * why there's no level. Without the bar and its [percent], an estimate is marked here.
 */
@Composable
private fun Status(e: Entry, now: Instant, percent: Boolean) {
    val r = e.reading
    val style = MaterialTheme.typography.bodySmall
    val colour = MaterialTheme.colorScheme.onSurfaceVariant
    if (r == null) {
        Text(
            stringResource(when (e.service) {
                Service.LOADING -> R.string.live_loading
                Service.FAILED -> R.string.live_failed
                else -> R.string.live_none
            }),
            style = style, color = colour,
        )
        return
    }
    if (!r.open) Pill(stringResource(R.string.closed), LevelColours.of(Level.EXTREME))
    else r.crowding?.let { c ->
        Pill((if (c.estimated && !percent) "≈ " else "") + stringResource(levelName(c.level)), if (r.aged(now)) LevelColours.old() else LevelColours.of(c.level))
    }
    val waiting = r.waiting
    val total = r.total
    val text = when {
        waiting != null -> pluralStringResource(R.plurals.waiting, waiting, waiting)
        total != null -> pluralStringResource(R.plurals.people, total, total)
        r.crowding == null && r.open -> stringResource(R.string.live_empty)
        // The index comes first, the people a moment later
        else -> ""
    }
    if (r.crowding != null || !r.open) Spacer(Modifier.width(8.dp))
    Text(text, style = style, color = colour, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Says so, if the data isn't recent or the service has stopped answering. */
@Composable
private fun Age(e: Entry, now: Instant) {
    val r = e.reading ?: return
    val age = (r.at ?: r.received)?.let { agoText(it, now) } ?: return
    val text = when {
        r.stale(now) -> stringResource(R.string.old_data, age)
        r.aged(now) || e.service == Service.FAILED -> stringResource(R.string.updated, age)
        else -> return
    }
    // The figures of somewhat old data are paler already: this only has to say why
    val (container, content) = with(MaterialTheme.colorScheme) {
        if (r.stale(now) || e.service == Service.FAILED) errorContainer to onErrorContainer else surfaceContainerHighest to onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(container).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.History, null, Modifier.size(16.dp), tint = content)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

@Composable
private fun agoText(at: Instant, now: Instant): String {
    val m = Duration.between(at, now).toMinutes()
    return when {
        m < 1 -> stringResource(R.string.ago_now)
        m < 60 -> stringResource(R.string.ago_minutes, m)
        m < 48 * 60 -> stringResource(R.string.ago_hours, m / 60)
        else -> stringResource(R.string.ago_days, m / (24 * 60))
    }
}

@Composable
private fun Pill(text: String, colours: Pair<Color, Color>) = Text(
    text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colours.second, maxLines = 1,
    modifier = Modifier.background(colours.first, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
)

private fun percentText(c: Crowding) = (if (c.estimated) "≈ " else "") + "${(c.load * 100f / Balance.FULL).roundToInt()}%"

/** How full, up to overcrowded; the pill below says it in words. */
@Composable
private fun Meter(c: Crowding, old: Boolean) = Row(verticalAlignment = Alignment.CenterVertically) {
    val fraction = c.load / Balance.FULL.toFloat()
    val colour = if (old) MaterialTheme.colorScheme.outline else LevelColours.bar(c.level)
    Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).clearAndSetSemantics {}) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.03f, 1f)).fillMaxHeight().clip(CircleShape).background(colour))
    }
    Text(
        percentText(c),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
        modifier = Modifier.widthIn(min = 52.dp),
    )
}

@Composable
private fun SuggestionRow(s: Suggestion, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(end = 12.dp).clip(RoundedCornerShape(14.dp)).background(colors.secondaryContainer)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.TrendingDown, null, Modifier.size(20.dp), tint = colors.onSecondaryContainer)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                stringResource(R.string.suggestion, percentText(s.crowding), distanceText(s.metres)),
                style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer,
            )
            Text(s.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = colors.onSecondaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Notice(text: String, maxLines: Int = Int.MAX_VALUE) {
    Row {
        Icon(Icons.Outlined.WarningAmber, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Details(e: Entry, onNavigate: () -> Unit, arrival: Boolean, onNoArrival: () -> Unit, now: Instant) {
    val context = LocalContext.current
    val r = e.reading
    val small = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        r?.notices?.forEach { Notice(it) }
        if (r != null && r.counts.isNotEmpty()) CountTable(r.counts)
        else if (r != null && e.service == Service.LOADING) Text(stringResource(R.string.live_loading), style = small, color = dim)
        r?.leaving?.takeIf { it > 0 }?.let { Text(pluralStringResource(R.plurals.leaving, it, it), style = small, color = dim) }
        r?.usual?.takeIf { !r.stale(now) }?.let { Text(pluralStringResource(R.plurals.usual, it, it), style = small, color = dim) }
        r?.crowding?.let { c ->
            Text(
                if (c.estimated) stringResource(R.string.crowding_estimated) else stringResource(R.string.crowding_reported, c.reported!!, e.publisher.orEmpty()),
                style = small, color = dim,
            )
        }
        val f = e.facility
        val address = listOf(f.address, f.municipality).filter { it.isNotEmpty() }.joinToString(", ") + if (f.province.length == 2) " (${f.province})" else ""
        if (address.isNotBlank()) Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = stringResource(R.string.navigate_to, f.name)) { onNavigate() }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Directions, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(address, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (arrival) MedicalInfoStrip(stringResource(R.string.arrival_on), stringResource(R.string.cancel), onNoArrival)
        Text(source(e, r, now), style = small, color = dim)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (f.phone.isNotEmpty()) FilledTonalButton(onClick = { context.dial(f.phone.substringBefore(';')) }) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(f.phone.substringBefore(';'))
            }
            // One item, so that two websites stay side by side, under the number if they don't fit beside it
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (f.website.isNotEmpty()) TextButton(onClick = { context.browse(f.website) }) { Text(stringResource(R.string.hospital_website)) }
                e.website?.let { url -> TextButton(onClick = { context.browse(url) }) { Text(stringResource(R.string.open_website)) } }
            }
        }
    }
}

/** What this phone does, or will do on arrival, and how to call it off. */
@Composable
internal fun MedicalInfoStrip(text: String, cancel: String, onCancel: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
) {
    val colour = MaterialTheme.colorScheme.onSecondaryContainer
    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.MedicalInformation, null, Modifier.size(20.dp), tint = colour)
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = colour)
        TextButton(onClick = onCancel) { Text(cancel) }
    }
    LockedHint(MaterialTheme.colorScheme.primary, Modifier.padding(horizontal = 12.dp))
}

@Composable
private fun source(e: Entry, r: Reading?, now: Instant): String = when {
    e.publisher == null -> stringResource(R.string.source_osm)
    else -> {
        val publisher = r?.via?.let { stringResource(R.string.source_via, e.publisher, it) } ?: e.publisher
        if (r?.at != null) stringResource(R.string.source_live, publisher, agoText(r.at, now)) else stringResource(R.string.source_service, publisher)
    }
}

/** People by triage code, in the columns that the service tells apart; the ones waiting, which matter most, stand out. */
@Composable
private fun CountTable(counts: List<Count>) {
    val columns = listOf<Pair<Int, (Count) -> Int?>>(
        R.string.column_observed to { it.observed }, R.string.column_treated to { it.treated }, R.string.column_waiting to { it.waiting },
    ).filter { (_, value) -> counts.any { value(it) != null } }.ifEmpty { listOf(R.string.column_present to { c: Count -> c.total }) }
    val header = MaterialTheme.typography.labelMedium
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        @Composable
        fun line(title: @Composable () -> Unit, cells: List<@Composable () -> Unit>) = Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { title() }
            for (c in cells) Box(Modifier.width(if (columns.size > 2) 64.dp else 76.dp), contentAlignment = Alignment.Center) { c() }
        }
        line({}, columns.map { (name, _) -> {
            val waiting = name == R.string.column_waiting
            Text(
                stringResource(name), style = header, textAlign = TextAlign.Center, fontWeight = if (waiting) FontWeight.Bold else FontWeight.Medium,
                color = if (waiting) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } })
        for (c in counts) line({
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).background(Color(c.code.colour), CircleShape).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                Spacer(Modifier.width(10.dp))
                val label = stringResource(labelName(c.code.label))
                Text(if (c.code.label == Label.UNASSIGNED || c.code.label == Label.UNSTATED) label else stringResource(R.string.code_label, codeName(c.code.id), label), style = MaterialTheme.typography.bodyMedium)
            }
        }, columns.map { (name, value) -> { Number(value(c), if (name == R.string.column_waiting) FontWeight.Bold else FontWeight.Normal) } })
        line({ Text(stringResource(R.string.total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) },
            columns.map { (name, value) -> { Number(counts.mapNotNull(value).sum(), if (name == R.string.column_waiting) FontWeight.Bold else FontWeight.SemiBold) } })
    }
}

@Composable
private fun Number(n: Int?, weight: FontWeight) = Text(
    n?.toString() ?: "–", style = MaterialTheme.typography.bodyMedium, fontWeight = weight,
    color = if (n == null || n == 0) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface,
)

/** A plugin may bring a colour that has no name here: then its id has to do. */
@Composable
private fun codeName(id: String): String = when (id) {
    "red" -> stringResource(R.string.code_red)
    "orange" -> stringResource(R.string.code_orange)
    "azure" -> stringResource(R.string.code_azure)
    "yellow" -> stringResource(R.string.code_yellow)
    "green" -> stringResource(R.string.code_green)
    "blue" -> stringResource(R.string.code_blue)
    "white" -> stringResource(R.string.code_white)
    else -> id
}

private fun labelName(l: Label) = when (l) {
    Label.EMERGENCY -> R.string.triage_emergency
    Label.URGENT -> R.string.triage_urgent
    Label.DEFERRABLE -> R.string.triage_deferrable
    Label.MINOR -> R.string.triage_minor
    Label.NOT_URGENT -> R.string.triage_not_urgent
    Label.UNASSIGNED -> R.string.triage_unassigned
    Label.UNSTATED -> R.string.triage_unstated
}

private fun levelName(l: Level) = when (l) {
    Level.QUIET -> R.string.level_quiet
    Level.CROWDED -> R.string.level_crowded
    Level.VERY_CROWDED -> R.string.level_very_crowded
    Level.EXTREME -> R.string.level_extreme
}

private object LevelColours {
    /** Background and text of a pill, readable in both themes */
    fun of(l: Level): Pair<Color, Color> = when (l) {
        Level.QUIET -> Color(0xFFCFE9D6) to Color(0xFF1E5631)
        Level.CROWDED -> Color(0xFFFFE9A8) to Color(0xFF4A3800)
        Level.VERY_CROWDED -> Color(0xFFFFCFA3) to Color(0xFF572A00)
        Level.EXTREME -> Color(0xFFF6C6C2) to Color(0xFF5F1410)
    }

    /** For data that isn't recent */
    @Composable
    fun old() = MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant

    fun bar(l: Level): Color = when (l) {
        Level.QUIET -> Color(0xFF5FAE79)
        Level.CROWDED -> Color(0xFFE0B63C)
        Level.VERY_CROWDED -> Color(0xFFE88B3A)
        Level.EXTREME -> Color(0xFFD0524A)
    }
}
