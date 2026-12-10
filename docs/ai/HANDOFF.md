---
type: Handoff
title: Handoff
description: Open tasks for the next agent session.
tags: [knowledge, handoff]
generated: { by: opencode/knowledge-persistence, at: 2026-12-10T22:35:00Z }
status: stable
---

# Hand Off

**#270 — Feedback-Runde zur Sandwich-Abnahme, MEHRERE Punktelieferrunden, läuft.** Die ersten
6 Punkte sind umgesetzt (`64cec85`, gepusht, Hook-Suite grün) und auf ALLEN DREI Geräten
installiert (Owner lief selbst `installrelease`). Danach kamen vier weitere Befunde:

1. **Befund 7 (durchscheinende Leisten) — GEFIXT:** die 30-%-Alpha-Pille machte die
   #266-Sticky-Leisten zu Fenstern. `pill_accent` ist jetzt der VORKOMPOSIT als opake Farbe
   (hell `#B1C2A8`, nacht `#23341E`); `SurfacePaletteContrastTest` pinnt Opazität statt
   Transparenz (Kontrast unverändert 5,50/7,30 — die Werte waren schon auf dem Komposit
   gerechnet). Umgesetzt, Tests grün, installiert — **noch nicht committet** (siehe unten).
2. **Befund 8 (Scroll-Band) — GEFIXT, ABER IM VERDACHT:** Owner: „die Stickyness ist perfekt,
   aber der scrollbereich muss genau den Platz zw. den Leisten sein". Umgesetzt:
   `StickyBars.topBand`/`bottomBand` (pure, +4 Tests in `StickyBarsTest`) leiten das Band aus
   derselben Geometrie wie die Translations her, `applyStickyBars` nimmt max/min über beide
   Sektionen, `StableScrollView.setContentBand` clippt jeden Draw (`canvas.withClip` — Lint
   verlangt KTX, kein save/clipRect/restoreToCount). Scroll-REICHWEITE unangetastet (an den
   Enden offenes Band, das Textende bleibt erreichbar — kein Feedback-Loop).
3. **Befund 9 (BLACK SCREEN auf ◀) — OFFEN, Aktiv-Debugging:** Owner: „wenn ich ganz oben auf
   die back `<-` Taste drücke wird kompletter bildschirm schwarz — es ist kein reines schwarz,
   sondern ein text-input feld". Am opo reproduziert und charakterisiert: das rohe EditText ist
   EXPANIERT und füllt den Screen, der Header/Stempel sind weg (weggescrollt oder GONE), die
   Polished-Sektion fehlt, unter dem sichtbaren Textende ist SCHWARZ; oft transient (erholt
   sich beim nächsten Layout-/Scroll-Durchlauf). **Diagnosestand:**
   - Instrumentiert: `Log.d("WorkbenchBand")` in `WorkbenchActivity.applyStickyBars` und
     `StableScrollView.setContentBand` (TEMPORÄR — vor dem finalen Commit streichen oder als
     Entscheidung behalten).
   - Band-Werte in allen gefangenen Frames SAUBER (`270..1146`, `0..1416`, `0..2196` — keine
     invertierten/off-screen-Werte). Die Clip-Mathematik kann mathematisch KEIN Voll-Schwarz:
     `bandTop ≤ barHeight`, `bandBottom ≥ windowH − barH`.
   - Ein uiautomator-Dump im Black-Zustand zeigte `workbench_scroll` OHNE Kinder (und ein
     früherer: Header + Polished-Sektion GONE, Feld auf volle Höhe gestreckt) — MEHRERE
     Hinweise auf einen Ring-/Render-Zustand, nicht auf den Clip. ABER: Dumps im Übergang
     können trügen (Shade-Fokus des Owners, Zwischenframes).
   - **Nächster Schritt (konkret):** den Owner die Sequenz MIT Instrumentierung fahren lassen
     (langs Diktat → Feld offen, Tastatur → scrollen → ◀) und SOFORT `adb logcat -d -s
     WorkbenchBand:D` lesen; parallel `navigate(older = true)` (`WorkbenchActivity.kt:869`)
     und den Render-Pfad prüfen, ob ein Ring-/Index-Zustand (z. B. Übergang compose ↔ stored)
     Feld sichtbar + Sektionen kollabieren lassen kann; Robolectric-Test schreiben, der
     „scrolle tief, Tastatur zu/auf, ◀" fährt und die Band-Werte + Sichtbarkeits-Matrix pinnt.
   - Der Screen-Verdacht Nr. 2: die Interaktion Band-Clip × `scrollRawToCaret` (Caret-Snap
     während des Seitenwechsels) — der Caret-Snap feuert beim ◀ (Textwechsel re-armed den
     Gate) und scrollt, während die Sektions-Geometrie noch alt ist.
