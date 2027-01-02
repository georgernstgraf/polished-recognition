package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AutoCompleteTextView
import android.widget.FrameLayout
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.LanguageOptions
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.georgernstgraf.polishedrecognition.ui.LanguageDropdownAdapter
import com.georgernstgraf.polishedrecognition.ui.LanguageDropdownLayout
import com.georgernstgraf.polishedrecognition.ui.LanguageDropdownWidthPolicy
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #308: the IME language field is the Workbench's fixed pattern — an
 * `AutoCompleteTextView` over the shared `LanguageDropdownAdapter`:
 *
 * - collapsed: `wrap_content` (as wide as the selected language), 56-dp
 *   floor, `ellipsize=end`, non-focusable, clickable, `threshold = MAX_VALUE`;
 * - opened: `setDropDownWidth` sized through the shared
 *   [LanguageDropdownLayout]/[LanguageDropdownWidthPolicy] to the WIDEST
 *   option (the seam is overridden for Robolectric's constant text metric);
 * - selection writes the global `settings.targetLanguage` (null for
 *   `NONE_TARGET_LANGUAGE`);
 * - the rows follow the IME theme (`ime_spinner_dropdown_item.xml`: theme
 *   text colour, no own background — the popup supplies it; #314 wave 0
 *   retired the #44 black-on-white workaround once the IME had a theme);
 * - disabled/dimmed when the LLM is off or forced raw (unchanged #154/#168).
 */
@RunWith(RobolectricTestRunner::class)
class ImeLanguageDropdownTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: PolishedVoiceInputIME
    private lateinit var rootView: View

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        SettingsStore(app).rawMode = false
        SettingsStore(app).targetLanguage = null
        SettingsStore(app).customLanguages = emptyList()
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        SettingsStore(app).rawMode = false
        SettingsStore(app).targetLanguage = null
        CaptureThreadGuard.restoreAndFail()
    }

    private fun field(pkg: String = "com.example.chat") = EditorInfo().apply {
        packageName = pkg
        fieldId = 1
    }

    private fun openField(pkg: String = "com.example.chat"): AutoCompleteTextView {
        rootView = service.onCreateInputView()
        service.onStartInputView(field(pkg), false)
        return rootView.findViewById(R.id.ime_language_spinner)
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `the closed field is wrap_content with the 56 dp floor and ellipsis`() {
        SettingsStore(app).targetLanguage = "English"
        val field = openField()

        assertThat(field.layoutParams.width)
            .isEqualTo(android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        val density = app.resources.displayMetrics.density
        assertThat(field.minWidth).isAtLeast((56 * density).toInt())
        assertThat(field.ellipsize).isEqualTo(TextUtils.TruncateAt.END)
        assertThat(field.isFocusable).isFalse()
        assertThat(field.isClickable).isTrue()
        assertThat(field.isCursorVisible).isFalse()
        assertThat(field.threshold).isEqualTo(Int.MAX_VALUE)
        assertThat(field.text.toString()).isEqualTo("English")
    }

    @Test
    fun `a null target language shows the keep-language entry`() {
        val field = openField()

        assertThat(field.text.toString()).isEqualTo(LanguageOptions.NONE_TARGET_LANGUAGE)
        val adapter = field.adapter as LanguageDropdownAdapter
        assertThat(adapter.items()).containsExactly(
            LanguageOptions.NONE_TARGET_LANGUAGE,
            "English",
        ).inOrder()
    }

    @Test
    fun `the opened dropdown is as wide as the widest option through the shared policy`() {
        SettingsStore(app).targetLanguage = "English"
        val field = openField()
        val measured = mutableListOf<String>()
        service.measureLanguageOptionWidth = { text ->
            measured += text
            text.length * 10
        }

        field.performClick()
        idle()

        val adapter = field.adapter as LanguageDropdownAdapter
        val metrics = app.resources.displayMetrics
        val expected = LanguageDropdownWidthPolicy.maxOptionWidthPx(
            textWidthsPx = adapter.items().map { it.length * 10 },
            horizontalPaddingPx = LanguageDropdownLayout.backgroundHorizontalPaddingPx(field),
            minWidthPx = field.minWidth,
            maxScreenWidthPx = metrics.widthPixels - (16f * metrics.density).toInt(),
        )
        assertThat(field.dropDownWidth).isEqualTo(expected)
        // Not the short selected "English", but the longest list entry.
        assertThat(field.dropDownWidth).isGreaterThan("English".length * 10)
        assertThat(measured).containsAtLeastElementsIn(adapter.items())
    }

    @Test
    fun `selecting an option writes the global target language`() {
        val field = openField()
        val adapter = field.adapter as LanguageDropdownAdapter
        val parent = FrameLayout(service)
        val index = adapter.items().indexOf("English")
        assertThat(index).isAtLeast(0)

        adapter.getView(index, null, parent)
            .findViewById<TextView>(R.id.language_name)
            .performClick()

        assertThat(SettingsStore(app).targetLanguage).isEqualTo("English")
        assertThat(field.text.toString()).isEqualTo("English")
    }

    @Test
    fun `selecting keep-language clears the target language to null`() {
        SettingsStore(app).targetLanguage = "English"
        val field = openField()
        val adapter = field.adapter as LanguageDropdownAdapter
        val parent = FrameLayout(service)
        val index = adapter.items().indexOf(LanguageOptions.NONE_TARGET_LANGUAGE)
        assertThat(index).isAtLeast(0)

        adapter.getView(index, null, parent)
            .findViewById<TextView>(R.id.language_name)
            .performClick()

        assertThat(SettingsStore(app).targetLanguage).isNull()
        assertThat(field.text.toString())
            .isEqualTo(LanguageOptions.NONE_TARGET_LANGUAGE)
    }

    @Test
    fun `the dropdown rows follow the IME theme`() {
        val field = openField()
        val adapter = field.adapter as LanguageDropdownAdapter
        val row = adapter.getView(0, null, FrameLayout(service))

        // #314 wave 0: the row takes textColorPrimary from the IME theme and
        // leaves the background to the popup — no baked black-on-white (#44).
        assertThat(row).isInstanceOf(TextView::class.java)
        val attrs = service.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        val expected = try {
            attrs.getColorStateList(0)!!.defaultColor
        } finally {
            attrs.recycle()
        }
        assertThat((row as TextView).currentTextColor).isEqualTo(expected)
        assertThat(row.background).isNull()
        assertThat(row.findViewById<TextView>(R.id.language_name)).isSameInstanceAs(row)
    }

    @Test
    fun `the field is disabled and dimmed when the LLM is off`() {
        SettingsStore(app).rawMode = true
        val field = openField()

        assertThat(field.isEnabled).isFalse()
        assertThat(field.alpha).isEqualTo(0.4f)
    }

    @Test
    fun `the field is disabled and dimmed inside our own app - forced raw`() {
        SettingsStore(app).rawMode = false
        val field = openField(app.packageName)

        assertThat(field.isEnabled).isFalse()
        assertThat(field.alpha).isEqualTo(0.4f)
    }
}
