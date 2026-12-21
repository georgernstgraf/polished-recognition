package com.georgernstgraf.polishedrecognition.service

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.res.Configuration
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
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        shadowOf(app as Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        app.imeConfigChangeMs = 0L
        app.imeLastField = null
        service = Robolectric.buildService(PolishedVoiceInputIME::class.java).create().get()
    }

    @After
    fun tearDown() {
        if (controller.state != VoiceSessionController.State.IDLE) controller.cancel()
        service.onDestroy()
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
            "listDivider=",
        )) {
            assertThat(trace).contains(role)
        }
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
