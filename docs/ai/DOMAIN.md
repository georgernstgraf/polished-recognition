---
type: Domain Notes
title: Domain Knowledge
description: Business rules and canonical vocabulary not obvious from code.
tags: [knowledge, domain]
generated: { by: opencode/knowledge-persistence, at: 2026-11-29T18:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-11-29T18:00:00Z }
status: stable
---

# Domain Knowledge

Business rules and domain relationships not obvious from code.

## Terms (canonical vocabulary, owner decision 2026-11-12)

The one place where the fragment/cut language is defined. Code uses the
English term; the German gloss is for conversation and docs. When a term
here conflicts with prose elsewhere, this list wins.

### The cut (audio side)

| Term | Definition | Do not say |
|---|---|---|
| **Slice** | The fixed PCM budget of one fragment — its *maximum* length (e.g. 21 s). Where the slice boundary falls is arbitrary and irrelevant. | "fragment size" (ambiguous), "chunk" |
| **Search window** | The last `p` % of the slice (e.g. 30 % → 6.3 s of a 21-s slice). The only region a cut may land in. | "cutting area", "search span", "late half", "full window" |
| **Cut** | The actual decision where a fragment ends and the next begins. Has a position and a quality. | "boundary", "split point" |
| **Fragment** | The PCM span from the previous cut to this cut. Length ∈ `[Slice·(1−p), Slice]`. | "piece", "part" |
| **Forced cut** | No silence candidate in the search window → cut at the quietest frame, `Q = 0`. | "fallback", "hard cut" |
| **Silence quality Q** | Dimensionless deficit area under the axis `X = k·M + c` (see the rules below). | "silence score" |
| **Candidate** | A contiguous below-axis region; the cut lands at its area centroid, clamped by the margin. | — |
| **Tail** | The last fragment: from the last cut to the stop-tap. Taken **whole** — never searched, never split. | "last fragment" (ambiguous) |
| **Stop-tap** | The user's press on the send key. It *ends* the tail; it is not a cut. | "send" |

**Cut is audio, seam is text.** One cut produces one seam.

### The seam (text side)

| Term | Definition |
|---|---|
| **Seam** | The place where two fragment transcripts meet. |
| **Stitch** | The ONE per-seam decision: pre-roll + prompt + echo trim. All three or none. |
| **Pre-roll** | The last 1 s of PCM before the cut, prepended to the **upload only** (fragment files stay gapless). |
| **Echo trim** | Removing the pre-roll's re-transcribed text from the transcript head. |
| **Quality threshold** (`qualityMin`) | `Q < threshold` → stitch. The only Boolean downstream of the cut. FINAL since #129: `qualityMin` = 20.0 (axis `k` = 0.75, `c` = 100.0, margin `K` = 150 ms). |

### The Workbench (editor side, epic #166)

Reused deliberately from `diktatwerkstatt`'s `CONTEXT.md` — the same product
model on both platforms.

