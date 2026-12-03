# Ideen & Vorschläge — Arbeitsbestand des Owners

> **Zweck (Issue #241):** 10–15 ausformulierte Vorschläge in drei Gruppen — Diktat-Qualität/Research,
> Features, UX-Politur. Jeder Vorschlag: Was, Nutzen, grober Aufwand im Stack dieser App
> (Kotlin, Plattform-Views, kein Hilt/Room/Compose/Material).
> **Gebrauch:** Der Owner blättert und sagt, was ihn reizt; die Ausgewählten werden eigene Issues.
> Abgehakt wird direkt hier. Stand: 2026-12-03 (Subagent-Recherche über docs/ai, offene Issues #129/#130/#215/#216/#156, Code-Stichproben).

---

## Gruppe 1 — Diktat-Qualität / Research

### 1. Seam-Parameter-Forschung abschließen und echte Release-Defaults ziehen *(aus #129/#130)*
**Was:** Den Mess-Track von #129 zu Ende fahren: eigene Diktate auf dem OnePlus sammeln (Retention-Slider hoch), per `:analyzer pull/scan` auswerten, den REAL-`qualityMin` aus einem kranken Seam ableiten, `axisK=0.75` als Default übernehmen — danach die PROVISIONAL-Defaults (0.65/100/10.0) in einem 1.6.x-Patch ersetzen.
**Nutzen:** Gemessene statt vorläufige Parameter — die letzte offene Qualitätsgewähr des Word-Split-Schutzes (#130).
**Aufwand:** Klein — Infrastruktur steht komplett; reiner Mess- + Konstanten-Change. ☐

### 2. STT-Modellvergleich auf echten Diktaten *(neu)*
**Was:** Einmaliger A/B-Lauf: dieselben gespeicherten Diktate durch gregor `large-v3`, Groq und OpenRouter-Transcription spielen (Qualität, Geschwindigkeit, Kosten); Empfehlung dokumentieren.
**Nutzen:** Objektive Antwort, welcher der drei parallelen Endpunkte für welchen Zweck gewinnt — ohne Modellraten.
**Aufwand:** Klein — `:analyzer` kann Replay + RTF-Reports (#148) bereits; nur Skript + Report. ☐

### 3. Loop-Schutz auf alle Fragmente ausweiten *(neu, Basis: #122/#123-Pitfalls)*
**Was:** `LoopGuard.collapse()` greift heute nur bei erzwungenen Brüchen (`seamForced`); Whisper-Loops propagieren aber über den Prompt in Folgefragmente. Guard vor JEDEM Store/Prompt ausführen.
**Nutzen:** Selten (~6 % der Diktate), aber verhindert die Kaskade, in der ein Loop mehrere Folgefragmente zerstört.
**Aufwand:** Sehr klein — eine Aufrufstelle verallgemeinern, Gate-Tests als Muster vorhanden, kein neues Setting. ☐

### 4. STT-Fachwortschatz als „Vokabular"-Setting *(neu)*
**Was:** Kleines Freitextfeld (Advanced): Eigennamen, Fachbegriffe, Schulvokabular — an den bereits bestehenden STT-`prompt`-Parameter angehängt (Kanal ist auf der Leitung bewiesen, #224).
**Nutzen:** Beim deutsch/englischen Diktieren mit Eigennamen (SchülerInnen, HTL-Begriffe) sinkt die Rate falsch geschriebener Namen deutlich.
**Aufwand:** Klein — Feld bewusst klein halten (~1–2 Sätze); der #117-400-Fallback deckt ablehnende Provider ab. ☐

### 5. Chunk-Cap konsistent auf 5 Minuten (600 s → 300 s) *(neu, aktiver Pitfall bis #120)*
**Was:** `WavChunker.MAX_CHUNK_SECONDS = 600.0` verletzt die gemessene 5-Minuten-Regel (gregor-VAD kollabiert, GROQ degradiert) — Cap senken, jeden künftigen Bulk-Pfad daran klemmen.
**Nutzen:** Schutz vor der gemessenen 2,3×-Halluzinationsklasse bei langen Diktaten (>5 min).
**Aufwand:** Minimal — eine Konstante + Tests; der Fragment-Pfad ist längst darunter. ☐

---

## Gruppe 2 — Features

### 6. OpenRouter-Transcription-Modelle wählbar machen *(aus #215, 1.6.x-Kandidat)*
**Was:** `fetchSttModels()` fragt OpenRouter zusätzlich nach `?output_modalities=transcription`, der STT-Filter erweitert sich (assemblyai, deepgram, `*-transcribe`, elevenlabs scribe), handgetippte Modelle werden trotz Cache-Liste zugelassen (mit Warnung), `baseUrl` bekommt fehlende Slashes automatisch.
**Nutzen:** Provider-Wechsel ohne URL-Casing-Workaround; der OpenRouter-Account wird voll nutzbar.
**Aufwand:** Klein-mittel — Settings-Code, kein Wire-Change. ☐

### 7. Diktate-Auto-Backup als Markdown-Journal *(neu, baut auf #223-SAF auf)*
**Was:** Optionales SAF-Ziel: jedes polierte Diktat wird automatisch als Markdown-Datei (Datum, App, Raw/Polished) in einen externen Ordner geschrieben.
**Nutzen:** Dauerhaftes Archiv über Gerätewechsel/Neuinstallation hinaus — der tägliche Lehrer-Diktatstrom ist gesichert, die Workbench-Ringe entlastet.
**Aufwand:** Klein-mittel — SAF-Tree-URI im SettingsStore, Append am Pipeline-Ausgang, eine Advanced-Checkbox. ☐

### 8. Provider-Profile mit Schnellwechsel (STT+LLM-Paar) *(neu)*
**Was:** Benannte Profile („Alltag Groq", „Qualität gregor", „OpenRouter-Archiv"), die STT- UND LLM-Konfig gemeinsam speichern; Umschalten mit einem Klick. Token-Vault (#214) bleibt unverändert.
**Nutzen:** Der Wechsel zwischen den Endpunkten (Kosten vs. Qualität vs. eigener Server) wird zum Ein-Klick-Tausch ohne Token-Neueingabe.
**Aufwand:** Mittel — Profile als JSON-Erweiterung der Provider-Prefs (Muster `ConfigTransfer`). ☐

### 9. Erkannte Sprache im Balken zeigen (DE/EN-Mix) *(neu)*
**Was:** Die im `verbose_json` ohnehin gelieferte Sprache als Mini-Chip in der Mitschrift-Leiste — `LanguageMapper` existiert, der Name/Code-Pitfall ist gelöst.
**Nutzen:** Beim gemischten Diktieren sieht man sofort, welche Sprache der Decoder je Fragment gewählt hat — Misserkennung fällt auf, bevor sie poliert wird.
**Aufwand:** Klein — Feld im Response vorhanden, Anzeige in der `dictation_transcript`-Zeile. ☐

### 10. Zielsprache pro gelernter App merken *(neu, Muster `KnownApp.wrapWidth`)*
**Was:** `targetLanguage` optional pro App überschreibbar (Markor = „keep language", Chat-Apps = Übersetzen).
**Nutzen:** Verschiedene Kontexte, verschiedene Ziele — ohne ständiges Umschalten des Dropdowns.
**Aufwand:** Klein-mittel — ein Feld in `KnownApp`, Auflösung `appOverride ?: global`. ☐

---

## Gruppe 3 — UX-Politur

### 11. Button-Leiste unter der Navigationsleiste auf One UI beheben *(aus #216, 1.6.x-Kandidat)*
**Was:** Auf dem Galaxy S23 (3-Button-Navigation, Android 15+) liegen die fünf Kern-Buttons (X/⌫/Mistkübel/⏸/Send) teils unter der Systemleiste — Inset-Behandlung (#157) härten (Fallback-Padding, Inset-Diagnosezeile existiert).
**Nutzen:** Der Send-Button ist die Oberfläche JEDES Diktats — ein verdeckter Send ist der schlimmste denkbare Politur-Fehler.
**Aufwand:** Klein-mittel, device-abhängig; Verifikation braucht das S23 bzw. den Owner-Report. ☐

### 12. UI-Redesign als 1.6.x-Patch-Wellen — IME, Workbench, Settings *(Owner-geplant, läuft als #235-Verfahren)*
**Was:** Die gründliche Oberflächen-Auffrischung als Serie kleiner Patches statt Big-Bang: zuerst IME (inkl. #216), dann Workbench, dann Settings; jede Welle mit Owner-Prüfung über den Alpha-Kanal.
**Nutzen:** Tägliche Flächen, kleines Risiko pro Welle, Vergleichbarkeit gegen 1.6.0.
**Aufwand:** Organisatorisch klein; Plattform-Views-Grenze bleibt Leitplanke. ☐

### 13. README-/Store-Screenshots nach dem stabilisierten Redesign *(aus #156)*
**Was:** Ein Capture-Lauf aus dem Release-Build, sobald das Redesign steht: IME mit Mitschrift, Settings, Workbench + Recovery, drei Fastlane-Store-Shots.
**Nutzen:** README und F-Droid-Store sind die ersten Berührungspunkte — aktuelle Screens verkaufen die neue Mitschrift korrekt.
**Aufwand:** Klein, bewusst NACH Welle 12 geordnet (sonst sofort stale). ☐

### 14. „Was die App über dich gelernt hat" — Lern-Daten sichtbar machen *(neu)*
**Was:** Gelernte Apps, Token-Vault-Verhalten und Profile-Auto-Werte (#124) unter einem gemeinsamen Settings-Abschnitt bündeln — inkl. der existierenden Löschen-Wege.
**Nutzen:** Kontrolle auf einen Blick: sehen, was gemerkt wurde, gezielt löschen statt im Prefs-JSON graben.
**Aufwand:** Klein — reine Settings-UI-Gruppierung. ☐

### 15. Fehler-Journal-Zusammenfassung in der Workbench („Gesundheits-Zeile") *(neu)*
**Was:** Dezente Header-Zeile: „38 Diktate · 36 sauber · 2 selbstgeheilt" über die letzten N Tage — Daten liegen vollständig in `session.json`/Fragment-Journal.
**Nutzen:** Qualitäts-Trends des Alltagsdiktats sichtbar, ohne `adb`-Log-Lesen.
**Aufwand:** Mittel-klein — Aggregation über vorhandene Bundles, Anzeige im Redesign-Header (Welle 12). ☐

---

## Quellen-Mapping
Aus offenen Issues direkt: **1** (#129/#130), **6** (#215), **11** (#216), **13** (#156), **12** (Owner-geplant, Verfahren jetzt #235). Neu (aus Wissensbasis): **2** (#148-Infra), **3** (#122/#123), **4** (#224/#117), **5** (Pitfall #120), **7** (#223-SAF), **8** (#214-Vault/ConfigTransfer), **9** (LanguageMapper), **10** (`KnownApp.wrapWidth`), **14** (#124), **15** (#225).

## Abhängigkeits-Hinweise
- **12** ist das Dach, unter dem 11, 13 und die #235-Verfahrens-Wellen fahren.
- **1** liefert die gemessenen Defaults, die **2** objektiv verifizieren kann.
- **7** und **8** berühren beide die Settings-Struktur — nacheinander.
