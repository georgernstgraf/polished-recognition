---
type: Handoff
title: Handoff
description: Open tasks for the next agent session.
tags: [knowledge, handoff]
generated: { by: opencode/knowledge-persistence, at: 2026-12-10T21:06:52Z }
status: stable
---

# Hand Off

**#270 — Feedback-Runde zur Sandwich-Abnahme, MEHRERE Punktelieferrunden, läuft.** Zehn
Befunde sind umgesetzt: die ersten 6 (`64cec85`), 7+8 (`ee88b4d`), 10 (`290a9b9`) — alle
gepusht, Hook-Suite grün, auf allen drei Geräten installiert. Dazu:

- **Befund 9 (Black Screen auf ◀) — GEFIXT (`854ac0e`):** der Band-Clip stand im falschen
  Koordinatenraum (View-Space statt Content-Space — der Canvas eines Kind-Draws ist bereits
  um −scrollY verschoben); tief unten clippte er den ganzen Viewport weg. Fix: Clip = Band +
  scrollY; live am opo bestätigt (scrollY 5891, Band 270..1146, Viewport∩Clip im falschen
  Space = leer). Die temporären `WorkbenchBand`-Logs sind weg, der Content-Space-Pin steht
  in `WorkbenchStickyBarsTest`.
- **Befund 11 (Vorschau-Vertrag) — UMGESETZT:** beide zugeklappten Vorschau-EINE Regel: 7
  umbrochene Zeilen (`WorkbenchPreviewPolicy`), innen scrollbar, bleibender Daumen als
  Aufforderung, Scroll-Position lebt EINEN Seitenbesuch (Seitenwechsel vergisst, Churn/Zuklappen
  hält). Polished hat jetzt seinen eigenen Cap-Scroller; `WorkbenchRawHeights` (½-Fenster-Regel)
  und der #260-Drei-Zeilen-Entscheid sind begraben (HISTORY). Der Vertrag steht im
  decisions-Eintrag „Befunde 9+11".

**Was bleibt:** (1) Owner-Verdikt am Gerät zu ALLEN zehn Befunden (Issue-Kommentar mit
Checkliste ist gepostet; `owner-verdict`-Label bleibt — das Issue wird NIE vom Agenten
geschlossen). (2) der FEATURES-Satz kommt erst beim Issue-Schluss. (3) Watch-Item
**Phantom-Leerzeichen** — Owner-Beobachtung aus der Abnahme, noch NICHT charakterisiert
(im Issue und in `docs/ai/` bislang ohne Eintrag): beim nächsten Geräte-Kontakt klären, WO
sie auftreten (IME-Komposition, Store-Text oder Polished-Ergebnis) und sie dann als
pitfalls-Eintrag oder Issue persistieren. Die übrige Verdikt-Warteschlange (#251–#268 +
#242 etc.) bleibt; die SDK-Wellen #245/#246/#247 + Watch #248 warten hinter der Abnahme.
Details in `state/workbench.md` + `STATE.md`.

**Aus der Wellen-Abnahme noch offen (unverändert):** das Pixel startet die App nicht (`Error
type 3`, GrapheneOS-USB-Sperre — Neustart/Entsperren löst es mutmaßlich); auf dem A03 rutschte
ein Streifen-Diktat ein (im #265-Kommentar offengelegt).

**Automation:** issue-janitor (cron Mo 09:00 Europe/Vienna) ist aktiv — nichts zu tun.