| Term | Definition | Do not say |
|---|---|---|
| **Workbench** | The app's own window: dictate → redact → deliver. The launcher entry since #169. | "editor mode", "editor" |
| **Dictation** | One raw transcript plus at most one polished transcript. The unit the FIFO holds — not a session, not a fragment. | "message", "note" |
| **Compose slot** | The id-less entry page (#173): shown on entry, in memory only, never persisted while empty, not in the ring. ＋ New returns to a fresh one. | "draft", "new dictation" (once stored it *is* a dictation) |
| **Ring** | ◀/▶ navigation over the ring's pages with wrap-around in both directions — a stored dictation and an **incomplete dictation** are both pages of it (#188). The compose slot sits outside it. | "list" (there is no list view) |
| **Raw / Polished** | The two permanently stacked fields of one dictation. Raw is editable; Polished is read-only (`TextView`). All actions live in the ONE top bar since #302 (caption rows are gone; the bottom bar and the trash are gone); a bold divider separates the fields; the Polished field toggles on a tap on its own text, and a long-press on it (or its preview) clears only the polish — the summary stays. | "tabs" (there is no tab strip) |
| **Delivery** | Putting the text on screen onto the clipboard — on send, when a **changed** Raw field loses focus, or via the one copy button (Polished when present, else Raw; no subject; wrapped once). Share uses the same preferred text with the summary as the title. | "copy" (that is only the button path) |
| **Polish** | The deliberate LLM pass over the visible Raw text with the Workbench's per-visit target language; overwrites the polished slot. One button (`raw_bar_polish` — the Raw bar is ONE layout (`workbench_bar_raw.xml`), included ONCE as `raw_bar_top` since #291; the #288 seam bar `raw_bar_middle` is gone) with one language per page. Nothing polishes automatically since #176 — no setting, no field-leave trigger. | "re-polish" as a separate feature, "auto polish", "retry" |
| **Promote / Clear** | Two in-place actions on the polished slot: **promote** moves Polished into Raw (`replaceRawWithPolished`, the polished slot clears, the summary survives) and lives in the top bar; **clear** is the long-press on the Polished text/preview — it empties only the polished slot (`clearPolishedKeepingSummary`), the summary and raw text stay. Neither creates a new dictation. | "save", "apply as new" |
| **Summary** | The one-line headline of the dictation, produced by the ✦ run in the same combined chat request as the polish, shown on the when-line and sent as the share title (`EXTRA_SUBJECT`). #302/#305: shown regardless of the spinner language; every explicit ✦ asks for a fresh one (no reuse); an edit of the dictation details never changes it — a raw edit, a replacement polish, promote and the long-press clear all keep it; only a new ✦ replaces or deletes it (a blank/missing summary clears it, F2). An empty summary prompt switches it off; the summary follows the language of the cleaned-up text, not the raw input. | "title", "subject" (except as the Android intent extra name) |
| **MRU (last touched)** | The FIFO's only order since #173: a real Raw/Polished change moves a dictation to the top, browsing does not, and eviction deletes the least recently edited first. | "newest" (creation time no longer orders the FIFO) |

### The dictation display (IME side, epic #227)

The display layers of a take, and the ONE commit. Since #231 the composing
region is never a transport: the field is only ever written by explicit user
command.

| Term | Definition | Do not say |
|---|---|---|
| **Mitschrift** | The fading display of the take INSIDE the IME window: the transcript text growing in the keyboard bar while the take records. It REFLECTS the take — it comes with the recording, goes with the keyboard, and never touches the target field. Feed: `Event.DisplayChanged`, gate: the session-start flag `transcriptEnabled`. | "live preview", "field preview", "streaming" (those name the removed #205 machinery) |
| **Take** | One recording (a dictation session the controller owns): RECORDING → PAUSED → PROCESSING → IDLE. The Mitschrift belongs to the take, not to the field. | "session fragment", "stream" |
| **Send** | The ONLY commit. Send inserts the finished (already polished) text into the field once — immediate and final. An unreadable field holds the result (held delivery, #207) instead of dropping it. | "insert step", "terminal classification" (the #205/#207 classification cascade is removed) |
| **⌫ / trash** | The only erases. Both are explicit user commands and both are immediate and final — the same symmetry as Send. | "undo of the preview" |
| **Journal / Workbench** | The permanent world: the fragment journal (`filesDir/journal/`) and the Workbench dictations (`filesDir/dictations/`) outlive the take; the Mitschrift does not. | "transcript storage" (the Mitschrift is display only) |

### Incomplete dictations and recovery (#185, vocabulary since #188)

An **incomplete dictation** is the one term: a journal session that never produced text the user received. It is a **page of the Workbench ring** (its own kind of page, not a separate list), ordered by when it started. "Pending transcription" is the pre-#188 name of the same thing and is no longer used in UI or docs.

| Term | Definition | Do not say |
|---|---|---|
| **Incomplete dictation** | A journal session that never produced the *complete* text the user received — plus a completed session whose dir survived a failed delete. A **rescue** (see below) is incomplete even when it delivered partial text. It appears in the Workbench as its own page with a **status block** (#375: "Not yet healed", last try, problem label) — an unfinished one offers NO buttons, a completed one only Restore text; the healer heals it by itself. | "pending transcription" (the #185 name, retired), "failed dictation" (it may be half transcribed), "error" |
| **Leftover page** | The Workbench page that shows an incomplete dictation. **No text at all**: empty Raw field, read-only and non-focusable, the when-line carries **seconds · fragment(s) only** (#375 Q1 — the reason moved into the status block body, as `problem: …`). An unfinished page shows the status block and no actions; a completed page shows only **Restore text**. | "row", "card", "entry" (an entry is a stored dictation) |
| **Rescue (raw mode)** | A delivery in which at least one fragment finally failed but raw mode still returns the joined text of the others (#116/#118). **Not a completion**: the session keeps its journal, stays PENDING with the failed fragment's class, and is listed as an incomplete dictation. An empty rescue (every fragment failed — the offline device case) inserts nothing and always shows one Toast naming the reason; a partial rescue inserts what it recovered and shows the same Toast. Completing it is the healer's job (#375: it wakes on every trigger; a rescue itself wakes nothing). | "success", "partial success", "completed with a gap" |
| **Finished / completed** | Every fragment has its transcript (explicit `completedAtMs`, or all records `DONE`). Nothing left to send — the only honest action is *restore the text*. Leftovers of either kind never enter the ring cap: only stored dictations count (#375, owner override of Q2 2027-01-02). | "done" (that is a fragment state) |
| **Dismissed** | No current code dismisses a leftover: `user_discarded` is the reserved reason of the manual Dismiss that #375 deleted, and `fifo_evicted` the old ring cap's reason (before the owner's 2027-01-02 override) — both survive only as reasons inside historical tombstones already on devices (the ring cap never evicts a leftover since #375 fix round 1: the cap counts stored dictations only). A leftover leaves by healing, Restore, the journal's own size `prune`, or #219's entry-time deletion of a completed session whose fragments hold no transcript. A dismissal leaves the audio and records gone and the `session.json` tombstone as the record. | "deleted" (there is always a record) |
| **Healer** | The event-driven automatic recovery (#375): `RecoveryCoordinator.startAuto` over `FragmentJournal.recoverableSessions()`, woken by the app foreground entry, IME use (bind, recording start, released take), a Workbench reconnect/rescan and a clean live delivery (`partial == null`). Oldest first; at most one failed real request per 60 s (`RecoveryPacing`, process-wide); zero-request attempts are free. **The old "Retry STT" action is retired** (#375: no `workbench_retry_stt`, no `startManual`). | "Retry STT" (retired), "Re-run" (the #185 label), "re-transcribe" |
| **Restore text** | Writing a completed session's stored text into the Workbench without any request. | "recover" (recover is the umbrella term) |
| **When-line** | The tiered stamp under the Workbench header: `HH:mm` today, `EEE HH:mm` within a week, `d MMM` (+ year) older; a leftover continues it with its size — seconds · fragment(s) (#375; the reason lives in the status block). | "timestamp", "date field" |
| **Yield** | A re-run pausing at a fragment boundary while a dictation is RECORDING/PROCESSING, so the live path keeps the provider to itself. | "pause", "cancel" |
| **Offline session** | A dictation recorded while the device had no *validated* network (`NET_CAPABILITY_VALIDATED` absent) **and the target is public/unknown**: no request was made at all, every fragment is journaled PENDING with class `OFFLINE`, and the page's problem label reads "Offline — saved, will transcribe when online". It is **not an error** and it heals by waiting — the healer's wakes (#375: foreground entry, IME use, reconnect, a clean delivery) re-attempt it, and such an attempt makes no request so it is never paced. Since #337 the online gate is endpoint-aware: loopback and LAN targets are reachable without a validated network, so a local provider transcribes while the device is in airplane mode — only a public/unknown target yields an offline session. Since #343 an active VPN network counts as online only with a validated non-VPN INTERNET underlay, so a stale always-on VPN in airplane mode yields an offline session for public targets too. | "failed dictation", "upload failed", "error", "queued upload" (there is no queue — the journal is it) |

### Provider answers (#75, #186/#188)

| Term | Definition | Do not say |
|---|---|---|
| **Provider refusal** | The provider's own error answer to a request: an HTTP status PLUS its error body, parsed into a type, a code and one sentence. The sentence is what the user reads; the status alone is not a diagnosis. | "HTTP error", "failure code" |
| **Budget wall** | The one refusal retrying cannot clear: the body names a spend/quota/credit condition (`budget_exceeded`, `insufficient_quota`, `quota_exceeded`). Costs ONE request per session (`SttFailure.BUDGET`), is never auto-retried, and only the user can lift it (top up, switch provider). | "rate limit" (a 429 that clears on its own is TRANSIENT, not a wall), "quota error" for both |
| **Rate limit** | A refusal that may clear by itself (`rate_limit_exceeded`, a bare 429, a 5xx). TRANSIENT: up to three attempts with backoff, then the manual path. | "budget" |
| **Limits block** | The recorded header slice (`retry-after`, `x-ratelimit-*`) plus the parsed refusal, in `stt-latency.json` and in `session.json`'s fragment `rateLimit`. Diagnostics only — a gateway may strip the headers, so nothing decides on them. | "usage panel", "quota display" |

### Time and cost

| Term | Definition |
|---|---|
| **Fragment length** | The *actual* length of a fragment. Never conflate with the slice. |
| **Backlog** | Audio seconds committed but not yet transcribed, **including the in-flight request**. Lives in the logs; never displayed as a duration. |
| **Drain** | Working the backlog off at send time. |
| **RTF** | Request duration ÷ audio duration. `< 1` is faster than realtime. |
| **STOP → raw text** | Stop-tap to finished Whisper text. The only figure the user feels. |
| **`a + b·L`** | The per-request cost model: `a` = fixed network/server cost (0.55 s Groq, 0.76 s gregor), `b` = cost per audio second (1.95 %/s Groq, 2.57 %/s gregor/ogg). |
| **Encode rate** | Local encode time ÷ audio length, per format: OGG 7.9 %/s, WAV 0.1 %/s. Paid **before** the request, so it lengthens the in-flight window. |

**The rule that prevents the old confusion:** the stage line shows the audio
length of the fragment currently being transcribed — never the backlog.

## Entities
- **RecognitionService**: Android system service that processes voice input. Lifecycle: `onStartListening` → capture audio → `onStopListening` → process → `callback.results()`. The system calls these in response to keyboard mic interactions.
- **OpenAI API compatibility**: Not just OpenAI — GROQ, OpenRouter, ZAI, Ollama, LM Studio all implement the same contract. Two endpoints matter: `/v1/audio/transcriptions` (STT) and `/v1/chat/completions` (LLM).
- **STT Provider**: Handles speech-to-text. Must provide a `/v1/audio/transcriptions` endpoint accepting multipart audio uploads — WAV (`audio/wav`) always; Ogg/Opus (`audio/ogg`) when the user enables `compress_audio`.
- **LLM Provider**: Handles text post-processing. Must provide a `/v1/chat/completions` endpoint accepting standard chat message arrays.

## Rules
- The **service/pipeline** is stateless: each voice input session starts fresh, and the session machinery keeps no history. **Amended by epic #166 (D2/D14): the APP is stateful on purpose** — the Workbench keeps the last N dictations (default 3; ordered and evicted by last edit since #173) in `filesDir/dictations/`, one file per dictation, excluded from cloud backup and device transfer. The session still never reads that history: the FIFO is a UI store, not a pipeline input.
- **Fragment seams and silence quality (#126/#128, owner-agreed design 2026-10-11):** long dictations are split into fragments; a fragment boundary ("seam") that lands inside a word makes Whisper transcribe the halves on BOTH sides (the #126 "bist. bist." live failure — a voiceless /st/ coda passed the old absolute silence test). The seam policy is therefore: **the cut is best-effort, the stitch is the guarantee.** Silence quality Q is a continuous, dimensionless metric = the deficit AREA under the axis `X = k·M + c` (M = per-fragment mean frame level; the axis adapts to room/gain per fragment; fricatives sit ABOVE the axis for k ≳ 0.6, so they contribute exactly zero — hard exclusion, not dilution; since depth is axis-bounded, a Q threshold implies a minimum pause duration — depth×duration in ONE knob). The cut lands at the candidate's area CENTROID (energy-weighted center — it cannot sit at a loud run edge by construction), clamped to a K-ms margin. A seam **stitches** (acoustic pre-roll + Whisper prompt + echo trim) iff its `Q < qualityMin` — the ONE Boolean downstream of the cut; unmeasured seams (null Q) stitch, the conservative direction. German is rich in voiceless codas (bist/ist/kannst/musst/erst) — the failure class is ordinary speech, not exotic.
- **Measurement physics (design rationale):** the quality measurement runs on an 80-Hz-high-passed copy (25/50-Hz hum beats against the 10-ms frame grid and fabricates phase-aligned fake silences; the decision must see what the server sees — uploads are conditioned the same way). Gain invariance: scaling the whole window must not move Q or the centroid (k·M carries it; c is the only absolute element — the whisper/quiet-room anchor). Whispered speech compresses the speech/pause contrast to ~6–12 dB — the axis can thread the band; that regime is exactly the borderline-Q case where the Q-gate arms stitching, so the split heals in text.
- Raw mode (the "LLM" checkbox in the keyboard bar, unchecked) bypasses the LLM entirely — Whisper text is returned directly to the keyboard. The domain flag keeps its name `rawMode` and the preference key `raw_mode`; only the UI label is inverted (#154).
- Translation mode injects an additional instruction into the **system** prompt via `{{target_language_clause}}`.
- Source language detection comes from Whisper's response `language` field, mapped to human-readable via `config/LanguageMapper` (complete 100-entry Whisper `LANGUAGES` table: ISO codes like `"de"` and full names like `"German"`, case-insensitive). When the field is null/blank (or literally `"unknown"`), the `{{source_language_clause}}` sentence is dropped entirely from the system prompt.
- The clause reads *"The STT service transcribed audio spoken in <Name>."* (#105); the probability variant was removed in #349 with the `SttResponse` field — no provider ever returned it.
- `avg_logprob` is **transcription** confidence (mean log-probability of the segment's tokens; `exp()` ≈ geometric mean of token probabilities; faster-whisper treats segments below −1.0 as failed) — it is NOT language confidence and must never be presented as a language probability. Related segment fields: `no_speech_prob` (silence likelihood), `compression_ratio`, `temperature`.
- The `target_language` setting uses human-readable English names (e.g. "German", "French"), not ISO codes.
- Whisper hallucination handling (#49): the default system prompt strips only **trailing** hallucinations (e.g. "Thank you." after silence); an empty string is returned only if the entire transcription is a hallucination. Real dictation content before the hallucination is preserved.
- Audio upload format (#60): WAV (16 kHz mono 16-bit) is the default and the always-working baseline. `compress_audio` opt-in transcodes to Ogg/Opus 24 kbps purely to shrink uploads on slow connections; the transcoder is best-effort — any failure silently falls back to WAV. The conditioning (high-pass + peak normalization, amplify-only) is a comfort feature, not a requirement: the STT endpoint remains the authority on audio quality.
- **Output line-wrap (#81):** the final transcription (raw Whisper text or LLM-polished text) is word-wrapped to `wrap_width` characters (default 80; `0` disables). Wrapping preserves existing line breaks, packs words greedily, and never hard-splits a long word. **Hyphens are additional break opportunities (#103):** a word may be split *after* a `-`, `–` (U+2013) or `—` (U+2014), the dash staying at the end of the line, chosen at the last dash that fits (classic greedy). A fragment shorter than 4 characters on either side of a dash is merged with its neighbour, so no orphan fragment (`a-` / `-a`) appears; a non-breaking hyphen `‑` (U+2011) is never a break point, and URL-like tokens (`scheme://…`, `www.…`) are never split. Words without dashes are unaffected. **#296: the wrap sits at the delivery boundary, not in the pipeline.** `TranscriptionPipeline` returns unwrapped text; `VoiceSessionController` wraps a successful result once (before `recordSessionOutcome`/`deliver`) with the caller's resolved width for foreign apps, while the app's own package (Workbench fields and own settings text fields, Q2) stays unwrapped. In the Workbench the displayed/stored text stays unwrapped; Copy Raw/Polished, auto-copy, the polish result and both share ways (Raw and Polished, chooser and direct) apply the global `settings.wrapWidth` exactly once to the payload. Recovery/leftover stores unwrapped text; existing stored dictations are not migrated. It runs before `InsertionSpacingPolicy` padding, so a padded trailing space may exceed the width by one char. Valid widths are `0` (off) or `>= 20`.
- **Per-app line-wrap (#100):** the invoking app may override the global width. The app is learned as a dictation target when a dictation **starts** (IME send tap + auto-start; bound service `onStartListening`) and re-learned on a successful insertion (IME) or result delivery (bound service) — so the currently active app is on top while dictating, not only after insertion (#102 amendment). It is stored in the separate `known_apps` prefs file; the persistent map may be re-learned if OS backup is off. `wrapWidthFor(package)` = override when set, else global; `null` caller (no resolvable package) always uses the global width. Overrides apply at the delivery boundary (`VoiceSessionController.wrapForDelivery` → `settings.wrapWidthFor(sessionCallerPackage)`); `null`/unknown callers get the global width, the app's own package is unwrapped (Q2: own settings text fields lose the former global wrap). The learner only rewrites an app's `lastSeen` when the previous write is older than 24 h. The Settings dropdown puts apps used in the current process first in true MRU order (#102), the rest by stored `lastSeen` descending — so within a process the last-used app is always on top and pre-selected.
- **Insertion spacing rules (#66, refined #73; feel-check verified 2026-09-07) — evolving, refine from longer use.** The transcription committed into the editor is padded so words never glue onto the surrounding text: a **leading space** when non-whitespace precedes the cursor (letters, punctuation like `.,?;)` — the original #66 complaint) or when the neighbor cannot be read (`null`); a genuine **field start** (empty-string neighbor, position 0) gets **no** leading blank (owner report #73: Markor et al. got an indent); a **trailing space** when no whitespace follows (including field end — desired so follow-up typing doesn't glue). Details: (a) any whitespace counts — space, tab, newline, and NBSP/U+00A0; (b) a `null` neighbor from `getTextBefore/AfterCursor` keeps the conservative padding (a missing separator is worse than a doubled one; some apps don't support the text read — owner decision #73); (c) whitespace already inside the transcription itself suppresses padding on that side (never doubled). Owner intent: these are UX rules, not spec frozen in stone — refine if longer use reveals edge cases. Sole implementation: `InsertionSpacingPolicy` (service/), tested in `InsertionSpacingPolicyTest`; changes to the rules must update both.
- **In-app help (#107):** the canonical help is `docs/help.html` — also the project site's **Help** tab — shown **offline** in `HelpActivity` (the file is bundled into the APK assets). It is opened from the **Help chip left of the Settings About heading** — the single entry point since #286 retired the IME long-press route (the top-row Workbench button shows its #88 hint instead). On the keyboard a button's **tap** and **press-and-hold** differ: hold on the Workbench/keyboard-switch/discard/pause/send buttons shows the #88 hint overlay, hold on ⌫ clears the whole field.
- **Play alpha testing requirement (#74):** a personal Play developer account (created after 2023-11-13) needs **≥12 testers opted in continuously for 14 days** before production access; the recruitment target is 20–30 for buffer. The tester's Google Group membership and the Play opt-in must use the **same Google account**, and the Play tester status must read **Member**, not *Pending*.
- **Settings-detour workflow (#72, owner practice 2026-10-09):** the owner dictates with HeliBoard as the companion key keyboard: gear tap → Polished pauses + switches to HeliBoard + opens Settings; Save/Back returns to the dictation target app with HeliBoard still active (its mic visible). The HeliBoard mic key re-invokes Polished via the auxiliary voice subtype (#46) and `ImeStartDecision` auto-resumes the paused app-scoped session (#83). An automatic switch-back to Polished on Settings exit is impossible (IME token restriction) and unwanted (owner: a picker would add a click) — never implement one. (Switching away on digit fields is not a switch back — #290.)
