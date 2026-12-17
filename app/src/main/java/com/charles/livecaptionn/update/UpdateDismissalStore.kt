package com.charles.livecaptionn.update

import android.content.Context
import android.content.SharedPreferences

/**
 * Whether an update should surface, given the newest build the user has
 * already waved away with "Later".
 *
 * Dismissal is per version, and it works by comparison rather than by
 * matching a tag: the same release stays gone, a newer one shows again,
 * and a release list that somehow goes backwards doesn't resurrect a
 * banner the user already answered.
 */
fun shouldShowUpdate(buildNumber: Int, dismissedBuildNumber: Int): Boolean =
    buildNumber > dismissedBuildNumber

/**
 * Remembers "Later" across relaunches.
 *
 * The old dismissal only cleared the in-memory [UpdateChecker] flow, and
 * the view model checks again on every launch, so the same v1.0.146 card
 * came back and pushed the whole screen down each time. SharedPreferences
 * rather than the notifier's DataStore because the checker needs the
 * answer synchronously while deciding what a check returns, and a second
 * DataStore delegate on the same file would crash.
 */
class UpdateDismissalStore internal constructor(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    /** Newest dismissed build number, or 0 when nothing was dismissed. */
    fun dismissedBuildNumber(): Int = prefs.getInt(KEY_DISMISSED_BUILD, 0)

    fun isDismissed(info: UpdateInfo): Boolean =
        !shouldShowUpdate(info.buildNumber, dismissedBuildNumber())

    /**
     * Record "Later" for [info]. Never lowers the stored build number, so
     * dismissing an older banner that was somehow still on screen can't
     * un-dismiss a newer one.
     */
    fun dismiss(info: UpdateInfo) {
        if (info.buildNumber <= dismissedBuildNumber()) return
        prefs.edit()
            .putInt(KEY_DISMISSED_BUILD, info.buildNumber)
            .putString(KEY_DISMISSED_TAG, info.tagName)
            // Synchronous on purpose: tapping "Later" and immediately
            // swiping the app away is exactly the case that has to stick,
            // and this file holds two values.
            .commit()
    }

    companion object {
        const val PREFS_NAME = "update_banner"
        const val KEY_DISMISSED_BUILD = "dismissed_build_number"
        const val KEY_DISMISSED_TAG = "dismissed_tag"
    }
}
