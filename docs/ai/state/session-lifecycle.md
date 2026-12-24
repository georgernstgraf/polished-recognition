---
type: State
title: Project State — Session Lifecycle
description: Pause/resume/cancel, auto-start, rotation resilience, the journal and recovery.
tags: [knowledge, state, session-lifecycle]
generated: { by: opencode/knowledge-persistence, at: 2026-12-01T10:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-01T10:00:00Z }
sources: ["#233", "#230", "#226", "#225", "#219", "#217"]
status: stable
---

# Project State — Session Lifecycle

## #284 — Back aus der Workbench startet kein Diktat: ein Ein-Schuss-Bind-Gate (2026-12-12, `24871c9` — GESCHLOSSEN, Owner-Verdikt „ist abgenommen, funktioniert")

- **Was:** `WorkbenchActivity.onBackPressed()` schaltet als erste Anweisung den
  app-scopen Merker `PolishedRecognitionApp.workbenchExitMs` scharf; der nächste
  IME-Bind liest ihn, prüft `AutoStartPolicy.workbenchExitFresh`
  (`WORKBENCH_EXIT_WINDOW_MS = 2_000L`, inklusive Grenze, Sentinel `0`) und
  übergibt `suppressFreshStart` an `entryAction(...)` — danach `0L` (Ein-Schuss).
  Nur der `IDLE`-Zweig wird zu `NONE`; `PAUSED`/`RECORDING`/`PROCESSING` und der
  Permission-Vorlauf sind byte-gleich. Die `onStartInputView`-Trace-Zeile trägt
  `workbenchExit=<bool>` (vor dem Zurücksetzen gelesen).
- **Warum:** Der Owner landet mit Back korrekt in Markor, die Tastatur kommt mit
  — und nahm einen frischen Take auf, obwohl er nur einfügen wollte. Der
  Issue-Body („keine Tastatur") war überholt; `0c3b6ee` (Fenster-Hide) bleibt
  richtig, reicht aber nicht.
- **Nicht berührt:** `ImeLeftoverPolicy`/#281-Floor (Back ohne Send = normaler
  App-Wechsel), `scheduleProvisionalResume` (nur PAUSED), die F5-Meldung
  (hängt an `!hasMicPermission()`, ein unterdrückter `NONE` bei erteilter
  Berechtigung bleibt still), `PolishedRecognitionService`, kein Manifest-, kein
  Layout- und kein String-Eingriff.
- **Tests:** `AutoStartPolicyTest` +4 (IDLE unterdrückt in beide `sameTarget`,
  PAUSED unverändert, RECORDING/PROCESSING/Permission unverändert,
  Fenstergrenzen 0/0/1999/2000/2001), neue `ImeWorkbenchExitTest` (4 — echter
  Activity-Back → `NONE` + leerer Look + Merker verbraucht; Gegenprobe
  `FRESH_START` + `startIfPermitted` läuft; abgelaufenes Fenster; PAUSED in
  eigener/fremder App), `WorkbenchActivityTest` pinnt den scharfen Merker nach
  Back zusätzlich zum Fenster-Hide.
- **Verifikation:** V1 gezielte Klassen erzwungen (161 Tests, 0 Fehler), V2 volle
  Suite erzwungen (1535 Tests: app 1156, core 324, analyzer 55; 0 Fehler, 12
  übersprungen), V3 `lintDebug` „No issues found", V4 `assembleRelease` ohne
  `w:`-Zeile.
- **Geräte-Check (2026-12-12, bestanden):** Markor → Diktat → Workbench → Send →
  Back → Leiste leer/`0:00`/`Send` aus/`↺` live; Einfügen funktioniert; `↺`
  startet bewusst; Gegenprobe normaler Fokus startet weiter; Back ohne Send =
  normaler App-Wechsel. Owner: „ist abgenommen, funktioniert." Issue
  geschlossen.

## #281 — die flache 7-Sekunden-Regel: jeder Sub-7-s-Take stirbt still beim App-Wechsel (2026-12-12, `61d3c72` — Owner-Gerätecheck offen, `owner-verdict`)

- **Was:** `ImeLeftoverPolicy` prüft jetzt **einen** Floor —
  `pausedDurationMs < SHORT_TAKE_FLOOR_MS (7000)` → `CANCEL_BELOW_FLOOR`, **vor**
  dem #219-Keep-Short-Circuit und ohne `touched` (der Parameter ist aus
  `decide(...)` entfernt). Der IME-Zweig ruft `controller.cancel(silent = true)`
  und loggt `cause=foreign-app cancelled-below-floor pausedMs=…`. Ab 7000 ms
  ist die #217/#219-Matrix byte-gleich (Keep AUS → Verwerfungs-Toast, Keep AN →
  Text-Append bzw. Release in die Recovery).
- **Warum:** der Owner verließ einen ~4-s-Take per App-Geste und sah noch den
  Verwerfungs-Toast — die #233-Regel („unberührt **und** < 3 s") war zu eng.
  Die Owner-Anordnung: jeder begonnene Take unter 7 s wird beim App-Wechsel
  still verworfen, in beiden Keep-Stellungen, Datenverlust bewusst akzeptiert.
- **Stille ist Konstruktion (F5):** `cancel(silent = true)` überspringt
  `Event.CancelledWithTranscripts` (Clipboard + `cancelled_dictation_saved`),
  die `stt-text`-Zeile bleibt; `cancel()` ohne Flag ist byte-gleich
  (Papierkorb, `onDestroy`, Fehlerpfade).
- **Inert, nicht entfernt (F4):** `VoiceSessionController.markTouched()` /
  `touched` / `SessionMeta.touched` bleiben der Take-Record
  (`VoiceSessionControllerTest` pinnt sie), KDoc sagt „inert seit #281".
- **F8 (Owner):** `cross_app_keep_hint` nennt die Grenze und die Stille
  darunter; das Label `cross_app_keep` ist unverändert. Im Release-Artefakt
  geprüft (V-C: `aapt2 dump strings` enthält „seven seconds", das Label
  unverändert).
- **Tests:** `ImeLeftoverPolicyTest` (6999 still / 7000 alte Matrix, beide
  Keep-Stellungen, 0 ms und der 2320-ms-Zombie still), `ImePauseEntryTest`
  (Default 7200, touched-1-s-Take **umgedreht** zum stillen Verwerfen,
  Zombie-Token + Notification-Leere), `VoiceSessionControllerTest` +1
  (silent-Cancel ohne Salvage-Event).
