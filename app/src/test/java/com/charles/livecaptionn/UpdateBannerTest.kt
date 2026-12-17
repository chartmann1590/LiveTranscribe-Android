package com.charles.livecaptionn

import android.content.SharedPreferences
import com.charles.livecaptionn.update.UpdateChecker
import com.charles.livecaptionn.update.UpdateDismissalStore
import com.charles.livecaptionn.update.UpdateInfo
import com.charles.livecaptionn.update.cleanReleaseNotes
import com.charles.livecaptionn.update.shouldShowUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateBannerTest {

    private fun info(tag: String) = UpdateInfo(
        tagName = tag,
        releaseName = "LiveCaptionN $tag",
        buildNumber = UpdateChecker.parseBuildNumber(tag)!!,
        apkDownloadUrl = null,
        releasePageUrl = "https://github.com/chartmann1590/LiveTranscribe-Android/releases/latest",
        notes = ""
    )

    // ── "Later" persistence ──

    @Test
    fun dismissal_sameVersionStaysGoneAcrossRelaunch() {
        val prefs = FakeSharedPreferences()
        UpdateDismissalStore(prefs).dismiss(info("v1.0.146"))

        // A relaunch builds a fresh checker and store over the same prefs.
        val afterRelaunch = UpdateDismissalStore(prefs)
        assertTrue(afterRelaunch.isDismissed(info("v1.0.146")))
        assertEquals("v1.0.146", prefs.getString(UpdateDismissalStore.KEY_DISMISSED_TAG, null))
    }

    @Test
    fun dismissal_newerVersionShowsAgain() {
        val prefs = FakeSharedPreferences()
        val store = UpdateDismissalStore(prefs)
        store.dismiss(info("v1.0.146"))
        assertFalse(store.isDismissed(info("v1.0.147")))
        assertFalse(store.isDismissed(info("v1.1.0")))
        assertFalse(store.isDismissed(info("v2.0.0")))
    }

    @Test
    fun dismissal_olderReleaseDoesNotResurrectBanner() {
        val store = UpdateDismissalStore(FakeSharedPreferences())
        store.dismiss(info("v1.0.146"))
        assertTrue(store.isDismissed(info("v1.0.143")))
    }

    @Test
    fun dismissal_neverLowersStoredBuild() {
        val store = UpdateDismissalStore(FakeSharedPreferences())
        store.dismiss(info("v1.0.147"))
        store.dismiss(info("v1.0.146"))
        assertTrue(store.isDismissed(info("v1.0.147")))
        assertEquals(UpdateChecker.parseBuildNumber("v1.0.147"), store.dismissedBuildNumber())
    }

    @Test
    fun dismissal_nothingDismissed_showsEverything() {
        val store = UpdateDismissalStore(FakeSharedPreferences())
        assertEquals(0, store.dismissedBuildNumber())
        assertFalse(store.isDismissed(info("v1.0.2")))
        assertTrue(shouldShowUpdate(1_000_146, 0))
        assertFalse(shouldShowUpdate(1_000_146, 1_000_146))
    }

    // ── Changelog rendering ──

    @Test
    fun cleanReleaseNotes_realV10146Body() {
        // Verbatim from `gh release view v1.0.146`, the exact card the
        // sweep saw come back after "Later".
        val body = """
            ## What's Changed
            * Stabilize live captions and translate complete sentences by @chartmann1590 in https://github.com/chartmann1590/LiveTranscribe-Android/pull/258


            **Full Changelog**: https://github.com/chartmann1590/LiveTranscribe-Android/compare/v1.0.143...v1.0.146
        """.trimIndent()

        assertEquals(
            "What's Changed\n" +
                "• Stabilize live captions and translate complete sentences by @chartmann1590 in #258",
            cleanReleaseNotes(body)
        )
    }

    @Test
    fun cleanReleaseNotes_stripsMarkdownSyntax() {
        val body = """
            ### **Highlights**
            - Fixed the `overlay` *clipping* and __RTL__ padding
            - See [the audit](https://example.com/audit) and ~~the old plan~~
            > A quoted line
            ---
            Download: https://example.com/app.apk
        """.trimIndent()

        assertEquals(
            "Highlights\n" +
                "• Fixed the overlay clipping and RTL padding\n" +
                "• See the audit and the old plan\n" +
                "A quoted line\n" +
                "Download",
            cleanReleaseNotes(body)
        )
    }

    @Test
    fun cleanReleaseNotes_noRawMarkdownOrUrlsSurvive() {
        val cleaned = cleanReleaseNotes(
            "## What's Changed\n" +
                "* A fix in https://github.com/a/b/pull/12\n" +
                "* Another, see https://github.com/a/b/issues/34 and https://example.com/x\n" +
                "**Full Changelog**: https://github.com/a/b/compare/v1...v2"
        )
        assertFalse(cleaned.contains("##"))
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("http"))
        assertTrue(cleaned.contains("#12"))
        assertTrue(cleaned.contains("#34"))
    }

    @Test
    fun cleanReleaseNotes_plainTextPassesThrough() {
        assertEquals("Just a fix.\nAnd another.", cleanReleaseNotes("Just a fix.\n\nAnd another."))
        assertEquals("", cleanReleaseNotes(""))
        assertEquals("", cleanReleaseNotes("  \n\n  "))
    }

    @Test
    fun cleanReleaseNotes_keepsUnderscoresInsideWords() {
        assertEquals(
            "• Renamed overlay_size_customized today",
            cleanReleaseNotes("- Renamed overlay_size_customized today")
        )
    }

    /** In-memory preferences; sharing one instance stands in for a relaunch. */
    private class FakeSharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float =
            values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?) = apply { values[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { values[key!!] = value }
            override fun putLong(key: String?, value: Long) = apply { values[key!!] = value }
            override fun putFloat(key: String?, value: Float) = apply { values[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { values[key!!] = value }
            override fun remove(key: String?) = apply { values.remove(key) }
            override fun clear() = apply { values.clear() }
            override fun commit(): Boolean = true
            override fun apply() = Unit
        }
    }
}
