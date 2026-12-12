package com.georgernstgraf.polishedrecognition.ui

import com.georgernstgraf.polishedrecognition.PolishedRecognitionApp
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.api.HttpTokenProbe
import com.georgernstgraf.polishedrecognition.config.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * #278 (owner report 2026-12-12): the save-on-leave path validates field
 * SHAPES (`SettingsValidation.failedChecks`) but never the token against the
 * provider — a typo was saved with "Settings saved" and only the next
 * dictation failed. This guard closes that hole WITHOUT blocking the exit
 * (owner decision, 2026-12-12): the settings are applied and the screen
 * closes as today, then the changed tokens are probed in the background and
 * a token the provider REJECTED is rolled back to its previous value.
 *
 * Decision matrix (owner decision 2026-12-12, variant A):
 *
 *  - `AUTH_REJECTED` (HTTP 401/403) — the provider answered and said no. The
 *    token is rolled back and the owner is told. This is the only blocking
 *    outcome, because it is the only one the network actually answers.
 *  - `UNREACHABLE` (timeout, DNS, offline, LAN not at home, 5xx) — nothing is
 *    proven about the token, so it stays saved; a warning names it as
 *    unverified. Blocking here would make Settings unsaveable offline, which
 *    the owner ruled out.
 *  - `VERIFIED` (2xx) — nothing to do, "Settings saved" already said it.
 *
 * Revert is a compare-and-swap: only a token that is STILL the one this save
 * wrote is rolled back. If the owner re-entered Settings and typed a new
 * token while the probe was in flight, that newer value wins.
 */
object SavedTokenGuard {

    enum class Kind { STT, LLM }

    enum class Outcome { VERIFIED, AUTH_REJECTED, UNREACHABLE }

    /** One token this save wrote, with the value it replaced. */
    data class Attempt(
        val kind: Kind,
        val baseUrl: String,
        val token: String,
        val previous: String
    )

    /**
     * Pure mapping of an HTTP status to the outcome. Decided here, once, so
     * the probe and its tests cannot drift apart.
     */
    fun classifyStatus(code: Int): Outcome = when (code) {
        in 200..299 -> Outcome.VERIFIED
        401, 403 -> Outcome.AUTH_REJECTED
        else -> Outcome.UNREACHABLE
    }

    /**
     * The tokens a leaving-Settings save is about to write: only a draft
     * token that actually changed and has a base URL to ask. An untouched
     * token (draft value `null`) never produces a probe.
     *
     * [failed] is the save's own abort list: when a model check blocked the
     * provider write, that provider's token was never stored — probing it
     * would report "rejected" about a value nobody kept. Such a kind is
     * dropped here instead.
     */
    fun attempts(
        draft: SettingsDraft,
        store: SettingsStore,
        failed: Collection<String> = emptyList()
    ): List<Attempt> = buildList {
        val sttWritten = SettingsValidation.CHECK_STT_MODEL_EMPTY !in failed &&
            SettingsValidation.CHECK_STT_MODEL_NOT_IN_LIST !in failed
        val llmWritten = SettingsValidation.CHECK_LLM_MODEL_EMPTY !in failed &&
            SettingsValidation.CHECK_LLM_MODEL_NOT_IN_LIST !in failed
        if (sttWritten) {
            draft.sttToken?.takeIf { it.isNotBlank() }?.let { token ->
                val baseUrl = SettingsValidation.sttUrl(draft, store).trim()
                if (baseUrl.isNotEmpty() && token != store.sttProvider?.apiToken.orEmpty()) {
                    add(Attempt(Kind.STT, baseUrl, token, store.sttProvider?.apiToken.orEmpty()))
                }
            }
        }
        if (llmWritten) {
            draft.llmToken?.takeIf { it.isNotBlank() }?.let { token ->
                val baseUrl = SettingsValidation.llmUrl(draft, store).trim()
                if (baseUrl.isNotEmpty() && token != store.llmProvider?.apiToken.orEmpty()) {
                    add(Attempt(Kind.LLM, baseUrl, token, store.llmProvider?.apiToken.orEmpty()))
                }
            }
        }
    }

    /**
     * Probes every attempt in order and applies the matrix. [onResult] runs
     * for EVERY attempt with its outcome and whether a rollback happened —
     * the caller decides what to say, so the wording stays out of the policy.
     */
    suspend fun run(
        attempts: List<Attempt>,
        probe: suspend (Attempt) -> Outcome,
        store: SettingsStore,
        onResult: suspend (Attempt, Outcome, Boolean) -> Unit
    ) {
        for (attempt in attempts) {
            val outcome = runCatching { probe(attempt) }.getOrDefault(Outcome.UNREACHABLE)
            val reverted = outcome == Outcome.AUTH_REJECTED && revert(attempt, store)
            onResult(attempt, outcome, reverted)
        }
    }

    /**
     * Rolls the token back to the value this save replaced, but only while
     * the stored token is still the rejected one (compare-and-swap).
     */
    internal fun revert(attempt: Attempt, store: SettingsStore): Boolean = when (attempt.kind) {
        Kind.STT -> {
            val current = store.sttProvider
            if (current == null || current.apiToken != attempt.token) {
                false
            } else {
                store.sttProvider = current.copy(apiToken = attempt.previous)
                true
            }
        }
        Kind.LLM -> {
            val current = store.llmProvider
            if (current == null || current.apiToken != attempt.token) {
                false
            } else {
                store.llmProvider = current.copy(apiToken = attempt.previous)
                true
            }
        }
    }

    /** The user-facing sentence for an outcome, or `null` for silence. */
    fun messageFor(context: android.content.Context, attempt: Attempt, outcome: Outcome, reverted: Boolean): String? {
        val label = context.getString(
            when (attempt.kind) {
                Kind.STT -> R.string.settings_token_stt_label
                Kind.LLM -> R.string.settings_token_llm_label
            }
        )
        return when (outcome) {
            Outcome.VERIFIED -> null
            Outcome.AUTH_REJECTED -> context.getString(
                if (reverted) R.string.settings_token_rejected_reverted
                else R.string.settings_token_rejected_kept,
                label
            )
            Outcome.UNREACHABLE -> context.getString(R.string.settings_token_unverified, label)
        }
    }

    /**
     * Fire-and-forget entry point for the leaving-Settings moment. Runs on
     * its OWN scope (not the activity's): the screen is already finishing,
     * and the guard only touches the application context, the store and the
     * probe, so no activity is kept alive by it.
     */
    fun launch(app: PolishedRecognitionApp, attempts: List<Attempt>, store: SettingsStore) {
        if (attempts.isEmpty()) return
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val probe = HttpTokenProbe(app)
        val job = scope.launch {
            run(attempts, { attempt -> probe.probe(attempt) }, store) { attempt, outcome, reverted ->
                messageFor(app, attempt, outcome, reverted)?.let { text ->
                    withContext(Dispatchers.Main) { Toasts.show(app, text) }
                }
            }
        }
        job.invokeOnCompletion { scope.cancel() }
    }
}
