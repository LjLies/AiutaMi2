// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import io.github.ljlies.aiutami.R
import io.github.ljlies.aiutami.er.Facility

internal fun Context.open(intent: Intent, otherwise: Int) = try {
    startActivity(intent)
} catch (e: ActivityNotFoundException) {
    Toast.makeText(this, otherwise, Toast.LENGTH_LONG).show()
}

/** The address any navigation app understands: a named point, or words to search if its place is unknown. */
fun navigationUri(f: Facility): Uri = Uri.parse(
    if (f.placed) "geo:${f.lat},${f.lon}?q=${f.lat},${f.lon}(${Uri.encode(f.name)})"
    else "geo:0,0?q=" + Uri.encode(listOf(f.name, f.address, f.municipality).filter { it.isNotEmpty() }.joinToString(", ")),
)

fun Context.navigateTo(f: Facility) = open(Intent(Intent.ACTION_VIEW, navigationUri(f)), R.string.no_navigation_app)

fun Context.dial(number: String) = open(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number.replace(" ", ""), null)), R.string.no_phone_app)

fun Context.browse(url: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)), R.string.no_browser)
