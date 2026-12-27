# Corpus `bist-01` — Bist-class sick-seam material (#129 track A)

Purpose: the **counter-check** (owner decision 2026-10-15: „beides doppelt prüfen" — check both twice) for the
`qualityMin` decision from #129. The natural find from real dictations **decides** the gate
(see #129 body, track B); this corpus **brackets** it and **counter-checks** the confirmed
knobs (axisK=0.75, axisC=100.0, marginKMs=150, searchSpan=lateHalf).

Background (#126): the sick seam occurs when the silence-run centre cut falls into the
voiceless consonant tail of a word-final /st/ — the word duplicates at the
fragment join („…informiert bist ⏸ Jedenfalls…" → „bist bist"). The `quality` block's Q
measures that; `qualityMin` decides whether the seam is stitched.

## Recording instructions (owner)

- **Material:** German sentences that end in **ist / bist / kannst / musst / erst**,
  directly followed by a **deliberate pause (~0.8–1.5 s)**. After that the next sentence
  continues normally.
- **Example sentences:** „Ich habe dich verstanden bist du bereit" (pauses after „bist"),
  „Was du heute kannst das Morgen auch", „Wer das lesen musst hat Glück", „Erst gestern
  war ich dort" — vary freely, speak naturally, NO studio air.
- **Recording units:** 3–8 sentences per file (~10–60 s of coherent material per
  file) — the pipeline auto-sizes fragments at ~10 s; several seam positions per file
  increase the hit probability.
- **Conditions:** quiet room, normal speaking distance to the microphone, normal volume
  (no whispering — the 6 dB whisper regime is already documented from #126; here it is
  about the normal speaking register that the daily driver sees).
- **File-name convention:** `<word>_<NN>.<ext>` — e.g. `bist_01.m4a`, `kannst_02.wav`,
  `ist_03.ogg`, `erst_04.m4a`, `musst_05.m4a`. The class is derived from the prefix
  (bist/ist/kannst/musst/erst/other — `other` = control material without /st/ ending).
- **Raw material:** simply put it into `raw/` (any format — m4a/ogg/wav; the
  device recorder, a desktop microphone, doesn't matter). `raw/` is git-ignored.

## Build (blueprint from tools/seam-study/corpus/build.sh)

```bash
cd corpora/bist-01 && ./build.sh
```

`build.sh` converts everything from `raw/` via ffmpeg to **16 kHz / mono / pcm_s16le**
into `wavs/`, verifies every file via ffprobe (parameters + duration), computes the
sha256 and generates `manifest.json` (classes from the file-name prefixes). Then —
build the analyzer once, then the sweeps (the `run` command is resume-safe: completed
runs are skipped via `results/<run-id>/`):

```bash
BIN=$REPO/analyzer/build/install/analyzer/bin/analyzer    # after: ./gradlew :analyzer:installDist

# bracketing sweep over qualityMin (each value = its own run-id):
for qm in 1 2.5 5 10 20 40; do
  ANALYZER_STT_TOKEN=<token> $BIN run --corpus bist-01 --run-id sweep-qm-$qm --quality-min $qm
done

# counter-check of the confirmed knobs (#129: axisK=0.75, axisC=100.0, marginKMs=150, lateHalf):
ANALYZER_STT_TOKEN=<token> $BIN run --corpus bist-01 --run-id doublecheck-prod \
  --axis-k 0.75 --axis-c 100.0 --margin-k-ms 150 --search-span lateHalf

# cross-corpus comparison (clean baseline vs bist):
$BIN compare ../../corpora/seam-study-01/results/<run-id> results/<run-id>
```

(Never commit the token — `ANALYZER_STT_TOKEN` or `--stt-token`; the gregor token comes
via `ssh gregor 'sudo docker inspect whisper | grep -i WHISPER_API_KEY'`.)

## Status

- [ ] Owner recordings in `raw/` (target: ≥15 sentences across all 5 word classes + 2–3 `other` controls)
- [ ] `./build.sh` → `wavs/` + `manifest.json`
- [ ] `run` sweep → `results/`
- [ ] `compare` against seam-study-01 → bracketing result on #129
