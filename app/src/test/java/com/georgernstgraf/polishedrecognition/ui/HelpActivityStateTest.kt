package com.georgernstgraf.polishedrecognition.ui

import android.os.Bundle
import android.os.Looper
import android.webkit.WebView
import com.georgernstgraf.polishedrecognition.R
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * #329: the HelpActivity WebView saves its own state into the instance bundle
 * and restores it on recreation when the night mode is unchanged.
 *
 * Robolectric 4.14.1 `ShadowWebView` shadows `saveState`/`restoreState` for the
 * HISTORY only — no scroll (F1). So these tests pin the bundle wiring and the
 * restore-vs-load decision (through a sentinel history entry: a restored state
 * reports the sentinel as last URL, a fresh load reports the asset URL); the
 * real scroll restoration of the local asset page is verified on the emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "notnight")
class HelpActivityStateTest {

    private fun webView(activity: HelpActivity): WebView =
        activity.findViewById(R.id.help_webview)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun `a fresh start loads the help page with the light theme`() {
        val activity = Robolectric.buildActivity(HelpActivity::class.java).setup().get()

        assertThat(shadowOf(webView(activity)).lastLoadedUrl)
            .isEqualTo("file:///android_asset/help.html?theme=light")
    }

    @Test
    fun `the saved bundle carries the WebView state and the night marker`() {
        val controller = Robolectric.buildActivity(HelpActivity::class.java)
        val activity = controller.setup().get()
        idle()

        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()

        assertThat(saved.containsKey(HelpActivity.KEY_WEB_VIEW_STATE)).isTrue()
        assertThat(saved.containsKey(HelpActivity.KEY_NIGHT)).isTrue()
        assertThat(saved.getBoolean(HelpActivity.KEY_NIGHT)).isFalse()
    }

    /** Builds a saved bundle whose WebView history carries a sentinel entry. */
    private fun savedBundleWithSentinel(): Bundle {
        val controller = Robolectric.buildActivity(HelpActivity::class.java)
        val activity = controller.setup().get()
        idle()
        shadowOf(webView(activity)).pushEntryToHistory(SENTINEL)
        val saved = Bundle()
        controller.pause().stop()
        controller.saveInstanceState(saved)
        controller.destroy()
        return saved
    }

    @Test
    fun `a recreation with the same night mode restores instead of loading`() {
        val saved = savedBundleWithSentinel()

        val reborn = Robolectric.buildActivity(HelpActivity::class.java)
            .create(saved).start().restoreInstanceState(saved).postCreate(saved)
            .resume().visible().get()
        idle()

        // restoreState succeeded: the restored history entry is the last URL
        // and loadUrl was NOT called.
        assertThat(shadowOf(webView(reborn)).lastLoadedUrl).isEqualTo(SENTINEL)
    }

    @Test
    fun `a recreation across a day-night switch loads the page fresh with the new theme`() {
        val saved = savedBundleWithSentinel()
        // The saved page was loaded in light mode; claim night mode in the
        // bundle to simulate the same bundle meeting a changed configuration.
        saved.putBoolean(HelpActivity.KEY_NIGHT, true)

        val reborn = Robolectric.buildActivity(HelpActivity::class.java)
            .create(saved).start().restoreInstanceState(saved).postCreate(saved)
            .resume().visible().get()
        idle()

        // The theme guard refused the restore; the page was loaded fresh.
        assertThat(shadowOf(webView(reborn)).lastLoadedUrl)
            .isEqualTo("file:///android_asset/help.html?theme=light")
    }

    private companion object {
        const val SENTINEL = "https://sentinel.invalid/restored"
    }
}
