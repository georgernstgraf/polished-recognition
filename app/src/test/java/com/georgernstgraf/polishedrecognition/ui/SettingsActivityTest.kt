package com.georgernstgraf.polishedrecognition.ui

import android.widget.Button
import android.widget.AutoCompleteTextView
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import com.georgernstgraf.polishedrecognition.config.SttProviderConfig
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowToast
import java.io.File

/**
 * #212: the Settings OVERVIEW tests — category navigation, the draft +
 * validate-and-apply back-exit (success and failure), the write-through
 * language section and the absence of any Save button.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsActivityTest {

    private lateinit var app: PolishedRecognitionApp
    private lateinit var store: SettingsStore

    private fun prefs() = RuntimeEnvironment.getApplication()
        .getSharedPreferences("polished_recognition_settings", 0)

    private fun logFile(): File {
        val root = RuntimeEnvironment.getApplication().getExternalFilesDir(null)
            ?: RuntimeEnvironment.getApplication().filesDir
        return File(File(root, "logs"), "settings.json")
    }

    @Before
    fun setUp() {
        Toasts.cancelAll()
        app = RuntimeEnvironment.getApplication() as PolishedRecognitionApp
        store = app.settingsStore
        // Robolectric's sandbox shares the prefs across test methods (#142 lesson).
        prefs().edit().clear().commit()
        logFile().delete()
        SettingsDraft.clear()
    }

    @After
    fun tearDown() {
        prefs().edit().clear().commit()
        logFile().delete()
        SettingsDraft.clear()
    }

    private fun launch(): SettingsActivity =
        Robolectric.buildActivity(SettingsActivity::class.java).setup().get()

    private fun <T : android.app.Activity> launch(activity: Class<T>): T =
        Robolectric.buildActivity(activity).setup().get()

    /** Seeds a valid provider pair so only the check under test can fire. */
    private fun seedProviders() {
        prefs().edit()
            .putString("stt_provider", STT_SEED)
            .putString("llm_provider", LLM_SEED)
            .commit()
    }

    @Test
    fun `category buttons launch the five sub-screens in order`() {
        val activity = launch()

        activity.findViewById<Button>(R.id.category_providers).performClick()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity.component?.className)
            .isEqualTo(ProvidersActivity::class.java.name)
        activity.findViewById<Button>(R.id.category_prompts).performClick()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity.component?.className)
            .isEqualTo(PromptsActivity::class.java.name)
        activity.findViewById<Button>(R.id.category_output).performClick()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity.component?.className)
            .isEqualTo(OutputControlActivity::class.java.name)
        activity.findViewById<Button>(R.id.category_advanced).performClick()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity.component?.className)
            .isEqualTo(AdvancedActivity::class.java.name)
        activity.findViewById<Button>(R.id.category_debugging).performClick()
        assertThat(Shadows.shadowOf(activity).nextStartedActivity.component?.className)
            .isEqualTo(DebuggingActivity::class.java.name)
    }

    @Test
    fun `the Advanced label is renamed and the Debugging label exists`() {
        val app = RuntimeEnvironment.getApplication()
        assertThat(app.getString(R.string.settings_category_advanced)).isEqualTo("Advanced")
        assertThat(app.getString(R.string.settings_category_debugging)).isEqualTo("Debugging")
        // The overview keeps the id `category_advanced` and shows the renamed string.
        val overview = launch()
        assertThat(overview.findViewById<Button>(R.id.category_advanced).text.toString())
            .isEqualTo("Advanced")
        assertThat(overview.findViewById<Button>(R.id.category_debugging).text.toString())
            .isEqualTo("Debugging")
        // The Advanced screen heading still uses the same string.
        assertThat(layoutFile("activity_advanced.xml").readText())
            .contains("android:text=\"@string/settings_category_advanced\"")
        assertThat(layoutFile("activity_settings.xml").readText())
            .contains("@+id/category_advanced")
    }

    private fun layoutFile(name: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/res/layout").isDirectory) {
                return File(dir, "src/main/res/layout/$name")
            }
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate app/src/main/res/layout")
    }

    @Test
    fun `no save buttons exist on the overview or any sub-screen`() {
        // The Save affordance is GONE (#212): leaving Settings saves via the
        // draft, so no screen may carry a save-labelled button any more.
        val screens = listOf(
            SettingsActivity::class.java,
            ProvidersActivity::class.java,
            PromptsActivity::class.java,
            OutputControlActivity::class.java,
            AdvancedActivity::class.java,
            DebuggingActivity::class.java,
        )
        screens.forEach { activityClass ->
            val activity = launch(activityClass)
            val saveButtons = ArrayList<Button>()
            collectButtons(activity.findViewById(android.R.id.content), saveButtons)
            saveButtons.forEach {
                assertThat(it.text.toString().lowercase()).doesNotContain("save")
            }
        }
    }

    private fun collectButtons(view: android.view.View, out: MutableList<Button>) {
        if (view is Button) out += view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) collectButtons(view.getChildAt(i), out)
        }
    }

    @Test
    fun `backExit with no draft changes toasts saved and applies nothing`() {
        ShadowToast.reset()
        Toasts.cancelAll()
        val activity = launch()
        activity.handleBackExit()

        assertThat(activity.isFinishing).isTrue()
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo(RuntimeEnvironment.getApplication().getString(R.string.saved))
        // Nothing was materialised: no provider config appeared from thin air.
        assertThat(prefs().getString("stt_provider", null)).isNull()
        assertThat(prefs().getString("llm_provider", null)).isNull()
        assertThat(logFile().exists()).isFalse()
    }

    @Test
    fun `backExit with an INVALID stored state but no draft still toasts saved`() {
        // The draft-isEmpty shortcut wins: validation only runs over a draft.
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("other-model"))
        try {
            ShadowToast.reset()
            Toasts.cancelAll()
            val activity = launch()
            activity.handleBackExit()

            assertThat(activity.isFinishing).isTrue()
            assertThat(ShadowToast.getTextOfLatestToast())
                .isEqualTo(RuntimeEnvironment.getApplication().getString(R.string.saved))
            assertThat(logFile().exists()).isFalse()
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `backExit applies the draft and toasts saved`() {
        seedProviders()
        val advanced = launch(AdvancedActivity::class.java)
        advanced.findViewById<android.widget.EditText>(R.id.workbench_fifo_size).setText("4")
        assertThat(SettingsDraft.workbenchFifoSize).isEqualTo("4")

        ShadowToast.reset()
        Toasts.cancelAll()
        val overview = launch()
        overview.handleBackExit()

        assertThat(overview.isFinishing).isTrue()
        assertThat(store.workbenchFifoSize).isEqualTo(4)
        assertThat(ShadowToast.getTextOfLatestToast())
            .isEqualTo(RuntimeEnvironment.getApplication().getString(R.string.saved))
        assertThat(logFile().exists()).isFalse()
    }

    @Test
    fun `backExit failure names the check, finishes anyway and keeps the failing value`() {
        seedProviders()
        val output = launch(OutputControlActivity::class.java)
        output.findViewById<android.widget.EditText>(R.id.wrap_width).setText("5")
        val advanced = launch(AdvancedActivity::class.java)
        advanced.findViewById<android.widget.EditText>(R.id.workbench_fifo_size).setText("4")

        ShadowToast.reset()
        Toasts.cancelAll()
        val overview = launch()
        overview.handleBackExit()

        // The screen still closes — leaving Settings never traps the user (#212).
        assertThat(overview.isFinishing).isTrue()
        val toast = Toasts.pendingTexts().lastOrNull().toString()
        assertThat(toast).contains("Not saved")
        assertThat(toast).contains("wrap-width")
        assertThat(logFile().readText()).contains("\"check\":\"wrap-width\"")
        // The failing field keeps its previous persisted value…
        assertThat(store.wrapWidth).isEqualTo(SettingsStore.DEFAULT_WRAP_WIDTH)
        // …while all other pending changes applied.
        assertThat(store.workbenchFifoSize).isEqualTo(4)
        // A failed check never deletes the stored provider config (#150 lesson):
        // the seed config's model is still there (its token may have migrated
        // into the secrets file on the first read — the #101 behavior).
        assertThat(prefs().getString("stt_provider", null)).contains("seed-model")
    }

    @Test
    fun `leaving Settings with a rejected token ends on the previous token`() {
        // #278: the wiring guard, not a red-on-8ded45c proof (the order
        // attempts → apply → launch was already right there). It fails if the
        // guard loses the attempt, the probe seam, or the read-back.
        seedProviders()
        // A fresh config, not copy(): the seeded JSON is a legacy shape
        // without an `id`, and Gson leaves that null (#101/#4.6).
        store.sttProvider = SttProviderConfig(
            displayName = "seed",
            baseUrl = "https://seed.example/v1",
            apiToken = "good-token",
            model = "seed-model"
        )
        SettingsDraft.sttToken = "typo-token"
        SavedTokenGuard.testOverride = { attempt ->
            if (attempt.token == "good-token") {
                SavedTokenGuard.Outcome.VERIFIED
            } else {
                SavedTokenGuard.Outcome.AUTH_REJECTED
            }
        }
        try {
            ShadowToast.reset()
            Toasts.cancelAll()
            val overview = launch()
            overview.handleBackExit()

            // The guard runs on its own scope after finish() — wait for its
            // toast (the evidence line is written just before it).
            awaitGuardToast()

            assertThat(store.sttProvider!!.apiToken).isEqualTo("good-token")
            val log = logFile().readText()
            assertThat(log).contains("\"event\":\"token-probe\"")
            assertThat(log).contains("\"kind\":\"stt\"")
            assertThat(log).contains("\"outcome\":\"AUTH_REJECTED\"")
            assertThat(log).contains("\"rollback\":\"APPLIED\"")
            assertThat(log).contains("\"previousOutcome\":\"VERIFIED\"")
            // The evidence line never carries token material, only its length.
            assertThat(log).doesNotContain("typo-token")
            assertThat(log).contains("\"tokenLen\":10")
            assertThat(Toasts.pendingTexts().lastOrNull().toString())
                .isEqualTo(
                    RuntimeEnvironment.getApplication()
                        .getString(R.string.settings_token_rejected_reverted, "Transcription")
                )
        } finally {
            SavedTokenGuard.testOverride = null
        }
    }

    @Test
    fun `leaving Settings with an http-answered probe logs HTTP_ANSWERED and keeps the token`() {
        // #338: a server without /models answers HTTP 404 — the token stays
        // saved, the warning names the status, and the log keeps the stable
        // outcome name plus the additive httpStatus.
        seedProviders()
        store.sttProvider = SttProviderConfig(
            displayName = "seed",
            baseUrl = "https://seed.example/v1",
            apiToken = "old-token",
            model = "seed-model"
        )
        SettingsDraft.sttToken = "new-token"
        SavedTokenGuard.testOverride = { SavedTokenGuard.Outcome.HTTP_ANSWERED(404) }
        try {
            ShadowToast.reset()
            Toasts.cancelAll()
            val overview = launch()
            overview.handleBackExit()

            val expected = RuntimeEnvironment.getApplication().getString(
                R.string.settings_token_http_unverified, "Transcription", 404
            )
            awaitToast(expected)

            assertThat(store.sttProvider!!.apiToken).isEqualTo("new-token")
            val log = logFile().readText()
            assertThat(log).contains("\"outcome\":\"HTTP_ANSWERED\"")
            assertThat(log).contains("\"httpStatus\":404")
            assertThat(log).doesNotContain("new-token")
            assertThat(Toasts.pendingTexts().lastOrNull()).isNotNull()
            assertThat(Toasts.pendingTexts().lastOrNull().toString()).doesNotContain("offline")
        } finally {
            SavedTokenGuard.testOverride = null
        }
    }

    /** Waits for the guard's background coroutine to deliver its verdict. */
    private fun awaitGuardToast(timeoutMs: Long = 5_000) {
        val expected = RuntimeEnvironment.getApplication()
            .getString(R.string.settings_token_rejected_reverted, "Transcription")
        awaitToast(expected, timeoutMs)
    }

    private fun awaitToast(expected: String, timeoutMs: Long = 5_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            // Dispatchers.Main is the (paused) main looper under Robolectric.
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            if (Toasts.pendingTexts().lastOrNull()?.toString() == expected) return
            Thread.sleep(10)
        }
        error("the token verdict toast never arrived; log: ${logFile().absolutePath}")
    }

    @Test
    fun `backExit with a typed model outside the fetched list saves and shows the hint toast`() {
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("only-this-one"))
        SettingsDraft.sttModel = "typed-model"
        try {
            ShadowToast.reset()
            Toasts.cancelAll()
            val overview = launch()
            overview.handleBackExit()

            assertThat(overview.isFinishing).isTrue()
            assertThat(store.sttProvider!!.model).isEqualTo("typed-model")
            assertThat(Toasts.pendingTexts().lastOrNull().toString()).isEqualTo(
                RuntimeEnvironment.getApplication().getString(
                    R.string.model_not_in_fetched_list_saved, "Transcription"
                )
            )
            assertThat(logFile().exists()).isFalse()
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `blocking check wins over the model hint toast`() {
        seedProviders()
        store.setSttModels("https://seed.example/v1", listOf("only-this-one"))
        SettingsDraft.sttModel = "typed-model"
        SettingsDraft.wrapWidth = "5"
        try {
            ShadowToast.reset()
            Toasts.cancelAll()
            val overview = launch()
            overview.handleBackExit()

            val toast = Toasts.pendingTexts().lastOrNull().toString()
            assertThat(toast).contains("Not saved")
            assertThat(toast).contains("wrap-width")
            assertThat(toast).doesNotContain("fetched list")
        } finally {
            store.setSttModels("https://seed.example/v1", emptyList())
        }
    }

    @Test
    fun `language dropdown label tap still commits write-through`() {
        val activity = launch()
        val dropdown = activity.findViewById<AutoCompleteTextView>(R.id.target_language)
        val adapter = dropdown.adapter
        assertThat(adapter.count).isAtLeast(2)
        val row = adapter.getView(1, null, dropdown.parent as android.view.ViewGroup)
        row.findViewById<TextView>(R.id.language_name).performClick()

        assertThat(store.targetLanguage).isEqualTo(adapter.getItem(1) as String)
        assertThat(dropdown.text.toString()).isEqualTo(adapter.getItem(1) as String)
    }

    private companion object {
        const val STT_SEED =
            """{"displayName":"seed","baseUrl":"https://seed.example/v1","apiToken":"t","model":"seed-model"}"""
        const val LLM_SEED =
            """{"displayName":"seedLlm","baseUrl":"https://seedllm.example/v1","apiToken":"t","model":"seed-llm-model"}"""
    }
}
