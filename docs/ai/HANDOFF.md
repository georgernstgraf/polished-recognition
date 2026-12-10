---
type: Handoff
title: Handoff
description: Open tasks for the next agent session.
tags: [knowledge, handoff]
generated: { by: opencode/knowledge-persistence, at: 2026-12-10T22:35:00Z }
status: stable
---

# Hand Off

**NÄCHSTE SESSION — Befunde 13 + 14 sind UMGESETZT, Owner-Verdikt am Gerät offen.** Der Owner
hat am 2026-12-10 die zwei angekündigten Befunde nachgeliefert und sie sind noch in derselben
Session umgesetzt: **Befund 13** (On-Eintrag RUHT — beide Sektionen starten zugeklappt, keine
Tastatur mehr beim Resume; Tastatur nur über ＋, Vorschau-Tap, Take-Start; offizielle Umkehr
von #173-Entscheid 4 + #189-Eintragsvertrag, Commit `9948de4`) und **Befund 14** (Share-Logo:
Paket-Fallback aus `lastShareComponent`, wenn `lastShareTarget` blank ist — denselben
`ShareTarget.parse`-Parser wie die Direkt-Teil-Leiter; Logo auf 32 dp gepinnt — der „früher zu
gross"-Schutz; idempotentes Repaint im `render()`, Commit `f772c68`); dazu die
**ROOT CAUSE** hinter dem fehlenden Logo: Android-11-Paketsichtbarkeit — ohne
`<queries>`/`ACTION_SEND text/plain` wirft `getApplicationIcon` am Gerät
`NameNotFoundException` (Robolectric sieht das nie), und das AdaptiveIconDrawable
kommt mit LEEREN Bounds (der 32-dp-Pin ist RENDER-Bedingung). Manifest-Fix
`dd6d183`, Owner-Urteil: „passt super jetzt"; Fallstrick in `pitfalls/workbench.md`.
Beide gepusht, Hook-Suite
grün, auf allen drei Geräten installiert (opo, A03, drittes Gerät). Checkliste im
Bericht; **Owner-Verdikt 2026-12-10 spät: beide GUT** (Issue-Kommentar
7602216673). Das Gesamt-Verdikt über die Runde bleibt beim
`owner-verdict`-Label, das Issue wird NIE vom Agenten geschlossen.

**Owner-Zwischensignal (2026-12-10, spät, nach dem Befund-12-Install `c8440fc` auf allen
drei Geräten):** „wow das passt jetzt sehr super" — das Band-freie Verhalten (Leisten immer
sichtbar, Text gleitet sauber darunter, Vorschau-Vertrag) ist am Gerät GUT. Das ist ein
positives ZWISCHENurteil, kein formales Gesamtverdikt über die ganze Checkliste —
`owner-verdict` bleibt.

**#270 — Feedback-Runde zur Sandwich-Abnahme, MEHRERE Punktelieferrunden, läuft.** Zwölf
Befunde sind umgesetzt: die ersten 6 (`64cec85`), 7+8 (`ee88b4d`), 10 (`290a9b9`), 9
(`854ac0e`), 11 (der Vorschau-Vertrag-Commit `08cd50f`) — alle gepusht, Hook-Suite grün, auf
allen drei Geräten installiert. Dazu:

- **Befund 12 (Band-Clipping GANZ RAUS) — GEFIXT (Owner-Entscheid B, Abend 2026-12-10):** der
  Owner-Screenshot 21:49 am opo (tief gescrolltes offenes Feld) zeigte den Text, aber ALLE
  VIER Klebeleisten fehlten — die Leisten sind die Ränder des Bandes und Kinder des
  geclippten ScrollView, der Clip malte sie fort, sobald das Band geschlossen war (tiefer
  Scroll; bei `scrollY = 0` war das Band offen, deshalb zeigte flaches Testen es nie). Das
  Band-Clipping ist KOMPLETT stillgelegt: `StableScrollView.setContentBand` + draw-Clip,
  `StickyBars.topBand`/`bottomBand` samt Band-Tests gelöscht — die Klasse ist wieder der
  reine #240-Verweigerer. Die Maske ist NUR der 100 % opake Vorkomposit (`pill_accent` hell
  `#B1C2A8`, nacht `#23341E`, unverändert); die Pinning-Arithmetik ist unberührt. Die
  Koordinatenraum-Lektion aus Befund 9 bleibt verallgemeinert in `pitfalls/workbench.md`.
- **Befund 9 (Black Screen auf ◀) — GEFIXT (`854ac0e`), die Fix-Diagnose blieb die Fund-**
  **geschichte des Befunds 12:** der Band-Clip stand im falschen Koordinatenraum
  (View-Space statt Content-Space — der Canvas eines Kind-Draws ist bereits
  um −scrollY verschoben); tief unten clippte er den ganzen Viewport weg. Der
  Content-Space-Pin in `WorkbenchStickyBarsTest` ist mit dem Band selbst (Befund 12) wieder
  gegangen; die Lektion lebt in `pitfalls/workbench.md`.
- **Befund 11 (Vorschau-Vertrag) — UMGESETZT (unverändert, auch nach Befund 12):** beide zugeklappten Vorschau-EINE Regel: 7
  umbrochene Zeilen (`WorkbenchPreviewPolicy`), innen scrollbar, bleibender Daumen als
  Aufforderung, Scroll-Position lebt EINEN Seitenbesuch (Seitenwechsel vergisst, Churn/Zuklappen
  hält). Polished hat jetzt seinen eigenen Cap-Scroller; `WorkbenchRawHeights` (½-Fenster-Regel)
  und der #260-Drei-Zeilen-Entscheid sind begraben (HISTORY). Der Vertrag steht im
  decisions-Eintrag „Befunde 9+11".

**Was bleibt:** (0) die ZWEI angekündigten neuen Befunde (oben — der nächste Session-Auftrag).
(1) Owner-Verdikt am Gerät zu ALLEN zwölf Befunden (Issue-Kommentar mit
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
