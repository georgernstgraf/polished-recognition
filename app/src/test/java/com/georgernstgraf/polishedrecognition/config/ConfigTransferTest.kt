package com.georgernstgraf.polishedrecognition.config

import android.content.Context
import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.config.ConfigTransfer.TransferException
import com.georgernstgraf.polishedrecognition.pipeline.PromptStore
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestOutcome
import com.georgernstgraf.polishedrecognition.pipeline.SttEndpointTestResult
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.Executor

/**
 * #223: the plaintext config transfer — export shape (version, files,
 * plaintext tokens, the device-learned exclusions), the REPLACE-ALL import
 * (round-trip, atomic on malformed input) and the structural validation.
 */
@RunWith(RobolectricTestRunner::class)
class ConfigTransferTest {

    private lateinit var context: Context
    private lateinit var store: SettingsStore
    private lateinit var prompts: PromptStore

    private fun settingsPrefs() =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(SettingsStore.SETTINGS_PREFS_NAME, 0)

    private fun secretsPrefs() =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    private fun promptsPrefs() =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(PromptStore.PREFS_NAME, 0)

    private fun knownAppsPrefs() =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences("known_apps", 0)

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        settingsPrefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        knownAppsPrefs().edit().clear().commit()
        store = SettingsStore(context, Executor { it.run() })
        prompts = PromptStore(context)
    }

    /** Seeds a representative config through the REAL stores. */
    private fun seedConfig() {
        store.sttProvider = SttProviderConfig(
            displayName = "STT",
            baseUrl = "https://stt.example/v1",
            apiToken = "stt-secret-token",
            model = "whisper-1"
        )
        store.llmProvider = LlmProviderConfig(
            displayName = "LLM",
            baseUrl = "https://llm.example/v1",
            apiToken = "llm-secret-token",
            model = "gpt"
        )
        store.rawMode = true
        store.compressAudio = true
        store.workbenchFifoSize = 7
        store.wrapWidth = 120
        store.sliceSecondsOverride = 42f
        store.evidenceRetentionSeconds = SettingsStore.THIRTY_DAYS_SECONDS
        store.targetLanguage = "German"
        // #263: device-bound values that must not leave the device.
        store.lastShareTarget = "com.example.share"
        store.lastShareComponent = "com.example.share/com.example.share.MainActivity"
        store.customLanguages = listOf("German", "Pseudo-German")
        store.setSttModels("https://stt.example/v1", listOf("whisper-1", "whisper-2"))
        prompts.set(PromptStore.KEY_SYSTEM, "custom system prompt")
        prompts.set(PromptStore.KEY_TRANSLATE, "custom translate clause")
        // #271: the summary prompt is config too — it travels with the file.
        prompts.set(PromptStore.KEY_SUMMARY, "custom summary prompt")
        knownAppsPrefs().edit().putString("known_apps", """{"com.app":{}}""").commit()
        settingsPrefs().edit().putString("stt_profiles", """{"x":1}""").commit()
        settingsPrefs().edit().putString("opencode_session_id", "per-install-id").commit()
    }

    @Test
    fun `export carries the version, the three config files and the plaintext tokens`() {
        seedConfig()

        val json = ConfigTransfer.exportJson(context)

        assertThat(json.get("version").asInt).isEqualTo(ConfigTransfer.VERSION)
        val files = json.getAsJsonObject("files")
        assertThat(files.keySet()).containsExactly(
            SettingsStore.SETTINGS_PREFS_NAME,
            SettingsStore.SECRETS_PREFS_NAME,
            PromptStore.PREFS_NAME
        )
        // The tokens are in the export IN PLAINTEXT — the deliberate trade-off.
        assertThat(json.toString()).contains("stt-secret-token")
        assertThat(json.toString()).contains("llm-secret-token")
        assertThat(files.getAsJsonObject(SettingsStore.SETTINGS_PREFS_NAME).keySet())
            .contains("stt_provider")
        assertThat(files.getAsJsonObject(SettingsStore.SECRETS_PREFS_NAME).keySet())
            .contains("stt_token")
        assertThat(files.getAsJsonObject(PromptStore.PREFS_NAME).keySet())
            .contains("system")
        // #271: the third prompt is exported with the same file.
        assertThat(files.getAsJsonObject(PromptStore.PREFS_NAME).keySet())
            .contains(PromptStore.KEY_SUMMARY)
    }

    @Test
    fun `export excludes the device-learned data`() {
        seedConfig()

        val files = ConfigTransfer.exportJson(context).getAsJsonObject("files")
        val settings = files.getAsJsonObject(SettingsStore.SETTINGS_PREFS_NAME)

        // The per-install session id and the latency profiles are not config.
        assertThat(settings.keySet()).doesNotContain("opencode_session_id")
        assertThat(settings.keySet()).doesNotContain("stt_profiles")
        // #263: the last-chosen share app is device-bound, not config.
        assertThat(settings.keySet()).doesNotContain("last_share_target")
        assertThat(settings.keySet()).doesNotContain("last_share_component")
        // The learned-apps file is not part of the transfer at all.
        assertThat(files.keySet()).doesNotContain("known_apps")
    }

    @Test
    fun `import round-trips the config replace-all`() {
        seedConfig()
        val exported = ConfigTransfer.exportJson(context)

        // A DIFFERENT config is on the device when the file arrives.
        settingsPrefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
        promptsPrefs().edit().clear().commit()
        store.sttProvider = SttProviderConfig(
            displayName = "Old",
            baseUrl = "https://old.example/v1",
            apiToken = "old-token",
            model = "old-model"
        )
        prompts.set(PromptStore.KEY_SYSTEM, "old prompt")
        knownAppsPrefs().edit().putString("known_apps", """{"com.app":{}}""").commit()

        val applied = ConfigTransfer.importJson(context, exported)

        assertThat(applied).isGreaterThan(0)
        val stt = store.sttProvider!!
        assertThat(stt.displayName).isEqualTo("STT")
        assertThat(stt.baseUrl).isEqualTo("https://stt.example/v1")
        // The token is resolved through the imported secrets file.
        assertThat(stt.apiToken).isEqualTo("stt-secret-token")
        assertThat(store.llmProvider!!.apiToken).isEqualTo("llm-secret-token")
        assertThat(store.rawMode).isTrue()
        assertThat(store.compressAudio).isTrue()
        assertThat(store.workbenchFifoSize).isEqualTo(7)
        assertThat(store.wrapWidth).isEqualTo(120)
        assertThat(store.sliceSecondsOverride).isEqualTo(42f)
        assertThat(store.evidenceRetentionSeconds).isEqualTo(SettingsStore.THIRTY_DAYS_SECONDS)
        assertThat(store.targetLanguage).isEqualTo("German")
        assertThat(store.customLanguages).containsExactly("German", "Pseudo-German")
        assertThat(store.getSttModels("https://stt.example/v1"))
            .containsExactly("whisper-1", "whisper-2")
        assertThat(prompts.get(PromptStore.KEY_SYSTEM)).isEqualTo("custom system prompt")
        assertThat(prompts.get(PromptStore.KEY_TRANSLATE)).isEqualTo("custom translate clause")
        // #271: the summary prompt needs no production change in ConfigTransfer
        // — the whole prompts prefs file travels, so the new key rides along.
        assertThat(prompts.get(PromptStore.KEY_SUMMARY)).isEqualTo("custom summary prompt")

        // Replace-all: the OLD config is gone...
        assertThat(store.vaultTokenFor("https://old.example/v1")).isNull()
        // ...and the learned-apps file is untouched (not config).
        assertThat(knownAppsPrefs().contains("known_apps")).isTrue()
    }

    @Test
    fun `a malformed file changes nothing`() {
        seedConfig()
        val before = ConfigTransfer.exportJson(context).toString()

        val broken = listOf(
            """{"files":{}}""",                       // no version
            """{"version":99,"files":{}}""",          // future version
            """{"version":"x","files":{}}""",         // non-numeric version
            """{"version":1}""",                      // no files section
            """{"version":1,"files":{"known_apps":{}}}""", // an unknown prefs file
            """{"version":1,"files":{""" +
                """"${SettingsStore.SETTINGS_PREFS_NAME}":{"stt_provider":"nope"}}}""", // untagged value
            """{"version":1,"files":{""" +
                """"${SettingsStore.SETTINGS_PREFS_NAME}":{"stt_provider":{"t":"nonsense","v":1}}}}""", // unknown tag
            """{"version":1,"files":{""" +
                """"${SettingsStore.SETTINGS_PREFS_NAME}":{"stt_provider":{"t":"string"}}}}""" // no value member
        )
        for (body in broken) {
            val result = runCatching {
                ConfigTransfer.importJson(context, JsonParser().parse(body).asJsonObject)
            }
            assertThat(result.exceptionOrNull()).isInstanceOf(TransferException::class.java)
            // Atomic: the running config is exactly as it was.
            assertThat(ConfigTransfer.exportJson(context).toString()).isEqualTo(before)
        }
    }

    @Test
    fun `validate rejects a malformed file without touching anything`() {
        val result = runCatching {
            ConfigTransfer.validate(JsonParser().parse("""{"version":2,"files":{}}""").asJsonObject)
        }
        assertThat(result.exceptionOrNull()).hasMessageThat().contains("unsupported version 2")
    }

    @Test
    fun `every preference type round-trips`() {
        settingsPrefs().edit()
            .putString("a_string", "text")
            .putInt("an_int", 42)
            .putLong("a_long", Long.MAX_VALUE)
            .putBoolean("a_bool", true)
            .putFloat("a_float", 1.5f)
            .putStringSet("a_set", setOf("one", "two"))
            .commit()

        val json = ConfigTransfer.exportJson(context)
        settingsPrefs().edit().clear().commit()
        ConfigTransfer.importJson(context, json)

        val prefs = settingsPrefs()
        assertThat(prefs.getString("a_string", null)).isEqualTo("text")
        assertThat(prefs.getInt("an_int", 0)).isEqualTo(42)
        assertThat(prefs.getLong("a_long", 0)).isEqualTo(Long.MAX_VALUE)
        assertThat(prefs.getBoolean("a_bool", false)).isTrue()
        assertThat(prefs.getFloat("a_float", 0f)).isEqualTo(1.5f)
        assertThat(prefs.getStringSet("a_set", null)).containsExactly("one", "two")
    }

    @Test
    fun `endpoint test results travel with the config like the ladder knowledge`() {
        seedConfig()
        store.rememberFormat("https://stt.example/v1", "whisper-1", "json")
        val result = SttEndpointTestResult(
            cells = mapOf("response_format_json" to SttEndpointTestOutcome.ACCEPTED),
            acceptedFormat = "json",
            encoding = "ogg",
            responseFields = listOf("text"),
            transcript = "hello",
            latencyMs = 42L,
            testedAtMs = 1L
        )
        store.rememberEndpointTestResult("https://stt.example/v1", "whisper-1", result)

        val exported = ConfigTransfer.exportJson(context)
        val settings = exported.getAsJsonObject("files")
            .getAsJsonObject(SettingsStore.SETTINGS_PREFS_NAME)
        assertThat(settings.keySet()).contains("stt_ladder_knowledge")
        assertThat(settings.keySet()).contains("stt_endpoint_test_results")

        settingsPrefs().edit().clear().commit()
        ConfigTransfer.importJson(context, exported)
        assertThat(freshStore().endpointTestResult("https://stt.example/v1", "whisper-1"))
            .isEqualTo(result)
    }

    private fun freshStore() = SettingsStore(context, Executor { it.run() })

    @Test
    fun `pretty output is valid JSON with the same content`() {
        seedConfig()
        val json = ConfigTransfer.exportJson(context)

        val reparsed = JsonParser().parse(ConfigTransfer.pretty(json)).asJsonObject
        assertThat(reparsed).isEqualTo(json)
        assertThat(ConfigTransfer.settingsCount(json)).isEqualTo(
            json.getAsJsonObject("files").entrySet()
                .sumOf { it.value.asJsonObject.size() }
        )
    }
}