- **Verifikation:** V5 gezielt grün (89 Tests), V6 volle Suite erzwungen grün,
  `lintDebug` sauber, `assembleRelease` ohne `w:` und ohne AAPT-Hinweis zu
  `cross_app_keep_hint`. **Offen: die Geräte-Checkpoints** (a) 4-s-Take still,
  (b) ≥ 7 s Keep AUS → Toast, (c) ≥ 7 s Keep AN → Workbench, (d) Zombie still,
  (h) der Hint in Settings → Advanced — alle im Owner-Durchgang, weil beide
  Diagnosegeräte PIN-gesperrt waren.

## #280 — die FGS-Meldung stirbt mit dem Take: explizites Cancel + Flag-Reset beim Dismissal (2026-12-12, `30d016c` — Owner-Gerätecheck offen, `owner-verdict`)

- **Was:** `PolishedVoiceInputIME.stopMicForeground()` und
  `PolishedRecognitionService.stopServiceForeground()` canceln ihre
  Notification-Id (1002 bzw. 1003) **explizit** über den `NotificationManager`,
  nach dem `ServiceCompat.stopForeground(REMOVE)`; `onWindowHidden` setzt im
  `dismisses`-Zweig zusätzlich `foregroundAsserted = false`.
- **Warum:** der Owner sah nach dem Send (Tastatur versteckt, kein Take mehr)
  „Processing voice input…" in der Leiste stehen. Drei Mechanismen sind mit dem
  Code vereinbar und enden alle gleich: (a) der PROCESSING-Text geht als
  einfaches `notify()` raus (#118 Phase C) und `stopForeground` entfernt nur,
  was der Dienst als **FGS-Meldung** hält; (b) `requestHideSelf` (#277) nimmt
  dem Dienst die While-in-use-Typen (#165: `FGS logic changed: [WIU changed] …
  New WIU:DENIED`), er ist danach faktisch kein Mikrofon-FGS mehr; (c)
  `foregroundAsserted` blieb nach dem Hide `true`, der nächste
  `startMicForeground()` übersprang den echten Assert und postete nur den Text
  (#165 „silent recording"). Der Fix ist gegen alle drei gerüstet: explizites,
  idempotentes Cancel **nach** der Freigabe und ein Flag, das nach einem echten
  Dismissal nicht mehr lügt. **Keiner dieser Pfade ist auf unseren Geräten
  reproduziert** — die Messung unten fiel auf beiden Geräten negativ aus; der
  Fix ist damit defensiv, nicht bewiesen.
- **Nicht geändert (F1, Plan-Review N1):** kein Umbau des PROCESSING-Zweigs auf
  `startForeground`, kein Eingriff in `RebindChurn`/`UiSignature` — der
  Churn-Pin (`ImeRebindChurnTest` „an identical notification and foreground
  assert are skipped") bleibt unverändert; der FREEZE-Zweig behält `fgs:0`
  (#118 Phase C), der Rotationssturm erreicht den Reset nie.
- **Tests:** `ImeRebindChurnTest` +2 — „a dismissal drops the foreground flag
  so the next take re-asserts" (fällt ohne den Reset: erwartet 2 Asserts, ist
  1 — geprüft durch temporäres Entfernen der Zeile) und „processing then idle
  leaves no notification behind" (Regressionsnetz; Robolectric cancelt in
  `stopForeground` selbst — und die Gerätemessung hat den Mechanismus NICHT
  bestätigt, siehe unten).
- **Verifikation:** V1 gezielt grün (30 Tests), V2 volle Suite erzwungen grün,
  `lintDebug` sauber, `assembleRelease` ohne `w:`.
- **Die Gerätemessung ist NICHT mehr offen — sie wurde auf BEIDEN Geräten
  gefahren und fiel NEGATIV aus (2026-12-12):** der Zustand ist auf Pre-Fix-Code
  nirgends reproduziert, der Fix ist damit **defensiv, nicht bewiesen**.
  Pixel 10a (`68251JEA307489`): `POST_NOTIFICATIONS` nie erteilt (Meldung
  unsichtbar) und ein Provider, der in ~1,8 s auch für 2:40 Audio antwortet —
  in 7 Sends kein Fall (`numPostedByApp=7`, `numRemovedByApp=7`). OnePlus 7T
  (`f6de166c`, Pre-Fix-`1.6.2` per `dexdump` als gemessener Build bewiesen):
  Flugmodus-Send → Meldung ≤ 1 s weg, Netz-Send mit Einfügung → 0,2 s nach dem
  FGS-Step-down; `dumpsys notification` zeigt, dass eine same-id-`notify()` auf
  Android 12/ColorOS die FGS-Ownership behält, `stopForeground(REMOVE)` sie also
  korrekt entfernt. Auch der `foregroundAsserted`-Reset ist über den normalen
  Dismissal-Pfad unerreichbar (das Dismissal pausiert den Take und
  `stopMicForeground()` hatte das Flag schon fallen lassen). Der 15:10-Screenshot
  des Owners bleibt der einzige Beleg, dass der Zustand existiert. **Der Fix ist
  auf dem 7T in-place installiert (`lastUpdateTime` 2026-12-12 18:22:40,
  `firstInstallTime` unverändert); das Issue bleibt offen für ein
  Wiederauftreten.** Messverfahren, Lauf-Tabelle und die zwei widerlegten
  Annahmen: [pitfalls/device-lab.md](../pitfalls/device-lab.md).

## #277 — der Post-Send-Park ist weg: der nächste Bind nimmt auf (F6) (2026-12-12, `44390ec` — GESCHLOSSEN, Owner-Verdikt am Gerät: „es funktioniert eigentlich alles sehr sehr gut")

- **Was:** `service/PostSendParkingPolicy`, das IME-Flag `postSendParked`, der
  Auto-Start-Gate in `requestAutoStart`, die `FIELD_CHANGED`/`DISMISSED`-
  Aufhebung und `PostSendParkingPolicyTest` sind gelöscht. Ein erfolgreicher
  Send schließt die Tastatur (`requestHideSelf(0)`, kein IME-Wechsel) — es gibt
  also keine stehende Tastatur mehr, die eine geparkte Leiste zeigen könnte.
- **F6 (Owner-Entscheid):** der Wiedereintritt IST die Aufnahme — `IDLE` +
  Berechtigung ⇒ `FRESH_START` (kein ↺-Tipp), `PAUSED` **derselben** App ⇒
  `RESUME` (Audio hängt an, keine Zeitgrenze), `PAUSED` einer **fremden** App ⇒
  Leftover-Politik (#217/#233) und eine frische Aufnahme. `AutoStartPolicy`,
  `ImeStartDecision` und `ImeLeftoverPolicy` sind unangetastet — #277 entfernt
  nur den Gate davor; die Matrix ist jetzt wieder wirksam.
- **#233:** unverändert (der untouched Take < 3 s wird weiter still gekillt) —
  der Re-Show nach dem Hide erzeugt aber genau diese Konstellation. Der
  Owner-Verdikt-Durchgang zu #277 hat den 0-s-Fall nicht ausdrücklich
  angesprochen; #233 bleibt mit `owner-verdict` in der Verdikt-Queue.
- **Tests:** `ImePauseEntryTest` (Rebind ohne Dismissal nimmt auf, fremde App
  bleibt `FRESH_START`), `ImeCompletedHandoverTest` (F6-Resume unmittelbar
  hinter dem Send-Hide, `startCalls == 0`).

## #233 — der untouched Zombie wird still gekillt (2026-12-01, `db2e420` — ÜBERHOLT 2026-12-12 durch die flache 7-Sekunden-Regel #281)

- **Der Befund:** nach jedem Send parkt die Leiste (#177), der Auto-Start-Bind (#192) startet
  einen frischen Take, der SOFORT pausiert (`keyboard-switch`/`keyboard-dismissed` — 0–2,3 s
  Raumschall, keine Fragmente); beim nächsten Fremd-App-Bind reichte `hasBufferedAudio` für
  `RELEASE_TO_RECOVERY` → der Recovery transkribierte den Raumschall als „Thank you."-Entry,
  der Ring füllte sich (Owner: Position 4/5).
- **Die Regel (Owner-Entscheidung, Details in `decisions/session-lifecycle.md`):**
  `!touched && Dauer < 3 s` → `ImeLeftoverPolicy.CANCEL_UNTOUCHED`, entschieden VOR dem #219-Keep-Short-Circuit
  — still in BEIDEN Keep-Konfigurationen. `touched` (`VoiceSessionController`, false bei jedem frischen
  Take, `markTouched()` von ⏸/↺/X VOR der Aktion, im `session.meta`-Snapshot, pre-#233-Feld → default `true`).
- **`runAutoStart`:** `controller.cancel()` (das Journal stirbt mit), Trace
  `cause=foreign-app cancelled-untouched pausedMs=… touched=false`, normal `startIfPermitted()` —
  kein Toast, kein Journal-Write, kein Workbench-Append. Kein neuer String nötig.
- **Tests:** `ImeLeftoverPolicyTest` +2 (Zombie still in beiden Keep-Stellungen, Floor-Grenze
  2999/3000), `VoiceSessionControllerTest` +3 (Flag-Lebenszyklus, Snapshot-Roundtrip beide Wege,
  pre-#233-Default), `ImePauseEntryTest` +4 (der gemessene 2320-ms-Zombie still mit Keep ON und
  OFF, touched 1-s-Take weiterhin gesichert, untouched ≥ Floor-Take weiterhin Discard-Toast).
  Suite forced grün (`test lintDebug --rerun-tasks`), lint 0, Release auf dem A03 installiert
  (`R7SRB06XF5K`, „Installed on 1 device." — das Gerät des gemessenen Zombies); OnePlus + Pixel pending.
- **Owner-Check (offen):** (a) Diktieren → Send → App-Wechsel → KEIN „Gesichert"-Toast, der Ring
  wächst NICHT; (b) eine echte ≥ 3 s-Diktation per Geste verlassen → weiterhin gesichert; (c) „Ja."
  per ⏸ geparkt → weiterhin gesichert; (d) `cross_app_keep` OFF → der Zombie tostet trotzdem nicht.
- **Offener Nebenfaden (diagnostisch):** WARUM pausiert der frische Take nach Send sofort?
  Verdacht: die Ziel-App (Telegram) schließt die Tastatur nach dem Senden. `ime-lifecycle.log`
  vom OnePlus beim nächsten USB-Besuch ziehen — die Regel steht unabhängig davon.

## #230 (Welle 2b) — der stille Park: PAUSED hält kein FGS mehr (2026-11-29, `ca635d9` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt)

- **Verhalten:** FGS-Landkarte (Owner-Beschluss): RECORDING → mic FGS „Listening…" bleibt; PROCESSING → FGS bleibt (Upload in flight); **PAUSED → FGS AUS, Statusleiste schweigt, immer** (auch bei sichtbarer Tastatur); IDLE → aus. Beide `StateChanged`-Handler (IME + `PolishedRecognitionService`) mappen PAUSED auf `stopMicForeground()`/`stopServiceForeground()`; der IME-`onDestroy`-PAUSED-Zweig ruft `stopMicForeground()` neben `snapshot()` + `detach()`. Die #218-Pausen-Notification (`paused_notification`, `ic_notification_pause`) ist gelöscht; Rebind in PAUSED mit gleichem Ziel startet RESUME → RECORDING → FGS wieder an; `AutoStartPolicy`/`ImeStartDecision` (#192) unverändert.
- **Der eingekaufte Vertrag (im Handler-Kommentar dokumentiert):** ohne FGS kann der Prozess mid-pause gereapt werden — der Snapshot (`pause()` schreibt synchron auf Platte), das Fragment-Journal und `restore()` sind der ganze Vertrag. Die #83-FGS-Retention gilt nur noch für RECORDING/PROCESSING.
- **Tests:** `ImeRebindChurnTest` — `a parked take drops the foreground service - the status bar goes silent` (PAUSED → FGS weg + Notification gecancelt, genau-idempotent, Resume re-assertet) + `a rebind storm while recording keeps the foreground service up` (Rotation mid-RECORDING, churn `fgs:0`, FGS bleibt). Suite forced grün, `lintDebug` 0.
- **Owner-Check (offen):** Pause → Statusleiste leer, Leiste zeigt „Paused…"; NAV-Close mid-take → nirgends ein Pausezeichen; gleiche App → Resume aus dem Buffer; andere App → Leftover-Pfad wie heute (#219).

Moved out of `STATE.md` in #206; sections are verbatim, newest first. The current status line, focus and pending items stay in `STATE.md`.

## #226 — Leftovers never announce themselves (2026-11-29, implemented `bd63136` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt, Banner-Abwesenheit statisch belegt)

- **Der Banner (#188/#191) ist gelöscht** — View, Bind, Tap, Strings, Drawable,
  `WorkbenchRecoveryBannerTest`, `newestLeftoverIndex` (nur sein Sprungziel);
  der Layout-Order-Test prüft jetzt When-line → Aktionen → Zone A OHNE Banner.
- **Prozessstart ist der erste Recovery-Trigger** (`PolishedRecognitionApp.startBackgroundRecovery`,
  einmal pro Prozess, App-Scope) — gleicher Filter, gleiche `autoAttempted`-Menge
  wie der Workbench-Pfad; Eintritt + Reconnect bleiben Trigger, aber ohne Toast.
- **Der Auto-Pfad ist stumm**: `Outcome.manual` entscheidet — nur der manuelle
  Retry STT toastet; ein Auto-Outcome rescanst still. Die einzige sichtbare
  Wirkung einer Heilung ist die verschwindende Seite.
- **Blockierte Replay-Failures sind ehrlich**: `JournalReplay.ReplayBlocked`
  (keine Provider-Konfig / keine Fragmente / fehlendes Journal-Audio — nie ein
  Request, nie ein Fragment-Record) → `FragmentJournal.markReplayFailure`
  (`lastReplayFailure` in `session.json`) → die When-line zieht ihn dem
  Klassen-Grund vor. Diagnose-Befund vom Pixel: DREI INTERRUPTED-Sessions von
  00:33, der #225-Auto-Lauf feuerte und scheiterte an einem Blockierungspfad —
  genaue Ursache zeigt jetzt die When-line (Steckbrief: „STT provider not
  configured" oder „journal audio is missing").
- **Verifikation**: forced grün (`:core` + `:app`), lint 0, pre-push grün,
  Release `bd63136` auf OnePlus + Pixel; der A03 fiel mid-Run vom USB
  (Nachholfeile). **Owner-Check**: nie wieder ein Banner; die drei
  Pixel-Leftover-Seiten benennen ihren echten Grund; eine heilbare Session
  verschwindet lautlos nach einem Prozess-Neustart.

## #225 — Auto-Retry als Ausschlussliste: eine behobene Ursache heilt ihren eigenen Rückstand (2026-11-29, implemented `525779c` — GESCHLOSSEN 2026-12-12 im Sammel-Verdikt; unsichtbar by design, testgepinnt)

- **`RecoveryReason.autoRetryable` ist jetzt eine Ausschlussliste**: nur `AUTH`,
  `BUDGET` und `COMPLETED` bleiben draußen — neu auto-attempted werden
  `PROTOCOL` und `TERMINAL` (einmal pro Prozess, Grenze bleibt das unveränderte
  `autoAttempted`).
- **Motiv (der lebende Gegenbeweis):** die zwei Groq-400-Diktate von 09:25
  (#224) zeigten 09:53 — nach Fix und Installation — noch immer das Banner
  „2 incomplete dictations · 09:25 — tap to open" über dem frischen Blatt, weil
  ein 400 als `TERMINAL` klassifiziert und nie auto-geheilt wurde. Der Owner
  hätte manuelles Retry STT leisten müssen — genau die bleibende Störung, die
  das neue Prinzip ausschließt.
- **Die 1:1-Retry-Regel ist UNBERÜHRT** (Owner, bindend): HTTP 4xx ist ein
  Clientfehler und wird nie 1:1 wiederholt; `attemptsFor` bleibt
  byte-identisch (TRANSIENT 3, sonst 1), #75-Body-Gate und #122-Prompt-Drop
  stehen. Die Änderung lebt auf der Session-Ebene — ein Replay durch den
  AKTUELLEN Code ist ein neues Request-Shape, keine Wiederholung.
- **Dokumentation**: CONVENTIONS.md — die 4xx-Prinzip-Sentence oben in „STT
  failure classes", die Recovery-Regel auf „Auto-retry what may heal
  (exclusion list, #225)" umgeschrieben; FEATURES.md ein Nutzersatz.
  Leftover-Reason-Strings geprüft — alle faktisch, keiner behauptet
  TERMINAL sei manuell.
- **Verifikation**: Suite forced grün, lint 0, pre-push grün,
  `assembleRelease` grün, kein Version Bump; Release auf ALLEN DREI Geräten
  (OnePlus `f6de166c`, A03 `R7SRB06XF5K`, Pixel `68251JEA307489`).
- **Owner-Check**: Workbench EINMAL öffnen (OnePlus) → die zwei 09:25-Diktate
  heilen SELBST durch Groq (ein „Recovering 2 pending dictations…"-Toast),
  Text geliefert, Journal gelöscht, Banner WEG ohne Retry STT. Worst Case:
  ein Replay pro Session pro Prozess, Klasse neu aufgezeichnet, Banner bleibt.

## #219 — Cross-App-Leftovers automatisch + Keep-Checkbox (2026-11-28, implemented `40ddfdc`/`5c766a4`/`9bb3cb9` — OPEN bis Owner-Gerätecheck, `owner-verdict`)

- **`ImeLeftoverPolicy.decide` trägt `keepInWorkbench: Boolean = true`**; `false` →
  `CANCEL_ONLY` in jedem Fall (pure, getestet). Die Einstellung: `cross_app_keep`
  („Keep dictations discarded by an app switch in the Workbench", Standard AN,
  AdvancedActivity).
- **IME `FRESH_START`-Zweig:** die Einstellung wird VOR dem Cancel gelesen (der
  Cancel löscht `pausedPackage()`); OFF → ein `ime_leftover_discarded`-Toast, der die
  echte Checkbox-Benennung zitiert; ON → `ime_leftover_saved` mit App-Label NACH
  `controller.cancel()` (gewinnt die #113-Salvage-Toast-Fläche, „one toast alive").
  Das Label: `SettingsStore.appDisplayName(pausedPackage(), ime_leftover_unknown_app)`.
- **Zombie-Pruning in `WorkbenchActivity.scanLeftovers()`:** `completed` +
  `RecoveryRestore.textOf(records).isBlank()` → `deleteSession` + Log-Zeile
  `prune: zombie session …` (eigenes Tag `WorkbenchActivity`); der Live-Take-Filter
  läuft VOR dem Prune; COMPLETED-mit-Text und Interrupted bleiben; ein fehlgeschlagener
  Delete behält die Page (best-effort-Vertrag des Journals).
- **Reason-aware Hint:** `workbench_leftover_hint_completed` („Transcribed — restore
  the text, share the audio, or dismiss."); die Failure-Arten behalten den alten Hint.
- **Toast-Dauer 5,5 s bleibt** (#207); die Recovery-Toasts laufen seit #333 über
  Android-System-Toasts (die frühere owned Toast-Leiste ist abgelöst durch #333; siehe
  [state/ime-field.md](ime-field.md) + [state/workbench.md](workbench.md)).
- **Review/Tests:** `ImeLeftoverPolicyTest` +1 Matrixfall, `ImePauseEntryTest` +2,
  876 `:app` grün, lint 0, Release auf BEIDEN Geräten (2026-11-28). Zwei-Achsen-Review
  (Standards + Spec): keine harten Verstöße; Befunde gefixt oder entschieden
  (review-fix `9bb3cb9`: IME-Host-Attach-Fenster, Toast-Copy, Log-Tag).
- **Owner-Check:** (a) Checkbox OFF → Diktat in App A, App wechseln → kein
  Workbench-Eintrag, aber der Discard-Toast mit dem App-Namen bei jedem frischen
  Diktat; (b) ON → EIN Eintrag in der Workbench, SAVED-Toast, kein Banner/keine
  Leftover-Page für diesen Pfad; (c) die Toasts erscheinen über der unteren
  Bildschirmhälfte (~60 %), nicht am unteren Rand.
- **Deferred decisions:** siehe Issue-Kommentar zu #219 vom 2026-11-28 (u. a. der
  Preparer-Worker im Idle-Poll nach `releaseToRecovery` — dokumentiert, nicht gefixt).

## #218 — der PAUSED-Take zeigt „Pausiert…" statt „Listening…" (2026-11-28, shipped `a23f9d4`)

- **Der Befund (Owner-Screenshot):** die Tastatur stand im Pausezustand
  (Take bei 0:05), aber die FGS-Notification las sich weiter „Listening… ·
  2m" und das Statusleisten-Icon blieb das Mikro. Wurzel: beide
  `StateChanged`-Handler (IME + `PolishedRecognitionService`) mappten nur
  RECORDING/PROCESSING/IDLE — `State.PAUSED` fiel in `else -> Unit`; der
  „2m"-Zeitstempel war die #118-Churn-Suppression, die identischen Text nie
  neu postet.
- **Die Regel (Owner-Entscheidung, Text + Icon):** im PAUSED-Zustand
  zeigt die Notification den Text `paused_notification` („Paused…") mit
  dem neuen Small-Icon `ic_notification_pause`. Das FGS selbst BLEIBT UP —
  der #83-Pitfall (Oplus reaped den Prozess ohne Mic-FGS mitten in der
  Rotation) ist unangetastet; korrigiert wird nur die Anzeige. Der
  Pause/Resume-Wechsel ist jetzt ein echter Textwechsel und bekommt damit
  ehrliche, frische Zeitstempel unter der Churn-Suppression.
- **Umsetzung:** `buildNotification`/`updateNotification`/`postNotification`
  tragen einen Icon-Parameter (Default `ic_notification_mic`) in beiden
  Services; der `PAUSED`-Zweig postet den Paused-Look. `onDestroy`
  unverändert (FGS-Release nur bei IDLE).
- **Tests:** neuer Fall in `ImeRebindChurnTest` — PAUSED postet
  „Paused…" + Pause-Icon (über `ShadowIcon.resId`), Wiederholung ist
  suppressed, Resume repariert den Text zurück zum Mikro-Look; der erste
  „Listening…"-Post reitet auf dem FGS-Assert und zählt als `fgs`, nie als
  `notify`. Suite + `lintDebug` grün (forced), Release auf beiden Geräten
  (OnePlus `f6de166c`, A03 `R7SRB06XF5K`). **Owner-Check offen:** Take
  pausieren → „Paused…" mit Pause-Icon, kein Mikro-Symbol in der
  Statusleiste; Resume → „Listening…" mit frischem Zeitstempel.

## #217 — der Cross-App-Einstieg released einen uncommitteten Take an die Werkstatt (2026-11-27, shipped `1edb349`)

- **Der Befund (Owner-Report + Device-Logs):** in Markor kam das IME im
  Pause-Look hoch und blieb dort (länger als 1 s, nicht reproduzierbar). Die
  `ime-lifecycle.log`-Episode (f6de166c, 2026-11-26) bewies den Pfad: der
  #152-Kept-Zweig hielt einen fremden PAUSED-Take (11,976-s-Keyboard-Switch-Rest
  aus der eigenen Workbench) fest und unterdrückte den Auto-Start — dreimal
  hintereinander über ~1 min. Nichts war kaputt; die Regel stallte nur.
- **Die Regel (Owner, 2026-11-26):** in die Workbench wird gesichert, was der
  Take hergibt — immer der rohe Text, beziehungsweise das Audio, wenn noch
  ein untranskribiertes Fragment in der Kette ist. Umgesetzt als reines
  `ImeLeftoverPolicy`-Matrix + `VoiceSessionController.releaseToRecovery()`
  (Tail-Flush + Backlog-Journaling + Journal-Überleben; `cancel()` unangetastet).
  Details: [decisions/session-lifecycle.md](../decisions/session-lifecycle.md)
  (2026-11-27).
- **Der Toast** („Leftover take (%s) saved — the Workbench will transcribe
  it", `Toasts.show`, 5,5 s) erscheint, während das neue Diktat schon
  recordet; die Out-of-band-Transkription läuft über
  `RecoveryCoordinator.startManual` und weicht dem Live-Diktat an
  Fragmentgrenzen aus. Der Workbench-Eintrag kommt als EIN voller Rohtext aus
  der Recovery (inkl. des provisorisch gestreamten Texts).
- **Der zweite Befund im selben Zug:** der Owner las das Switch-X als
  „alles verwerfen" — der Button trägt wieder das #65-Tastatur-Icon
  (`ic_close` entfernt, #195-Regel; statischer XML-Guard `ImeSwitchGlyphTest`).
- **Tests:** +3 (`ImeLeftoverPolicyTest`), +2 (`VoiceSessionControllerTest`:
  Release hält Journal, kein Downgrade), `ImePauseEntryTest` umgeschrieben
  (Release + frischer Start + Kick + Trace), +2 (`ImeSwitchGlyphTest`).
  Suite + `lintDebug` grün; Release auf der A03 installiert (OnePlus beim
  nächsten Anstecken). **Offen:** Owner-Gerätecheck (HANDOFF.md).

## #207 — an UNREADABLE delivery is HELD, never silently dropped (2026-11-25, shipped `7e0b244`)

- **The drop the device logs exposed:** two same-evening sends parked with `terminal outcome=UNREADABLE` (`COMPLETED_SUCCESS parked=true`) and were cleared by the owner's `USER_TAP_RESUME` without delivery. Root cause (file:line evidence from the wave-2 trace): the park itself holds NO text (`applyParkingEvent` sets only the bar flag; `PostSendParkingPolicy`), and the IME's delivery path ran `insertResultText` → `commitWithSpacing` → `currentInputConnection ?: return` — a null connection was a silent no-op. The controller-level `pendingResult` redelivery never applied (the IME callback WAS bound; the event was delivered live).
- **The fix:** new pure `service/HeldDeliveryPolicy.kt` — `KEEP` (field not readable / a live take owns it), `DELIVER` (bound field == origin field via `RotationGate.isSameField`), `SALVAGE` (foreign field or unknown origin — #192 rule c: never "any field"). The IME holds an UNREADABLE result in `heldDelivery` (+ `ime_delivery_pending` toast), `attemptHeldDelivery(trigger)` fires on the resume-tap (`:323`, BEFORE the fresh recording starts) and on bind (`:631`): same field → insert, foreign field → clipboard + `ime_delivery_salvaged` toast. A second hold salvages the older one first ("superseded"); `onDestroy` is a last-resort salvage. Never silently dropped.
- **Deliberately stricter than the work order:** delivery only at `controller.state == IDLE` (a same-field bind during a paused take is `keep` — conservative #192 guard).
- **Tests:** +13 (`HeldDeliveryPolicyTest` 6, `ImeHeldDeliveryTest` 7 incl. resume-tap → delivered, foreign-bind → salvage, instance-teardown → salvage, older-hold-first). Robolectric double-`onDestroy` needed a test-subclass guard (`SoftInputWindow.dismissForDestroyIfNecessary` is illegal twice) — test artifact only.
- **Open:** the owner device check (unreadable field → send → pending toast → resume tap delivers); the `DISABLED` kill-switch path keeps the old null-connection drop byte-identically (#205 promise) — closing it there would be a one-liner if the owner wants it.

## #186 device defect — a raw-mode rescue was delivered as an empty "success" (2026-11-22, fixed and device-verified 2026-11-23; #186 closed)

- **Was (measured on the Samsung SM-A032F, airplane mode on, release `147d404`, raw mode on):** `runTranscription` returns `Result.success(...)` for a rescued session, so the success branch of `stopAndTranscribe` ran `journal.markCompleted(sid)` + `discardFragmentSession()`. A session whose EVERY fragment failed was therefore "completed" and its journal deleted; the IME inserted `""` and said nothing. Evidence: `prepare.json` = `{"rawRescue":true,"failed":"fragment 1/1","failedIndex":1,"chunkCount":1,"error":"No usable network — saved for later"}`, no `stt-latency` record (the #186 gate made ZERO requests — correct, unchanged), `insertion.json` = `{"reason":"RAW_RESCUE_PARTIAL","length":0,…}`, `stt-text.json` = `{"text":"","textLength":0}`, no incomplete dictation in the Workbench, no Toast.
- **The fix is one condition, not a new path:** `markCompleted` + discard run only when `rescuePartial == null`. A rescue drops the transcriber/preparer caches as before but keeps the journal (`discardFragmentSession(keepJournal = true)`) and then FORGETS the session (`sessionId`/`preparer`/`sessionBundle` = null), so the session stays PENDING with every fragment's recorded failure class and `recoverableSessions()` lists it — and a later idle `cancel()` (the IME's `onDestroy` calls it) can no longer delete the journal the Workbench now owns. One `Log.w` line names the failed fragment, its class and its message.
- **The reason travels:** `Event.PartialInfo` gained `failure: SttFailure? = null` and `message: String? = null` (additive, defaulted), filled from the drained failure. Nothing else changed in the delivery path — `deliver()` still consumes the marker exactly once, and `markCompleted` still sits immediately before the delete (#138).
- **The IME:** `handleCompletedSuccess` inserts the text only when it is not blank and always shows exactly ONE Toast — `SttFailureText.resFor(partial.failure)` hint (when mapped) + `partial.message` + the new `ime_rescue_saved` ("The recording is saved in the Workbench — Retry STT there."). No generic failure Toast in addition; the bar still parks as after any send.
- **The delegated mic path:** `PolishedRecognitionService` reports a blank rescue as `error` (reason mapped by `mapRecognitionError`, so OFFLINE → `ERROR_NETWORK`) instead of an empty `results` success — and deliberately does NOT `controller.cancel()`, which would delete the very journal the rescue saved. Pure rule: `isBlankRescue(partial, text)`.
- **Tests:** 979 → **985** (`VoiceSessionControllerTest` +2: the rescue keeps the journal recoverable — OFFLINE class, zero requests, `recoverableSessions()` lists it; and the clean raw-mode success still completes + deletes; `ImeCompletedHandoverTest` +2: blank rescue → zero insertions + one Toast, non-blank → text + the same Toast; `PolishedRecognitionServiceTest` +2: `isBlankRescue` halves + the OFFLINE reason maps to `ERROR_NETWORK`). No version bump.
- **Not verified:** the repeated airplane-mode flight on the device ("nothing lost, the page is there, the Toast explains it").

## #186 — a dictation recorded offline is saved, not failed (2026-11-22, shipped; device-verified 2026-11-23 — see the device-defect section above)

- **Was:** without a network the app asked anyway. Every fragment spent its three transient attempts (or one, if DNS failed fast), the session parked as a failure, the IME said "transcription failed", and the audio sat in the journal with a `TRANSIENT` label. The user had to reconnect and find the Workbench themselves.
- **The gate is a pure read (`:app` `network/NetworkGate`):** `shouldAttempt(online)` and `reconnectFires(validated, previouslyValidated) = validated && !previouslyValidated` — the one-shot edge, because `onCapabilitiesChanged` repeats for the same network. `AndroidNetworkStatus` reads `activeNetwork → getNetworkCapabilities → NET_CAPABILITY_VALIDATED` (every null step = false), the honest bar: connected-but-captive is not online. No new permission (`ACCESS_NETWORK_STATE` was already there); the app had NO `ConnectivityManager` usage before.
- **`SttFailure.OFFLINE` (`:core`):** `classify(...)` gained `offline: Boolean = false` LAST (every existing call site compiles unchanged) and `offline = true` dominates every other input; `attemptsFor(OFFLINE)` = 1, documented as unreachable-by-request — the gate returns before the loop. Message: `No usable network — saved for later`, `httpCode = null`.
- **The runner asks first:** `SttRequestRunner` ctor gained `isOnline: () -> Boolean = { true }`; at the TOP of `run(...)` a closed gate returns the OFFLINE failure with **no request, no `stt-upload` and no `stt-latency` record** (nothing went out — evidence would be a lie). In the `catch` branch the gate is re-read: a connection that died while the network vanished is OFFLINE, the same exception with the gate open stays TRANSIENT.
- **One transition per session:** `FragmentTranscriber.blockedFailure` covers AUTH, BUDGET and OFFLINE — a 3-fragment offline session makes ZERO requests and journals all three PENDING with class `OFFLINE`, each with its composed upload. `resetFailures()` clears it like the other latches.
- **The polish is gated too:** `TranscriptionPipeline` gained the same `isOnline` (default `{ true }`); `finishTranscription` returns an `SttRequestException(failure = OFFLINE)` before the chat call and still reports `PipelineOutcome(rawText = …)` — the raw text is the half that cost the recording. The manual `polish()` refuses the same way.
- **Foreground-only reconnect (`:app` `network/ReconnectMonitor`):** an interface with `start(onValidated)`/`stop()`, implemented over `registerDefaultNetworkCallback`; the Workbench starts it in `onResume` and stops it in `onPause`, and a fired edge calls `recoverLeftovers()` — the SAME entry path, so the ring's reason, the auto rule and the Toast stay in one place. No service, no WorkManager, no background upload (owner decision).
- **No new UI:** `RecoveryReason.Kind.OFFLINE` (auto-retryable, "Offline — saved, will transcribe when online") renders through the #188 when-line; `SttFailureText` maps OFFLINE to `ime_stt_offline`, so the IME shows hint + detail unchanged. The parked IME bar after a failure is untouched.
- **No age rule (deliberate):** the journal's 256-MB cap keeps everything and nothing expires, so nothing can be dropped silently — the issue's "kept or dismissed with a recorded reason" is satisfied by keeping. There is no `offline_expired` reason.
- **Tests:** 962 → **979** (`:core` 297 → 304: classifier +2, runner +4, transcriber +1; `:app` 610 → 620: `NetworkGateTest` 4, pipeline +2, `RecoveryReasonTest` +1, `SttFailureTextTest` +1, `WorkbenchActivityTest` +2). No version bump.
- **Not verified on the device:** the flight (airplane mode → dictate → leftover page with the offline reason and no `stt-latency` entry → reconnect → transcribes). The Samsung `R7SRB06XF5K` is **PIN-locked** and no credentials were available; the release APK was installed and the Workbench launched behind the keyguard, but no input reaches a locked screen. Owner check in HANDOFF.md. **The check was later run and found the raw-mode rescue defect documented in the section above.**

## #182 — durable fragment journal (2026-11-20, shipped)

- **Was:** the fragment audio lived only in `cacheDir/fragments/<sessionId>/` — a cache dir the OS may clear at any time — and the forensic `session.json` (#142) is gated by the retention slider (release default 0). So "the audio is still there" after a failed upload meant "until the next cleanup". The journal closes that gap.
- **Layout:** `filesDir/journal/<sessionId>/` = `session.json` (marker, written first) + `fragment_%04d.json` + `upload_%06d.<ext>`. States `PENDING` → `DONE` | `NEEDS_MANUAL` (the last one is only ever set by #183). Atomic `.tmp` + rename everywhere; the audio is written BEFORE its record, so a crash leaves an orphan file and never a record whose audio is missing.
- **What is journaled:** the **composed upload** (pre-roll + fragment), not the bare fragment — ~1 s pre-roll per fragment (≈2 %), and it makes a retry byte-identical to the original attempt, the property #184's idempotency rests on.
- **Wiring:** `FragmentTranscriber` takes `journal` + `sessionId`; the write-ahead sits in `process()` right after `composeUpload()` and before `sttRunner.run(...)`, the flip after `transcripts[index] = stored`. All journal IO on `Dispatchers.IO` (the worker is Main-dispatched). Best-effort: a journal failure logs and never fails the fragment.
- **Lifecycle:** `VoiceSessionController` creates nothing explicitly (the journal creates its session dir on the first write) and deletes the session inside `discardFragmentSession()` — the single funnel for delivered / cancelled / flushed. The pipeline-**failure** path never reaches it (it parks PAUSED), which is the contract: a failed session keeps its journal until a retry delivers or the user discards it.
- **Cap:** 256 MB over the whole root (`prune`), **no age rule** — an unfinished dictation is never aged away; the newest session and a named live session are never evicted; every eviction logs its reason. Prune runs at app start and after each `deleteSession`.
- **Backup:** `journal/` is excluded in `backup_rules.xml` and in BOTH containers of `data_extraction_rules.xml` (`BackupRulesTest` extended — it pins the exact exclude set and fails on any drift).
- **Deliberate scope cut:** #182 ships **no** unfinished-session scanner (`unfinishedSessions()` is not in the class); cold-start discovery belongs to #185 and is recorded there as its own task.
- **Refactor:** the #132 session-dir clock moved out of `AudioEvidenceStore` into `SessionDirTime` — both stores now order session dirs by the same rule, and `AudioEvidenceStoreTest` stayed green as the regression proof.
- **Tests:** 777 → **802** (`FragmentJournalTest` 13, `SessionDirTimeTest` 4, `FragmentTranscriberTest` +5, `VoiceSessionControllerTest` +2, `BackupRulesTest` +1). No version bump.
- **Not verified:** the force-stop acceptance criterion needs a device (claw has none) — it is an owner check in HANDOFF.md.

## #177 — the IME parks after a send (2026-11-20, shipped)

- **Trigger:** #174 keeps the bar visible after a successful send, but the next bind ran the #165 auto-start and began a fresh take; the bar read as a ready recorder instead of "done, start again when you want".
- **Fix:** pure `service/PostSendParkingPolicy.decide(state, parked, event)` plus the instance flag `postSendParked`, set in `handleCompletedSuccess`. Parked bar = ▶ (`ic_resume`) enabled, Send and Flush disabled, Gear/X enabled, timer hidden. `requestAutoStart` exits on the flag BEFORE the whole #165 path, the deferred first-draw start included; ▶/Send clear the parking and start a fresh take.
- **Field identity decides:** `onStartInputView` clears the flag on a field change; the same field (rotation, hide/show) stays parked; `DISMISSED` changes nothing. The controller is untouched — after a send it is genuinely IDLE, and forcing PAUSED would break the repo-wide meaning of "audio ready, resume pending" (#67/#84/#134) and could revive a delivered dictation.
- **Limit:** the flag is IME instance state — if the service dies after a send, the next bind behaves as before #177. `▶` is acoustically a restart; the content description stays `ime_resume_desc`.
- **Tests:** `PostSendParkingPolicyTest` (12), `ImeCompletedHandoverTest` 3→6. No version bump.

## #165 — auto-start recorded silence on a cold start (2026-11-19, fixed, emulator-proven)

- **Reproduced before the fix on AVD `Medium_Phone_API_36.1`**: `am force-stop` + open a text field → `W ActivityManager: Foreground service started from background can not have location/camera/microphone access` + `E … FGS logic changed: [WIU changed] Orig WIU:PROC_STATE_PERSISTENT New WIU:DENIED`, 19 ms after `onStartInputView`, with the window's `mDrawState=HAS_DRAWN` only afterwards. Emulator precondition without which nothing shows: `settings put secure show_ime_with_hard_keyboard 1` (the AVD advertises a hardware keyboard, so the soft IME never appears) and an auxiliary-IME-aware flow — with only Polished enabled the system refuses the show, so Gboard stays enabled and `ime set` is issued right before the activity launch.
- **Fix (`4955ccc`)**: `AutoStartTiming` parks the auto-start until the input view's first draw; `onWindowHidden`/`onDestroy`/a user tap discard it; the 1500 ms timeout keeps waiting while `isInputViewShown()` and drops otherwise. `MicAccessPolicy` + `AudioRecorder.isClientSilenced()`/`isCapturing()` abort a take whose mic is blocked, 400 ms after the start. New trace rows in `ime-lifecycle.log`: `onWindowShown`, `onWindowHidden`, `firstDraw run=…`, `autostart deferred|dropped|cancelled|still-waiting`, `micGuard mode=… silenced=… capturing=… blocked=…`.
- **Emulator proof after the fix**: same cold start → 0 denial lines, `autostart deferred … drawn=false` → `onWindowShown` → `firstDraw run=FRESH_START` (1.1 s later) → `micGuard mode=0 silenced=false capturing=true blocked=false`; the bar shows a running take (`0:15`).
- **Tests**: `AutoStartTimingTest` (8, incl. the timeout asymmetry), `MicAccessPolicyTest` (7), `ImeAutoStartGateTest` (4 Robolectric on the real service: cold bind starts nothing, the draw starts it, a window hidden before its draw drops it, a stray draw does nothing). The IME test tears its session down in `@After` — a leaked live session polluted `SettingsActivityTest`'s toast assertion once.
- **Closed 2026-11-19 (owner: close autonomously).** Not verified: the S24 Ultra itself (the reporter's device) and Android 12/13 devices, which predate the while-in-use FGS restriction and were never affected. A recurrence reopens the issue; the trace rows name the stage.

## #138 — what shipped (`d0e7dbe`, 2026-10-14)

- **The regression:** after #133 the successful send ends with `switchInputMethod` → IME destroyed → `onDestroy()` IDLE branch → `controller.cancel()` → the never-cleared transcriber success cache was salvaged (`CancelledWithTranscripts`) — error toast + clipboard copy of already-inserted text. Owner report after v1.4.0 daily use.
- **Fix A (root):** consume-once — the success branch of the transcribe job (`VoiceSessionController.stopAndTranscribe`) calls `discardFragmentSession()` (salvage return ignored) after `clearPrepared()`, BEFORE `deliver()`; the transcriber lazily rebuilds per session (unchanged).
- **Fix B (invariant):** `cancel()` salvages only when `state != IDLE` on entry; IDLE cancel = pure teardown no-op (spool/snapshot cleanup preserved). The genuine #113 salvage paths (cancel from RECORDING/PAUSED/PROCESSING) are untouched.
- **Clipboard policy (owner decision):** after a successful insertion the clipboard stays UNTOUCHED — no salvage write, no clearing (clearing would destroy the user's prior clipboard content).
- Tests +1 → **481 green** (regression: success → Completed → teardown cancel emits nothing); `assembleRelease` + pre-push green.

## #134 — what shipped (`c782e88`, 2026-10-13)

- **Entry rule change:** a PAUSED leftover entered on a DIFFERENT field/app is no longer auto-resumed — it is discarded through the normal cancel path (#113 salvage keeps already-transcribed fragments in the clipboard) and a fresh empty recording auto-starts. Same-field return keeps auto-resume (#65 pause→detour→return flow intact); the discriminator is the existing `RotationGate` same-field identity.
- **Shape:** `AutoStartPolicy` collapsed into one pure `entryAction(state, sameField, permission)` → `RESUME | FRESH_START | NONE` (the two booleans are gone); the IME tail maps it — cancel-iff-PAUSED then `startIfPermitted()`. `ImeStartDecision` decision logic untouched (only its PROCEED doc updated); FREEZE (live sessions, rotation, restored snapshots) and PROVISIONAL_FREEZE (same-field PAUSED delayed resume) paths unchanged; the delegated RecognitionService route already always started fresh.
- Tests: `AutoStartPolicyTest` rewritten for the matrix (9 cases) — suite green, pre-push green.


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [workbench.md](workbench.md) — „#185 — the recovery UI: the leftovers become visible and actionable (2026-11-21, shipped)"
