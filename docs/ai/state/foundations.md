---
type: State
title: Project State — Foundations
description: Stack, storage and app-shell state.
tags: [knowledge, state, foundations]
generated: { by: opencode/knowledge-persistence, at: 2026-11-25T12:00:00Z }
status: stable
---

# Project State — Foundations

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #200 — a settings getter must not write: the flake had a thread (2026-11-24, shipped)

- **What:** `SettingsStoreTest` flaked 2× in ~21 full runs (`expected: 0 but was : 2592000`, in `evidenceRetentionSeconds defaults to 0` and `legacy audio_evidence toggle migrates OFF to 0`). The #200 hypothesis — a late `SharedPreferences.apply()` from test A lands after test B's `@Before` `clear()` — was **wrong**.
- **The measurement that decided it:** Robolectric 4.14.1 creates a new `TempDirectory` per test method (`Files.createTempDirectory("robolectric-<pkg>")`) and `ShadowSharedPreferences` is an **empty** class there, the real `SharedPreferencesImpl` runs. A late disk write therefore hits a deleted file and is invisible to the next test; reads come from the in-memory map that `clear().commit()` empties on the same instance. Only a **concurrent** writer is visible.
- **The writer:** `PolishedRecognitionApp.onCreate` starts a MIN_PRIORITY thread that calls `audioEvidenceStore.evict()` — and `evict()` reads `retentionSeconds()` first → `settingsStore.evidenceRetentionSeconds`. This getter **wrote on read**: if key and legacy toggle were missing, it persisted `30 days` in the debug build, i.e. **2592000** — exactly the reported value. If the write landed between `clear()` and the assertion, the test was red.
- **The fix (production, no test cosmetics):** the getter is now a **pure read**. Key present → clamp+return; **no** key and **no** legacy toggle → return `evidenceRetentionDefaultSeconds`, without writing; legacy toggle → one-time migration as before. Side effect (intended): an injected default ≠ 30 days is honoured instead of normalised to 30 days. User behaviour unchanged — the Settings page writes explicitly on save.
- **Test side:** the startup thread is named `app-startup-maintenance` (`PolishedRecognitionApp.STARTUP_MAINTENANCE_THREAD_NAME`, companion `internal`) and `SettingsStoreTest.@Before` joins it — a future writer should be named, not guessed. Two regression tests (`reading the default does not persist it (#200)`, 0- and 30-day variant) were red before the fix (the `contains` assertion) and green afterwards.
- **Doc drift corrected:** the #142 lesson "Robolectric prefs leak between test methods" (PITFALLS) was wrong, as was the "known flake" entry from #178; both are replaced. New convention rule: a `SettingsStore` getter is a pure read, only one-time legacy migrations persist.
- **Verification:** the two regression tests were red before the fix and green afterwards; `SettingsStoreTest` 30× in a row 0 failures; full `test` **1035 tests / 0 failures / 0 errors** (`:app` 673 with 12 skipped, `:core` 307, `:analyzer` 55); `lintDebug` with `--no-build-cache` "No issues found." (the first run was an UP-TO-DATE report from 00:31 — see the PITFALLS cache entry); `assembleRelease` green (APK 2 581 830 B); pre-push. No version bump.

