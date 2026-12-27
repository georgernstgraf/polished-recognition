---
type: State
title: Project State — Foundations
description: Stack, storage and app-shell state.
tags: [knowledge, state, foundations]
generated: { by: opencode/knowledge-persistence, at: 2026-12-27T21:40:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-27T21:40:00Z }
sources: ["#342", "#200"]
status: stable
---

# Project State — Foundations

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #342 — Repo-wide English conventions + reporter-verdict workflow (2026-12-27, implemented, verified — closing)

- **Language rule:** all durable repository artifacts are English from now on (code, comments, KDoc, docs, `docs/ai/`, commit messages, issue titles/bodies/comments, pipeline plans); the owner chat may stay German; exceptions `docs/marketing/**`, `docs/ai/HISTORY.md`, `docs/ai/log.md` (new log entries English). Recorded in `AGENTS.md` and [CONVENTIONS.md](../CONVENTIONS.md) ("Language").
- **Translation:** prose-only; identifiers, string literals (except the doc-gate messages, N1), test names, XML ids, logic, issue refs, SHAs and dates stay verbatim; German owner quotes/UI data kept verbatim. Commits `54f3fbe` (rule), `27a5a65` (doc-gate scripts + pinned assertions), `d59614a`, `a36578f`, `be37ed9`, `d186a71`, `fd5535a`, `b67746e`, `fcc2b73`, `bb8ec25` (theme bundles), `f1ed10a` (remaining docs/design mockups), `a130ea4` (entry docs).
- **`reporter-verdict` workflow:** external reporter issues carry `reporter-verdict` instead of `owner-verdict` plus a reporter checklist comment; same 30-day `issue-janitor` auto-close; convention in `CONVENTIONS.md` ("Owner Workflow") and `AGENTS.md`; label `reporter-verdict` created (`d4c5f9`); #339 reopened, labelled and given an English reporter checklist comment (`a3afb8f`).
- **opencode-helpers:** one commit `1e31204` (janitor scans both labels with two queries, complaint check covers the reporter/any commenter, pipeline phase 5 label logic, triage/labeler exclusions, README/ARCHITECTURE rows) + code-review fix `f3ea0b9` (English complaint sentence).
- **Verification:** forced full suite + lint green (49 tasks executed, lint "No issues found."), `assembleRelease` warning-free, four doc gates green, leftover sweep only reviewed false positives, opencode-helpers `Ran 264 tests ... OK`; no version bump/release/screenshots; no known adb serial attached.

## #200 — a settings getter must not write: the flake had a thread (2026-11-24, shipped)

- **What:** `SettingsStoreTest` flaked 2× in ~21 full runs (`expected: 0 but was : 2592000`, in `evidenceRetentionSeconds defaults to 0` and `legacy audio_evidence toggle migrates OFF to 0`). The #200 hypothesis — a late `SharedPreferences.apply()` from test A lands after test B's `@Before` `clear()` — was **wrong**.
- **The measurement that decided it:** Robolectric 4.14.1 creates a new `TempDirectory` per test method (`Files.createTempDirectory("robolectric-<pkg>")`) and `ShadowSharedPreferences` is an **empty** class there, the real `SharedPreferencesImpl` runs. A late disk write therefore hits a deleted file and is invisible to the next test; reads come from the in-memory map that `clear().commit()` empties on the same instance. Only a **concurrent** writer is visible.
- **The writer:** `PolishedRecognitionApp.onCreate` starts a MIN_PRIORITY thread that calls `audioEvidenceStore.evict()` — and `evict()` reads `retentionSeconds()` first → `settingsStore.evidenceRetentionSeconds`. This getter **wrote on read**: if key and legacy toggle were missing, it persisted `30 days` in the debug build, i.e. **2592000** — exactly the reported value. If the write landed between `clear()` and the assertion, the test was red.
- **The fix (production, no test cosmetics):** the getter is now a **pure read**. Key present → clamp+return; **no** key and **no** legacy toggle → return `evidenceRetentionDefaultSeconds`, without writing; legacy toggle → one-time migration as before. Side effect (intended): an injected default ≠ 30 days is honoured instead of normalised to 30 days. User behaviour unchanged — the Settings page writes explicitly on save.
- **Test side:** the startup thread is named `app-startup-maintenance` (`PolishedRecognitionApp.STARTUP_MAINTENANCE_THREAD_NAME`, companion `internal`) and `SettingsStoreTest.@Before` joins it — a future writer should be named, not guessed. Two regression tests (`reading the default does not persist it (#200)`, 0- and 30-day variant) were red before the fix (the `contains` assertion) and green afterwards.
- **Doc drift corrected:** the #142 lesson "Robolectric prefs leak between test methods" (PITFALLS) was wrong, as was the "known flake" entry from #178; both are replaced. New convention rule: a `SettingsStore` getter is a pure read, only one-time legacy migrations persist.
- **Verification:** the two regression tests were red before the fix and green afterwards; `SettingsStoreTest` 30× in a row 0 failures; full `test` **1035 tests / 0 failures / 0 errors** (`:app` 673 with 12 skipped, `:core` 307, `:analyzer` 55); `lintDebug` with `--no-build-cache` "No issues found." (the first run was an UP-TO-DATE report from 00:31 — see the PITFALLS cache entry); `assembleRelease` green (APK 2 581 830 B); pre-push. No version bump.

