// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.aiutami.medical

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

/**
 * The phone's own emergency information (blood type, allergies, medications, contacts). Apps can't
 * read it, but the system's screen that shows it, the one behind the lock screen's emergency
 * button, can be opened by any app, and shows over the lock screen.
 */
object MedicalInfo {
    /** TelephonyManager.ACTION_EMERGENCY_ASSISTANCE, which isn't in the public SDK */
    const val ACTION = "android.telephony.action.EMERGENCY_ASSISTANCE"
    private const val EDIT = "android.settings.EDIT_EMERGENCY_INFO"
    private const val ANDROID = "com.android.emergency"

    /** Opens the system's screen; null if this phone has none that apps may open. */
    fun screen(context: Context): Intent? = find(context, ACTION)

    /** Where to fill it in; null if apps may not open that. */
    fun editor(context: Context): Intent? = find(context, EDIT)

    /** With [back], closing it leads back to where one was, and not to what was under it before, such as the screen to fill it in. */
    fun open(context: Context, back: Boolean = false) {
        try {
            screen(context)?.let { context.startActivity(if (back) it.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK) else it) }
        } catch (e: ActivityNotFoundException) {
            // It was there a moment ago
        } catch (e: SecurityException) {
            // Nor may this maker's be opened, whatever it declares
        }
    }

    private fun find(context: Context, action: String): Intent? = context.packageManager.queryIntentActivities(Intent(action), 0)
        .map { it.activityInfo }
        // Only the system's: any app could declare that it answers this
        .filter { it.exported && it.permission == null && it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
        .let { all -> all.find { it.packageName == ANDROID } ?: all.firstOrNull() }
        ?.let { Intent(action).setClassName(it.packageName, it.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}
