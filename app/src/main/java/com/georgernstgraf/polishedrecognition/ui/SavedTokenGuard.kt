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
 * Decision matrix (owner decision 2026-12-12, variant A; classification
 * sharpened in #338):
 *
 *  - `AUTH_REJECTED` (HTTP 401/403) — the provider answered and said no. The
 *    token is rolled back and the owner is told. This is the only blocking
 *    outcome, because it is the only one the network actually answers.
 *  - `HTTP_ANSWERED(status)` (any other answered status: 404/405 on a server
 *    without `/models`, 400, 429, 5xx, a leftover 3xx, and the modelless 2xx
 *    LLM listing) — the server answered but the token was NOT proven, so it
 *    stays saved and the warning names the HTTP status, never "offline"
 *    (#338: a local whisper-server answers 404 on `GET /v1/models` while its
 *    transcription works).
 *  - `UNREACHABLE` (timeout, DNS, offline, LAN not at home — no server answer
 *    at all) — nothing is proven about the token, so it stays saved; the
 *    unchanged warning says "offline". Blocking here would make Settings
 *    unsaveable offline, which the owner ruled out.
 *  - `VERIFIED` (2xx) — nothing to do, "Settings saved" already said it.
 *
 * Two properties this file must keep (both are regression fixes, #278):
 *
 *  1. **Every claim is read back.** [Verdict.resolvedToken] is what the store
 *     resolves NOW; the sentence "the previous token is kept" is only
 *     rendered when the rollback was `APPLIED` AND that read-back equals
 *     [Attempt.previous]. The shipped build claimed "kept" from the mere
 *     return of a setter while the rejected token stayed effective.
 *  2. **A rejected predecessor is removed, not kept** (owner decision
 *     F4, 2026-12-12): the stored predecessor may be arbitrarily old (an
 *     earlier bad save, a config import, a rotated key). One follow-up probe
 *     decides — 2xx keeps it, 401/403 clears it and asks for a valid token,
 *     anything else keeps it as explicitly unverified.
 *
 * Rollback is a compare-and-swap inside [SettingsStore.rollbackSttToken]:
 * only a token that is STILL the one this save wrote is rolled back. If the
 * owner re-entered Settings and typed a new token while the probe was in
 * flight, that newer value wins and the guard stays silent.
 *
 * A third writer is deliberately accepted (plan review N3): `ConfigTransfer`
 * replaces the three preferences files wholesale, so a config import inside
 * the probe window (≲ 6 s after leaving) overwrites a rollback that already
 * landed. That is correct — the import is an explicit user instruction and
 * must win. It is not reachable in the device check: the import happens in
 * `AdvancedActivity`, i.e. *inside* Settings, while the guard only starts
 * when Settings is left.
 */
object SavedTokenGuard {

    private const val TAG = "SavedTokenGuard"

    enum class Kind { STT, LLM }

    /**
     * #338: the probe outcome is exhaustive (sealed) so every consumer must
     * handle an answered server without a token proof. [logName] keeps the
     * stable strings the `settings` log has always written.
     */
    sealed class Outcome {
        abstract val logName: String

        object VERIFIED : Outcome() {
            override val logName: String = "VERIFIED"
        }

        object AUTH_REJECTED : Outcome() {
            override val logName: String = "AUTH_REJECTED"
        }

        /** The server answered with [status], which proves nothing about the token by itself. */
        data class HTTP_ANSWERED(val status: Int) : Outcome() {
            override val logName: String = "HTTP_ANSWERED"
        }

        /** No server answer at all (timeout, DNS, offline, exception). */
        object UNREACHABLE : Outcome() {
            override val logName: String = "UNREACHABLE"
        }
    }

    /**
     * One token this save wrote, with the value it replaced.
     *
     * @param previous the credential the store resolved for this endpoint
     *   before the save — the active token when the endpoint is unchanged,
     *   the vault entry of the NEW endpoint when it changed (#214).
     * @param model the effective LLM model, LLM attempts only: the probe
     *   pings `chat/completions` with it (owner decision F5) instead of
     *   trusting an unauthenticated `/models` listing.
     */
    data class Attempt(
        val kind: Kind,
        val baseUrl: String,
        val token: String,
        val previous: String,
        val model: String? = null
    )

    /**
     * #278: the verified end state of one attempt — everything
     * [messageFor] needs to render a sentence that is TRUE about the store.
     *
     * @param rollback `null` when no rollback was due (verified/unreachable).
     * @param previousOutcome the single follow-up probe on the predecessor,
     *   `null` when none ran.
     * @param cleared the predecessor was proven rejected and removed (F4).
     * @param resolvedToken what the store resolves for this provider NOW.
     */
    data class Verdict(
        val outcome: Outcome,
        val rollback: SettingsStore.RollbackResult? = null,
        val previousOutcome: Outcome? = null,
        val cleared: Boolean = false,
        val resolvedToken: String = ""
    )

    /**
     * Pure mapping of an HTTP status to the outcome. Decided here, once, so
     * the probe and its tests cannot drift apart.
     *
     * #338: ANY answered status that is neither 2xx nor 401/403 is
     * `HTTP_ANSWERED` — 404/405 from a server without `GET /models` (e.g. a
     * stock `whisper-server`), 400 (the OpenCode Go endpoint answers 400 when
     * the session header is missing, #153), 429, 5xx and a leftover 3xx. The
     * server answered, so calling it "offline" would be a false claim; only a
     * synthetic `code <= 0` (timeout/DNS/offline/exceptions) is `UNREACHABLE`.
     * `HTTP_ANSWERED` is never `AUTH_REJECTED`, so it never rolls back.
     */
    fun classifyStatus(code: Int): Outcome = when (code) {
        in 200..299 -> Outcome.VERIFIED
        401, 403 -> Outcome.AUTH_REJECTED
        in 1..Int.MAX_VALUE -> Outcome.HTTP_ANSWERED(code)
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
     * dropped here instead. Since #215 (F1) only the EMPTY model check
     * blocks the provider write; out-of-list names are a non-blocking hint.
     */
    fun attempts(
        draft: SettingsDraft,
        store: SettingsStore,
        failed: Collection<String> = emptyList()
    ): List<Attempt> = buildList {
        val sttWritten = SettingsValidation.CHECK_STT_MODEL_EMPTY !in failed
        val llmWritten = SettingsValidation.CHECK_LLM_MODEL_EMPTY !in failed
        if (sttWritten) {
            draft.sttToken?.takeIf { it.isNotBlank() }?.let { token ->
                val baseUrl = SettingsValidation.sttUrl(draft, store).trim()
                val previous = previousTokenFor(Kind.STT, baseUrl, store)
                if (baseUrl.isNotEmpty() && token != previous) {
                    add(Attempt(Kind.STT, baseUrl, token, previous))
                }
            }
        }
        if (llmWritten) {
            draft.llmToken?.takeIf { it.isNotBlank() }?.let { token ->
                val baseUrl = SettingsValidation.llmUrl(draft, store).trim()
                val previous = previousTokenFor(Kind.LLM, baseUrl, store)
                if (baseUrl.isNotEmpty() && token != previous) {
                    add(
                        Attempt(
                            Kind.LLM,
                            baseUrl,
                            token,
                            previous,
                            model = SettingsValidation.llmModel(draft, store)
                        )
                    )
                }
            }
        }
    }

    /**
     * #278: the credential a save to [baseUrl] replaces. Same endpoint (in
     * the canonical sense — `/v1` ≡ `/v1/`) ⇒ the active token. Changed
     * endpoint ⇒ the vault entry of the NEW url, or empty: the old active
     * token belongs to a different provider and must not be filed under the
     * new one (#214).
     */
    private fun previousTokenFor(kind: Kind, baseUrl: String, store: SettingsStore): String {
        val activeUrl = when (kind) {
            Kind.STT -> store.sttProvider?.baseUrl.orEmpty()
            Kind.LLM -> store.llmProvider?.baseUrl.orEmpty()
        }
        return if (SettingsStore.canonicalProviderUrl(activeUrl) ==
            SettingsStore.canonicalProviderUrl(baseUrl)
        ) {
            resolvedToken(kind, store)
        } else {
            store.rememberedTokenFor(baseUrl)
        }
    }

    /**
     * Probes every attempt in order and reports its verified end state.
     * [onResult] runs for EVERY attempt — the caller decides what to say, so
     * the wording stays out of the policy.
     */
    suspend fun run(
        attempts: List<Attempt>,
        probe: suspend (Attempt) -> Outcome,
        store: SettingsStore,
        onResult: suspend (Attempt, Verdict) -> Unit
    ) {
        for (attempt in attempts) {
            val outcome = runCatching { probe(attempt) }.getOrDefault(Outcome.UNREACHABLE)
            onResult(attempt, verdict(attempt, outcome, probe, store))
        }
    }

    /**
     * The matrix of §4.2a: probe, roll back on rejection, then probe the
     * restored predecessor exactly once (F3) and act on ITS outcome (F4).
     */
    internal suspend fun verdict(
        attempt: Attempt,
        outcome: Outcome,
        probe: suspend (Attempt) -> Outcome,
        store: SettingsStore
    ): Verdict {
        if (outcome !is Outcome.AUTH_REJECTED) {
            return Verdict(outcome, resolvedToken = resolvedToken(attempt.kind, store))
        }
        return when (val rollback = rollback(attempt, store)) {
            SettingsStore.RollbackResult.SUPERSEDED,
            SettingsStore.RollbackResult.FAILED ->
                Verdict(outcome, rollback, resolvedToken = resolvedToken(attempt.kind, store))

            SettingsStore.RollbackResult.APPLIED -> {
                if (attempt.previous.isBlank()) {
                    // Nothing was there before — the field is empty now, the
                    // owner has to enter a token (F4's message, no probe).
                    Verdict(outcome, rollback, resolvedToken = resolvedToken(attempt.kind, store))
                } else {
                    // The predecessor becomes the "rejected" token of its own
                    // rollback; its previous value is empty — F4 CLEARS it.
                    val predecessor = attempt.copy(token = attempt.previous, previous = "")
                    val previousOutcome = runCatching { probe(predecessor) }
                        .getOrDefault(Outcome.UNREACHABLE)
                    val cleared = previousOutcome is Outcome.AUTH_REJECTED &&
                        rollback(predecessor, store) == SettingsStore.RollbackResult.APPLIED
                    Verdict(
                        outcome = outcome,
                        rollback = rollback,
                        previousOutcome = previousOutcome,
                        cleared = cleared,
                        resolvedToken = resolvedToken(attempt.kind, store)
                    )
                }
            }
        }
    }

    /**
     * Rolls the token back to the value this save replaced — and verifies it.
     * The store owns the compare-and-swap and the read-back, so a `SUPERSEDED`
     * here means a newer token is in place and nothing was written.
     */
    internal fun rollback(attempt: Attempt, store: SettingsStore): SettingsStore.RollbackResult =
        when (attempt.kind) {
            Kind.STT -> store.rollbackSttToken(attempt.token, attempt.previous)
            Kind.LLM -> store.rollbackLlmToken(attempt.token, attempt.previous)
        }

    /** What the store resolves for this provider right now. */
    internal fun resolvedToken(kind: Kind, store: SettingsStore): String = when (kind) {
        Kind.STT -> store.sttProvider?.apiToken.orEmpty()
        Kind.LLM -> store.llmProvider?.apiToken.orEmpty()
    }

    /**
     * The user-facing sentence for a verdict, or `null` for silence. A pure
     * function of the VERIFIED end state: no branch may claim "kept" or
     * "restored" without the read-back in [Verdict.resolvedToken] backing it.
     */
    fun messageFor(context: android.content.Context, attempt: Attempt, verdict: Verdict): String? {
        val label = context.getString(
            when (attempt.kind) {
                Kind.STT -> R.string.settings_token_stt_label
                Kind.LLM -> R.string.settings_token_llm_label
            }
        )
        val rollbackFailed = { context.getString(R.string.settings_token_rollback_failed, label) }
        return when (verdict.outcome) {
            is Outcome.VERIFIED -> null
            is Outcome.UNREACHABLE -> context.getString(R.string.settings_token_unverified, label)
            is Outcome.HTTP_ANSWERED -> context.getString(
                R.string.settings_token_http_unverified, label, verdict.outcome.status
            )
            is Outcome.AUTH_REJECTED -> when (verdict.rollback) {
                // A newer token typed during the probe wins; saying anything
                // would be a statement about a value the owner just chose.
                SettingsStore.RollbackResult.SUPERSEDED -> null
                SettingsStore.RollbackResult.FAILED, null -> rollbackFailed()
                SettingsStore.RollbackResult.APPLIED -> when {
                    attempt.previous.isBlank() ->
                        context.getString(R.string.settings_token_no_previous, label)

                    verdict.previousOutcome is Outcome.VERIFIED ->
                        if (verdict.resolvedToken == attempt.previous) {
                            context.getString(R.string.settings_token_rejected_reverted, label)
                        } else {
                            rollbackFailed()
                        }

                    verdict.previousOutcome is Outcome.AUTH_REJECTED ->
                        if (verdict.cleared && verdict.resolvedToken.isEmpty()) {
                            context.getString(R.string.settings_token_previous_dead, label)
                        } else {
                            rollbackFailed()
                        }

                    else ->
                        if (verdict.resolvedToken == attempt.previous) {
                            context.getString(R.string.settings_token_previous_unverified, label)
                        } else {
                            rollbackFailed()
                        }
                }
            }
        }
    }

    /**
     * Test seam: replaces the network probe so the wiring path
     * (`SettingsActivity.handleBackExit` → [launch]) can be driven without a
     * provider. Production leaves it `null`; tests reset it in `@After`.
     */
    internal var testOverride: (suspend (Attempt) -> Outcome)? = null

    /**
     * Fire-and-forget entry point for the leaving-Settings moment. Runs on
     * its OWN scope (not the activity's): the screen is already finishing,
     * and the guard only touches the application context, the store and the
     * probe, so no activity is kept alive by it.
     */
    fun launch(
        app: PolishedRecognitionApp,
        attempts: List<Attempt>,
        store: SettingsStore,
        probe: (suspend (Attempt) -> Outcome)? = testOverride
    ) {
        if (attempts.isEmpty()) return
        val effective: suspend (Attempt) -> Outcome
        if (probe != null) {
            effective = probe
        } else {
            val httpProbe = HttpTokenProbe(app)
            effective = { attempt -> httpProbe.probe(attempt) }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val job = scope.launch {
            run(attempts, effective, store) { attempt, verdict ->
                logVerdict(app, attempt, verdict)
                messageFor(app, attempt, verdict)?.let { text ->
                    withContext(Dispatchers.Main) { Toasts.show(app, text) }
                }
            }
        }
        job.invokeOnCompletion { scope.cancel() }
    }

    /**
     * #278: one line per attempt into the rotating `settings` log — the
     * evidence the failed device test lacked (was the predecessor still the
     * bad value?). NEVER token material: the length is enough to tell
     * "empty" from "a value", and `LogRedaction` rules forbid more
     * (CONVENTIONS).
     */
    private fun logVerdict(app: PolishedRecognitionApp, attempt: Attempt, verdict: Verdict) {
        runCatching {
            val line = buildString {
                append("""{"ts":${System.currentTimeMillis()},"pid":${android.os.Process.myPid()}""")
                append(""","event":"token-probe","kind":"${attempt.kind.name.lowercase()}"""")
                append(""","outcome":"${verdict.outcome.logName}"""")
                (verdict.outcome as? Outcome.HTTP_ANSWERED)?.let {
                    append(""","httpStatus":${it.status}""")
                }
                verdict.rollback?.let { append(""","rollback":"${it.name}"""") }
                verdict.previousOutcome?.let { append(""","previousOutcome":"${it.logName}"""") }
                append(""","cleared":${verdict.cleared},"tokenLen":${attempt.token.length}}""")
            }
            app.jsonLogger.log("settings", line)
        }.onFailure { android.util.Log.w(TAG, "token-probe log failed", it) }
        android.util.Log.i(
            TAG,
            "token-probe kind=${attempt.kind} outcome=${verdict.outcome.logName} " +
                "rollback=${verdict.rollback} previousOutcome=${verdict.previousOutcome?.logName} " +
                "cleared=${verdict.cleared} tokenLen=${attempt.token.length}"
        )
    }
}
