package com.georgernstgraf.polishedrecognition.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.webkit.WebView
import com.georgernstgraf.polishedrecognition.R

/**
 * In-app help (#107).
 *
 * Renders the bundled, self-contained `help.html` in a WebView, fully offline.
 * The same file is served as the "Help" page on the project site, so the help
 * text has a single source (see `docs/help.html`; the Gradle task
 * `stageHelpAssets` bundles it into the APK). JavaScript is enabled because the
 * page's interactive keyboard demo needs it — only local assets are loaded,
 * never remote content.
 *
 * Light/dark (#107): the app has no theme setting of its own and follows the
 * system. The current night mode is passed to the page explicitly
 * (`?theme=dark|light`) and the page's CSS follows it (falling back to
 * `prefers-color-scheme`); the Activity is recreated on a ui-mode change, so it
 * tracks a live system switch.
 *
 * #314: the WebView background is transparent — the page's surface shows the
 * app theme background (no foreign background flashes before the CSS applies);
 * text and cards remain the web island with their own light/dark CSS palette.
 */
class HelpActivity : Activity() {

    private var webView: WebView? = null

    /** The night mode the current page was loaded with (theme guard, #329). */
    private var night: Boolean = false

    // #194: the only document ever loaded is the bundled local asset
    // `help.html` — no network navigation and no user-supplied content.
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        applyActivityInsets(findViewById(R.id.help_webview))
        installToastBubbles()
        night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val savedWebViewState = savedInstanceState?.getBundle(KEY_WEB_VIEW_STATE)
        val savedNight = savedInstanceState
            ?.takeIf { it.containsKey(KEY_NIGHT) }
            ?.getBoolean(KEY_NIGHT)
        val restore = HelpStatePolicy.shouldRestore(
            hasSavedState = savedWebViewState != null,
            savedNight = savedNight,
            currentNight = night,
        )
        webView = findViewById<WebView>(R.id.help_webview).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = false
            // #314: transparent WebView — the activity theme background shows
            // through the page's surface, so no foreign colour flashes.
            setBackgroundColor(Color.TRANSPARENT)
            // #329: the WebView's own state carries the scroll position across
            // rotation/fold/resize. A null return (nothing to restore) and a
            // changed night mode fall back to a fresh load of the page.
            val restored = if (restore && savedWebViewState != null) {
                restoreState(savedWebViewState)
            } else {
                null
            }
            if (restored == null) {
                loadUrl(helpUrl(night))
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_NIGHT, night)
        val saved = Bundle()
        if (webView?.saveState(saved) != null) {
            outState.putBundle(KEY_WEB_VIEW_STATE, saved)
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        internal const val KEY_WEB_VIEW_STATE = "help_web_view_state"
        internal const val KEY_NIGHT = "help_night"

        internal fun helpUrl(night: Boolean): String =
            "file:///android_asset/help.html?theme=" + if (night) "dark" else "light"
    }
}
