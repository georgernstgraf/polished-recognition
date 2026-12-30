---
type: Decisions
title: Decisions — Build, Release and Distribution
description: Gradle and toolchain, signing, CI, lint gates, versioning, the Play and F-Droid channels, listing assets and the repo docs.
tags: [knowledge, decisions, build-release]
generated: { by: opencode/knowledge-persistence, at: 2026-12-30T17:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-30T17:00:00Z }
sources: ["#324", "#328", "#248", "#329", "#330", "#310", "#309", "#298", "#299", "#300", "#301"]
status: stable
---

# Decisions — Build, Release and Distribution

Moved out of `DECISIONS.md` in #206; entries are verbatim. New decisions in this area are appended here.

## 2026-12-30: #330 — Play Product Requirements from 15.02.2027 (Memory Usage Optimization, DEX Code Optimization) verified: no gap, re-check February 2027

- **Finding (primary sources retrieved 2026-12-30):** Play Console Help `answer/18852573` ("Preview: Memory Usage Optimization") — from **15.02.2027** apps must keep Anonymous RSS + Swap and bitmap memory within the thresholds (Android vitals daily P90 over a rolling 7-day period; mobile and tablet in scope, reported on Android 16+; lowest RAM tier 4 GB: 2 GB Foreground, 1 GB User-perceived services/Background; bitmap 200 MB services/background, 400 MB cached) — and apps with **> 10 MB DEX code** must reach at least **25 %** in each applicable metric (Obfuscation, Optimization, Shrinking; all form factors). `answer/17492799` now routes Memory/DEX to 18852573 and keeps Zero-Tap Sign-In restoration (from April 2027; N/A for this app: no user accounts/login, FAQ quote there — not in 18852573); `answer/18948494` lists the enforcement actions. `ACCESS_LOCAL_NETWORK` (25.08.2027) remains the owner point from #246, not duplicated.
- **Decision/consequence:** No code change in #330. DEX threshold **not applicable**: release AAB at HEAD (`c65e33d`, 1.8.1/10801) has one `base/dex/classes.dex` of 1.958.460 B (≈ 1,87 MiB), far below 10 MB; R8 9.1.31 with `proguard-android-optimize.txt` and `proguard-rules.pro` (keep/-keepattributes/-dontwarn rules, no -dontoptimize/-dontobfuscate/-dontshrink) produces mapping/seeds/usage artifacts (R8 full mode not disabled). Memory: no `Bitmap`/`BitmapFactory` in production code, only WebView in Help and a 602.322 B GIF asset; local `dumpsys meminfo` (Workbench on Pixel 10a Android 17: PSS 74.382 KB / RSS 220.324 KB; OnePlus 7T Android 12: PSS 35.827 KB / RSS 139.572 KB) is orientation only (Help + RECORDING not measured locally: no emulator host, phones locked; only Workbench measured) — Android vitals (P90, Android 16+) and the Google Play Developer Reporting API stay the authoritative sources, console counter-check an optional owner item; the February 2027 re-check closes the gap. **No gap, no follow-up issue.**
- **Deadline:** normal release flow before **15.02.2027**; watch line "Re-Prüfung Februar 2027 (#330)" in `STATE.md`/`HANDOFF.md`, no new automation. No code, no version bump, no release, no `docs/FEATURES.md` sentence. Detail: [state/build-release.md](../state/build-release.md) ("#330").

## 2026-12-23: #324 — `settings-advanced-config` as the 16th screenshot state (config export/import section) and 8 dark phone store shots