4. **Befund 10 (Teilen-Chip) — OFFEN, klar beschrieben:** der Chip-Disc („elliptischer
   background", das Oval entsteht, weil der Disc die Spaltenbreite füllt) fliegt komplett raus:
   `bar_share_direct` verliert `android:background="@drawable/app_icon_chip"` (und die
   `scaleX/Y=1`-Ausnahme kann dann entfallen — der Disc-Clip-Grund ist weg), Dummy UND später
   das echte Logo sitzen DIREKT auf dem Pillen-Grün. Mitziehen: `app_icon_chip` + `logo_chip`
   löschen (beide Paletten), `SurfacePaletteContrastTest` (Logo-Chip-Test + Wiring-Pin),
   `WorkbenchLayoutPolicyTest` (background-Pin → „kein background-Attribut"), KDoc in
   `SharePair`/`workbench_bar_share.xml`, help.html-Absatz. Owner-Befund-Wortlaut im
   Chat; „bitte rückfragen, wenn das nicht klar ist" — es ist klar.

**Repo-State:** die Befund-7/8-Umsetzung (opake Pille, Band-Clip, `StickyBars`-Erweiterung,
Tests, knowledge-Updates in decisions/pitfalls/state/workbench + ARCHITECTURE.md) liegt
UNCOMMITTED im Arbeitsverzeichnis, zusammen mit den temporären Diagnose-Logs. Die
Persistenz-Pass (HANDOFF/STATE/HISTORY/index/log, okf-check) ist TEILWEISE: decisions/,
pitfalls/, state/, ARCHITECTURE.md sind auf #270-Stand (inkl. Befunde 7/8); HISTORY.md,
STATE.md, `index.md`-Zähler und `log.md` fehlen noch. FEATURES.md-Satz kommt beim Issue-Schluss.

**Nächste Session:** (1) Befund 9 debuggen (Schritte oben), (2) Befund 10 umsetzen, (3) Diagnose-
Logs entscheiden, (4) Suite grün → Commit(s) mit #270 → Push (pre-push-Hook läuft), (5)
Persistenz-Pass fertigstellen (HISTORY/STATE/index/log + okf-check), (6) Issue-Kommentar mit
Befunden 7–10 + Owner-Checkliste, `owner-verdict`-Label bleibt.

**Aus der Wellen-Abnahme noch offen (unverändert):** das Pixel startet die App nicht (`Error
type 3`, GrapheneOS-USB-Sperre — Neustart/Entsperren löst es mutmaßlich); auf dem A03 rutschte
ein Streifen-Diktat ein (im #265-Kommentar offengelegt). Die übrige Verdikt-Warteschlange
(#251–#268 + #242 etc.) bleibt; die SDK-Wellen #245/#246/#247 + Watch #248 warten hinter der
Abnahme. Details in `state/workbench.md` + `STATE.md`.

**Automation:** issue-janitor (cron Mo 09:00 Europe/Vienna) ist aktiv — nichts zu tun.
