---
type: State
title: Project State — Settings
description: The settings overview, its four category screens and the draft/apply save model.
tags: [knowledge, state, settings]
generated: { by: opencode/knowledge-persistence, at: 2026-12-24T11:30:14Z }
sources: ["#329", "#327", "#322", "#317", "#314", "#223", "#219", "#212", "#153", "#214", "#215"]
verified: { by: opencode/knowledge-persistence, at: 2026-12-24T11:30:14Z }
status: stable
---

# Project State — Settings

The settings surface as its own theme since #212 (the overview + the four category
screens). Sections are verbatim, newest first.

## #329 — Scroll-State der Settings-Screens und der Help-WebView überlebt Rotation/Fold/Resize (2026-12-24, umgesetzt — am 2026-12-24 vom Owner ABGENOMMEN und GESCHLOSSEN)

- **Owner-Verdikt (2026-12-24, OnePlus 7T per Wireless-ADB `10.8.0.28:38921`, Release 1.8.0/10800): „Passt, ich habe es mir gerade angeschaut, das ist abgenommen."** — `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen (closing), Pipeline-State archiviert; Pipeline: Ride-on (leeres Frage-Sieb), Plan-Review Runde 1/5 approved (4 non-blocking), Code-Review Runde 3/5 approved, Post-Flight erzwungen grün; Release nach Push auf Pixel 10a, A03 und 7T installiert.
- **Was:** die fünf `<ScrollView>`en in `activity_settings.xml`, `activity_providers.xml`, `activity_prompts.xml`, `activity_output_control.xml`, `activity_advanced.xml` tragen eigene Ids (`settings_scroll`, `providers_scroll`, `prompts_scroll`, `output_control_scroll`, `advanced_scroll`) — der Plattform-View-State (ScrollY) wird damit über die Recreation gesichert/restauriert; kein `android:configChanges`. `HelpActivity` sichert den WebView-State per `WebView.saveState` in `onSaveInstanceState` (`KEY_WEB_VIEW_STATE`, `KEY_NIGHT`) und entscheidet in `ui/HelpStatePolicy.shouldRestore(hasSavedState, savedNight, currentNight)` (rein): `restoreState` nur bei vorhandenem State mit unverändertem Nacht-Modus; `restoreState == null` oder Theme-Wechsel → frisches `loadUrl(…?theme=…)` (F1–F6).
- **Tests:** `ui/ScrollStateRestoreTest` (4: Scroll-Round-trip über alle fünf Activities mit synthetischer Inhaltshöhe, Kaltstart bei 0, statischer SAX-Pin der ScrollView-Ids als direkte `*_root`-Kinder, `help_webview`-Id), `ui/HelpStatePolicyTest` (4, Wahrheitstabelle), `ui/HelpActivityStateTest` (4, Robolectric-Bundle-Verdrahtung inkl. Sentinel-History für Restore vs. `loadUrl` und Theme-Wechsel; `ShadowWebView` schattet `saveState`/`restoreState` nur für die History, kein Scroll).
- **Verifikation:** `./gradlew test lintDebug --rerun-tasks --no-build-cache --no-configuration-cache` grün (1766 Tests, 12 skipped, 0 Fehler; Lint „No issues found."), `./gradlew assembleRelease` warnungsfrei, Doku-Gates grün. Emulator `Foldable_API_37` (API 37): alle fünf Settings-Screens + Help-WebView scroll-erhaltend über Fold/Unfold (`adb emu fold`/`unfold`) und Resize (`wm size 1600x1600` → `wm size reset`), nicht am Seitenanfang; Workbench-Raw-Text `Hello foldable state` erhalten (die belastbaren Foldable-Belege sind Fold/Unfold und Resize bis Reset, nicht die Square-Rotation). Emulator `Tablet_API_37` (API 37, 2560×1600; Run-Log `/tmp/opencode-georg/run-329-tablet-recreate.log`, Messgröße DecorView-Identitäts-Hash aus `dumpsys activity top`): (a) alle fünf Settings-Screens in identischer Geometrie `wm size 1600x800` (dort hat jede Seite einen Scroll-Bereich; in natürlicher 2560×1600 passen Providers/Output Control ganz hinein, in 1600×2560 alle fünf) per `cmd uimode night yes` → `no` je zweimal neu erstellt — der Hash wechselt in jedem Schritt (z. B. Settings `28e6438→959f63→d0f9c55`, Providers `962b68f→861122e→7a085a4`, Prompts `b50cc16→ad6786c→df7f431`, Output Control `5e7ccb8→da55e44→d7fba56`, Advanced `9db05b8→a2f91b3→6f18873`), die Anker-Bounds bleiben exakt identisch (Settings `about_info` `(24,643,1568,720)`, Providers `llm_model` `(32,634,1568,725)`, Prompts `restore_defaults` `(592,607,1008,688)`, Output Control `app_wrap_forget` `(32,538,160,619)`, Advanced `config_import` `(32,530,1568,611)`) und sind gegenüber dem Seitenanfang verschoben (gescrollt). (b) Help im natürlichen Format 2560×1600 ↔ 1600×2560: DecorView-Hash wechselt bei jeder Rotation (`be45da6→774ac31→46b0268`), WebView-`window.scrollY` bleibt exakt erhalten (`1189→1189` bzw. `3463→3463`) mitten im Dokument (sichtbare Überschrift „Reading, writing, delivering" y=588→695, danach „Understanding the keyboard" y=785→493; der Seitentitel liegt jeweils außerhalb des Viewports, y negativ); Workbench-Raw-Text `Hello tablet state` über natürliche Rotation erhalten (`f2a8bfc→a36ba0a→fc439f4`). Square-Rotation (`user_rotation 0→1→0` bei `wm size 1600x1600`) und Resize zwischen Overrides (`1400x1400`↔`1600x1600`) erstellen die Activity auf API 37 nicht neu und sind kein Restore-Nachweis (siehe `pitfalls/device-lab.md`). F1-Fallback (JS-`window.scrollTo`) nicht nötig — `restoreState` stellt den Scroll-Stand wieder her.
- **Doku:** `docs/FEATURES.md`-Satz, `ARCHITECTURE.md` (Settings-/Help-Zeilen), `decisions/foundations.md` + Router, `pitfalls/testing.md`, `pitfalls/device-lab.md`; `docs/help.html`/`docs/img/`/Fastlane unberührt; kein Version-Bump/Release.

## #327 — Audio-Fokus-Ducking-Option in Advanced (2026-12-23, umgesetzt — am 2026-12-23 vom Owner ABGENOMMEN und GESCHLOSSEN)

- **Owner-Verdikt (2026-12-23): „das Leisermachen während des Diktates funktioniert sehr gut" — abgenommen** — `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen; Build `a680290` in place auf Pixel 10a, OnePlus 7T und S5 (A03 nicht angeschlossen).
- **Was:** Checkbox `audio_focus_duck` („Duck other apps' audio instead of pausing it") + Erklärungshinweis `audio_focus_duck_hint` + `SettingsDivider` in `activity_advanced.xml` nach `cross_app_keep`, vor dem Audio-Evidence-Slider; natives `CheckBox`, nur `?android:attr/…`-Farben. Draft `SettingsDraft.audioFocusDuck` (in `isEmpty`/`clear()`), effective value `SettingsValidation.audioFocusDuck`, `apply()` schreibt `SettingsStore.audioFocusDuck` (Key `audio_focus_duck`, Default `false` = harte Pause #315; `true` = `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`).
- **Tests:** `AdvancedActivityTest` (Checkbox Default aus, Draft ohne Store-Write, Apply persistiert), `SettingsValidationTest` (effective value, Draft-isEmpty), `SettingsStoreTest` (Default pure read, save/load).
- **Doku/Screenshots:** `docs/FEATURES.md`-Satz; `ARCHITECTURE.md`-Zeile `CaptureAudioFocus`; `decisions/audio-pipeline.md`; `docs/img/` per `scripts/screenshots.sh --out docs/img` als Satz-Refresh (ungescrollter Advanced-Shot zeigt die Checkbox nicht; #324 bleibt offen); `docs/help.html` unangetastet.

## #322 — Hinweis-Abstände in Output Control und Advanced (2026-12-23, umgesetzt — am 2026-12-23 vom Owner ABGENOMMEN und GESCHLOSSEN)

- **Owner-Verdikt (2026-12-23): „fine" — abgenommen** — die Geräte-Checkliste am Issue (8dp unter Forget-Rahmen, 8dp unter dem Line-wrap-Hinweis, 8dp unter Import-config-Rahmen, hell + dunkel) ist durch; `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen.
- **Empfohlene Folge (kein Issue eröffnet):** `docs/img/` um die drei Hinweis-Abstände verfeinert; ein Screenshot-Lauf nach dem nächsten UI-Batch zieht das Set ohnehin neu.

- **Owner-Entscheid (2026-12-23):** Der Abstand unter `app_wrap_forget` war im Code bereits 4dp (Wrapper-`LinearLayout` `layout_marginBottom="4dp"`); gewählt wurde **Q1 = A** — `app_wrap_hint` bekommt zusätzlich `layout_marginTop="4dp"` (8dp gesamt). Owner-Zusatz: `wrap_width_hint` bekommt `layout_marginBottom="8dp"` (vorher 4dp). **A1 = ja:** der baugleiche Hinweis in Advanced (`config_hint`, unter `config_import` mit 4dp `marginBottom`) bekommt ebenfalls `layout_marginTop="4dp"` (8dp gesamt).
- **Änderungen:** `activity_output_control.xml` (`wrap_width_hint` marginBottom 8dp, `app_wrap_hint` marginTop 4dp), `activity_advanced.xml` (`config_hint` marginTop 4dp); `AppButtonPolicyTest` pinnt beides (Advanced-Pin umbenannt auf 8dp vor dem Hint; neuer Test `Output Control hints carry the 8dp spacing (#322)`).
- **Doku/Screenshots:** `docs/img/` per `scripts/screenshots.sh --out docs/img` neu gezogen, `docs/FEATURES.md` (#314-Satz um die 8dp-Hinweisabstände verlängert), `CONVENTIONS.md` AppButton-Bullet, `HANDOFF.md`.

## #317 — Settings-/Subscreen-/Help-Titel liegen unter der Statusleiste (2026-12-22, umgesetzt — am 2026-12-23 vom Owner ABGENOMMEN und GESCHLOSSEN)

- **Fix:** neuer gemeinsamer reiner Helfer `ui/ActivityInsets` (Workbench-Muster #169) für die sechs Screens: `WindowCompat.setDecorFitsSystemWindows(window, false)` + Root-Padding aus der XML-Basis, `systemBars`/`displayCutout`/`ime` pro Seite `max` (IME schließt den Boden ein), kein SDK-Gate; Extension `Activity.applyActivityInsets(root, onInsetsApplied)` im selben File. Root-IDs in den fünf scrollbaren Layouts (`settings_root`, `advanced_root`, `output_control_root`, `prompts_root`, `providers_root`) liegen auf einem `FrameLayout`, die `ScrollView` liegt `match_parent` darin — sie schrumpft auf den echten Viewport, damit Fokus- und Caret-Bring-into-view (Tippen in wachsenden mehrzeiligen Prompt-Feldern) die Tastatur freihalten (Review Runde 1 B1/B2; Padding direkt auf der ScrollView wäre für `computeScrollDeltaToGetChildRectOnScreen` unsichtbar); `HelpActivity` nutzt `help_webview` direkt (Hintergrund bleibt `Color.TRANSPARENT`, `docs/help.html` unangetastet). `WorkbenchActivity`/`WorkbenchInsets`/`WorkbenchInsetsTest` und das Manifest bleiben unverändert; die drei transparenten Hilfs-Activities bleiben ohne Insets-Behandlung.
- **Tests:** `ui/ActivityInsetsTest` (6: Basis + systemBars, IME schlägt Nav, max statt Summe, Nav > IME am Boden, `apply`-Padding, Viewport-/`requestChildRectangleOnScreen`-Test am gepolsterten `FrameLayout`-Root), `ui/SettingsInsetsTest` (12 über `@Config(sdk = [34, 35])`: alle sechs Activities, Root-Struktur, Dispatch systemBars → systemBars+IME → ohne IME (unten zurück auf 48) → idempotent).
- **Screenshots:** `docs/img/` in-issue neu gezogen (15 Zustände × hell/dunkel = 30 PNGs + `manifest.json`); Fastlane-Shots unberührt, #324 nicht angefasst.
- **Verifikation:** Zielklassen, volle Suite, `lintDebug` „No issues found.", `assembleRelease`, Doku-/Mockup-Gates, AVD-Spotcheck API 29/30, Release auf den angeschlossenen Geräten.
- **Owner-Verdikt (2026-12-23, „pass"): abgenommen** — die Geräte-Checkliste am Issue (Pixel-10a-Titel-Check inkl. Help, Tastatur-Check der vier Eingabe-Screens auf Pixel/A03/7T, A03/7T-Gegencheck „wie heute / wie Workbench") ist durch; `docs/FEATURES.md`-Satz ergänzt, `owner-verdict`-Label entfernt, mit dem Wissens-Commit geschlossen.

## #314 — Settings erben die Systemfarben, Hilfe-Seite transparent (2026-12-21, umgesetzt — am Gerät abgenommen und GESCHLOSSEN)

- `Theme.PolishedRecognition.Plain` setzt nur noch `windowNoTitle`/`windowActionBar`; die `res/color/text_*`-Selektoren und `control_quiet` sind gelöscht, Settings-Schrift/Steuerelemente/Checkboxen folgen `Theme.DeviceDefault.DayNight` (Tags + Nacht, OEM + Custom Theme). `SettingsDivider` = `?android:attr/colorForeground` @ 0.3 (Q1). `help_chip` Stroke = `?android:attr/textColorSecondary`; `ic_edit` ist `#FF000000` mit `android:tint="?android:attr/textColorPrimary"` am `edit_button` (behebt den weißen Stift auf heller Zeile).
- `HelpActivity` setzt den WebView-Hintergrund auf `Color.TRANSPARENT`; `docs/help.html` setzt mit `?theme=` die Seitenfläche transparent (`html.app`), Text/Karten bleiben die Web-Insel mit eigener Hell/Dunkel-CSS-Palette (Website ohne `?theme` behält `--bg`). Nur Stufe 1 (F2), keine CSS-Systemfarben-Bridge.
- `ThemeColors.kt`: `Color.GRAY`-Rückfall durch Fail-fast ersetzt, KDoc neu. `AdvancedActivity`-Pfad geprüft (`ThemeColorResolutionTest` grün). `TextPaletteContrastTest`/`SurfacePaletteContrastTest` gelöscht; `ContrastGate` schuldet nur Mechanik, `ThemeContrastAudit*` drucken weiter.
- **Button-Feinschliff (Follow-up 2026-12-21, nach Owner-Gerätecheck):** die vier Settings-Kategorie-Buttons (`category_providers`, `category_prompts`, `category_output`, `category_advanced`) tragen `style="@style/AppButton"` (gleicher ruhiger Rahmen wie `set_recognition_service`, insgesamt 21 AppButton-Buttons); ihre Beschreibungs-`TextView`s haben `layout_marginTop="4dp"` (N2 — mit dem Owner-Gerätecheck abgenommen, 4dp bleibt; `AppButtonPolicyTest`-Pin entsprechend). `AppButton` (`themes.xml`): `minWidth=0dp` + `minHeight=0dp`, `paddingStart/End/Top/Bottom=12dp`, `includeFontPadding=false`, `app_button_bg.xml` unverändert (kein `<inset>`; Zweig A, Touchziel ~38–40dp bewusst <48dp). `activity_advanced.xml`: `config_export` `layout_marginBottom="8dp"`, `config_import` `layout_marginBottom="4dp"`, `config_hint` unverändert. `activity_output_control.xml`: Preset-Reihe mit 8dp `layout_marginStart` auf `wrap_120`/`wrap_200`/`wrap_off`, `wrap_80` ohne Margin. Neuer statischer Test `ui/AppButtonPolicyTest.kt`; `docs/img/`-Screenshots neu gezogen.
- **Owner-Verdikt (2026-12-21, OnePlus 7T `f6de166c` + Samsung A03 `R7SRB06XF5K`, hell + dunkel): abgenommen** — die vier Kategorie-Buttons im `AppButton`-Rahmen, der Zweig-A-Rahmen (12dp rundum, `minWidth/minHeight=0dp`), die 4dp-Beschreibungsabstände und die Advanced-/Preset-Abstände (8dp/4dp, 8dp `marginStart`) passen. Schlussbericht 7919907126, `owner-verdict`-Label entfernt, Issue mit diesem Commit geschlossen.

## #223 — import/export plaintext config (2026-11-28, implemented; owner device check passed 2026-12-17, closed)

- **Commit `b6f5872`:** Settings → Advanced gains a „Config backup / migration" section
  with two actions. **Export:** warning dialog (API keys in plaintext) → SAF
  `ACTION_CREATE_DOCUMENT`, suggested name `PLAINTEXT-KEYS-DELETE-AFTER-USE-polished-config.json`.
  **Import:** SAF `ACTION_OPEN_DOCUMENT` → validate → explicit replace-all confirmation
  → apply → `SettingsDraft.clear()` + screen reload.
- **`config/ConfigTransfer.kt` (new):** versioned (v1) JSON, type-tagged dump of the
  three config prefs files (`polished_recognition_settings`, `_secrets`, `_prompts`),
  plaintext tokens included; import validates + decodes EVERYTHING before touching a
  file (atomic on malformed input) and uses `commit()` (not `apply()`) for crash safety.
- **Excluded as device-learned data** (documented in code): `known_apps`,
  `opencode_session_id`, `stt_profiles`/`stt_profiles_version`. Model-list caches ARE
  included (imported provider validation works immediately). The `stt_profiles`
  learned-measurement keys are still wiped by a replace-all import (they re-learn).
- **Supporting changes:** `SettingsStore.SETTINGS_PREFS_NAME` and `PromptStore.PREFS_NAME`
  made public (needed by ConfigTransfer); strings + two count plurals
  (`config_exported_settings`/`config_imported_settings`); classic
  `startActivityForResult` (no androidx in this app); `reloadFromStore()` extracted
  from `AdvancedActivity.onCreate`.
- **Verification:** tests 1245 → 1255 forced full-suite (`ConfigTransferTest` 7 new,
  `AdvancedActivityTest` +3), `:app:lintRelease` pass (warningsAsErrors),
  `installRelease` on BOTH devices 2026-11-28 (Pixel 10a `68251JEA307489`, A03 `R7SRB06XF5K`).
- **Owner check (passed 2026-12-17):** the alpha channel was the verification vehicle
  (#234) — the feature rode in v1.6.0 (10600) on Play Alpha + F-Droid (2026-12-03);
  the owner's device check on the alpha build passed and the issue was closed on his
  instruction („das kann man einfach zumachen"), reopenable.

## #219 — `cross_app_keep` (2026-11-28, implemented)

- **Die Checkbox:** Boolean „Keep dictations discarded by an app switch in the
  Workbench", Key `cross_app_keep`, Standard AN, in `AdvancedActivity` (die Advanced-/
  Debugging-Sektion), Draft/Apply wie `imeLivePreview`.
- **Der App-Label-Resolver:** `SettingsStore.appDisplayName(pkg, fallback)` —
  known-apps-Label (#100) → PackageManager-Label → Paketname; ein `null`-Paket
  (unlesbarer Pre-#192-Snapshot) liefert den Fallback `ime_leftover_unknown_app`.
  Pure Read (#200): der In-Memory-Cache antwortet, nichts wird persistiert.
- Details zum Verhalten: [decisions/session-lifecycle.md](../decisions/session-lifecycle.md)
  + [state/session-lifecycle.md](session-lifecycle.md) (#219).

## #214 addendum — token vault per provider URL (2026-11-26, implemented; owner device check passed 2026-12-13, closed)

- **Owner's practice problem:** he switches provider URLs constantly (presets, experiments); the
  #101 model keeps ONE token per provider TYPE (`stt_token`/`llm_token`), so every URL change
  applied the PREVIOUS provider's token under the new URL — retyping each time.
- **Vault (`59ee546`):** one shared JSON map `canonicalUrl → token` inside
  `polished_recognition_secrets.xml` (STT + LLM types together — same endpoint = same credential).
  The #101 backup exclusions already cover that FILE, so no vault entry can reach the Google cloud
  backup or device transfer; `BackupRulesTest` needed no change.
- **Canonical key:** `SettingsStore.canonicalProviderUrl` — trim, scheme+host lowercased, trailing
  slashes stripped; the PATH stays verbatim (self-hosted endpoints can be case-sensitive).
  `…/v1` ≡ `…/v1/`.
- **Resolution order:** the per-type active token (last applied) still wins at request time — an
  older vault entry never overrides what was actually applied; the vault is the switch memory.
  Every apply files its token under its URL (cap 20, oldest dropped). Deliberately clearing a
  token drops the vault entry unless the OTHER type still points at the same endpoint. Pre-#214
  installs seed the vault from the token in effect on the first read.
- **UI rule (owner's explicit correction — the "untouched field" guard was übervorsichtig):** an
  UNVALIDATED token fiddled into the field is worthless. A URL change (focus loss or preset
  selection) ALWAYS refills the token field from the vault for the new endpoint — or empties it;
  the emptied case drafts `""` so the apply cannot fall back to the previous provider's token (the
  original leak). No validated-flag bookkeeping in the draft — the vault-write rides the normal
  apply path.
- **Tests:** +11 (`SettingsStoreSecretsTest` +6: canonicalization, per-URL round trip, vault in the
  secrets file only, legacy seeding, shared-endpoint clear; `ProvidersActivityTest` +2: refill on
  focus loss incl. trailing-slash return, preset refill). 843 `:app` tests forced green, lint 0,
  release on BOTH devices. Owner check: preset away and back — the token returns without retyping.

## #214 — editing a field clears its own stale error (2026-11-26, shipped)

- **Device finding (owner, while testing #153):** a correctly entered token still wore the red
  error ball; only leaving and re-entering Settings removed it.
- **Root cause:** commit `75fd935` (May 2026, „fix: clear token error on text change (#5)") had
  TextWatchers clear the token fields' errors on every text change. The #212 move consolidated
  all six watchers into `draftWatcher` — whose KDoc still claimed „clears the field error … (the
  #45 contract)" — but the body only wrote the draft. Android never auto-clears `setError`, so a
  stale failure message stuck while the user corrected the field; only the success paths
  (`error = null` after a successful fetch/test) or a screen rebuild removed it.
- **Fix (`0bef6f0`):** `draftWatcher(field, write)` clears `field.error = null` on every
  non-silenced text change BEFORE writing the draft — all six fields (2× token, 2× URL, 2×
  model dropdown) obey the documented contract again. Silenced programmatic loads (`loadFields`,
  fetch auto-fill) touch neither draft nor error. The model-dropdown errors are re-set by
  `validateModelField` on focus loss when still invalid.
- **Tests:** `ProvidersActivityTest` +3 — editing the token clears its stale error, OTHER fields'
  errors survive a sibling's edit, the silenced load clears nothing. Suite + lint green; release
  installed on BOTH devices; #214 closed the same day.

## #153 — reasoning-effort spinner, only when the provider speaks (2026-11-26, implemented; owner device check passed 2026-12-13, closed)

- **Shape:** the LLM section of `ProvidersActivity` gains ONE conditional row behind the model dropdown
  (`llm_reasoning_effort`, `AutoCompleteTextView`, `inputType=none` + tap-to-open like the provider
  dropdowns, GONE by default). It exists **only** when the selected model's fetched capability list
  advertises effort levels (`capabilities.reasoning.effort` — observed verbatim on the opencode-go
  endpoint); a provider without the extension leaves the surface exactly as it was. No synthetic
  "default" entry, no app-side vocabulary: the spinner starts UNSELECTED and nothing is sent until
  the user picks — the provider's own default stays intact. Owner's explicit wish ("Default (nichts
  senden)" was rejected).
- **Wire:** `ModelEntry.capabilities.reasoning { supported, effort }` (nullable, additive, Gson
  tolerates the standard `/models` body); `ChatRequest.reasoningEffort`
  (`@SerializedName("reasoning_effort")`) — `null` serializes to NO member. All three LLM build
  sites pass the config's value through (`finishTranscription`, `polish`, the Providers token test).
  `LlmProviderConfig.reasoningEffort: String? = null` persists in the provider JSON.
- **Cache:** `CachedModels` gains `reasoningEfforts: Map<String, List<String>>?` (nullable — a
  pre-#153 cache JSON has no member and Gson bypasses Kotlin defaults, readers normalize via
  `orEmpty()`); `SettingsStore.setLlmModels(baseUrl, models, reasoningEfforts = emptyMap())` +
  `getLlmReasoningEfforts(baseUrl)` with the SAME TTL/prune behavior as `getLlmModels`.
- **Draft/apply:** `SettingsDraft.llmReasoningEffort` (in `isEmpty` + `clear()`); a pending level
  ALONE makes the draft non-empty (the provider entry is rewritten). `SettingsValidation.apply`
  normalizes defensively: the effort survives only when the configured model's cached list still
  advertises it — a stale value becomes `null` (nothing sent). No new check name.
- **Invariants (UI-enforced, `updateReasoningRow()`):** no levels → row GONE + pending choice
  dropped; model edit re-evaluates (`draftWatcher` on `llm_model`); URL/provider change reloads
  (`reloadModelDropdown` for the LLM dropdown); fetch success always re-evaluates (the model text
  may be unchanged while the capability cache is not); a stored choice survives a re-render only
  while the current model lists it.
- **Tests:** `ChatRequestJsonTest` (:core, new — effort member sent/omitted, capability parse +
  capability-less body), `SettingsStoreTest` +5 (roundtrip, default null, per-URL/model map, empty
  map on capability-less cache, TTL expiry), `TranscriptionPipelineTest` +3 (request carries /
  omits the effort, polish carries it), `ProvidersActivityTest` +4 (row hidden, exact levels +
  unselected, draft-only write, model switch clears), `SettingsValidationTest` +3 (isEmpty, persist,
  stale normalize). Full suite + `lintDebug` green (forced). Release installed on BOTH devices.
- **Preset wave (`0b03719`):** two LLM presets in `provider_presets.json` — **"OpenCode"**
  (`https://opencode.ai/inference/openai/v1/`, the Console pay-as-you-go endpoint) and
  **"OpenCode Go"** (`https://opencode.ai/inference/go/openai/v1/`), both `default_model
  glm-5.3-flash` (the owner's own agent model, 0-day retention). Researched 2026-11-26: the level
  vocabulary is per model across the whole catalog; OpenCode's own config syntax `opencode-go/
  glm-5.3-flash#high` confirms the `#variant` IS the reasoning effort. `ProviderPresetLoaderTest`
  pins both base URLs.
- **Session-header wave (`d39a853`) — OWNER DEVICE FINDING, docs drift corrected:** the Go
  endpoint answered **HTTP 400** "Request is missing x-opencode-session and cannot be routed
  efficiently" on the first Fetch Models with a real key — the web docs' "no longer necessary"
  note covers ANOTHER client's native header, not this one. Fix: `OpenCodeSessionInterceptor`
  (app `api/`) adds the stable per-install `x-opencode-session` UUID
  (`SettingsStore.opencodeSessionId`, created once, persisted) **exclusively to Go-URLs**
  (owner requirement: host `opencode.ai` AND path prefix `/inference/go/`) — the Console
  endpoint, other opencode.ai paths, every foreign host and the whole STT path stay
  byte-identical. Only `getChatApi` uses the derived `chatOkHttpClient`.
  `OpenCodeSessionInterceptorTest` pins: Go URL carries the header, Console URL on the same
  host does NOT, foreign host untouched, stale header overwritten. Suite + lint green;
  release installed on BOTH devices.
- **Owner check:** open a Provider setup whose LLM endpoint is opencode-go → Fetch Models → pick a
  reasoning model (e.g. `glm-5.3`): the spinner must appear with exactly `low / high / max`, stay
  empty until touched, and the polish must still work; the STT section must be unchanged. Preset
  path: pick the "OpenCode Go" preset → URL + default model land in the fields → Fetch Models —
  **which must now succeed past the HTTP 400.**


## #212 — Settings becomes an overview with four category screens (2026-11-26, CLOSED — owner verdict passed on the device)

- **Shape:** `SettingsActivity` is the OVERVIEW — target-language spinner (+ long-press
  add/edit + `manage_custom_languages` dialog, unchanged and WRITE-THROUGH, the IME
  spinner shares the field) on top, then four category buttons in the owner-agreed order
  (1 Providers & Tokens, 2 Manage Prompts, 3 Output Control, 4 Advanced / Debugging),
  `set_recognition_service` + About at the bottom, **no Save buttons anywhere**.
- **New screens** (plain activities, `Theme.PolishedRecognition.Plain`, `exported="false"`):
  `ui/ProvidersActivity.kt` (STT + LLM provider config incl. model selection, presets,
  validate/fetch/test, eye toggles — live behaviors verbatim), `ui/PromptsActivity.kt`
  (system prompt + target-language clause, resets stay immediate and clear their draft
  entry), `ui/OutputControlActivity.kt` (wrap width + presets + per-app section),
  `ui/AdvancedActivity.kt` (slice/search auto+lock, FIFO, OGG compression, live-preview
  kill switch, evidence-retention slider). Layouts `activity_{providers,prompts,
  output_control,advanced}.xml`; the old sections moved verbatim with the same view ids.
- **Save model:** `ui/SettingsDraft.kt` (process-wide singleton, pending edits only,
  unset = stored value) + `ui/SettingsValidation.kt` (the old `saveAndClose()` checks
  extracted verbatim — same 9 check names, same order — plus `apply()`). Sub-screen Back
  writes ONLY the draft (no toast, no prefs). Back on the overview = leaving Settings:
  validate → success applies the draft, toast "Settings saved", finish; failure toasts
  the first failed check (`settings-save-aborted` log line per failed check), finishes
  anyway, and the failing entries keep their stored value while everything else applies.
- **Back mechanics:** both platform paths route into `SettingsActivity.handleBackExit()`
  (API ≥ 33 `OnBackInvokedDispatcher` callback + classic `onBackPressed()` override,
  `backExitHandled` guard makes double delivery a no-op; the manifest does NOT set
  `enableOnBackInvokedCallback`, so the classic path is the live one — inline
  `@Suppress("GestureBackNavigation")` with the reason documented).
- **Draft edge cases (deliberate, tested):** empty draft → "Settings saved" WITHOUT
  validation (backing out of untouched Settings must not abort on an unconfigured
  provider); `apply()` writes a provider entry only when the draft holds a pending
  provider change (an empty draft never materialises an empty config over `null`);
  unchecking slice/search auto keeps the resolved value in the draft so back-exit
  validates the displayed value, not an empty manual field; per-app width raw edits
  survive sub-screen hops (`pendingAppWrap` redisplayed).
- **#215-Nachtrag (2026-12-20) — Modellnamen + normalisierte URL:** höchstens **sieben**
  Checks können den Save noch blockieren (die In-List-Checks für STT/LLM sind keine Aborts
  mehr; `nonBlockingModelHints` liefert `stt-model-not-in-list`/`llm-model-not-in-list` als
  Hinweis). `handleBackExit` hat einen dritten Ausgang: blockierende Fehler
  (`settings_save_blocked`, Vorrang) → Hinweis-Toast `model_not_in_fetched_list_saved`
  (Save wird trotzdem angewendet) → „Settings saved"; ein leerer Draft zeigt weiter
  „Settings saved". `apply` persistiert die über `SettingsStore.normalizeBaseUrl`
  normalisierte `baseUrl`; `SavedTokenGuard.attempts` bindet die Provider-Schreibung nur
  noch an `_EMPTY`.
- **Polish wave after the first device verdicts (4 commits, all owner-approved):**
  `3c24afc` — H1 screen title "Polished Recognition Settings" + the language-section
  heading became **LLM Control** (the reused `processing_section` string said
  "Output Control" since before #212; the string was retired, the Output Control
  button/screen keeps its name — different content); `5f63b29` — 13 × 1dp
  `@style/SettingsDivider` (16dp breathing room) between configuration items across all
  five screens; `81992d2` — the About row swapped (title left, Help chip right, weighted
  `Space` = space-between); `96cc343` — the contrast EXCHANGE the owner asked for:
  dividers lead in `@color/text_secondary` (light 7.8:1 / night 9.4:1), while
  `colorControlNormal` → `@color/control_quiet` (~20 % opacity light `#33000000` /
  night `#33FFFFFF`) steps ALL unselected control lines (EditText + spinner underlines)
  back app-wide. The focused line keeps `colorControlActivated` (accent).
- **Tests:** 805 `:app` (was 771) — new `SettingsValidationTest` (check-name contract ×
  9, draft-isEmpty, apply-skips-invalid, token/secret separation), per-screen Robolectric
  tests (`ProvidersActivityTest` 5, `PromptsActivityTest` 4, `OutputControlActivityTest`
  6, `AdvancedActivityTest` 5), `SettingsActivityTest` rewritten for the overview (7);
  `ModelFilterAdapter` extracted (`ui/ModelFilterAdapter.kt`); the four screens joined
  `ui/contrast/ContrastMatrix.kt` (all four passed light/night). `SettingsStore` keys,
  IME and Workbench untouched; no migration.
- **Owner verdicts (2026-11-26):** overview + heading + dividers „sehr gut eingebaut";
  About swap + quiet underlines „passst". Known and accepted: `colorControlNormal` is
  app-wide — Workbench EditText underlines and empty checkbox outlines are quieter too.
  The final state (`96cc343`) is installed on the OnePlus (`f6de166c`); the Samsung
  A032F dropped off `adb` before the last push and gets it at the next `installRelease`.
  #156 note: the settings screenshots are stale across the whole surface now.
