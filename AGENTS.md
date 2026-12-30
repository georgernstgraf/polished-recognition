# Polished Recognition — Android RecognitionService

## Agent Instructions

This project is a focused Android `RecognitionService`. It should be straightforward to clone, build, and contribute to.

**Guidelines:**
- Follow standard git/github operations (commit, push, PR)
- Use `AGENTS.md` for project-specific instructions
- Use `docs/ai/` knowledge files for persistent context (bootstrap sequence below)
- Follow project-specific conventions documented in `docs/ai/CONVENTIONS.md`

## Project Identity

An Android `RecognitionService` that captures voice input from any keyboard microphone and transcribes/translates it using configurable, provider-agnostic, OpenAI-compatible STT and LLM endpoints.

## Tech Stack

- **Language:** Kotlin
- **Networking:** Retrofit + OkHttp (multipart WAV upload for STT, JSON for LLM)
- **Audio:** AudioRecord (PCM 16kHz mono → WAV in-memory)
- **Storage:** SharedPreferences (provider config, prompts, learned apps) + one JSON file per Workbench dictation under `filesDir/dictations/` (backup-excluded, #167)
- **UI:** platform Views only — **no AppCompat, no Material** (since #61; plain `android.app.Activity`, `Theme.DeviceDefault.DayNight`); screens: `WorkbenchActivity` (launcher), `SettingsActivity`, the IME layout
- **Build:** Gradle (Kotlin DSL), Java 21 target (build with JDK 21)
- **Min SDK:** 29 (Android 10), Target SDK: 37
- **No Hilt, no Room, no WorkManager, no Compose** (deliberate — small, fast, no DI framework conflicts with RecognitionService)

## Language

All durable repository artifacts are written in **English from now on**: code,
comments, KDoc, documentation, `docs/ai/` knowledge files, commit messages,
issue titles/bodies/comments and pipeline plans. The conversation with the owner
may stay German.

Exceptions that stay German:
- `docs/marketing/**` (marketing copy)
- `docs/ai/HISTORY.md` (frozen archive)
- `docs/ai/log.md` (existing entries frozen; *new* `log.md` entries are English)

## Knowledge Bootstrap

Before starting any task, read the following files in order:

0. `docs/ai/index.md` (OKF index; if missing, fall back to the list below) ← **start here**
1. `docs/ai/HANDOFF.md` ← **read first, act on it**
2. `docs/ai/CONVENTIONS.md`
3. `docs/ai/DECISIONS.md`
4. `docs/ai/ARCHITECTURE.md`
5. `docs/ai/PITFALLS.md`
6. `docs/ai/STATE.md`
7. `docs/ai/DOMAIN.md` (if task involves business logic)
8. `docs/ai/HISTORY.md` (reference only — read last, as needed)

Knowledge files follow the Open Knowledge Format v0.2: each has YAML
frontmatter with `type` and trust fields.

`DECISIONS.md`, `PITFALLS.md` and `STATE.md` are **routers**: their entries
live in theme concepts under `docs/ai/decisions/`, `docs/ai/pitfalls/` and
`docs/ai/state/` (shared slugs: `foundations`, `build-release`, `ime-field`,
`session-lifecycle`, `audio-pipeline`, `stt-providers`, `workbench`,
`recognition-service`; `pitfalls/` adds `testing` and `device-lab`). Read the
router first, then the theme for the surface you are touching.

If `HANDOFF.md` contains open tasks, complete them before starting
any new work unless the user explicitly says otherwise.

## Repository

- GitHub: `georgernstgraf/polished-recognition`
- Issue tracker: GitHub Issues

## Workflows

Three structured workflows govern all task execution:

### 1. Hand-Off (`docs/ai/HANDOFF.md`)

Read first on every new session. Contains:
- Active issues and their current status
- Pending work for the next session
- Bootstrap sequence for knowledge files

Act on open tasks before starting any new work.

### 2. Issue Workflow (`issue-workflow` skill)

All work is issue-driven. Every commit must reference a GitHub issue number.
Three modes:

| Mode | Purpose |
|------|---------|
| **start** | Begin or resume work — find or create issue, assess, implement |
| **commit** | Save progress — comment on issue, commit (with issue #), push |
| **finish** | Complete work — final report, commit, push, close issue |

Never create a commit without an issue number. Never close an issue
with open sub-issues.

### 3. Knowledge Persistence (`knowledge-persistence` skill)

After significant progress or at session end, persist context into
`docs/ai/` files:

- `HANDOFF.md` — active issues, pending tasks, next session plan
- `STATE.md` — status line, focus, pending list and device notes (+ `state/` for per-issue detail)
- `DECISIONS.md` — router; append the entry to the matching `decisions/<theme>.md`
- `DOMAIN.md` — business logic and domain knowledge
- `PITFALLS.md` — router; append the entry to the matching `pitfalls/<theme>.md`
- `CONVENTIONS.md` — naming, file layout, code style

Run knowledge persistence after every `commit` or `finish` mode in
the issue workflow.

## Owner Workflow

- The owner reports observations (screenshots + what bothers him); the agent resolves them into issues (duplicate check included) and talks about FEATURES in chats, never ticket numbers — numbers appear only in the final report as the audit trail.
- The owner gets tester checklists: a short, user-visible checklist WITH the expectation at every checkpoint ("Pause → expect 'Paused…' + pause icon"). Testing yes, documenting no.
- `docs/FEATURES.md` ("what works") grows automatically: the agent adds one user-visible sentence at every issue close; the owner never writes it.
- After a plan is finished, ask the owner once more with the final plan state before implementation (Endplanungsstand, owner wish 2026-12-21).
- Implemented issues waiting on the owner's device check carry the `owner-verdict` label; issues whose author is not the repo owner carry `reporter-verdict` instead (plus a reporter checklist comment addressed to the reporter); a weekly automation (`issue-janitor`, cron Mon 09:00 Europe/Vienna) auto-closes both after 30 days of silence (reopenable). Details in `docs/ai/CONVENTIONS.md` ("Owner Workflow").

## Key Contacts

- Owner: Georg Ernstgraf

## Build

The build pins **Java 21** via the Gradle Java toolchain (`app/build.gradle.kts`);
a JDK 21 must be installed and is auto-detected. This keeps MockK/ASM working
even when the host's default `java` is newer (e.g. JDK 25). CI uses Temurin 21.
The Android SDK is read from `ANDROID_HOME` or `local.properties`.

CI builds on the **self-hosted runner on think** (`runs-on: [self-hosted, Linux,
X64, think]`, user `ghrunner`, SDK preinstalled at `/home/ghrunner/android-sdk`);
`pull_request` runs deliberately stay on the GitHub-hosted `ubuntu-latest`
runner (#273). `release.yml` and `fdroid-apk.yml` only take effect from the
**next** `v*` tag, because a tag-triggered run executes the workflow file from
the tag itself. The runner service is soft-throttled against interactive work
on think: `CPUWeight=10`/`MemoryHigh=16G` (systemd drop-in `10-hardening.conf`)
and `Nice=5` on every runner process, inherited by all job children
(`20-nice.conf`, #275).

```bash
./gradlew assembleRelease   # Release APK (minified, signed with debug key)
./gradlew installRelease    # Install on connected device (always use release)
./gradlew test              # Run all unit tests
./gradlew clean             # Clean
```

### Device install after every push — REQUIRED

After every push to `main`, check which of the owner's phones are attached
and install the fresh release APK on EVERY known serial attached (owner aside
2026-12-21: all three attached devices) — the owner's device runs the real
verification, so a pushed fix nobody has run is an unverified fix:

```bash
adb devices
# known serials: f6de166c (OnePlus 7T HD1903) / R7SRB06XF5K (SM-A032F) / 68251JEA307489 (Pixel 10a) / d890cc9e (klte, SM-G900F Galaxy S5, Android 10)
ANDROID_SERIAL=<serial> ./gradlew installRelease
```

Done when `installRelease` prints `Installed on 1 device.` for every attached
known serial — or when no known serial is attached (then say so and skip). In-place installs preserve config,
permissions and `firstInstallTime`; this needs no version bump.

### Git Hooks — REQUIRED

This repository **requires** the `pre-push` hook: it runs the unit tests and
blocks the push when they are red. A fresh clone has it **disabled** (only
`pre-push.sample` is present), so activate it once per clone:

```bash
ln -sf ../../scripts/pre-push .git/hooks/pre-push
```

Verify it is active:

```bash
test -x .git/hooks/pre-push && echo "pre-push hook active" || echo "MISSING — activate it!"
```
