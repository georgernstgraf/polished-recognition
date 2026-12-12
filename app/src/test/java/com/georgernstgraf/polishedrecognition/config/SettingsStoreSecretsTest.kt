package com.georgernstgraf.polishedrecognition.config

import com.google.common.truth.Truth.assertThat
import com.google.gson.Gson
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.Executor

/**
 * #101 — API tokens must never leave the device through OS backup.
 *
 * The mechanism is a separate preferences FILE (`SettingsStore.SECRETS_PREFS_NAME`)
 * because backup exclusion works per file, not per key: the provider configs keep
 * endpoint/model/display name in the backed-up settings file and only the token moves
 * out. These tests pin the split, the read-back, the blank-token case and the
 * migration of pre-#101 installations, whose tokens still sit inside the settings JSON.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsStoreSecretsTest {

    private val directExecutor = Executor { it.run() }

    private val ctx get() = RuntimeEnvironment.getApplication()

    private fun freshStore() = SettingsStore(ctx, directExecutor)

    private fun settingsPrefs() = ctx.getSharedPreferences("polished_recognition_settings", 0)

    private fun secretsPrefs() = ctx.getSharedPreferences(SettingsStore.SECRETS_PREFS_NAME, 0)

    /** The Robolectric sandbox shares prefs across tests in this class. */
    @Before
    fun clearPrefs() {
        settingsPrefs().edit().clear().commit()
        secretsPrefs().edit().clear().commit()
    }

    private fun stt(token: String) = SttProviderConfig(
        displayName = "gregor",
        baseUrl = "https://stt.example/v1",
        apiToken = token,
        model = "whisper-large-v3"
    )

    private fun llm(token: String) = LlmProviderConfig(
        displayName = "local",
        baseUrl = "https://llm.example/v1",
        apiToken = token,
        model = "gpt-oss-120b"
    )

    @Test
    fun `stt token is written to the secret file, never into the backed-up settings`() {
        freshStore().sttProvider = stt("sk-stt-secret")

        assertThat(secretsPrefs().getString("stt_token", null)).isEqualTo("sk-stt-secret")
        val backedUpJson = settingsPrefs().getString("stt_provider", null)
        assertThat(backedUpJson).isNotNull()
        assertThat(backedUpJson).doesNotContain("sk-stt-secret")
        // everything else stays restorable from the backup
        assertThat(backedUpJson).contains("https://stt.example/v1")
        assertThat(backedUpJson).contains("whisper-large-v3")
    }

    @Test
    fun `llm token is written to the secret file, never into the backed-up settings`() {
        freshStore().llmProvider = llm("sk-llm-secret")

        assertThat(secretsPrefs().getString("llm_token", null)).isEqualTo("sk-llm-secret")
        assertThat(settingsPrefs().getString("llm_provider", null))
            .doesNotContain("sk-llm-secret")
    }

    @Test
    fun `the token is read back through the store`() {
        freshStore().sttProvider = stt("sk-stt-secret")

        val config = freshStore().sttProvider
        assertThat(config).isNotNull()
        assertThat(config!!.apiToken).isEqualTo("sk-stt-secret")
        assertThat(config.baseUrl).isEqualTo("https://stt.example/v1")
    }

    @Test
    fun `a blank token removes the secret instead of storing an empty one`() {
        val store = freshStore()
        store.sttProvider = stt("sk-stt-secret")
        store.sttProvider = stt("")

        assertThat(secretsPrefs().contains("stt_token")).isFalse()
        assertThat(store.sttProvider!!.apiToken).isEmpty()
    }

    @Test
    fun `clearing a provider removes its secret`() {
        val store = freshStore()
        store.sttProvider = stt("sk-stt-secret")
        store.sttProvider = null

        assertThat(secretsPrefs().contains("stt_token")).isFalse()
        assertThat(store.sttProvider).isNull()
    }

    @Test
    fun `a legacy embedded token is migrated and scrubbed from the backed-up file`() {
        // pre-#101 shape: the token lives inside the settings JSON
        settingsPrefs().edit()
            .putString("stt_provider", Gson().toJson(stt("sk-legacy-token")))
            .commit()

        val config = freshStore().sttProvider
        assertThat(config!!.apiToken).isEqualTo("sk-legacy-token")

        // moved into the excluded file …
        assertThat(secretsPrefs().getString("stt_token", null)).isEqualTo("sk-legacy-token")
        // … and the backed-up copy no longer carries it
        assertThat(settingsPrefs().getString("stt_provider", null))
            .doesNotContain("sk-legacy-token")
    }

    @Test
    fun `the secret file wins over a stale legacy token`() {
        freshStore().sttProvider = stt("sk-new-token")
        // a stale JSON with an embedded token must not resurrect it
        settingsPrefs().edit()
            .putString("stt_provider", Gson().toJson(stt("sk-stale-token")))
            .commit()

        assertThat(freshStore().sttProvider!!.apiToken).isEqualTo("sk-new-token")
        assertThat(settingsPrefs().getString("stt_provider", null))
            .doesNotContain("sk-stale-token")
    }

    // ---- #214: the per-URL token vault -----------------------------------------

    private fun sttAt(url: String, token: String) = SttProviderConfig(
        displayName = "prov",
        baseUrl = url,
        apiToken = token,
        model = "whisper-large-v3"
    )

    @Test
    fun `tokens are remembered per url and a trailing slash is the same provider`() {
        val store = freshStore()
        store.sttProvider = sttAt("https://stt.example/v1", "tok-a")

        assertThat(store.vaultTokenFor("https://stt.example/v1/")).isEqualTo("tok-a")
        assertThat(store.vaultTokenFor(" https://STT.example/v1 ")).isEqualTo("tok-a")
        // a different endpoint is a different provider
        assertThat(store.vaultTokenFor("https://other.example/v1")).isNull()

        // overwriting via the slash variant updates the SAME entry
        store.sttProvider = sttAt("https://stt.example/v1/", "tok-a2")
        assertThat(store.vaultTokenFor("https://stt.example/v1")).isEqualTo("tok-a2")
    }

    @Test
    fun `the vault lives in the secrets file, never in the backed-up settings`() {
        freshStore().sttProvider = sttAt("https://stt.example/v1", "tok-vault")

        val secretsJson = secretsPrefs().getString("token_vault", null)
        assertThat(secretsJson).contains("https://stt.example/v1")
        assertThat(secretsJson).contains("tok-vault")
        assertThat(settingsPrefs().getString("token_vault", null)).isNull()
        assertThat(settingsPrefs().getString("stt_provider", null)).doesNotContain("tok-vault")
    }

    @Test
    fun `switching providers keeps one token per url and restores it on return`() {
        val store = freshStore()
        store.sttProvider = sttAt("https://stt.example/v1", "tok-a")
        store.sttProvider = sttAt("https://other.example/v1", "tok-b")

        assertThat(store.sttProvider!!.apiToken).isEqualTo("tok-b")
        // returning to the first endpoint re-resolves ITS token
        store.sttProvider = sttAt("https://stt.example/v1", "tok-a")
        assertThat(store.sttProvider!!.apiToken).isEqualTo("tok-a")
        assertThat(store.sttProvider!!.baseUrl).isEqualTo("https://stt.example/v1")
    }

    @Test
    fun `a pre-#214 install seeds the vault from the token in effect`() {
        // pre-#214 shape: only the per-type secret key exists, no vault
        freshStore().sttProvider = sttAt("https://stt.example/v1", "tok-a")
        secretsPrefs().edit().remove("token_vault").commit()

        val config = freshStore().sttProvider
        assertThat(config!!.apiToken).isEqualTo("tok-a")
        // the read seeded the vault, so the first provider switch finds it
        assertThat(freshStore().vaultTokenFor("https://stt.example/v1/")).isEqualTo("tok-a")
    }

    @Test
    fun `clearing a provider drops its vault entry unless the other type still uses the url`() {
        val store = freshStore()
        store.sttProvider = sttAt("https://stt.example/v1", "tok-a")
        store.sttProvider = null
        assertThat(store.vaultTokenFor("https://stt.example/v1")).isNull()

        // shared endpoint: the LLM credential memory must survive an STT clear
        store.sttProvider = sttAt("https://shared.example/v1", "tok-shared")
        store.llmProvider = llm("sk-llm-secret").copy(baseUrl = "https://shared.example/v1")
        store.sttProvider = null
        assertThat(store.vaultTokenFor("https://shared.example/v1")).isNotNull()
    }

    // ---- #278: the verified token rollback -------------------------------------

    @Test
    fun `a rollback to an empty token clears the shared vault entry`() {
        // Owner-observed defect (#278, cause 4.3): with an empty predecessor
        // and a shared endpoint, writeProvider skips the vault write, so the
        // REJECTED token survives in the vault and readProvider keeps
        // resolving it. The rollback writes both slots unconditionally.
        val store = freshStore()
        store.sttProvider = sttAt("https://shared.example/v1", "good-token")
        store.llmProvider = llm("sk-llm-secret").copy(baseUrl = "https://shared.example/v1")
        // apply() wrote the rejected token into both slots
        store.sttProvider = sttAt("https://shared.example/v1", "bad-token")

        val result = store.rollbackSttToken("bad-token", "")

        assertThat(result).isEqualTo(SettingsStore.RollbackResult.APPLIED)
        assertThat(store.sttProvider!!.apiToken).isEmpty()
        assertThat(store.vaultTokenFor("https://shared.example/v1")).isNull()
        // The other type's ACTIVE token still wins on read — #214 is intact.
        assertThat(store.llmProvider!!.apiToken).isEqualTo("sk-llm-secret")
    }

    @Test
    fun `a rollback that lost the compare-and-swap writes nothing`() {
        val store = freshStore()
        store.sttProvider = sttAt("https://stt.example/v1", "newer-token")

        val result = store.rollbackSttToken("bad-token", "good-token")

        assertThat(result).isEqualTo(SettingsStore.RollbackResult.SUPERSEDED)
        assertThat(store.sttProvider!!.apiToken).isEqualTo("newer-token")
    }

    @Test
    fun `a rollback restores a non-empty predecessor into both slots`() {
        val store = freshStore()
        store.sttProvider = sttAt("https://stt.example/v1", "good-token")
        store.sttProvider = sttAt("https://stt.example/v1", "bad-token")
        // the vault entry of the rejected token is what a lazy rollback would leave
        secretsPrefs().edit()
            .putString("token_vault", """{"https://stt.example/v1":"bad-token"}""")
            .commit()

        val result = store.rollbackSttToken("bad-token", "good-token")

        assertThat(result).isEqualTo(SettingsStore.RollbackResult.APPLIED)
        assertThat(store.sttProvider!!.apiToken).isEqualTo("good-token")
        assertThat(store.vaultTokenFor("https://stt.example/v1")).isEqualTo("good-token")
    }

    @Test
    fun `canonical provider urls collapse trailing slashes and case`() {        assertThat(SettingsStore.canonicalProviderUrl(" https://Api.Example.ORG/v1/ "))
            .isEqualTo("https://api.example.org/v1")
        assertThat(SettingsStore.canonicalProviderUrl("https://api.example/v1"))
            .isEqualTo(SettingsStore.canonicalProviderUrl("https://api.example/v1/"))
        // the path itself is kept verbatim — it can be case-sensitive
        assertThat(SettingsStore.canonicalProviderUrl("https://api.example/OpenAI/v1"))
            .isEqualTo("https://api.example/OpenAI/v1")
        assertThat(SettingsStore.canonicalProviderUrl("not a url")).isEqualTo("not a url")
    }
}
