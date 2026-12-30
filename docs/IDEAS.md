# Ideas & Proposals — Owner's working inventory

> **Purpose (issue #241):** 10–15 written-out proposals in three groups — dictation quality/research,
> features, UX polish. Each proposal: what, benefit, rough effort in this app's stack
> (Kotlin, platform Views, no Hilt/Room/Compose/Material).
> **Use:** The owner browses and says what appeals to him; the selected ones become their own issues.
> Ticked off directly here. Status: 2026-12-03 (subagent research across docs/ai, open issues #129/#130/#215/#216/#156, code spot checks).

---

## Group 1 — Dictation quality / research

### 1. Finish seam-parameter research and pull real release defaults *(from #129/#130)* — DONE by #129 (2026-12-30)
**What:** Run the measurement track from #129 to the end: collect own dictations on the OnePlus (raise the retention slider), evaluate with `:analyzer pull/scan`, derive the REAL `qualityMin` from a sick seam, adopt `axisK=0.75` as default — then replace the PROVISIONAL defaults (0.65/100/10.0) in a 1.6.x patch.
**Benefit:** Measured instead of provisional parameters — the last open quality safeguard of the word-split protection (#130).
**Effort:** Small — infrastructure is fully in place; purely a measurement + constant change. ☑ (closed by #129 on the natural-find path: defaults 0.75 / 100.0 / 20.0; the `bist-01` follow-up stays owner-gated)

### 2. STT model comparison on real dictations *(new)*
**What:** One-off A/B run: play the same stored dictations through gregor `large-v3`, Groq and OpenRouter transcription (quality, speed, cost); document a recommendation.
**Benefit:** An objective answer as to which of the three parallel endpoints wins for which purpose — without model guessing.
**Effort:** Small — `:analyzer` can already replay + produce RTF reports (#148); only a script + report. ☐

### 3. Extend loop protection to all fragments *(new, based on #122/#123 pitfalls)*
**What:** `LoopGuard.collapse()` currently only applies to forced breaks (`seamForced`); but Whisper loops propagate via the prompt into subsequent fragments. Run the guard before EVERY store/prompt.
**Benefit:** Rare (~6 % of dictations), but prevents the cascade in which one loop destroys several subsequent fragments.
**Effort:** Very small — generalise one call site, gate tests exist as a pattern, no new setting. ☐

### 4. STT domain vocabulary as a "Vocabulary" setting *(new)*
**What:** Small free-text field (Advanced): proper names, technical terms, school vocabulary — appended to the existing STT `prompt` parameter (the channel is proven on the wire, #224).
**Benefit:** When dictating in German/English with proper names (students, HTL terms), the rate of misspelled names drops significantly.
**Effort:** Small — keep the field deliberately small (~1–2 sentences); the #117 400 fallback covers rejecting providers. ☐

### 5. Chunk cap consistently at 5 minutes (600 s → 300 s) *(new, active pitfall until #120)*
**What:** `WavChunker.MAX_CHUNK_SECONDS = 600.0` violates the measured 5-minute rule (gregor VAD collapses, GROQ degrades) — lower the cap, clamp every future bulk path to it.
**Benefit:** Protection against the measured 2.3× hallucination class on long dictations (>5 min).
**Effort:** Minimal — one constant + tests; the fragment path is already far below it. ☐

---

## Group 2 — Features

### 6. Make OpenRouter transcription models selectable *(from #215, 1.6.x candidate)*
**What:** `fetchSttModels()` additionally queries OpenRouter for `?output_modalities=transcription`, the STT filter expands (assemblyai, deepgram, `*-transcribe`, elevenlabs scribe), hand-typed models are allowed despite the cache list (with a warning), `baseUrl` automatically gets missing slashes.
**Benefit:** Provider switching without URL casing workaround; the OpenRouter account becomes fully usable.
**Effort:** Small-medium — settings code, no wire change. ☐

### 7. Dictations auto-backup as a Markdown journal *(new, builds on #223 SAF)*
**What:** Optional SAF target: every polished dictation is automatically written as a Markdown file (date, app, raw/polished) into an external folder.
**Benefit:** Permanent archive beyond device changes/reinstallation — the daily teacher dictation stream is secured, the Workbench ring pages are relieved.
**Effort:** Small-medium — SAF tree URI in SettingsStore, append at pipeline output, one Advanced checkbox. ☐

### 8. Provider profiles with quick switching (STT+LLM pair) *(new)*
**What:** Named profiles ("Everyday Groq", "Quality gregor", "OpenRouter Archive") that save STT AND LLM config together; switch with one click. Token vault (#214) stays unchanged.
**Benefit:** Switching between endpoints (cost vs. quality vs. own server) becomes a one-click swap without re-entering tokens.
**Effort:** Medium — profiles as a JSON extension of provider prefs (pattern `ConfigTransfer`). ☐

### 9. Show detected language in the bar (DE/EN mix) *(new)*
**What:** The language already delivered in `verbose_json` as a mini chip in the transcript bar — `LanguageMapper` exists, the name/code pitfall is solved.
**Benefit:** When dictating mixed, you immediately see which language the decoder chose per fragment — misdetection stands out before it is polished.
**Effort:** Small — field present in response, display in the `dictation_transcript` line. ☐

### 10. Remember target language per learned app *(new, pattern `KnownApp.wrapWidth`)*
**What:** `targetLanguage` optionally overridable per app (Markor = "keep language", chat apps = translate).
**Benefit:** Different contexts, different targets — without constantly switching the dropdown.
**Effort:** Small-medium — one field in `KnownApp`, resolution `appOverride ?: global`. ☐

---

## Group 3 — UX polish

### 11. Fix the button bar below the navigation bar on One UI *(from #216, 1.6.x candidate)*
**What:** On the Galaxy S23 (3-button navigation, Android 15+), the five core buttons (X/⌫/trash/⏸/send) partly lie below the system bar — harden inset handling (#157) (fallback padding, inset diagnostic line exists).
**Benefit:** The send button is the surface of EVERY dictation — a hidden send is the worst conceivable polish error.
**Effort:** Small-medium, device-dependent; verification needs the S23 or the owner report. ☐

### 12. UI redesign as 1.6.x patch waves — IME, Workbench, Settings *(owner-planned, runs as #235 procedure)*
**What:** The thorough surface refresh as a series of small patches instead of a big bang: first IME (incl. #216), then Workbench, then Settings; each wave with owner review via the alpha channel.
**Benefit:** Daily surfaces, small risk per wave, comparability against 1.6.0.
**Effort:** Organisationally small; the platform-Views boundary remains the guardrail. ☐

### 13. README/store screenshots after the stabilised redesign *(from #156)*
**What:** One capture run from the release build once the redesign is in place: IME with transcript, Settings, Workbench + recovery, three Fastlane store shots.
**Benefit:** README and F-Droid store are the first points of contact — current screens sell the new transcript correctly.
**Effort:** Small, deliberately ordered AFTER wave 12 (otherwise immediately stale). ☐

### 14. "What the app has learned about you" — make learning data visible *(new)*
**What:** Bundle learned apps, token-vault behaviour and profile auto values (#124) under a shared Settings section — including the existing delete paths.
**Benefit:** Control at a glance: see what was remembered, delete selectively instead of digging in the prefs JSON.
**Effort:** Small — pure Settings UI grouping. ☐

### 15. Error-journal summary in the Workbench ("health line") *(new)*
**What:** Subtle header line: „38 Diktate · 36 sauber · 2 selbstgeheilt" over the last N days — data lies completely in `session.json`/fragment journal.
**Benefit:** Quality trends of everyday dictation visible without reading `adb` logs.
**Effort:** Medium-small — aggregation over existing bundles, display in the redesign header (wave 12). ☐

---

## Source mapping
Directly from open issues: **1** (#129/#130), **6** (#215), **11** (#216), **13** (#156), **12** (owner-planned, procedure now #235). New (from knowledge base): **2** (#148 infra), **3** (#122/#123), **4** (#224/#117), **5** (pitfall #120), **7** (#223 SAF), **8** (#214 vault/ConfigTransfer), **9** (LanguageMapper), **10** (`KnownApp.wrapWidth`), **14** (#124), **15** (#225).

## Dependency notes
- **12** is the umbrella under which 11, 13 and the #235 procedure waves run.
- **1** supplies the measured defaults that **2** can verify objectively.
- **7** and **8** both touch the Settings structure — one after the other.