- **Decision (F1/F2):** `settings-advanced` remains the upper advanced screen; new is `settings-advanced-config` (light+dark, required) directly after it in `STATE_ORDER`. Scroll to the end of the page: anchor is `config_import` (heading and `config_hint` have no `android:id`) via `find_node_scrolled(..., max_swipes=14)`, then an additional `swipe_up()`, 1 s settle, then `capture`; if the anchor is missing → `CaptureError` with a clear message (no silent continuing). `check-docs.py` (`REQUIRED_SCREENSHOT_STATES`), `check_docs_test.py` (`REQUIRED_STATES`, 30/32 entries, message `Pflichtzustand 'settings-advanced-config' fehlt`), `scripts/screenshots.sh` (lower bound 28→32, 16 states) and skill/docs numbers (15 required states, 16 pairs) updated in the same pass.
- **Decision (F3/F4):** Full `docs/img/` refresh (16 states × light/dark = 32 PNGs + `manifest.json`), no README/site integration of the new pair and no new required link.
- **Owner constraint (F6/F7; permanent owner project policy since 2026-12-23, not just #324):** `fastlane/metadata/android/en-US/images/phoneScreenshots/` should always contain **8 dark shots with the widest possible feature coverage** (F6 answer option 1, „Eigener Vorschlag 8er"). The current set comes from the same fresh run (byte-identical copies of `docs/img/<state>-dark.png`), in fixed order: 1 `1-ime-recording`, 2 `2-workbench` (`workbench-polished-open`), 3 `3-workbench-recovery` (`workbench-leftover`), 4 `4-settings`, 5 `5-settings-prompts`, 6 `6-settings-advanced-config` (the #324 config export/import section), 7 `7-settings-output`, 8 `8-workbench-raw-open`. The old `5-settings-providers.png` is removed: `settings-providers` (mock endpoint `127.0.0.1:8765`) does not belong in any store set — not even in the foldable set (#328). Folder contains only the 8 PNGs (no manifest, no logs); `foldableScreenshots/` untouched.
- **Verification:** Phone run exit 0 (`verified 32 PNGs (1080x2400), 16 states, pairs differ`), visual check `settings-advanced-config-light/dark.png` (heading „Config backup / migration", `Export config…`, `Import config…`, hint complete, no overflow/keyboard) and the 7 other dark store shots (no mock URL); 8 shots per `sha256sum` byte-identical with their `docs/img/<source>-dark.png`; `check-docs.py` 32 entries/0 errors, 27 docs tests, mockup gates green; `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` and pre-push green. Details in [state/build-release.md](../state/build-release.md) („#324").

## 2026-12-23: #328 — Foldable screenshot profile `--profile foldable` with three dark Play slots; console upload remains an owner action

- **Decision (F2/F3/F4):** Three dark store PNGs in `fastlane/metadata/android/en-US/images/foldableScreenshots/`: `1-foldable-1x1-ime-recording.png` (1840×1840, unfolded `wm size 1840x1840`), `2-foldable-4x3-workbench.png` (2208×1656, unfolded `wm size 2208x1656`, 4:3 landscape), `3-foldable-10x16-settings.png` (1080×1728, folded `wm size 1080x1728`, 10:16 portrait). `settings-providers` is never chosen (mock endpoint). Per target the complete dark state set remains in a temp dir (motif choice revisable without a new run). Play slot limits: 1:1 width 320–3840 px, 4:3 width ≥ 427 px, 10:16 width ≤ 2400 px.
- **Decision (posture/AVD/reviewer note):** posture via `adb emu fold`/`adb emu unfold` (emulator 37.3.10.0; verified 2208×1840 ↔ 1080×2092), gRPC `setPosture` fallback not needed. AVD `Foldable_API_37` (Pixel Fold) created automatically only with the default name (`avdmanager … --device pixel_fold`, N4: explicit `--avd` still missing with exit 2, system image missing with a clear `sdkmanager` message; the creation itself is untested on think because the AVD exists). Foldable run never writes to `docs/img/`, `check-docs.py` stays unchanged (no new state). N1 (CI upload via Play API) deliberately not implemented — upload remains an owner action; N2 (`fold_lock_behavior_setting`, `KEYCODE_WAKEUP`, `wm dismiss-keyguard`) implemented in the script.
- **Implementation findings (details in [pitfalls/device-lab.md](../pitfalls/device-lab.md)):** `uiautomator dump` without `--windows` does not include the IME window (pause/send need `--windows` bounds instead of fixed coordinates); API-37 `dumpsys input_method` names the IME `mCurImeId=`; `screencap` needs `-d <active display ID>` on the multi-display AVD; `wm size` acts per physical display with ~1–3 s lag; short foldable viewports need a scroll fallback (`find_node_scrolled`).
- **Verification:** Foldable run exit 0 (3 PNGs, dimensions/hashes checked, temp dirs kept), phone regression 30 PNGs 1080×2400 + manifest, docs/mockup gates green, `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` green (1751 tests, 0 errors, 12 skipped, lint "No issues found."). Detail: [state/build-release.md](../state/build-release.md) („#328").

## 2026-12-23: #248 — Play Adaptive Quality Tier 3 verified from April 2027; gaps as standalone follow-ups, re-check February 2027

- **Finding (primary source retrieved 2026-12-23):** Android Developers Blog 18.11.2026 „Elevating apps: New adaptive quality standards on Google Play" (`https://developer.android.com/blog/posts/google-play-adaptive-quality-standards.md.txt`) confirms the press reports: From **April 2027**, **apps** (games from August 2027) must meet at least **Tier 3 (Adaptive ready)** for foldables; otherwise no publishing/update, reduced visibility; existing apps not updated remain downloadable. Additionally from April 2027 **3 foldable screenshots** (1:1 inner display, 4:3 inner display, 10:16 folded outer display) in addition to 2 phone shots when publishing/updating the listing. August 2027: Target API 37 (already met by #246 = 1.6.2/10602; current 1.7.4/10704). No IME/form-factor exception, no console form evidenced in the blog/Tier-3 page; console/listing action remains an owner action.
- **Decision/consequence:** No code change in #248. No misbehaviour in area/letterboxing, rotation/fold text preservation (Workbench) or multi-window/multi-resume (microphone released; `released-to-recovery`/`RESUME`). The Tier-3 config gaps found — **scroll position of the five settings screens** (`<ScrollView>` without `android:id`) and the **Help WebView** (`HelpActivity.kt:38–52` only `onCreate`/`loadUrl`, no `saveState/restoreState`/`onSaveInstanceState`, no `configChanges`; rotation resets to the top of the page) — are tracked as a standalone issue **#329** (with tester checklist for the owner). Mouse sample (foldable emulator, `input mouse`): click on button/dropdown and list scroll worked; text selection in the raw field via injected mouse not reproducible → `Mouse_Trackpad_Basic` remains **not tested**. Likewise standalone: **#328** (3 foldable screenshots, cross-reference #324) and **#330** (memory/DEX thresholds from 15.02.2027 from the Play Console help 17492799, Zero-Tap Sign-In N/A). All without parent/sub-issue link (text reference "Follow-up to #248").
- **Deadline:** ship #328/#329 in the normal release flow by **2027-03-31** at the latest, no special train/owner deadline decision; **re-check February 2027** for any policy changes, no new automation. Detail: [state/build-release.md](../state/build-release.md) („#248").

## 2026-12-21: #310 — Action versions raised to Node 24, warning-free action logs except for the Play upload exception

- **Decision (Q1, minimal Node-24 majors):** `actions/checkout@v5`,
  `actions/setup-java@v5`, `actions/cache@v5`, `gradle/actions/setup-gradle@v5`,
  `actions/upload-artifact@v6` (v5 is still `node20`), `softprops/action-gh-release@v3`;
  `r0adkll/upload-google-play@v1` stays on v1 (no newer major, `node24`).
  With this all 15 `uses:` entries are natively Node 24; `env:
  FORCE_JAVASCRIPT_ACTIONS_TO_NODE24: 'true'` is removed from `release.yml` (dead
  workaround). Tag pinning `@vN` stays (decision #273). The respectively newest
  majors (checkout@v7, setup-java@v6, cache@v6, upload-artifact@v7,
  setup-gradle@v6) are deliberately not taken — candidate for a separate
  issue post-#310 (owner directive, just a note in `HANDOFF.md`).
- **Decision (Q2):** `with: fetch-depth: 0` in `build.yml` and `release.yml`
  (already set in `fdroid-apk.yml`). The checkout git warning „you are
  leaving 1 commit behind" is not a deprecation, but the shallow
  `fetch-depth: 1` checkout in the persistent self-hosted workspace; the
  action bump alone does not fix it.
- **Decision (B1, `tracks: alpha`):** the deprecated input `track: alpha`
  in the Play upload step is switched to `tracks: alpha` (variant a).
  That fixes the `'track' is deprecated` warning; the bundle's own
  `[DEP0040]`/`[DEP0169]` lines of this step remain as a documented
  exception (no major fixes them). Because the dry run skips the step
  (`if: inputs.dry_run != true`) and `continue-on-error: true` can hide an error,
  the switch is verified on the next real `v*` tag via
  `Validating tracks: 'alpha'` + `Successfully committed <edit-id>`.
  Closing wording therefore: **warning-free except for the Play upload step**.
- **Decision (B2, log retrieval):** CI log evidence always via REST job endpoint
  (`gh api …/actions/jobs/<JOB>/logs`, job ID from `…/runs/<ID>/jobs`), enforce
  `test -s` and check control lines (`Current runner version`,
  `Download action repository`, `BUILD SUCCESSFUL`) before the warning grep;
  `gh run view --log` returns 0 lines on think and is no evidence.
- **Decision (B3, cache expectation):** `FROM-CACHE`/`UP-TO-DATE` of the
  compile tasks is normal for a workflow-only commit; "run is real" is
  only evidenced by `headSha` == pushed SHA, new action versions in the log and
  `BUILD SUCCESSFUL`.
- **Verification:** `build.yml` run `50719775374`/job `156509096953` green,
  warning grep 0 hits; `release.yml` dry run `50720068766`/job
  `156510006349` green, warning grep 0 hits, release list before/after
  identical; `fdroid-apk.yml` static + watch next `v*` tag. Details in
  [state/build-release.md](../state/build-release.md). No version bump, no
  release/tag, no `docs/FEATURES.md` sentence.

## 2026-12-20: #309 — all Gradle targets warning-free; Kotlin `allWarningsAsErrors` as gate; serial think/ghrunner builds

- **Decision (owner, F4):** The warning requirement applies to all Gradle targets
  and both build locations — `clean`, `test`, `lint` (all variants incl.
  `:app:lintRelease`; the three `UnusedResources` on `surface`/`surface_card`/
  `card_outline` in `colors.xml` carry an inline justified exception
  `tools:ignore="UnusedResources"` with reference to #302 Q4 — the roles remain
  deliberately declared; the target is green, see
  [state/build-release.md](../state/build-release.md)),
  `assembleDebug`, `assembleRelease`, `bundleRelease`,
  `tools/testcaller assembleDebug` on think, on think/georg and ghrunner. `allWarningsAsErrors = true` stands in the
  Kotlin `compilerOptions` of all three modules (`:app` uses the AGP 9 built-in
  Kotlin extension, `:core`/`:analyzer` the `kotlin` block); the effect is proven for
  all seven compile tasks per build location via negative probe (temporary
  deprecation file ⇒ task `FAILED` with `-Werror`). `--warning-mode fail` stays
  out of CI and `scripts/pre-push`; Gradle/AGP/Kotlin upgrades are not part of the
  issue (F6), upgrade-only deprecations are logged as an external exception.
- **Decision (owner, F2/F3):** Only Gradle/build warnings count; action/Node
  deprecations (`actions/setup-java@v4`, `punycode`/`url.parse`) are external and
  a separate follow-up (#310). Test deprecations are migrated to the non-deprecated API
  (`toResponseBody()`, `IntentCompat.getParcelableExtra(…, Class)`,
  `Context.getColor`, `JsonObject` instead of Gson unchecked casts); production code
  remains unchanged (the #187 seams and the `@Deprecated` back-override marker
  #284 remain). **Classified test suppressions (review B2):** documented
  exceptions with visible justification are `@Suppress("DEPRECATION")` on the
  classic `onBackPressed()` path in `WorkbenchActivityTest` and
  `ImeWorkbenchExitTest` (#284) as well as on the two `Bundle.get` calls in
  `RecoveryShareTest` (#188; the former class-wide annotation is narrowed to both
  call sites). The two `@Suppress("UNCHECKED_CAST")` in
  `FixtureRegressionTest` are replaced by `JsonObject`/`JsonArray` access
  and removed; no further `DEPRECATION`/`UNCHECKED_CAST` suppressions exist in
  test sources.
- **Decision (owner, F5):** No parallel Gradle builds on think; before
  every run an idle check across all workflows (`gh run list --status in_progress`)
  and `GradlewMain`/`GradleDaemon`; local audit steps serialized via `flock`,
  no push during an audit, the ghrunner audit in a throwaway checkout
  under `/home/ghrunner` (runner checkout and runner service untouched, no
  stop/start).
- **Verification:** cold audit on think (34 warnings in 6 test files before the
  fix, 0 after; 114 tasks executed, lint "No issues found."), ghrunner audit in the
  throwaway checkout, 7/7 negative probe on both build locations, `build.yml` green on
  `main`. Details in [state/build-release.md](../state/build-release.md) („#309").

## 2026-12-19: #156 — Public-docs refresh: README/site pairs and dark Play/F-Droid set

- **Decision (owner, 2026-12-19):** The screenshots are captured via the `public-docs` skill and `scripts/screenshots.sh` (15 states × light/dark, `--out docs/img` equivalent: temp run, then copy incl. `manifest.json`); README and site use `<picture>` with dark `source srcset` and light `img` fallback. Owner-confirmed README/site selection: `ime-recording`, `settings`, `settings-providers`, `demo.gif` + new line `workbench-polished-open` and `workbench-leftover`; site hero `ime-recording`. `fixUrls()` also rewrites `picture source[srcset]` (`docs/`→`img/`).
- **Store set:** `fastlane/metadata/android/en-US/images/phoneScreenshots/` contains 5 **dark** shots (owner choice): `1-ime-recording`, `2-workbench`, `3-workbench-recovery`, `4-settings`, `5-settings-providers`; the old 3 legacy shots are replaced. The store images share their source with `docs/img/<state>-dark.png`. **(Replaced as of #324:** current state = 8 dark shots, `5-settings-providers` removed — see entry 2026-12-23 #324 above.)
- **Driver fixes:** `dismiss_anr()` taps by coordinates (no `tap_node()` recursion on ANR dialogs); `SEED_RAW` matches the mock STT transcript so that Workbench raw/polished are consistent.

## 2026-12-18: #298 — Public-docs skill, screenshot automation and static docs gate (#299/#300/#301)

- **Decision (owner, 2026-12-18):** The public docs (README, GitHub Pages site, `docs/help.html`, `docs/img/`, `docs/design/ui/`) get a project-local skill `.opencode/skills/public-docs/SKILL.md` (#299, `26418d2`, `6122445`) with source matrix, rules and workflows (manual change only in `help.html` + `stageHelpAssets`; screenshots via script; sketch sync code→Sketch→derived `workbench.html`, owner edits remain); the actual screenshot/manual/sketch execution remains later skill execution (e.g. #156, remains open). **Owner aside 2026-12-18:** There are still a few small Workbench items open; only after they are done will `public-docs` be applied for the first time (screenshots/manual/sketches, e.g. #156) — not in #298.
- **Manual/single source:** `docs/help.html` remains the only help (English, offline, `?theme=light|dark` + `prefers-color-scheme`); README only links (`## Help` → `docs/help.html`), site Help tab remains; `marketing/mastodon-demo.gif` unchanged. `StageHelpAssets` now stages only `help.html` + `marketing/mastodon-demo.gif` and empties the output dir beforehand (the dead `ime-recording.png` entry is gone).
- **Screenshots (#300, `3246551`, `984be38`):** `scripts/screenshots.sh` + `scripts/screenshots_driver.py` + `scripts/emu_audio_inject.py` + `scripts/mock_stt_llm.py` capture 15 states (14 required + optional `help`) × light/dark on the headless AVD `Medium_Phone_API_35`, flat as `<name>-light.png`/`<name>-dark.png` + `manifest.json` in `--out` (default temp dir; `docs/img` only with `--out docs/img`), logs in separate `--log-dir` (never in the output dir). Real WAV fixtures in `samples/screenshot/`: `short_O1itPiEfauQ.wav` (64.3 s) and `short_18s.wav` (18-s excerpt; audio track of the YouTube Short `O1itPiEfauQ`, owner rejected phone recordings). Provider keys come from env/gitignored `.env` (`SCREENSHOTS_*`), missing pages fall back to the local mock STT/LLM server via `adb reverse`; no keys are logged/committed. Audio path: emulator with `-feature -VirtioSndCard -grpc <port>` (HDA card; virtio-snd delivers silence), fixture via gRPC `injectAudio`; provider fields are read after typing and, on deviation (e.g. doubled scheme `hhttp://`), cleared and set anew up to 3×.
- **Static docs gate (#301, `6182700`, `51d37d5`):** `scripts/check-docs.py` + `scripts/check_docs_test.py` (27 tests) run in `scripts/pre-push` without emulator/network: relative links/images in README + `docs/index.html` (incl. reference-style links), help reachability from README/site, `fixUrls()` mapping `docs/help.html`→`help.html`, no copied help block ≥ 200 chars in the README, no external CSS/JS/`@import`/`url()` in `help.html`, manifest completeness (14 required states + optional `help`, light/dark pairs, flat files) once `docs/img/manifest.json` exists. Emulator runs remain on-demand.
- **Verification:** skill + scripts verified via emulator run (15 states × 2, manifest, real WAV injection, mock fallback); `check-docs.py`/`check_docs_test.py` green; `pre-push` extended. Screenshots in `docs/img/` still legacy state (`ime-recording.png` etc., #156 open).

## 2026-12-11: #273 — Stage 2: CI runs on the self-hosted runner on **think** (replaces claw); PR runs stay GitHub-hosted

- **Decision (owner, 2026-12-11):** Target host is **think**, not claw. Stage 1 (`59538c8`) had implemented the same switch on claw and ran it green (run `48862098750`, `build-753`, `runnerName: claw-polished`, job 8m41s / build 7m42s); because claw with **2 vCPU / 3.8 GB RAM** pushed every Gradle build into swap thrashing (on 2026-12-11: 8.6 G of 20 G swap used, only 615 Mi available), the same configuration moves to think (**4 cores i5-6500T, 30 GB RAM / 21 GB available, 100 GB free** on `/` and `/home`, JDK 21 as ambient `java`, 0 suspend events in 30 days). The claw stage remains as history; the claw runner was **only dismantled after a green run on think**.
- **Host:** user `ghrunner` (home 0750), runner `think-polished` (v2.339.0, agentId 22), systemd unit `actions.runner.georgernstgraf-polished-recognition.think-polished.service` from `svc.sh` plus drop-in `…service.d/10-hardening.conf`; SDK `/home/ghrunner/android-sdk` (only `cmdline-tools`, `platform-tools`, `licenses`, `platforms;android-36`, `platforms;android-37.0`, `build-tools;36.0.0` — 427 MB instead of 28 GB) — **identical path to claw**, therefore the `ANDROID_HOME` values and the entire workflow logic remain unchanged; only three label values `claw`→`think` and two comment lines are changed.
- **Hardening (drop-in, no separate package):** `ProtectHome=tmpfs` + `BindPaths=/home/ghrunner` + `ProtectSystem=strict` + `ReadWritePaths=/home/ghrunner`, plus `PrivateTmp`, `NoNewPrivileges`, `ProtectKernelTunables`, `ProtectKernelModules`, `ProtectControlGroups`, `LockPersonality`. **`ProtectHome=yes` is wrong here:** it makes `/home/ghrunner` unreachable, and `ReadWritePaths=` cannot reopen a path hidden by `ProtectHome` (proven on think/systemd 259 with `systemd-run`; pitfall in `pitfalls/build-release.md`). **`RestrictSUIDSGID=yes` is also out:** the filter of this directive makes `openat2(…, RESOLVE_BENEATH)` fail with ENOSYS, GNU tar fails on the action download and every job dies in "Set up job" (three red attempts `48869996866`, then green; isolation + `strace` in `pitfalls/build-release.md`). Result: `/home/georg` (SVN checkout, GPG/SSH keys) is invisible in the runner namespace; the owner home remains 0755 outside — only the namespace protects it.
- **Throttling (competition with daytime work):** `CPUWeight=50` + `MemoryHigh=16G` in the same drop-in file; `build.yml` stays without `--no-daemon` (daemon/build-cache reuse across runs), `concurrency: {group: build-${{ github.ref }}, cancel-in-progress: true}` discards superseded runs.
- **O1 unchanged:** `pull_request` runs on `ubuntu-latest`, only `push`/tags self-hosted; the fork PR gate remains `first_time_contributors` (not tightened). Reason: on think lie the owner's working data — foreign PR code never runs there.
- **Reproducibility:** no `buildToolsVersion` pin, no `BUILD_HOST`, `dependenciesInfo.includeInApk=false`, `fetch-depth: 0` in `fdroid-apk.yml`; exactly `build-tools/36.0.0` (AGP default, proven on the green claw run). The byte evidence remains the next `v*` tag (F-Droid comparison), no dispatch on a published tag (`--clobber` would overwrite the reference APK).
- **Verification:** V1 runner online with labels `self-hosted, Linux, X64, think`; V2 SDK inventory without `android-37.0-2`/`36.1.0`; V3 namespace proof (`/home` shows only `ghrunner`, `/usr` read-only); V4 workflow grep (no `claw`, no `setup-android`); V5 push `6e5b2e8` → run `48869996866` (run_number 755, attempt 4), **`runner_name: think-polished`**, success, job **6m18s**, `BUILD SUCCESSFUL in 4m31s`, release **`build-755`** (APK+AAB, `make_latest: false`, tag → `6e5b2e8`), keystore cleanup proven; V7 `release.yml` dry run `48872244721` on think, success 2m31s, release and Play step skipped, release set unchanged; V6 pending open PR opportunistically on the next PR; **V10** claw runner deleted (agentId 21), unit/symlink removed, `userdel -r ghrunner`, `find / -xdev -uid 1004` empty, `catchlogx-vps` `active` (MainPID 1469) and `/swapfile2` 20 G unchanged. Repo runner inventory after V10: **`think-polished` alone** (the plan target `total_count: 0` was wrong — 0 would mean CI off); device rule met (`ANDROID_SERIAL=f6de166c … installRelease` → "Installed on 1 device.").

## 2026-12-11: #273 — Stage 1: CI ran on the self-hosted runner on claw (prehistory, superseded on 2026-12-11); PR runs stay GitHub-hosted

- **Status: prehistory.** This stage ran green on 2026-12-11 (run `48862098750`, release `build-753`) and was superseded on the same day by the think stage (entry above); the claw runner has since been dismantled (V10). The text remains as honest history.
- **Decision (issue #273; O1 = owner decision 2026-12-11):** CI builds on a **second, repo-scoped self-hosted runner on claw** (`claw-polished`), operated under the **dedicated system user `ghrunner`** as a systemd service (`actions.runner.georgernstgraf-polished-recognition.claw-polished.service`), labels `self-hosted, Linux, X64, claw`. `runs-on: [self-hosted, Linux, X64, claw]` applies in `build.yml` for **`push` runs** (a conditional line sends `pull_request` to `ubuntu-latest` still) and statically in `release.yml`/`fdroid-apk.yml` (tag/dispatch triggers only). The existing catchlogx runner remains untouched (different user, own process, no systemd).
- **Toolchain:** claw brings no SDK in the runner — the Android SDK lies preinstalled under `/home/ghrunner/android-sdk` (`platform-tools`, `platforms;android-36`, `platforms;android-37.0`, `build-tools;36.0.0`, licences accepted as `ghrunner`). `android-actions/setup-android@v3` is **removed** from `release.yml`/`fdroid-apk.yml`; `build.yml` gets **no** SDK step (it never had one), but exactly one conditional `$GITHUB_ENV` step `if: github.event_name != 'pull_request'` with `ANDROID_HOME=/home/ghrunner/android-sdk`; in the tag workflows `ANDROID_HOME` is a static job env. A job-level `ANDROID_HOME` in `build.yml` would shadow the image SDK (`/usr/local/lib/android/sdk`) for PR runs and abort them with "SDK location not found".
- **Why the split (O1):** PR code — also from the four forks — is foreign code and belongs on a disposable runner; the claw runner is persistent and only gets code from `main` and from tags. An account-level runner pool does not exist for personal accounts, hence repo-scoped; GitHub minutes for PR runs are free in a public repo, so the split costs nothing. The fork PR gate remains unchanged on `first_time_contributors` (O2: checked, not tightened).
- **Trade-offs:** 2 cores / 3.8 GB + 8 GB swap instead of 4 cores hosted → longer runs; a single repo runner serializes main and tag runs → `concurrency: {group: build-${{ github.ref }}, cancel-in-progress: true}` and `timeout-minutes` (180/120/120) in all three workflows. `build.yml` deliberately stays without `--no-daemon`: reuse of the Gradle daemon and build cache across runs is the only runtime lever on a persistent runner.
- **Reproducibility untouched:** no `buildToolsVersion` pin, no `BUILD_HOST`, `dependenciesInfo.includeInApk=false`, `fetch-depth: 0` in `fdroid-apk.yml` — the F-Droid bytes remain expected host-independent; evidence comes from the next `v*` tag (watch in `STATE.md`), not from a dispatch on an already published tag (`--clobber` would overwrite the reference APK).
- **Tag workflows take effect delayed:** a `push: tags: v*` executes the workflow file **from the tag**; `release.yml`/`fdroid-apk.yml` thus only run on claw from the next tag. A `workflow_dispatch` without `--ref` takes the file from `main` and runs on claw immediately.
- **Verification:** main push `59538c8` → run `48862098750` (`build-753`), `runnerName: claw-polished`, `conclusion: success`; release `build-753` with APK + AAB, keystore cleanup proven. `release.yml` dry run (`dry_run=true`, no Play/release steps) → run `48863808126`, likewise `runnerName: claw-polished`, success. Fork PR gate unchanged `first_time_contributors`; V5b (PR run stays hosted) is due opportunistically on the next PR pending an open PR.
- **Runtime measurement (O4):** first build on claw **7m42s** (job 8m37s, warm daemon/build caches from the smoke build), `release.yml` dry run 6m33s — against 40–49 min per code push on the 4-core hosted runner. The smoke build as `ghrunner` (V3, forced) needed 21m46s/22m15s cold. Side finding: with the ambient JDK 25 daemon (without `JAVA_HOME`) the kernel killed the test executor once by OOM and the same `WorkbenchActivityTest` case flaked load-dependent; with `JAVA_HOME` 21 as in CI (`setup-java`) all runs are green.

## 2026-12-11: #246 — targetSdk 37 as its own patch; ACCESS_LOCAL_NETWORK is the core, AGP 9.1.1 suffices

- **Decision (owner, 2026-12-11):** `1.6.2`/`10602` as its own patch, separate from wave A (1.6.1) — on a regression the cause remains unambiguous. #247 runs along as a docs shadow, without its own release content.
- **AGP finding (F3, revised):** AGP **9.1.1 builds against `compileSdk = 37` with `android.suppressUnsupportedCompileSdk=37`** — no AGP upgrade needed. The sdklib-32.1.1 limit (`HIGHEST_SUPPORTED_API = 36`) is real, but the suppress flag exists exactly for this case; platform package is `platforms;android-37.0` (minor name, not `android-37`).
- **Lint:** `OldTargetApi` ignore removed from `app/lint.xml` (fulfilment of #234); `lintDebug` green locally ("No issues found."), as is the release compile warning-free. The three update-notice ignores (#187) remain; a one-off run with them off yielded 11 upgrade notices (Gradle 9.5.1→9.9.4, core-ktx 1.12.0→1.19.1, androidx.test 1.6.1→1.7.0, coroutines 1.7.3→1.11.0, retrofit/converter 2.9.0→3.0.0, okhttp 4.12.0→5.5.1, mockk 1.14.4→1.14.13, truth 1.4.4→1.4.5, robolectric 4.14.1→4.18.1, coroutines-test 1.7.3→1.11.0). No upgrade committed (#187/#193: owner decision).
- **Local network concept (F2/F4):** declaration in the SAME commit as the bump; classification conservative (all private ranges incl. VPN `10.8.0.x` = LAN; loopback excluded, public/unknown fail-open); request site is **Providers** (primary, `requestPermissions` with continued action) with the IME trampoline as fallback — **no** new UI surface. The permission constant is a string literal (API 37 vs `minSdk` 29, #245 lesson).
- **API-37 deprecation:** `InputMethodManager.SHOW_IMPLICIT` is deprecated from API 37, but lint `WrongConstant` still requires the constant (an own `1`/`0` value is rejected) — the two call sites suppress only the deprecation (`@Suppress("DEPRECATION")`) so that the release compile stays warning-free.
- **CT verification:** public preset endpoint via HTTPS delivered `httpCode 200` on API 37 (no TLS/CT error) — leaf SCTs suffice; no change to `network_security_config.xml`, no `<certificateTransparency>` opt-out.
- **Play Console declaration:** remains an owner action (console access), effective from **25.08.2027**; the justification text belongs in the issue, but does not keep it open (F5).

## 2026-12-11: #245 — minSdk 29 shipped as 1.6.1; compress_audio unchanged, evidence comes from real Android 10 hardware

- **Implementation:** `minSdk` 30 → 29 as its own patch `1.6.1`/`10601` (bump `bc0b0c5`, pin `465cdf1`, tag `v1.6.1` on the bump commit, pushed separately). `compileSdk`/`targetSdk` remain 36, the `OldTargetApi` ignore remains until #246; #215/#216 are **not** in the patch (single-cause release, owner F1).
- **Lint inventory:** exactly TWO findings, both `InlinedApi` on `ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE` — the constant is **API 30** (api-versions), not 29. Guard in IME and RecognitionService: `SDK_INT >= 30` → microphone type, below `0`; no `@Suppress`, no baseline, the `try`/`catch` remains.
- **compress_audio remains unchanged** (no hide, no gate — the owner decision of 2026-12-08 stands). **The emulator cannot deliver the evidence:** both installed API-29 Goldfish images (and the API-30 image) register no Opus encoder (`/vendor/etc/media_codecs_google_audio.xml` lists only `OMX.google.opus.decoder`; `/system/etc` has no codec XML) → despite four fulfilled preconditions `prepare_<N>.json` with `"fallback":true` + `"error":"no MediaCodec Opus encoder available"`, uploads as WAV. The contingency case went to the owner; **owner decision 2026-12-11: test on real API-29 hardware first.** On the S5 (klte, LineageOS 17.1) OGG production ran immediately: four fragments `"mode":"ogg"` without fallback, `mediaType:"audio/ogg"`, `OggS`, `bytes` == file size. Thus the declaration (MUXER_OUTPUT_OGG and Opus encoder since API 29) is also practically proven — **for real Android 10 devices**; the emulator gap is a property of the Goldfish images, not an app finding.
- **Vehicle lesson:** the API-29 emulator remains the layout/IME/recovery vehicle (13-point matrix, matrix without regression finding), but **encoder evidence needs device hardware**.

## 2026-12-08: #243 — Ship SDK bumps separately; emulator as verification vehicle; compress_audio remains unchanged on Android 10

The owner decisions of evaluation ticket #243 (report = issue comment 7531993674; the implementation runs as waves #245/#246/#247):

- **Separate patches:** minSdk 29 first as an own 1.6.x patch (#245), targetSdk 37 afterwards as a separate patch (#246) — never mixed in one release; causes remain unambiguously attributable on regression. No Play schedule pressure exists (declaration/targeting deadline 2027).
- **Emulator as verification vehicle for both bumps:** no Android 10 device in the lab (OnePlus runs OxygenOS 12), Android 17 runs nowhere in the fleet (emulator top: API 36.1 image; devices: Android 12/13/16). The agent installs missing images/AVDs itself (android-37 missing; android-29 completely present incl. `Medium_Phone_API_29`); the three owner devices verify regressions only.
- **compress_audio remains unchanged on Android 10** — no hiding of the settings toggle, no SDK gate in the getter: the issue premise "OGG only from API 30" was wrong (MUXER_OUTPUT_OGG and the Opus encoder have been available since API 29; `String.isBlank()` since 33 with extension binding, no crash wave). The hide-the-button decision of 2026-12-08 rested on the wrong premise and is superseded. Contingency: if the emulator run fails despite the four preconditions (toggle ON, test provider, evidence retention > 0, microphone grant/PCM yield), the question returns to the owner with evidence.
- **`OldTargetApi` fulfilment coupled to #246:** the ignore (with expiry date, #234) is removed as soon as compileSdk/targetSdk is 37; lint must then be green locally AND in CI. Play Console declaration for `ACCESS_LOCAL_NETWORK` is effective from **25.08.2027** (27.01.2027 concerns only location/contacts — frequent confusion, source: Play policy answer/16909972).
- **Watch:** #248 — Play Large-Screen-Quality stage 3 from April 2027 is **verified** on 2026-12-23 (Tier 3 + 3 foldable screenshots from April 2027, applies to apps; existing apps remain downloadable; re-check February 2027; gaps as standalone follow-ups #328/#329/#330, delivery by 2027-03-31 at the latest).

## 2026-12-03: #234 — v1.6.0 despite 13 open verdicts; known issues shipped along; UI redesign in PATCH versions; OldTargetApi ignored

Four owner decisions at the 1.6.0 release:

- **Release despite open verdicts:** the 13 `owner-verdict` issues (#233, #232, #230, #229, #228, #226, #225, #224, #223, #222, #219, #217, #214, #210, #205, #153) have no reliable device verdict — the **alpha channel is the verification vehicle**: the install base is small, the improvement since 1.5.1 is noticeably large, the release is justified. No verdict harvest before the release; the issues remain open (the `issue-janitor` closes after 30 days of quiet, reopenable).
- **#215/#216 shipped along** (OpenRouter STT selection; S23 nav-bar overlap) — known issues, explicitly not release-blocking; both are candidates for 1.6.x patches.
- **The upcoming thorough UI redesign comes in PATCH versions (1.6.x)** — owner decision, although users usually read "patch" as pure bug fixes. #156 (screenshots) is therefore postponed until after the stabilised redesign: photographing now would mean stale twice over.
- **`OldTargetApi` → `severity="ignore"` in `app/lint.xml`** (`54aaf65`): the finding only strikes in CI (CI SDK knows an API level above 36), never locally — environment notice, not an app defect. A targetSdk bump is a deliberate, manual owner decision (behaviour gates), just like dependency upgrades (#187 rule).

## 2026-11-25: #205 — GIT_HASH/VERSION_DISPLAY static, CI passes the real values

The About screen showed the build hash generated per commit (`git rev-parse HEAD`) and the commits since the last tag (`rev-list --count`) from the `BuildConfig`. A BuildConfig content unique per commit guaranteed a cache miss on compile → R8 → package for **every** commit: a push-install paid ~50 s rebuild although nothing else had changed. The owner decided (2026-11-25, in the course of the new "install after every push" rule in `AGENTS.md`):

- **GIT_HASH/commitCount come from Gradle properties**
  (`-PbuildGitHash` / `-PbuildCommitCount`), which `release.yml` passes with the real git values during the release build — traceability remains exact for release builds.
- **Local builds use static defaults** (last release hash, count 0, bumped at release like `versionCode`): the push-install drops to ~9 s (43/47 tasks up-to-date, measured `b1a30e5`), the About shows locally the hash of the last release — accepted, because the owner dictations on the device carry the build traceability via the diagnostic files anyway.
- The two `ValueSource` classes (`GitHashSource`, `CommitCountSource`) are deleted; the release instructions in `app/build.gradle.kts` name the static hash as part of the version bump.

## 2026-11-24: #193 — the lint backlog is at zero: no baseline any more, `warningsAsErrors`, six documented exceptions

The 77 entries of `app/lint-baseline.xml` (#163) are worked off and the file is deleted. From now on every lint finding is either fixed at the source or a **visible** exception with justification at the line.

- **Decision: 71 real fixes, 6 documented exceptions.** Real fixes where possible (`UseKtx` → `prefs.edit { }`, dead resources deleted, `autofillHints` via `importantForAutofill="no"` on the endpoint/token fields, `<plurals>`, legacy launcher PNGs deleted instead of re-pixelled, `mipmap-anydpi-v26` → `mipmap-anydpi`, `<monochrome>` layer). Exceptions only where the fix would be a deliberate owner decision: `ClickableViewAccessibility` (observer listener that returns `false`; the real `OnClickListener` exists), `MissingPermission` (`AudioRecorder` has no `Context`, the guard sits at the callers), `InflateParams` (an IME InputView has no parent at inflate time), `SetJavaScriptEnabled` (bundled `assets/help.html`, no network, no foreign content), `InsecureBaseConfiguration` (permissive cleartext is documented intent, see PITFALLS #114) and `Overdraw` (the overlay is 90 % opaque **by design**, the derived theme is shared by three activities).
- **Why at all.** A baseline entry is invisible: it hides the finding, grows quietly and makes `warningsAsErrors` a lie ("only new findings fail"). Six exceptions with justification at the line are cheaper to read than 827 lines of generated XML.
- **The latch against relapse.** `warningsAsErrors = true` in `app/build.gradle.kts`, and `XmlColorPolicyTest` rule 6 is inverted: it now asserts that `app/lint-baseline.xml` **does not exist** (and that `TextContrast` remains declared as ERROR). A reintroduced baseline therefore drops the suite, with a message naming #193.
- **Limit of the statement.** `lint.xml` remains responsible for the declarative exceptions (`UnknownIssueId`, the three update notices, the two above) — the truth about the lint situation thus sits in exactly two places: the suppressions in the code and the commented ignores in `app/lint.xml`.

## 2026-11-20: #187 — Compiler warnings as a gate, not as noise; manifest all-or-nothing

Four warnings of a normal release build were cheap to fix, but two of them marked real weaknesses. The decisions behind them:

- **Own `closed` flag instead of `Channel.isClosedForSend`:** the query is `@DelicateCoroutinesApi` (race-prone by contract, known migration candidate). The channel is closed in `FragmentTranscriber` **only** by `cancel()`, so a `@Volatile closed` is the more honest and future-proof form — same semantics, no delicate surface.
- **The session ID becomes a parameter, not a field:** `buildPreparer(sid: String)` plus `ensureSessionId()`. Before, `sessionId: String?` went through `File(dir, …)` as a Java interop warning — a latent NPE that only never occurred because both callers set the ID beforehand. The invariant ("preparer directory = journal key = bundle ID") now stands in the type.
- **`prepared/<hash>/manifest.json` is read typed and ALL OR NOTHING:** a `ManifestJson` DTO with exclusively **nullable** fields, `bytes` as `Long?`; a single incomplete entry makes the whole list unusable (`null` → directory is rebuilt). Before, a `Map<String, Any>` cast plus `bytes as Double` decided validity — including silent dependence on Gson's map number type. A partially trustworthy manifest would be the worse compromise: it would pass on a foreign file.
- **`checkOpNoThrow` instead of `unsafeCheckOpNoThrow`:** the replacement has been public since API 29, `minSdk` is 29 (since #245) — no version switch, no `@Suppress`.
- **Test sources remain excluded:** the two remaining `Unchecked cast` warnings in `VoiceSessionControllerTest` (Gson map assertions on `session.json`) do not appear in the release compile and were not touched — "fixing" them would mean rewriting assertions over a forensic format without any warning disappearing in the production build.

## 2026-10-19: #151 release 1.5.1 — patch bump carrying #148 + the save-path robustness fix; #150 NOT shipped
- **Scope decision (owner):** 1.5.1 = #148 (STT timing reaches devices, HANDOFF-announced as "next release build") + the save-path robustness fix; everything else since v1.5.0 rides along unchanged (:analyzer CLI, harness removal, :core extraction). A PATCH, not a minor bump — no user-visible feature was added on the app side.
- **#150 is NOT a blocker for the release** (owner's instruction when choosing "triage #150 first"): triaged, not reproducible on OxygenOS, left OPEN pending the reporter.
- **Save-path robustness (the #150 finding that DID warrant code):** `saveAndClose()` had seven silent early returns; the offending field can be off-screen (per-app wrap width at the bottom of the list), so "Save and Back does nothing" was a plausible UI reading. Owner decision: every abort names the failed check in a TOAST as well as the red field error, and appends a `settings-save-aborted` record to `logs/settings.json` (the adb-readable rotating log via `RotatingJsonLogger`, base name `settings`) plus one logcat line. Rationale: the next bug report of this class self-diagnoses without a round-trip.
- **Provider-write ordering is a diagnostic FACT, not a design goal:** the provider config is written BEFORE the `wrap-width`/`fragment-seconds` checks but AFTER all provider checks — so "config empty after restart" can only mean an EARLY abort (or lost prefs), never a late one. Recorded so future triage does not re-derive it.
- **The toast carries the check key** (`R.string.settings_save_blocked`, `%1$s` = key like `stt-model-not-in-list`) — deliberately technical: it is what a reporter quotes back, and the log line uses the same string.

## 2026-10-14: v1.4.1 patch release (10401) — same-day re-ship after the v1.4.0 regression
- **Trigger (owner directive):** v1.4.0 shipped a gross regression — the #133 auto-switch-back teardown salvaged the already-delivered text ("Diktierung verworfen" toast + clipboard overwrite). #138 fixed it on main the same day (`d0e7dbe`); the owner ordered a fast patch so both Play AND F-Droid pick up the fix: **1.4.1 / versionCode 10401** one day after the minor.
- **Release shape (#140):** bump commit `805c732` (version + patch whatsnew, 418 chars — under the 500 limit by design), annotated tag `v1.4.1` pushed SEPARATELY (established pattern). Scope since v1.4.0: #138 (user-facing), #139 harness CI (not user-facing), docs.
- **Verification done UP FRONT this time:** the Play-upload step's conclusion checked directly (`success`) AND the log grepped for `Successfully committed 16065703470121614937` (alpha edit id) — the #137 silent-failure incident is now a standard release checklist item, not a post-mortem.
- **GitHub release assets verified:** `app-release.aab` (1.9 MB, release.yml) + `polished-recognition.apk` (2.4 MB, fdroid-apk.yml). Ship notices on #138 and #139 (the only issue-referencing commits since v1.4.0).

## 2026-10-15: #147 — deployment rule corrected: local `gradlew installRelease` on USB hosts; "keyless/signing" facts were claw-only

- **Provenance correction (owner, binding):** the 2026-10-14 rule "deployments exclusively via CI release downloads" was an agent overgeneralization of the owner's one-time statement *"I have currently *only* github actions available to install an apk"* — a capability statement made from the headless VPS, never a standing deployment policy.
- **Verified signing facts (think, 2026-10-15):** `app/release.keystore` (PKCS12, 2740 B) and the root `keystore.properties` (`storeFile`/`storePassword`/`keyAlias`/`keyPassword`) EXIST in the think working tree; a local `./gradlew assembleRelease` signs with this keystore (the `if (releaseKeystore.exists() && storePassword != null)` branch in app/build.gradle.kts). PROOF of key equality with CI: the locally built 1.5.0/10500 APK installed in-place (`adb install -r`) over the CI-signed harness-1 APK — Android rejects foreign signatures on update, so local key == CI `RELEASE_KEYSTORE` key. The 2026-10-14 claim "claw AND think hold NO signing keys — local builds are UNSIGNED" was verified on claw only and is WRONG for think.
- **USB-host deployment rule (owner, binding):** on hosts with physical USB devices attached — `think`, `dell`, `elite` — build and install locally: `ANDROID_SERIAL=<serial> ./gradlew installRelease` (pin the serial when several devices are attached; a device stays in-place-upgraded, config preserved). On headless hosts (e.g. `claw`) there is no USB → CI release downloads remain the only install path there.
- **Agent rule (owner, binding):** the agent determines its own host itself (`hostname`) before device work — the hostname decides the deployment path; no guessing, no asking the owner where "we" are. Host labeling of commands (`think:` / `claw:`) stays binding.


## 2026-10-14: v1.4.0 minor release (10400) — Play whatsnew overrun recovered WITHOUT moving the tag
- **Release shape (#137):** minor bump 1.3.6 → **1.4.0** / versionCode **10400** (owner directive "minor release"; scheme = `major*10000 + minor*100 + patch`). Bump commit `f6044f8` (version + whatsnew), tag `v1.4.0` annotated and pushed SEPARATELY (same-push tags can miss release.yml — established pattern). Scope since v1.3.6: the whole fragment-pipeline era (#116–#129), #133 auto-switch-after-send, #134 different-field fresh start, #135/#136 disk-spooled capture (OOM fix). Ship-notice comments posted on all 23 issues referenced since v1.3.6 — CLOSED ones included (owner request), OPEN ones left open with their remaining work named.
- **Incident:** release.yml went GREEN but the Play alpha upload FAILED silently (`continue-on-error: true`) — the en-GB whatsnew was **529 chars vs Play's 500-char limit** ("The release created has notes in language en-GB with length 529, which is too long (max: 500)"). GitHub release assets (AAB + APK) were fine; only the Play upload was missing. Found by finally grepping the upload step's log per the standing PITFALL.
- **Recovery decision — do NOT force-move the tag:** the tag had been public for ~1 day and fdroidbot may already have queued/built it (PITFALL: never force-move a tag F-Droid may have built). Instead: (1) trim the whatsnew to **487 chars** (issue refs dropped) and commit on `main` (`8e2b966`); (2) a TEMPORARY `.github/workflows/play-reupload.yml` (workflow_dispatch) downloaded the ALREADY-RELEASED `v1.4.0` `app-release.aab` from the GitHub release and re-uploaded it with the fixed `whatsNewDirectory`; (3) verified `Successfully committed 03948756826535750989` (edit id, alpha, status completed); (4) deleted the workflow file (`0956228`). No rebuild — the AAB was signed by CI with the upload keystore and whatsnew is not packaged into the AAB.
- **Watch:** F-Droid pickup of 1.4.0 (`AutoUpdateMode: Version`, ~3–5 days after the tag); the owner's on-device checks from HANDOFF ride on whatever build is installed.

## 2026-10-05: The build pins a Java 21 toolchain; the pre-push hook is required (#107)
- **Choice**: `app/build.gradle.kts` declares `java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }`, so compile and test tasks run on a JDK 21 regardless of the host's default `java`. `AGENTS.md` marks the `pre-push` hook (`scripts/pre-push`) as **required** and documents activating it; `PITFALLS.md` records both gotchas.
- **Reason**: The host's default JDK had moved to 25; Gradle uses the JDK it runs on, and MockK 1.14.4's bundled ASM cannot read Java 25 bytecode, so 143/292 tests failed with `Unsupported class file major version 69` while the suite is green on JDK 21. The fix belongs in the build config (persisted), not in a per-agent workaround.
- **Trade-off**: A JDK 21 must be **installed** and is auto-detected (Gradle does not download one; no toolchain resolver was added to keep F-Droid's build offline). CI already provides Temurin 21 in every workflow.

## 2026-10-05: GitHub Pages renders repo Markdown with URL rewriting; landing page overhaul (#106)
- **Choice**: `docs/index.html` keeps fetching README/INSTALLATION/PRIVACY from `raw.githubusercontent.com` and rendering with `marked`, but (a) rewrites image `src="docs/..."` → `src="..."` and (b) turns relative document links into SPA tab switches (for the three known docs) or GitHub-blob links (otherwise). The page gets a hero (screenshot + CTA), a sticky responsive nav with a real **Help** link, an auto-generated table of contents (GitHub-style heading slugs), and typography/dark-mode polish. The unused Cayman theme was removed from `docs/_config.yml`.
- **Reason**: The site is served from `docs/`, so the README's repo-root-relative paths (`docs/img/...`, `INSTALLATION.md`) 404'd on the page — every screenshot showed as a broken-image icon, which is what made the page look broken.
- **Trade-off**: The URL rewriting is a client-side string/attribute fix tied to the current README conventions; a future move of the docs root would require revisiting it.

## 2026-10-01: Mastodon opens as a two-toot thread; the demo GIF is described in the toot body (#74)
- **Choice**: The Mastodon draft (`docs/marketing/mastodon.md`) is a **two-toot thread** — toot 1 carries `docs/img/demo.gif` plus the pitch, toot 2 replies with the Play-alpha two-step + GitHub issues. The GIF is now also **described in the toot body**, not only attached with alt text.
- **Reason**: Adding the GIF description, the demo model, and the owner's daily use pushed a single toot past the 500-character limit; moving the CTA to a reply keeps the demo post tight. A GIF that carries the whole pitch should be legible without opening it.
- **Rules**: The ongoing copy rules this implies (exact provider/model IDs, the canonical demo description, thread-vs-single, re-checking external claims) live in `CONVENTIONS.md ## Marketing (#74)`.

## 2026-10-01: F-Droid forum dropped as a launch channel; Mastodon opens the wave (#74)
- **Choice**: The F-Droid-forum draft is removed (`docs/marketing/f-droid-forum.md` deleted). The community wave runs **Mastodon first**, then r/fossdroid, r/degoogle, r/selfhosted, and kuketz (DE, second wave), spaced 1–2 days apart.
- **Reason**: The forum's pinned moderator notice states app **advertising is not allowed** — it is for F-Droid-related apps/issues only, and app submissions are discussed in **GitLab (MR/RFP)**, not the forum. The app is already included on F-Droid with no open MR, so a launch thread would violate the rules and serve no purpose.
- **Also**: The same notice explicitly criticises AI-written posts. The drafts are a **factual scaffold only** — the owner rewrites each in his own voice before posting.

## 2026-10-01: Community posts are version-free; alpha onboarding is canonical (#74)
- **Choice**: The community posts in `docs/marketing/` name **no app version** — they link the F-Droid page instead. The Google Group *welcome message* and the **two-step Play-alpha tester instructions** live in a single canonical file `docs/marketing/alpha-welcome.md`; every draft references it and quotes the two-step block verbatim. Alpha-group posting is restricted to owners/managers (broadcast channel); testers' feedback channel is GitHub issues.
- **Reason**: A hard-coded version in a post goes stale immediately — F-Droid serves a version only ~3–5 days after its `v*` tag (and the current F-Droid page is what matters, not the newest tag). The F-Droid link is stable, so version-free copy cannot rot. One canonical onboarding text prevents the welcome message and the six posts from drifting apart.
- **Also**: The 1.3.3-vs-1.3.4 status is context for us only, never post content.

## 2026-10-01: Release v1.3.4 (10304) prepared — bump commit references #102, no release issue
- **Choice**: Bump `versionCode 10303 → 10304` / `versionName 1.3.3 → 1.3.4` (`fee52fe`) with a `whatsnew-en-GB` entry describing the per-app line-wrap (#100/#102). The commit references **#102** directly; the owner opted against a dedicated release-tracking issue. The `v1.3.4` tag is pushed separately on the owner's go-ahead.
- **Reason**: Keeps the established pattern (bump commit + whatsnew, tag pushed separately to trigger `release.yml`/`fdroid-apk.yml`/`build.yml`) without adding issue overhead. Play-alpha testers receive the release automatically; F-Droid picks it up later via `AutoUpdateMode: Version`.

## 2026-09-24: v1.3.3 (10303) — UI-fix release carrying the dark demo GIF to the listings (#98)
- **Choice**: Patch release `10303`/`1.3.3` (commit `377e4a2`, whatsnew "Cleaner voice bar — removed a redundant divider next to the recording timer (#97)"), tag `v1.3.3` pushed **separately**. Sub-issue #98 of #74. release.yml (Play alpha) + fdroid-apk.yml + build.yml green; GitHub assets AAB + APK.
- **Reason**: The only app-facing change since v1.3.2 is #97, but the release's real purpose is to put the dark `docs/img/demo.gif` (#96) into a **built tag** so F-Droid/Play read it as listing metadata (fastlane reads from the built tag). Owner confirmed the accumulated UI already justifies v1.3.3; #91 (v1.3.1 watch) was closed as superseded.
- **Tradeoff**: Minimal user-visible delta for a version bump; justified by the listing/demo asset delivery. **Next work is marketing, not code** — #74 Phase 1 (community wave) is the active epic.

## 2026-09-24: demo.gif re-recorded on a dark background (#96)
- **Choice**: `docs/img/demo.gif` re-recorded on **OnePlus Notes** (black) instead of Jota (white) per owner feedback. Clip ≈12 s: starts at recording 0:02 → flush → speak → send → "Transcribing (STT)…"/"Polishing (LLM)…" → polished text + ~2.8 s hold. 540×1200, 64 colours, 659 KB, commit `3391528`. Fastlane untouched (the GIF is README-only).
- **Reason**: The white Jota backdrop clashed with the dark app look; OnePlus Notes matches the original v1.3.0 asset style.
- **Tradeoff**: The scrcpy raw was VFR → normalized to CFR (`ffmpeg -vf fps=30 -c:v libx264`) before trimming, else `fps`-filter sampling drifted by seconds; the ~27 s dead pause and a trailing Telegram chat overlay were cut. The raw was kept until sign-off, then deleted. **Tag/bump deferred by owner** — more UI work comes first in a later session; only then Tag v1.3.3 (do NOT tag now).

## 2026-09-24: v1.3.2 (10302) — listing-asset refresh + feature graphic (#94)
- **Choice**: Patch bump of the same day's #95 icon work, used as the vehicle for the listing refresh (F-Droid reads fastlane only from a built tag). New assets: 3 screenshots of the post-#90/#92/#95 UI into `docs/img/` **and** `fastlane/.../phoneScreenshots/` (byte-identical, same names), re-recorded `docs/img/demo.gif`, added `fastlane/.../images/featureGraphic.png` (1024×500, **verbatim copy** of `distribution/play-store-feature-graphic.png` per owner decision). `whatsnew-en-GB` reduced to the single #95 bullet. Commits `25a009e` (assets) + `552cb70` (bump+whatsnew), tag `v1.3.2` pushed separately.
- **Reason**: F-Droid's live listing was still v1.3.0-era (pre-#90/#92) and had no feature graphic; the assets must ride a fresh built tag. No fdroiddata MR — screenshots must not go there.
- **Tradeoff**: The demo GIF was captured live on the OnePlus with the owner dictating (scrcpy). First take was unusable (Telegram chat notification overlaid the recording — the same phone hosts the agent-session bridge) and was discarded; a second take succeeded. The raw mp4 was deleted before the owner's trim request, so the "cut first 5 s" edit was re-encoded GIF→GIF (quality held, flat UI). Verified: `release.yml` green (Play alpha edit `07956435961582591479`, versionCode 10302), `fdroid-apk.yml` green, `build.yml` green, GitHub release AAB+APK present.

## 2026-09-20: build.yml publishes signed installable APKs (#82)
- **Choice**: `build.yml` decodes `RELEASE_KEYSTORE` + `RELEASE_*` env vars (same pattern as `fdroid-apk.yml`), so every master push publishes a signed `app-release.apk` in the `build-*` release (verified: build-287, v2 scheme, release-key cert `62f9d7b0…`). Supersedes the unsigned era — `app-release-unsigned.apk` no longer exists as an output.
- **Reason**: Owner decision — Peter (#82) needs an installable GitHub test build, and the unsigned APK could never be installed (its "install via ADB" release note was a lie). Play (`release.yml`, own upload key) and F-Droid (`fdroid-apk.yml`, own path) are independent and unaffected.
- **Tradeoff**: CI APKs carry the F-Droid release key — upgrade-compatible with F-Droid, but NOT with Play-track builds (different production signature): switching sources needs an uninstall first. Commit `18bd2c3`.

## 2026-09-20: v1.3.0 (10300) listing-assets release ships #84 + #88 (#74)
- **Choice**: Minor bump (not patch) per owner 2026-09-14 — listing milestone warrants visibility. Ships: fastlane `images/` (icon 512 + 3 live OnePlus phoneScreenshots 1080×2400), full_description rewrite (IME-first, Gboard warning as own paragraph, BYOK), whatsnew-en-GB (#88 hints, #84 retry-preserved dictation, #74 F-Droid/group). Screenshots: owner opened screens, agent shot via adb (`f6de166c` reachable from agent host — second time after 2026-09-18; still do not assume persistence). Dark-mode IME shot accepted by owner over light-mode retake; shot-2 "scrolled-down" call corrected via layout order (Processing→Prompts→LLM→STT→About). Commits `25140f4` (assets) + `8138990` (bump); tag `v1.3.0` pushed separately (same-push tags can miss release.yml).
- **Reason**: F-Droid reads fastlane from the built tag — assets had to land before the tag. #84/#88 were implemented post-1.2.4-tag, so 1.3.0 is their ship vehicle.
- **Tradeoff**: 3 screenshots (not 2) — extra providers frame added mid-session; README table went 2→3 thumbs. #89's 1.2.4 F-Droid pickup likely superseded (bot serves newest).

## 2026-09-20: Play alpha via Google Group self-join; F-Droid first in install docs (#74)
- **Choice**: Tester onboarding is Group self-join (`polished-recognition-alpha@googlegroups.com`, "Anyone can join", attached to the alpha track) — replaces the manual email-add flow in INSTALLATION.md + README. Install docs now order F-Droid first (badge + package link) and Play closed-testing second (group join → same-account opt-in → store install, with 14-day stay-opted-in note). Opt-in page verified live via screenshot ("Become a tester" renders with icon + GitHub-issues/group feedback channels).
- **Reason**: Owner decisions 2026-09-07 (#74) — no manual Gmail collection; 20–30 tester buffer for the 12×14-day production gate. F-Droid-first matches the launch narrative (F-Droid merged, Play still in closed testing).
- **Tradeoff**: No second-account self-test possible (owner has one Google account) — first external tester doubles as the flow canary; docs carry self-diagnosis notes (same account, Member-not-Pending). Commit `4623642`, docs-only, pre-push suite green.

## 2026-09-19: v1.2.4 (10204) patch release ships features; v1.3.0 stays reserved for listing assets (#89, watch open)
- **Choice**: Owner decision — feature changes since v1.2.3 (#71 REC counter, #81 line-wrap, #83 rotation-proof session, #86 flush button, #87 sine blink) ship as **patch v1.2.4 (10204)**; v1.3.0 stays reserved for the #74 listing-assets release (fastlane images/description not ready). Play target: alpha track (same as 1.2.2/1.2.3; production still gated on 12 testers × 14 days). Release notes via `whatsnew-en-GB` only (EN-only precedent, #70).
- **CI fix in the same push (`1ced0c8`)**: `android-actions/setup-android@v3` gets `packages: platform-tools` explicitly in `release.yml` + `fdroid-apk.yml` — Google removed the legacy `tools` package from the SDK repository manifest (android-actions/setup-android#537, broke GitHub Android CI ~2026-09-14). Tag `v1.2.4` force-moved onto the fix commit before anything was published (tag-triggered workflows use the workflow file from the tag).
- **Verification**: local tests + `assembleRelease` green; `release.yml` green (Play upload edit `02449760292536382042` committed: alpha, status completed, en-GB whatsnew attached); `fdroid-apk.yml` green (reproducible APK attached); GitHub release assets (AAB + APK) verified via API. Live Play-API check left to owner — `scripts/query-play-console.py` needs the service-account JSON, which is GPG-encrypted with the owner's key (no secret key on the agent host); upload success evidenced by the CI "Successfully committed <edit-id>" log line.
- **F-Droid**: package page serves 1.2.3 (fdroidbot pickup confirmed working); v1.2.4 pickup is an automatic, non-blocking watch item on #89.

## 2026-09-16: #78 closed as shipped; 1.2.3 F-Droid pickup left to untracked auto-update
- **Choice**: Closed #78 (v1.2.3 patch release) per owner as implemented — bump `10203`/`1.2.3`, tag `v1.2.3`, both workflows green, Play alpha verified live (1.2.3/10203, status=completed). F-Droid still served 1.2.2 on 2026-09-16; the 1.2.3 pickup happens via fdroidbot auto-update with no manual step, so no watch issue remains — reopen only if the pickup stalls.
- **Reason**: The issue's only open item was the F-Droid close-watch; everything actionable is done and verified. Keeping a tracking issue for a fully automatic bot run adds no value.
- **Tradeoff**: No notification fires when 1.2.3 goes live on F-Droid — discovery is manual (f-droid.org package page) or via the next release's routine check.

## 2026-09-11: v1.2.2 ships without listing assets
- Moved to HISTORY.md — the "listing release becomes v1.2.3" target was retargeted to **v1.3.0** on 2026-09-14 (#74); see the entry below.

## 2026-09-14: v1.2.3 is a patch for #77; listing assets become v1.3.0 (#78)
- **Choice**: Released v1.2.3 (versionCode 10203) as a pure patch to ship the #77 opaque-IME fix. The listing-assets release (fastlane `images/icon.png` + `phoneScreenshots/`, `full_description.txt` rewrite, README/INSTALLATION F-Droid badge) is retargeted from v1.2.3 to a **minor v1.3.0** release tracked in #74.
- **Reason**: Owner decision 2026-09-14 — ship the pulse-contrast fix immediately without bundling the larger listing/marketing work; a listing milestone warrants a visible minor bump rather than another patch.
- **Considered**: Bundling the listing assets into v1.2.3 (rejected — delays the fix; fastlane assets need their own built tag anyway); calling the listing release v1.2.4 (rejected — owner wants a minor bump to signal the listing/marketing milestone).
- **Tradeoff**: v1.2.2 and v1.2.3 reach F-Droid without listing assets; because the v1.2.3 tag landed before fdroidbot's next run, F-Droid will skip 1.2.2 and serve 1.2.3 directly. #76 (v1.2.2 watch) was closed as superseded by #78.

## 2026-09-14: v* releases are never pruned (F-Droid Binaries) (#79/#80)
- **Choice**: `scripts/cleanup-github-assets.sh` prunes only Actions artifacts and `build-*` releases/tags (newest 7). `v*` releases (release page **and** git tag) are **never** auto-pruned. Reverses #79's initial `v*`-page pruning to 7.
- **Reason**: fdroiddata sets `Binaries: https://github.com/georgernstgraf/polished-recognition/releases/download/v%v/polished-recognition.apk` — a **per-version** URL ("This url must be versioned and can be calculated from the versionName and versionCode", F-Droid *Build Metadata Reference*). fdroidbot adds a `Builds:` entry per version and does not remove old ones, so each version's APK must stay reachable for F-Droid's reproducible-build verification / upstream-signed publishing (`Binaries:` + `AllowedAPKSigningKeys`). Ecosystem evidence (fdroiddata apps whose `Binaries:` point at GitHub releases): networksurvey **84** releases / **22** `Builds:` entries, Linthra 62, displaymirror 34, pixelix 28, valet 26, Alibi 12, CalcYou 11 — **none** has a release-pruning workflow. F-Droid itself also retains versions (`ArchivePolicy` default 3 moves older APKs to the archive repo, never deletes).
- **Considered**: keep newest 7 `v*` pages (#79 — rejected: would 404 old `Binaries:` URLs); raise the count to 20 (rejected: still a future 404 with no benefit; `v*` assets are ~1.4 MB each, while the Actions artifacts were the real storage hog that #79 targeted).
- **Tradeoff**: A few MB of `v*` release assets are retained indefinitely; the #79 retroactive deletions of the `v0.1.0`/`v1.0.0` pages were harmless (no APK asset, not in `Builds:`). `build-*` release/tag pruning is unaffected — F-Droid reads only `v*` tags and `v*` assets.

## 2026-09-11: No manual fdroiddata MR for version updates (AutoUpdateMode) (#76)
- **Choice**: Rely on F-Droid's fdroidbot automatic update (metadata has `AutoUpdateMode: Version` + `UpdateCheckMode: Tags ^v` reading versionCode/versionName from `app/build.gradle.kts`); no manual "Add 1.2.2" MR.
- **Reason**: The manual MR (worktree pattern per DECISIONS 2026-06-09) was required for the 1.2.1 **initial inclusion** (MR !40029). Updates are auto-detected; owner has no time pressure. #76 closes only when 1.2.2 is live on both platforms, so the watch is part of the issue.
- **Considered**: Manual MR via `~/repos/schurlix/fdroiddata-mr-*` worktree (faster but unnecessary effort).
- **Tradeoff**: Publication timing depends on the bot's periodic run — potentially hours–days; version-bump commits must keep the `UpdateCheckData` regex format intact.

## 2026-05-29: Kotlin 2.1.20 Upgrade
- **Choice**: Upgrade from Kotlin 1.9.22 to 2.1.20
- **Reason**: Test dependencies (Robolectric, MockK) transitively pull kotlin-stdlib 2.1.20 which is incompatible with Kotlin 1.9.x compiler metadata format. Upgrade was required for compilation.
- **Considered**: Pinning stdlib to 1.9.x (complex, fragile, Gradle resolution conflicts)
- **Tradeoff**: Kotlin 2.x has stricter parameter handling (named args required when default params at front of constructor).

## 2026-05-30: Disable `isShrinkResources`
- **Choice**: Set `isShrinkResources = false` for release builds
- **Reason**: Resource shrinker removed views from layouts that R8 couldn't trace as used, causing `findViewById` to return null for seemingly-referenced views. Disabling it adds ~50KB to APK size but eliminates a class of release-only layout bugs
- **Considered**: `tools:keep` in layout XML, resource keep rules (fragile, per-view)
- **Tradeoff**: Negligible APK size increase (~50KB)

## 2026-06-01: Always install release builds
- **Choice**: Always use `./gradlew installRelease` for deployment. Debug build uses `applicationIdSuffix = ".debug"` → separate app ID that won't match the `voice_recognition_service` system setting
- **Reason**: The debug APK has a different application ID and cannot function as the voice input provider. Release build signs with `signingConfigs.debug` so it installs without extra setup
- **Considered**: Debug build for development (breaks voice input testing)
- **Tradeoff**: Slower install due to R8 minification. Adding extra install target just for testing voice input

## 2026-06-02: GitHub Pages for Privacy Policy hosting
- **Choice**: Host Privacy Policy at `public_html/` on GitHub Pages (`georgernstgraf.github.io/polished-recognition`)
- **Reason**: Google Play requires a publicly accessible Privacy Policy URL for apps with sensitive permissions (RECORD_AUDIO, INTERNET). GitHub Pages is free, version-controlled alongside the code, and requires no external hosting.
- **Considered**: Separate privacy policy service (cost), raw.github.com link (plain text, no formatting)
- **Tradeoff**: Policy is tied to the repo — if the repo is made private or deleted, the policy URL breaks. Jekyll renders markdown to HTML automatically.

## 2026-06-02: Upload keystore for Google Play App Signing
- **Choice**: Generate a dedicated `upload.keystore` (alias: `upload`) for local signing before upload. Google Play manages the production signing key.
- **Reason**: Google Play App Signing is the recommended approach — Google holds the production key, the developer only uses an upload key. If the upload key is lost, it can be replaced via the Play Console (unlike a self-managed production key).
- **Considered**: Self-managed production keystore (irrecoverable if lost)
- **Tradeoff**: Requires internet to sign on Google's servers during distribution. Upload key must still be backed up.

## 2026-06-02: CI debug keystore synchronization via GitHub Secrets
- **Choice**: Export local `~/.android/debug.keystore` as base64 and store it (plus storePassword, keyAlias, keyPassword) in GitHub repository secrets. CI workflow decodes the keystore into `~/.android/debug.keystore` before running `assembleRelease`.
- **Reason**: Local and CI builds had different debug keystores, causing `INSTALL_FAILED_UPDATE_INCOMPATIBLE` when installing CI-built APKs over locally-installed ones. No changes to `build.gradle.kts` required — `signingConfigs.getByName("debug")` on CI finds the same keystore as locally.
- **Considered**: Creating a proper release keystore with signingConfigs.create("release") (cleaner but requires build.gradle.kts change), standard Android debug keystore on CI (different key → signature mismatch)
- **Tradeoff**: Debug keystore passwords are public (`android`/`androiddebugkey`) — no real signature security. Acceptable for development builds. For production signing, a proper release keystore should be created.

## 2026-06-03: CI-only signing (no Gradle signing config) [SUPERSEDED]
- Moved to HISTORY.md — the CI-only rule was replaced the same day by RELEASE_KEYSTORE-based signing.

## 2026-06-03: Restore signing config with RELEASE_KEYSTORE
- **Choice**: Add `signingConfigs.release` back to `app/build.gradle.kts` reading `app/release.keystore` with `RELEASE_*` env var fallback. Restore CI to decode `RELEASE_KEYSTORE` secret and build with `RELEASE_*` env vars.
- **Reason**: Removing the signing config broke `installRelease` (task doesn't exist without signing config on release type). CI was also generating a fresh keytool keystore per run, producing different signatures than local builds. The old approach (decode secret + env vars) worked and produced consistent signatures.
- **Considered**: Keeping CI-only signing and adding `signingConfig = signingConfigs.debug` for local use only (inconsistent approach)
- **Tradeoff**: `app/release.keystore` must exist locally and as `RELEASE_KEYSTORE` secret in GitHub. Both are copies of `~/.android/debug.keystore`.

## 2026-06-04: Upgrade to AGP 9.1.1, Java 21, API 36
- **Choice**: Upgrade AGP from 8.7.3 to 9.1.1, Gradle from 8.9 to 9.5.1, compileSdk/targetSdk from 34 to 36, Java from 17 to 21. Remove Kotlin plugin (AGP 9.x has built-in Kotlin support).
- **Reason**: Play Store requires targetSdk ≥ 35 for new submissions. Zazentimer already uses AGP 9.1.1 + API 36 + Java 21 successfully.
- **Considered**: Targeting only API 35 (AGP 8.7.3 supports it, smaller change)
- **Tradeoff**: AGP 9.x drops the `org.jetbrains.kotlin.android` plugin — `kotlinOptions {}` block no longer available. JVM target derived from `compileOptions`.

## 2026-06-04: Internal track for CI releases (production blocked)
- **Choice**: Change `release.yml` from `tracks: production` to `tracks: internal` with `status: completed`.
- **Reason**: Production track has precondition checks (Content Rating, Data Safety, App Signing) that block commits. Internal track accepts `completed` releases without precondition validation.
- **Considered**: Keeping `status: draft` on production (still fails precondition checks)
- **Tradeoff**: Releases go live on internal testing immediately. Must manually switch back to production when preconditions are resolved.

## 2026-06-04: Direct Play Console API for debugging, GitHub Action for releases
- **Choice**: Use `scripts/upload-aab.py` for testing and debugging uploads locally. Keep `r0adkll/upload-google-play` for CI release automation.
- **Reason**: The GitHub Action returns opaque "Precondition check failed" with no details. The direct API gives exact error messages. Local API calls confirmed internal track works.
- **Considered**: Replacing the GitHub Action entirely with the Python script in CI
- **Tradeoff**: Two code paths for upload (one local, one CI). The Python script exists only for debugging; CI still uses the action.

## 2026-06-04: PNG-based launcher icon (VectorDrawable limitations)
- **Choice**: Replace the flat white-gold VectorDrawable launcher foreground with a `<bitmap>` drawable referencing a high-resolution PNG rendered from `distribution/play-store-icon.svg`.
- **Reason**: Android VectorDrawable (`<vector>`) does not support `<filter>`, `<pattern>`, `<clipPath>`, or `<feDropShadow>`. The high-quality SVG uses all of these for chrome gradients, mesh grille, and gold glow effects.
- **Considered**: Simplifying the SVG to remove filters/patterns (loses visual quality), keeping the flat vector (user rejected as "rudimentary")
- **Tradeoff**: PNGs are resolution-dependent. The source SVG in `distribution/` is the editable source if resolution changes are needed.

## 2026-06-09: F-Droid metadata in fastlane/ structure
- **Choice**: Store app description (title, short_description, full_description) in `fastlane/metadata/android/en-US/` in the main repo, and keep only build configuration in `fdroid/com.georgernstgraf.polishedrecognition.yml`
- **Reason**: F-Droid now requires upstream repos to contain fastlane metadata. The metadata YAML in `fdroiddata` should not contain Description — it's pulled from the upstream repo.
- **Considered**: Triple-T structure (same result, fastlane is more common)
- **Tradeoff**: Two files for store listing (fastlane) vs one YAML field. Updates require changes in our repo, not just the MR.

## 2026-06-09: fdroiddata worktrees in ~/repos/schurlix/
- **Choice**: Store the fdroiddata fork at `~/repos/schurlix/fdroiddata/` (GitLab user namespace) with git worktrees for each active MR under `~/repos/schurlix/fdroiddata-mr-<name>/`
- **Reason**: Avoids re-cloning the 76k-file repo for each MR operation. Worktrees share the `.git` object database. Fork is under `schurlix` (GitLab user) not `georgernstgraf` (GitHub user).
- **Considered**: /tmp clones (slow, ephemeral), single worktree in project directory
- **Tradeoff**: Worktrees must be manually cleaned up after MR merge. The fork is shallow (`--depth 1`) — full history requires separate `git fetch` for CI.

## 2026-06-09: glab for GitLab CLI access
- **Choice**: Use `glab` (GitLab CLI) for all GitLab operations (fork, branch, MR creation). Token stored in `~/.config/glab-cli/config.yml`.
- **Reason**: GitLab API via curl is verbose and error-prone. `glab` handles authentication and API calls consistently.
- **Considered**: Direct API calls via curl (used for MR description update), plain Git
- **Tradeoff**: Requires binary installation (downloaded from GitLab releases). The CLI's default MR creation creates intra-fork MRs; cross-project MRs need explicit API call with `source_project_id`.

## 2026-06-12: GitHub Actions build-* release cleanup filter
- **Choice**: Add `grep '^build-'` to the cleanup pipeline in both `build.yml` and `release.yml` so only `build-*` releases are counted/deleted (v* releases are excluded)
- **Reason**: The existing `build.yml` cleanup listed ALL releases and could accidentally delete `v*` Play Store release tags. `release.yml` had no cleanup at all, allowing build releases to accumulate.
- **Considered**: Separate `gh` list filtering by tag prefix (not supported by `gh release list`)
- **Tradeoff**: Pipeline now depends on `grep`. `gh release list --limit 100` is the API cap — works for repos with <100 releases.

## 2026-06-15: VERSION_DISPLAY + About section in Settings
- **Choice**: Added `GitHashSource` and `CommitCountSource` Gradle `ValueSource` classes (identical to zazentimer) generating `BuildConfig.GIT_HASH` and `BuildConfig.VERSION_DISPLAY`. Added about section at bottom of `SettingsActivity` showing version, commit hash, and the setup guide text. Removed the info button from `VoiceRecognitionActivity` (its content moved to settings).
- **Reason**: Users need to see the installed version for bug reports. The setup guide belongs in the configuration screen, not on the recording overlay. Removing the info button declutters the recording screen.
- **Considered**: Keeping info button on recording screen (redundant after settings about section)
- **Tradeoff**: Users must open Settings to find the README link and credits. Recording screen is cleaner with 3 buttons (cancel/pause-resume/stop) + settings gear.

## 2026-06-09: Remove signingConfigs.release for F-Droid [SUPERSEDED]
- Moved to HISTORY.md — #30 replaced the removal with a file-existence-guarded signingConfig, restoring local installRelease without disturbing F-Droid/CI.

## 2026-06-16: Conditional signingConfig (file-existence guarded)
- **Choice**: Define `signingConfigs.release` and assign `release.signingConfig` in `app/build.gradle.kts` only when `file("release.keystore").exists()`.
- **Reason**: Reconciles three conflicting requirements: (a) local `./gradlew installRelease` needs a signed release variant or AGP won't generate the install task (PITFALL #39); (b) `build.yml` and F-Droid expect unsigned `app-release-unsigned.apk`; (c) `release.yml` signs the AAB via `-Pandroid.injected.signing.*` independently. The keystore is gitignored, so it exists only on the dev machine and is absent in all CI/F-Droid environments — the `exists()` guard makes signing active locally and inert elsewhere.
- **Considered**: Command-line `-Pandroid.injected.signing.*` per local invocation (works but loses the one-command `installRelease` workflow documented in AGENTS.md), unconditional `signingConfigs` (breaks F-Droid — missing keystore file in their container).
- **Tradeoff**: Local `assembleRelease` now yields `app-release.apk` (signed) instead of `-unsigned`; harmless locally, and CI/F-Droid are unaffected (keystore absent → unsigned).

## 2026-06-27: Release 1.1.0 (v1.1.0)
- **Choice**: Shipped 1.1.0 (versionCode 10100; scheme `M*10000 + m*100 + p`). Bundle since v1.0.1: single editable System Prompt + Target Language Clause (#37/#39), whitespace trimming of STT input and final output (#38), rotating request/response JSON logging (#40/#41), build/dev housekeeping (#42).
- **Docs**: `PRIVACY-POLICY.md` updated to disclose the on-device diagnostic logs (rotating JSON of prompts/transcripts/provider responses; app-private; never transmitted to the developer) — this also requires a matching **Play Console Data Safety** form update (manual, not in-repo). Play "What's new" lives in `distribution/whatsnew/whatsnew-en-GB` (≤500 chars).
- **Distribution**: tag `v1.1.0` → `release.yml` builds the signed AAB → Play **alpha** track; F-Droid auto-updates via `AutoUpdateMode: Version` + `UpdateCheckMode: Tags` (no `UpdateCheckData`).
- **Known**: `KEY_TRANSLATE`/JSON `"translate"` and the renamed prompt placeholders are NOT migrated across versions — a saved (pre-`*_clause`) system prompt will leak old placeholder tokens until "Restore all prompts to default" (declined to fix in #43; left as-is).

## 2026-06-27: F-Droid MR !40029 metadata fixes (subdir/output/UpdateCheckData)
- **Choice**: Applied maintainer `linsui`'s (re-requested) review feedback — set `subdir: app`, removed `output:`, removed `UpdateCheckData:` in fdroiddata commit `a3347eab` (MR branch `add-polished-recognition`). Build block is now `subdir: app` + `gradle: [yes]` only; `AutoUpdateMode: Version` + `UpdateCheckMode: Tags` with no `UpdateCheckData`.
- **Reason**: With `subdir` set, `output:` globs a double path and is redundant (fdroidserver auto-detects the APK under `<subdir>/build/outputs/apk/release/`); with `subdir: app` the default tag-check reads `app/build.gradle.kts`, so `UpdateCheckData` is also redundant. These are the standard fdroidserver conventions.
- **Verification**: Installed fdroidserver 2.4.5 in a venv and verified locally before pushing — `fdroid rewritemeta` (canonical form), `fdroid lint` (clean), `fdroid checkupdates` (detects 1.1.0/10100 without `UpdateCheckData`), and a full `fdroid build com.georgernstgraf.polishedrecognition:100` (succeeds; APK auto-detected). Required local toolchain shims (gradlew-fdroid + JDK 21 + ANDROID_HOME) documented in PITFALLS.md — these are fdroidserver-version gaps, not metadata issues.
- **Scope/Play Store safety**: metadata-only edit in the fdroiddata fork (separate repo); zero changes to `app/build.gradle.kts`, signing config, `release.yml`, or tags → no Play Store impact. Also decided to STOP mirroring the metadata yml into this repo (it caused a stale, obfuscated "source of truth"); the mirror is removed (see ARCHITECTURE.md).

## 2026-06-28: Reproducible F-Droid builds + proper release signing key (MR !40029)
- **Choice**: For linsui's reproducible-build request, pinned v1.1.1 with `Binaries:` + `AllowedAPKSigningKeys:`, enabled via (a) a new `fdroid-apk.yml` workflow that builds a signed release APK and attaches it to the v* GitHub release, and (b) disabling AGP `dependenciesInfo.includeInApk` to strip the 'Dependency metadata' block F-Droid's scanner rejects. Reference URL: `releases/download/v%v/polished-recognition.apk`.
- **Signing key**: replaced the **debug keystore** (well-known passwords, used for all prior `build.yml` APKs) with a dedicated **RSA-2048 / ~100y** key (CN=polished-recognition, cert `62f9d7b0…a76a85`), kept backed up. `app/build.gradle.kts` signingConfig refactored to read a gitignored `keystore.properties` (local) or `RELEASE_*` env vars (CI) — dropping the `android`/`androiddebugkey` fallback. Play AAB signing (release.yml upload keystore) is orthogonal and untouched; this key only signs APKs (F-Droid + `build.yml`).
- **Key management**: introduced a `pass`/GPG key wallet under `~/svn/georg/private/password-store` (GPG key `EC23CFDFDDA530BD`, SVN-synced, no git; `PASSWORD_STORE_DIR` in `~/.bashrc`). Layout `android/<app>/{keystore.b64,store-password,key-password,alias,cert-sha256}` + `gitlab/schurlix-fork`. GitHub Secrets (`RELEASE_KEYSTORE`, `RELEASE_*`) are the CI copy; pass wallet is the offline master.
- **R8**: investigated 2026-06-28 (F-Droid forums/docs) — AGP 9.1.1's R8 is past the CPU-core nondeterminism fixes (R8 8.6.33/8.7.20/8.8+); `isShrinkResources=false`. Verified reproducible: `fdroid build :10101` → "compared built binary to supplied reference binary successfully".
- **Tradeoff**: cutting v1.1.1 shipped a new Play alpha (additive; no change to existing Play delivery). Local `installRelease` now requires the new key (one-time reinstall over old debug-signed builds). Going forward, F-Droid ships the release-key-signed APK (reproducibly verified).

## 2026-08-30: Gradle caching + config cache for dev machine and CI (#52)
- **Choice**: Enable `org.gradle.caching`, `org.gradle.parallel`, `org.gradle.configuration-cache` in the repo `gradle.properties`; add `gradle/actions/setup-gradle@v4` to all three workflows; add a scoped Robolectric jar cache to `build.yml`; merge `build.yml`'s three Gradle invocations into one `./gradlew test assembleRelease bundleRelease`; add `workflow_dispatch` + `dry_run` input to `release.yml` (skips GitHub Release creation and Play upload) for safe validation runs.
- **Reason**: CI had zero cross-run caching (107s test step re-downloading deps + Robolectric jars); three separate invocations paid 3 configuration phases. Local no-op build went from minutes to 3s with config-cache reuse; warm CI build step 28s (was ~187s).
- **Considered**: Keeping tests strictly before build in `build.yml` (rejected — merged invocation saves ~10–15s config and is required for config-cache reuse); user-home-only config-cache (rejected — user wanted committed benefit for every dev machine); testing `release.yml` with a throwaway tag (rejected — would upload to Play alpha).
- **Tradeoff**: A test failure in `build.yml` may waste ~20–40s of compile work before aborting. Wrapper validation disabled in the two tag workflows (see PITFALLS — old tags carry unlisted wrapper jars). Caches only affect input sourcing, never inputs — verified byte-identical rebuild of the `v1.1.1` F-Droid APK (sha256 `53d06787…` before/after).

## 2026-08-31: README revamp — IME-first positioning, fresh screenshots (#58)
- **Choice**: README rewritten with the **voice-keyboard (IME) as the headline mode** and the RecognitionService/overlay demoted to a secondary mode ("works everywhere"). New structure: hero pitch → 3 screenshots → how-it-works (5 steps) → benefit bullets → installation link → provider table → features (user-oriented) → privacy → troubleshooting → trimmed "For developers" section at the bottom. Screenshots captured live from the v1.2.0 device into new `docs/img/` (ime-recording, settings) and embedded via relative paths.
- **Reason**: #58 ("README completely out of sync, make it inviting"). Last README edit predated v1.2.0 (2026-06-27) — it missed the IME as primary IME (#46), pulse/stage display (#57), Polish-only rename (#48), custom target languages (#48/#53), reasoning-strip (#47), model cache (#50). Owner explicitly chose "present both modes, favor IME — the RecognitionService is ill-supported by Google and device vendors".
- **Considered**: Keeping the old "Not a keyboard" headline (rejected — no longer true since #46); reusing `distribution/*.png` screenshots (rejected — stale pre-#48/#49 UI, one exposes a private chat); moving dev content to docs/DEVELOPMENT.md (rejected — owner picked trim+bottom).
- **Tradeoff**: `docs/img/` adds ~450 KB of binary PNGs (1080×2400 raw screencaps) to the repo; IME screenshot shows a Simple Notes dialog as background (neutral, but not app-agnostic imagery).

## 2026-08-31: README follow-up — overlay dropped entirely, app is IME-only (#58)
- **Choice**: Removed the overlay screenshot from the README and collapsed the "Voice overlay" feature section into a one-line mention (system voice-input service registration); "How it works" step 1 now references only the IME. `docs/img/overlay-recording.png` deleted.
- **Reason**: Owner: the overlay UI is the **pre-revamp** design — all #43–#59 revamp work landed in the IME, the app "only shows the IME" in practice, and the overlay's busy/legacy look (Material3 pill + buttons) misrepresents the current product in the README.
- **Note**: `VoiceRecognitionActivity` (RECOGNIZE_SPEECH handler) remains in the manifest and functional; only its README exposure was reduced. Do not re-add overlay screenshots until the overlay UI itself is revamped.

## 2026-09-07: Close #62 not-planned + v1.2.1 release with MR !40029 cleanup (#68)
- **Choice**: Closed #62 (re-add bound RecognitionService for HeliBoard) not-planned — the premise is empirically dead: HeliBoard (current) detects Polished's auxiliary voice IME and its mic button works on the OnePlus with no bound service and no `voice_recognition_service` write. Then cut **v1.2.1** (versionCode 10201, tag commit `7f7200a2`): branch push + **separate tag push**; Play verified via service-account API query (1.2.1/10201, status=completed); fdroiddata MR !40029 updated to a **single 1.2.1 Build entry** (old 1.1.1 + 1.2.0 removed per linsui's "Remove the old version" — a New-App MR carries only the newest version), pipeline fully green, reply posted.
- **Reason**: No problem left for #62 to solve (only obsolete-deprecated devices could even use a bound service — Oplus can't write the setting at all). The v1.2.1 flow also exposed that the old pipeline failure was `fdroid rewritemeta` rejecting non-chronological Builds (1.2.0 prepended above 1.1.1); a single newest entry is the canonical New-App form and moots the ordering issue.
- **Discovered**: `release.yml` uploads to the **alpha** track (status=completed) — not `internal` as the 2026-06-04 decision records. Harmless (both are testing tracks, alpha is publicly opt-in), noted here to keep DECISIONS truthful; flip the `tracks:` value if internal is wanted again.
- **Tradeoff**: F-Droid history starts at 1.2.1 — users of the previously-released 1.1.1 APKs (GitHub sideloads) see an upgrade, old builds remain reproducible only via git tags. Play-verification needs the service-account key decrypted from `~/svn/georg/private/iron-country-*.json.asc` into a 0600 temp file (wiped after use).

## 2026-09-20: #82 docs repair — ADB voice-input block restored to INSTALLATION.md
- **Choice**: New INSTALLATION.md §5 "Set as System Voice Input (SpeechRecognizer)" (Settings path System → Language & region → Speech → Voice input + ADB `settings put secure voice_recognition_service <pkg>/.service.PolishedRecognitionService` fallback + verify get + Oplus-blocked note + reboot-enumeration note), "Use It" renumbered §5→§6, plus a "not listed under Voice input?" Troubleshooting entry pointing at §5.
- **Reason**: Peter (#82) installed build-287 and the app was missing under Voice input; the in-thread claim "documented in the installation guides" was false — the ADB block had been dropped in #43 with the bound-service removal and never restored when #82 re-added the service. The old "Set as Voice Input" in-app button mention was deliberately NOT restored (removed in #43, SecurityExceptions on OEM ROMs).
- **Tradeoff**: Docs-only, no code; component string re-verified against the current manifest (`.service.PolishedRecognitionService` unchanged since pre-#43). Comment posted on #82 with correction + retest request; issue stays open pending the on-device feel-check.

## 2026-09-21: v1.3.1 (10301) patch release ships #82 + #90 (#91)
- **Choice**: Patch bump (not minor) per owner — v1.3.0 tag predates the #82 implementation (verified: no v* tag contains `3e38bf7`), so 1.3.1 is the first release with the bound RecognitionService (+ INSTALLATION §5 ADB docs) and the full #90 IME UI batch. whatsnew-en-GB rewritten (2 bullets, EN-only). Tag `v1.3.1` pushed separately from the branch commit (`c1d8b3e`).
- **Reason**: Owner decision — the UI batch + service entry point justify a user-visible release; patch because no listing/marketing changes ride along.
- **Verification**: `release.yml` green (Play alpha edit `12594441127685593678` committed, status completed), `fdroid-apk.yml` green, GitHub `v1.3.1` assets (AAB + APK) present, `build.yml` green. Live Play-API check + F-Droid pickup (may serve 1.3.0 first) remain watch items on #91.
- **Tradeoff**: #82 stays open until Peter confirms the retest on a shipped build; #90 closed (owner visual feel-check passed: "wonderful").

## 2026-10-08: Cross-repo sub-issues ARE permitted (#115 ↔ aitranscribe#81)
- **Choice**: aitranscribe#81 (prompt sync in the sister repo) was formally linked as a sub-issue of polished-recognition#115 via `POST /repos/georgernstgraf/polished-recognition/issues/115/sub_issues` — GitHub accepted the cross-repository child.
- **Reason**: The sync ticket spans both repos; the parent's progress summary now tracks the sister-repo work.
- **Tradeoff**: Sister-repo commits cannot reference the parent number in their commit messages (different repo) — the body reference + formal link carries it.

## 2026-10-15: #146 Phase 2 — the :analyzer CLI is the harness successor; analyze.py compat struck; corpus-first (owner decisions, binding)
- **Choice**: (a) **analyze.py compatibility is STRUCK** — :analyzer defines its OWN canonical result format (documented once in analyzer/README.md); the loop-mask + metric core is PORTED (Kotlin), and the #122/#129 fixtures serve as regression tests of the ported logic (every analyze.py --selftest value re-asserted in FixtureRegressionTest). The Python tools remain for the historical record; no instrumented comparison against old runs. (b) **Corpus-first**: a corpus is a drop-in directory `corpora/<name>/` with `manifest.json` (name/createdAt/description/source/kinds/audio + classes[] each with confidence + note + source + startSeconds + files[sha256]); wavs/, bundles/, results/<run-id>/ are git-ignored, the manifest is COMMITTED (no secrets). Corpus #2/#3/#4 need no code changes. (c) **Korpus #1 = seam-study-01**: the 37-WAV #122 corpus imported one-time from host think (rsync), sha256-verified; manifest generated from samples.json + REPORT.md via tools/seam-study/generate_corpus_manifest.py (committed, reproducible). (d) **The analysis heart is split**: `loop_spans`/`compress_loops` → `:core` `pipeline/LoopMask` (doubles as the #123 production loop-guard core; pure function over token lists, tokenizer stays with the caller); seam attribution + seam cleanliness + pct/median/spearman + reliability filter → `:analyzer` `analysis/`. (e) **Run mode drives the REAL :core pipeline** (zero drift): WavPcm → in-memory PcmSource → FragmentPreparer (frozen production knobs, CLI-overridable for sweeps; wavMode — no platform Opus encoder on the JVM) → FragmentTranscriber (prompt carry, echo trim, stitch evidence, forensic bundle) → SttRequestRunner → full-context reference pass (WavChunker ≤300-s slices) → canonical result.json + the app's own session.json per sample. Strictly serial C=1; resume-safe (successful result.json skipped). (f) **pull encapsulates the adb gotchas**: `adb exec-out cat` per file (binary-safe — `adb shell`'s pty would mangle WAV bytes), `adb shell ls` listings \r-stripped, stdin redirected from /dev/null, `-s` serial pinning, destination the corpus bundles dir. (g) **Corpus BUILDING stays outside the CLI** (no ffmpeg in :analyzer). (h) STT credentials ONLY via env/CLI (`ANALYZER_STT_TOKEN`/`--stt-token`) — never hardcoded/committed.
- **Reason**: Owner directive 2026-10-15 (issue #146): the harness build is being removed (#147) but its CODE lives on in the PC analysis tool; #129's qualityMin decision needs the offline analysis path (bundled evidence + counter-check) on the PC, corpus-first for cross-corpus validation.
- **Tradeoff**: The reference is the same Whisper full-context (NOT ground truth) — reliability filter + loop-mask discipline carried over; the LCS diff may decompose blocks differently than difflib, but extra/missing sums are identical (the attribution consumes only those). Clean-baseline knobs are the frozen production defaults (0.65/100/10.0/150/lateHalf/qgate, 21-s fragments, 2-s search, 1-s pre-roll, 96-char prompt) — #129's final values come from the bist-class runs (owner-gated).
- **Verification**: 523 tests green (332 :app + 169 :core + 22 :analyzer incl. the fixture regression + bundle round-trip guard); assembleRelease green; commits `314e0b1` (LoopMask port) + `047f5bc` (analyzer CLI + corpus convention + manifest); clean-baseline run over all 37 WAVs completed 12.6 min wall (20.4 s/sample avg), 32/37 reliable.

## 2026-11-22: #187 (reopened) — the release build output log is also a gate

The four Kotlin warnings were gone, but a normal `installRelease` still printed three blocks: two AAPT substitution warnings, the baseline message of `lintVitalRelease` and — invisible to CI, because new *warnings* never break the build — two real findings from the #172 work.

- **Literal `%` strings are declared as non-format:** `formatted="false"`
  on `slice_seconds_hint`, `search_percent_hint` and (for consistency) `search_percent`,
  `search_percent_error`, `compress_audio_hint`. None of them is used with arguments;
  AAPT stops reading them as format strings, and the fatal
  `StringFormatInvalid` entry disappears. A format string WITH
  arguments remains positional (`%1$s`) — never `formatted="false"`.
- **The two new warnings are fixed, not baselined:** `Autofill` on
  `app_wrap_width` (`importantForAutofill="no"`, the convention of the neighbouring fields)
  and `SetTextI18n` on the FIFO prefill
  (`String.format(Locale.ROOT, "%d", …)`). Deliberately `Locale.ROOT`: the field is
  later read back with `toInt()`, a localised group separator would break the
  roundtrip.
- **Update notices are ignored, never baselined:** `NewerVersionAvailable`,
  `GradleDependency` and `AndroidGradlePluginVersion` carry the found version
  in the MESSAGE. As soon as upstream publishes a newer one, the old entry matches
  nothing, lint reports it as "fixed" and raises the same notice again as a
  new finding (exactly what was seen on 2026-11-22: Gradle 9.9.1 → 9.9.2,
  robolectric 4.17 → 4.18.1). They now stand as `severity="ignore"` in
  `app/lint.xml`; a dependency upgrade remains a deliberate, manual decision.
- **The `lintVitalRelease` baseline messages remain (owner decision
  2026-11-22):** the baseline is written by the global `lint` task
  (`variant="all"`), `lintVitalRelease` checks only FATAL — AGP 9.1.1 knows no
  per-variant baseline. `checkReleaseBuilds` therefore remains at the default; the
  fatal check remains, the two messages are accepted noise.
  The alternative (`checkReleaseBuilds = false`) would only have moved the gate.
- **Tradeoff:** New warnings still do not break the build (`abortOnError`
  only applies to errors). The watchdog for the backlog is `LintBaselineFixed` in
  `lintDebug` — therefore the baseline was regenerated on this day and shrank
  from 91 to **77 entries** (1 error + 76 warnings); the 77 are accepted stock
  (26 `UseKtx`, 15 `UnusedResources`, 10 `Autofill`, …), a reduction is a
  separate undertaking.
- **Verification:** both `merge*Resources` without substitution warning;
  `lintDebug` → "No errors or warnings (and 1 error, 76 warnings filtered)"; 902
  tests green; `assembleRelease` green; `installRelease` installed on the attached
  SM-A032F. No version bump.

**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-15: corpus privacy — the whole `corpora/` tree is local-only (owner decision)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-12: #129 unit 1 — harness knob rework (silence-quality + stitching params as `am start` extras, `qgate` default)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-12: #129 staged research run EXECUTED on the Samsung A03 — winners recorded; response curves flat (the corpus cannot discriminate the gate)"
- [audio-pipeline.md](audio-pipeline.md) — „2026-10-11: #121/#122 close-out — production config freeze; adaptive silence search (#124) + BuildConfig-gated diagnostics (#125); fullContextAtStop REVERSED"
- [ime-field.md](ime-field.md) — „2026-09-20: #84 + #88 closed (feel-checks passed); spacing watch verified; social preview built (#74)"
- [session-lifecycle.md](session-lifecycle.md) — „2026-09-19: Flush button discards PCM keeping session mode + unit-test worker heap 1536m (#86, OPEN)"
- [stt-providers.md](stt-providers.md) — „2026-06-27: Log exact LLM request as pretty JSON, skip raw mode (#40)"
- [stt-providers.md](stt-providers.md) — „2026-06-27: Log STT + LLM responses verbatim; generalize logger (#41)"
