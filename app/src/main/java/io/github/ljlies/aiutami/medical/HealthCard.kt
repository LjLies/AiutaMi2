// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** What an Italian health card (TS-CNS) lets anyone read, and what its holder adds. */
data class HealthCard(
    val surname: String,
    val name: String,
    val taxCode: String,
    val born: LocalDate?,
    val sex: String,
    /** The 20 digits printed on the European side; empty if they can't be told from the chip */
    val number: String,
    val expires: LocalDate?,
    /** The phone's owner, whose card is shown on arrival at an emergency room */
    val mine: Boolean = false,
    /** Not on the card */
    val doctor: String = "",
    val doctorPhone: String = "",
    /** Many have a landline and a mobile */
    val doctorPhone2: String = "",
) {
    private fun toJson() = JSONObject().put("surname", surname).put("name", name).put("taxCode", taxCode).put("born", born?.toString().orEmpty())
        .put("sex", sex).put("number", number).put("expires", expires?.toString().orEmpty()).put("mine", mine)
        .put("doctor", doctor).put("doctorPhone", doctorPhone).put("doctorPhone2", doctorPhone2)

    val hasDoctor get() = doctor.isNotEmpty() || doctorPhones.isNotEmpty()
    val doctorPhones get() = listOf(doctorPhone, doctorPhone2).filter { it.isNotEmpty() }

    companion object {
        /** The fields of EF.Dati_personali that are used, by their order in the file */
        private const val EXPIRES = 2
        private const val SURNAME = 3
        private const val NAME = 4
        private const val BORN = 5
        private const val SEX = 6
        private const val TAX_CODE = 8
        private val DATE = DateTimeFormatter.ofPattern("ddMMyyyy")

        /**
         * From the beginning of the file with the personal data, and the one with the card's number.
         * The first has six hexadecimal digits with its length, then for each field two digits with
         * its length, and its text ("Linee guida per l'emissione e l'utilizzo della CNS", 3.0).
         * Returns null if [data] ends too early, or isn't that.
         */
        fun parse(data: ByteArray, id: ByteArray): HealthCard? {
            val text = String(data, Charsets.ISO_8859_1)
            val fields = mutableListOf<String>()
            var at = 6
            while (fields.size <= TAX_CODE) {
                val start = at + 2
                if (start > text.length) return null
                val length = text.substring(at, start).takeIf { l -> l.all { it.isDigit() || it in 'A'..'F' || it in 'a'..'f' } }?.toInt(16) ?: return null
                if (start + length > text.length) return null
                fields += text.substring(start, start + length).trim { it <= ' ' }
                at = start + length
            }
            if (!Regex("[A-Z0-9]{16}").matches(fields[TAX_CODE]) || fields[SURNAME].isEmpty()) return null
            fun date(i: Int) = runCatching { LocalDate.parse(fields[i], DATE) }.getOrNull()
            return HealthCard(
                fields[SURNAME], fields[NAME], fields[TAX_CODE], date(BORN), fields[SEX], printedNumber(String(id, Charsets.ISO_8859_1)), date(EXPIRES),
            )
        }

        /**
         * The number printed on the card, made from the chip's: "Gestione del Serial Number delle Carte
         * Sanitarie", chapters 5 and 6. Only regional cards, whose number starts with 6, say how.
         */
        fun printedNumber(id: String): String {
            if (!Regex("6\\d{15}").matches(id) || checkDigit(id.dropLast(1)) != id.last()) return ""
            // Health, Italy, then the region with two more zeros, and the card's own number
            val number = "80" + "380" + "00" + id.substring(1, 13)
            return number + checkDigit(number)
        }

        /** Luhn's */
        private fun checkDigit(digits: String): Char {
            val sum = digits.reversed().mapIndexed { i, c -> (c - '0').let { if (i % 2 == 0) it * 2 / 10 + it * 2 % 10 else it } }.sum()
            return '0' + (10 - sum % 10) % 10
        }

        fun format(cards: List<HealthCard>): String = JSONArray(cards.map { it.toJson() }).toString()

        fun parse(json: String): List<HealthCard> = JSONArray(json).let { all ->
            (0 until all.length()).map { i ->
                val o = all.getJSONObject(i)
                fun date(key: String) = o.getString(key).takeIf { it.isNotEmpty() }?.let(LocalDate::parse)
                HealthCard(
                    o.getString("surname"), o.getString("name"), o.getString("taxCode"), date("born"), o.getString("sex"), o.getString("number"),
                    date("expires"), o.optBoolean("mine"), o.getString("doctor"), o.getString("doctorPhone"),
                    // Not in the cards saved by the first versions
                    o.optString("doctorPhone2"),
                )
            }
        }
    }
}

/** [cards] with a [card] just read: what was typed for the same person stays. */
fun List<HealthCard>.with(card: HealthCard): List<HealthCard> {
    val before = find { it.taxCode == card.taxCode }
    val now = if (before == null) card else card.copy(mine = card.mine || before.mine, doctor = before.doctor, doctorPhone = before.doctorPhone, doctorPhone2 = before.doctorPhone2)
    return (if (before == null) this + now else this).replaced(before ?: now, now)
}

/** Only one can be the phone's owner. */
fun List<HealthCard>.replaced(before: HealthCard, now: HealthCard) =
    map { if (it.taxCode == before.taxCode) now else if (now.mine) it.copy(mine = false) else it }
