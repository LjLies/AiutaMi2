// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami

import android.content.Context
import androidx.core.content.edit
import io.github.ljlies.aiutami.er.Balance
import io.github.ljlies.aiutami.er.Catalogue
import io.github.ljlies.aiutami.er.Facility
import io.github.ljlies.aiutami.er.Filter
import io.github.ljlies.aiutami.er.Kind
import io.github.ljlies.aiutami.er.Sort

/** Whether this phone is the patient's, on setting off to an emergency room */
enum class Patient { ASK, ALWAYS, NEVER }

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var sort: Sort
        get() = Sort.entries.find { it.name == prefs.getString("sort", null) } ?: Sort.CLOSEST
        set(v) = prefs.edit { putString("sort", v.name) }

    var filter: Filter
        get() = Filter(
            prefs.getBoolean("general", true), prefs.getBoolean("special", true),
            prefs.getStringSet("kinds", null).orEmpty().mapNotNull { k -> Kind.entries.find { it.name == k } }.toSet(),
        )
        set(v) = prefs.edit {
            putBoolean("general", v.general)
            putBoolean("special", v.special)
            putStringSet("kinds", v.kinds.map { it.name }.toSet())
        }

    /** Extra kilometres worth travelling to find an empty emergency room instead of an overcrowded one, or [Balance.AUTOMATIC] */
    var worth: Int
        get() = prefs.getInt("worth_km", Balance.AUTOMATIC)
        set(v) = prefs.edit { putInt("worth_km", v) }

    var patient: Patient
        get() = Patient.entries.find { it.name == prefs.getString("patient", null) } ?: Patient.ASK
        set(v) = prefs.edit { putString("patient", v.name) }

    /**
     * Kept whole, in the catalogue's format: a later version may know the same place under another
     * key, once a live service covers it.
     */
    var bookmarks: List<Facility>
        get() = prefs.getStringSet("bookmarks", null).orEmpty().mapNotNull { runCatching { Catalogue.parse(it) }.getOrNull() }
        set(v) = prefs.edit { putStringSet("bookmarks", v.map(Catalogue::format).toSet()) }
}
