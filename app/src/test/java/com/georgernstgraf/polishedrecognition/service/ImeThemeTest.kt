package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.VoiceSessionController
import com.georgernstgraf.polishedrecognition.testing.CaptureThreadGuard
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale
import com.georgernstgraf.polishedrecognition.ui.Toasts

/**
 * #314 wave 0: the keyboard gets the app theme (`setTheme` before
 * `super.onCreate()`), so its context resolves the same colour roles as the
 * activities and follows the day/night switch.
 *
 * Robolectric caveat: it does not model the framework service default
 * (`Theme.DeviceDefault.InputMethod` set by `InputMethodService.onCreate()`) —
 * here the base context already carries the manifest app theme, so this test
 * proves the explicit setTheme and the day/night resolution, not the device
 * behaviour. The truth is the device probe (`theme-colors` trace).
 */
@RunWith(RobolectricTestRunner::class)
class ImeThemeTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var service: PolishedVoiceInputIME

    private val controller: VoiceSessionController
        get() = app.voiceSessionController

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
        sessionFile("session.pcm").delete()
        sessionFile("session.meta").delete()
        CaptureThreadGuard.restoreAndFail()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `the ime theme resolves the same colour roles as the app theme`() {
        for (attr in TRACED_ATTRS) {
            val name = app.resources.getResourceEntryName(attr)
            assertWithMessage("IME $name vs app theme")
                .that(resolved(service.theme, attr))
                .isEqualTo(resolved(app.theme, attr))
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `colorBackground differs between day and night`() {
        val day = resolved(themed(app, night = false).theme, android.R.attr.colorBackground)
        val night = resolved(themed(app, night = true).theme, android.R.attr.colorBackground)
        assertThat(day).isNotEqualTo(night)
        // The IME in this (light) configuration resolves the day value.
        assertThat(resolved(service.theme, android.R.attr.colorBackground)).isEqualTo(day)
    }

    @Test
    @Config(qualifiers = "night")
    fun `the ime resolves the night background`() {
        val night = resolved(themed(app, night = true).theme, android.R.attr.colorBackground)
        val day = resolved(themed(app, night = false).theme, android.R.attr.colorBackground)
        assertThat(night).isNotEqualTo(day)
        assertThat(resolved(service.theme, android.R.attr.colorBackground)).isEqualTo(night)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `onCreate writes a theme-colors trace line with the mode and the resolved roles`() {
        val dir = java.io.File(service.getExternalFilesDir(null) ?: service.filesDir, "logs")
        val lines = java.io.File(dir, "ime-lifecycle.log").readLines()
        val trace = lines.lastOrNull { it.contains(" theme-colors ") }
        assertThat(trace).isNotNull()
        assertThat(trace!!).contains("event=onCreate")
        assertThat(trace).contains("night=no")
        for (role in listOf(
            "colorBackground=",
            "textColorPrimary=",
            "textColorSecondary=",
            "textColorTertiary=",
            "colorControlNormal=",
            "colorControlActivated=",
            "colorAccent=",
        )) {
            assertThat(trace).contains(role)
        }
        for (gone in listOf("listDivider=", "coverage=", "intrinsic=", "base:")) {
            assertWithMessage("the trimmed trace line has no $gone field (#319)")
                .that(trace).doesNotContain(gone)
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `the theme-colors trace is locale independent`() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            ImeThemeTrace.log(service, "locale-probe")
            val trace = lastThemeTrace()
            assertThat(trace).isNotNull()
            assertWithMessage("no comma decimal separators in the trace line (#319)")
                .that(trace!!).doesNotContain(",")
            assertWithMessage("density stays dot-decimal under a comma locale")
                .that(Regex("density=[0-9]+\\.[0-9]+").containsMatchIn(trace)).isTrue()
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `onConfigurationChanged logs the theme the input view wrapper draws`() {
        val root = service.onCreateInputView()
        val wrapper = root.context as ContextThemeWrapper
        wrapper.setTheme(android.R.style.Theme_Material)
        val wrapperBackground = resolved(wrapper, android.R.attr.colorBackground)
        val serviceBackground = resolved(service, android.R.attr.colorBackground)
        assertWithMessage("the test theme must differ from the service theme")
            .that(wrapperBackground).isNotEqualTo(serviceBackground)

        service.onConfigurationChanged(Configuration())
        val trace = lastThemeTrace()
        assertThat(trace).isNotNull()
        assertThat(trace!!).contains("event=onConfigurationChanged")
        for (attr in TRACED_ATTRS) {
            val name = service.resources.getResourceEntryName(attr)
            val wrapperValue = hex(resolved(wrapper, attr))
            val serviceValue = hex(resolved(service, attr))
            assertWithMessage("onConfigurationChanged $name comes from uiContext")
                .that(trace).contains(" $name=$wrapperValue")
            if (wrapperValue != serviceValue) {
                assertWithMessage("onConfigurationChanged $name is not the stale service value")
                    .that(trace).doesNotContain(" $name=$serviceValue")
            }
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `onConfigurationChanged falls back to the service theme before any input view`() {
        service.onConfigurationChanged(Configuration())
        val trace = lastThemeTrace()
        assertThat(trace).isNotNull()
        assertThat(trace!!).contains("event=onConfigurationChanged")
        assertThat(trace).contains(
            " colorBackground=" + hex(resolved(service, android.R.attr.colorBackground))
        )
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `the input view is inflated with a fresh app-themed wrapper per call`() {
        val first = service.onCreateInputView()
        val firstContext = first.context
        assertWithMessage("the input view carries a ContextThemeWrapper")
            .that(firstContext).isInstanceOf(ContextThemeWrapper::class.java)
        assertWithMessage("the input view must not use the service context")
            .that(firstContext).isNotSameInstanceAs(service)

        val expected = ContextThemeWrapper(service, R.style.Theme_PolishedRecognition_Plain)
        for (attr in listOf(
            android.R.attr.colorBackground,
            android.R.attr.textColorPrimary,
        )) {
            val name = service.resources.getResourceEntryName(attr)
            assertWithMessage("the input view wrapper resolves $name like the app theme")
                .that(resolved(firstContext, attr))
                .isEqualTo(resolved(expected, attr))
        }

        val second = service.onCreateInputView()
        assertWithMessage("each onCreateInputView gets a fresh wrapper (#314)")
            .that(second.context).isNotSameInstanceAs(firstContext)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `applyAlpha takes the foreground and calm base from the input view wrapper context`() {
        pauseViaSnapshot()
        val root = service.onCreateInputView()
        service.onStartInputView(field(), false)
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)

        val wrapper = root.context as ContextThemeWrapper
        // Light Material: colorForeground is black while textColorPrimary is
        // black at the 87 % primaryContentAlpha — the two roles differ here
        // (dark Material has primaryContentAlpha 1, both roles white).
        wrapper.setTheme(android.R.style.Theme_Material_Light)
        val wrapperForeground = resolved(wrapper, android.R.attr.textColorPrimary)
        val wrapperCalm = resolved(wrapper, android.R.attr.colorForeground)
        val serviceForeground = resolved(service, android.R.attr.textColorPrimary)
        assertWithMessage("the test theme must differ from the service theme")
            .that(wrapperForeground).isNotEqualTo(serviceForeground)
        assertWithMessage(
            "the test theme must separate colorForeground from textColorPrimary (#334) — " +
                "otherwise the calm-disc pin would be vacuous"
        ).that(wrapperCalm).isNotEqualTo(wrapperForeground)

        service.applyAlpha()
        val indicator = root.findViewById<ImageButton>(R.id.ime_pause_resume_button)
            .drawable as PauseIndicatorDrawable
        assertThat(indicator.ringColourValue).isEqualTo(wrapperForeground)
        assertThat(indicator.innerColourValue).isEqualTo(wrapperCalm)
        assertThat(indicator.ringArgb).isEqualTo(argb(wrapperForeground, 0xFF))
        assertThat(indicator.innerAlphaFactor).isEqualTo(0.3f)
        assertThat(indicator.innerArgb).isEqualTo(argb(wrapperCalm, 77))
    }

    @Test
    fun `both keyboard layouts pin an opaque theme background on the root`() {
        val res = moduleResDir()
        for (path in listOf(
            "layout/ime_voice_input.xml",
            "layout-land/ime_voice_input.xml",
        )) {
            val file = File(res, path)
            assertWithMessage("$path exists").that(file.isFile).isTrue()
            val tag = rootStartTag(file.readText())
            assertWithMessage("$path root is the keyboard root LinearLayout")
                .that(tag).contains("<LinearLayout")
            assertWithMessage("$path root carries ime_root")
                .that(attrValue(tag, "id")).isEqualTo("@+id/ime_root")
            assertWithMessage("$path root background is the opaque theme background (#314)")
                .that(attrValue(tag, "background"))
                .isEqualTo("?android:attr/colorBackground")
        }
    }

    private fun lastThemeTrace(): String? {
        val dir = File(service.getExternalFilesDir(null) ?: service.filesDir, "logs")
        return File(dir, "ime-lifecycle.log").readLines()
            .lastOrNull { it.contains(" theme-colors ") }
    }

    private fun hex(color: Int): String = String.format(Locale.ROOT, "#%08X", color)

    private fun sessionFile(name: String) = File(app.cacheDir, name)

    private fun field() = EditorInfo().apply {
        packageName = "com.example.chat"
        fieldId = 1
    }

    /** Puts the controller into a real PAUSED take, as in ImeBlinkScopeTest. */
    private fun pauseViaSnapshot(durationMs: Long = 4200) {
        sessionFile("session.pcm").writeBytes(ByteArray(320))
        sessionFile("session.meta").writeText(
            "{\"durationMs\":$durationMs,\"sessionId\":\"s1\"," +
                "\"pausePackage\":\"com.example.chat\"}"
        )
        assertThat(controller.restore()).isTrue()
        assertThat(controller.state).isEqualTo(VoiceSessionController.State.PAUSED)
    }

    private fun argb(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha shl 24)

    private fun rootStartTag(xml: String): String {
        var text = xml.replace(Regex("(?s)<!--.*?-->"), "").trim()
        if (text.startsWith("<?xml")) text = text.substringAfter("?>").trim()
        val end = text.indexOf('>')
        assertWithMessage("the layout has a root start tag").that(end).isGreaterThan(0)
        return text.substring(0, end + 1)
    }

    private fun attrValue(tag: String, name: String): String? =
        Regex("android:$name\\s*=\\s*\"([^\"]*)\"").find(tag)?.groupValues?.get(1)

    private fun moduleResDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val res = File(dir, "src/main/res/layout")
            if (res.isDirectory) return File(dir, "src/main/res")
            dir = dir.parentFile
        }
        throw AssertionError(
            "cannot locate src/main/res from " +
                File(System.getProperty("user.dir") ?: ".").absolutePath
        )
    }

    private fun themed(base: Context, night: Boolean): Context {
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        return base.createConfigurationContext(config).also {
            it.setTheme(R.style.Theme_PolishedRecognition_Plain)
        }
    }

    private fun resolved(context: Context, attr: Int): Int {
        return resolved(context.theme, attr)
    }

    private fun resolved(theme: android.content.res.Resources.Theme, attr: Int): Int {
        val attrs = theme.obtainStyledAttributes(intArrayOf(attr))
        return try {
            attrs.getColorStateList(0)?.defaultColor ?: attrs.getColor(0, 0)
        } finally {
            attrs.recycle()
        }
    }

    private companion object {
        val TRACED_ATTRS = intArrayOf(
            android.R.attr.colorBackground,
            android.R.attr.textColorPrimary,
            android.R.attr.textColorSecondary,
            android.R.attr.textColorTertiary,
            android.R.attr.colorControlNormal,
            android.R.attr.colorControlActivated,
            android.R.attr.colorAccent,
        )
    }
}
