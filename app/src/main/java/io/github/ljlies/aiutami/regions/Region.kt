// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.regions

import io.github.ljlies.aiutami.er.Crowding
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Http
import io.github.ljlies.aiutami.er.Label
import io.github.ljlies.aiutami.er.Reading
import io.github.ljlies.aiutami.er.TriageCode
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** An emergency room as a live service gives it, and what it says of it now. */
data class Live(val facility: Facility, val reading: Reading)

/**
 * A live service, covering a region or part of one. To add one, implement this in a file of its
 * own and list it in [Regions]; docs/REGIONS.md says how.
 *
 * Everything about a service stays in its own file: addresses, formats, triage colours, and how its
 * figures become the app's crowding scale.
 */
interface Region {
    /** Stays the same for good: it's in the facilities' keys, which bookmarks use. */
    val id: String
    /** Who publishes the data, as shown in the app */
    val publisher: String
    /** The page for people that shows the same data */
    val website: String

    /**
     * What the service says now. [wanted] are the catalogue's facilities of this service that are of
     * interest, for services that would otherwise take many requests; the others return everything.
     */
    @Throws(IOException::class)
    fun fetch(wanted: List<Facility>, http: Http): List<Live>

    /** Minutes after which its data is older than it should be; at twice that it's too old to go by. */
    val aging: Long get() = Reading.AGING

    /** Whether [details] tells more than [fetch] */
    val hasDetails: Boolean get() = false

    /** More about one emergency room, in a request of its own. */
    @Throws(IOException::class)
    fun details(key: String, http: Http): Live = throw UnsupportedOperationException()
}

object Regions {
    /** The live services in this build */
    val all: List<Region> = listOf(
        ValleDAosta, Lombardia, Veneto, Trentino, AltoAdige, Friuli, Liguria, Bologna, Ferrara, Romagna, ToscanaCentro, ToscanaSudEst, Siena, Lazio,
        Teramo, Pescara, Abruzzo.LAquila, Abruzzo.Chieti, Molise, Caserta, Fatebenefratelli, Puglia, PalermoTrapani, Messina, Sardegna,
    ) + ProntoSoccorsi.areas

    private val byId = all.associateBy { it.id }

    /** The live service that [facility] comes from, if any. */
    fun of(facility: Facility): Region? = byId[facility.source]
}

/** The national triage scale since 2019, which most regions use. */
object NationalTriage {
    val RED = TriageCode("red", 0xFFD32F2F, Label.EMERGENCY)
    val ORANGE = TriageCode("orange", 0xFFF57C00, Label.URGENT)
    val AZURE = TriageCode("azure", 0xFF29B6F6, Label.DEFERRABLE)
    val GREEN = TriageCode("green", 0xFF43A047, Label.MINOR)
    val WHITE = TriageCode("white", 0xFFFFFFFF, Label.NOT_URGENT)
    /** Still used for the third code in some places */
    val YELLOW = TriageCode("yellow", 0xFFFDD835, Label.DEFERRABLE)

    /** Not a code: those who haven't been given one yet */
    val UNASSIGNED = TriageCode("unassigned", 0xFF9E9E9E, Label.UNASSIGNED)

    /** Not a code either: those whose code the service doesn't say */
    val UNSTATED = TriageCode("unstated", 0xFF9E9E9E, Label.UNSTATED)

    val codes = listOf(RED, ORANGE, AZURE, GREEN, WHITE)
}

/** Help for reading what the services send. */
internal object Read {
    private val ITALY: ZoneId = ZoneId.of("Europe/Rome")
    private val SPACES = Regex("\\s+")
    private val ENTITIES = mapOf("&amp;" to "&", "&quot;" to "\"", "&#039;" to "'", "&#39;" to "'", "&apos;" to "'", "&nbsp;" to " ", "&agrave;" to "à",
        "&egrave;" to "è", "&eacute;" to "é", "&igrave;" to "ì", "&ograve;" to "ò", "&ugrave;" to "ù", "&rsquo;" to "’")
    private val ENTITY = Regex("&#?\\w+;")

    /** A time in Italy, written as [pattern]; null if it isn't one. */
    fun time(text: String?, pattern: String): Instant? = try {
        LocalDateTime.parse(text!!.trim(), DateTimeFormatter.ofPattern(pattern)).atZone(ITALY).toInstant()
    } catch (e: RuntimeException) {
        null
    }

    private val MONTHS = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")

    /** The number of a month by its Italian name; 0 if it isn't one. */
    fun month(name: String) = MONTHS.indexOf(name.lowercase()) + 1

    fun tidy(text: String) = text.replace(ENTITY) { ENTITIES[it.value] ?: it.value }.replace(SPACES, " ").trim(' ', '-', ',')

    /** Crowding from an index that is people over treatment places, as in "183%": full at 100%, very crowded at twice that. */
    fun occupancy(text: String): Crowding? = text.removeSuffix("%").trim().replace(',', '.').toDoubleOrNull()
        ?.let { Crowding((it * 0.65).roundToInt(), "${it.roundToInt()}%") }

    /** The service changed its format: better a failure than wrong figures. */
    fun unexpected(what: String): Nothing = throw IOException("Unexpected answer: $what")
}

/** org.json gives the word "null" for a null. */
internal fun org.json.JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

internal fun org.json.JSONObject.int(name: String): Int? = text(name).toDoubleOrNull()?.toInt()
