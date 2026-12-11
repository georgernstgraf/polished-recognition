---
type: Handoff
title: Handoff
description: Open tasks for the next agent session.
tags: [knowledge, handoff]
generated: { by: opencode/knowledge-persistence, at: 2026-12-11T02:35:00Z }
status: stable
---

# Hand Off

**NÄCHSTE SESSION — #245 ist durch, #246 ist der nächste Schritt.** Die SDK-Welle A ist als
**1.6.1/10601** ausgeliefert (Bump `bc0b0c5`, Pin `465cdf1`, Tag `v1.6.1` separat gepusht,
Alpha-Upload über `release.yml`; Whatsnew 193 Zeichen). Die Stationen kurz:

1. `minSdk` 29 + FGS-Typ-Guard (die Mikrofon-Konstante ist API 30) — Lint erzwungen, genau
   zwei `InlinedApi`-Funde, danach 0 Findings; Release-Compile warnungsfrei.
2. API-29-Test-Legs (Robolectric 29) für IME-Insets, Rebind-Churn, Toast-Strips, Clipboard;
   erzwungene Suite 1408 Tests / 0 Fehler.
3. Emulator-Matrix (13 Punkte) auf `Medium_Phone_API_29` — ohne Regressionsbefund.
4. **Encoder-Evidenz:** der Emulator kann kein OGG (Goldfish-Images registrieren keinen
   Opus-Encoder) → Kontingenz an den Owner → **auf dem S5 (klte, LOS 17.1) belegt**:
   vier Fragmente `mode:"ogg"`, `mediaType:"audio/ogg"`, `OggS`, kein `fallback`.
   Details in [state/build-release.md](state/build-release.md) („#245"), Entscheidung in
   [decisions/build-release.md](decisions/build-release.md) (2026-12-11).
5. Doku-Sweep: vier falsche „API 30"-Aussagen → „seit API 29", alle minSdk-Floor-Aussagen
   auf 29, README-Nutzerzeile „Requires Android 10 (API 29) and newer.".
6. Geräte: `68251JEA307489`, `f6de166c`, `d890cc9e` alle auf 1.6.1 in place;
   `R7SRB06XF5K` war nicht angeschlossen.

**Nächster Schritt: #246 (targetSdk 37)** — `ACCESS_LOCAL_NETWORK`-Konzept, CT-Verifikation,
`OldTargetApi`-Einlösung, Update-Notices im selben Zug, Play-Deklaration 25.08.2027. Danach
#247 (Aufräumen) und Watch #248. Der Issue-Abschluss von #245 (Kommentar + `owner-verdict`)
ist Sache des Orchestrators.

**NÄCHSTE SESSION — FREI. Die Feedback-Runde #270 ist ABGESCHLOSSEN; das Owner-Verdikt ist
vollständig.** Der Owner hat am 2026-12-10 (spät) sein finales Gerät-Verdikt gegeben:
**„für mich ist das sandwich-epic erledigt. oder willst noch dass ich konkret was abchecke?"**
Alle 14 Befunde der Runde sind umgesetzt und am Gerät GUT. Die Stationen:

1. „zugeklappt on entry und last-app-logo" — Befunde 13 (ruhiger Eintritt: beide Sektionen
   starten zugeklappt, keine Tastatur bis auf Aktion; `9948de4`) und 14 (Last-App-Logo auf
   allen vier Share-Buttons; `f772c68`) gut (Issue-Kommentar 7602216673).
2. „passt super jetzt" — nach der Root-Cause-Diagnose (Android-11-Paketsichtbarkeit ohne
   `<queries>`/`ACTION_SEND text/plain` → `NameNotFoundException`, AdaptiveIconDrawable mit
   LEEREN Bounds) und dem Manifest-Fix `dd6d183`; Beweis im Log:
   `icon=AdaptiveIconDrawable Rect(0, 0 - 0, 0)`. Fallstrick in `pitfalls/workbench.md`.
3. Das finale Verdikt (siehe oben).
4. Zu den drei offenen Punkten: **„2 vergessen wir 3 auch und 1: da passt auch alles"** —
   (1) die letzten Checklistenpunkte (Befund 9 ◀/Black Screen, Befund 11 Vorschau-Vertrag)
   sind am Gerät GUT; (2) das Watch-Item **Phantom-Leerzeichen** und (3) die
   **A03-Streifen-Diktat-Weisung** sind FALLSCHLOSSEN (2026-12-10) — der Owner lässt beide
   fallen, ohne Charakterisierung; es gibt keinen offenen Eintrag mehr dazu.

Schluss-Doku erledigt: die FEATURES-Sätze der Runde stehen in `docs/FEATURES.md`
(Schlusskommentar in #270 = Issue-Kommentar 7603118749); die Wireframe-Lektion des Owners
(„das Zeichnen des Bildes (wireframe) hat es dann gebracht") steht in
`CONVENTIONS.md` → „Owner Workflow". **Das Issue #270 ist GESCHLOSSEN (2026-12-10, spät):
der Owner erklärte „Epic 270 ist hiermit ABGENOMMEN!" — mit diesem ausdrücklichen Wort hob
er die Konvention „der Agent schließt nie" selbst auf; der Abschluss-Kommentar ist
7603322829.** Die älteren Verdikt-Warteschlangen (#222, #224–#226, #228–#229, #233, #238–#240) bleiben als
bestehende offene Issues stehen — sie gehören NICHT zum Sandwich-Epic und warten auf ihr
eigenes Gerät-Verdikt. Die Sandwich-Familie selbst (#249 Epic, #242, #251–#268) ist am
2026-12-10 auf das Owner-Abnahme-Wort hin geschlossen (reason completed, je Ticket ein
Verweis auf das #270-Schlussverdict).

**Was bleibt:**

- Die SDK-Wellen **#245/#246/#247** + Watch **#248** — die nächste Session kann dort
  anfangen, es wartet nichts mehr hinter einer Abnahme.
- Die älteren, davon unabhängigen Verdikt- und Watch-Punkte (verdict queue in `STATE.md`,
  #129, F-Droid-Pickup, Palette-Ausbreitung) bleiben, wie sie sind.
- Geräte-Randnotiz (nicht blockierend): das Pixel startet die App nicht per USB
  (`Error type 3`, GrapheneOS-USB-Sperre — Neustart/Entsperren löst es mutmaßlich).

**Automation:** issue-janitor (cron Mo 09:00 Europe/Vienna) ist aktiv — nichts zu tun.
