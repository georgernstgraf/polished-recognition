# Was funktioniert

Kurzer, nutzersichtbarer Stand der App — bei jedem Issue-Abschluss um einen Satz
ergänzt (neuestes oben), vom Agenten gepflegt, nie vom Owner.

- In the red Workbench bar, a small spinner right of the language choice sets the
  line-wrap width — 80, 120, 200 or off. It is the same setting as Settings →
  Output Control, never a second one: a value stored there shows up in the pill,
  and a value that is none of the four presets (say 90) shows as itself.
  (2026-12-10, #242)
- The open Raw field is as tall as its text — no cap and no inner scrollbar:
  the page scrolls, the bars stay pinned and the caret stays in view while you
  dictate. (2026-12-10, #267)
- The Workbench bars spread their buttons evenly over the full width and separate
  them with a fine hairline like the keyboard bar's. On a narrow phone the red
  bar breaks after the language choice instead of squeezing it: the access
  button and the language keep the first line, the actions share the second as
  equal columns. (2026-12-10, #265)
- Every field bar now ends in a share PAIR: the share glyph opens the app
  chooser, and the logo of the app you picked last appears beside it on a small
  circle — one tap on the logo sends the same text straight there, without the
  chooser. Until you have picked an app there is only the glyph, and if that
  app is gone the tap opens the chooser again. (2026-12-10, #264)
- The Polished field's bar carries no polish button any more: trash, promote,
  copy and share sit right of its access button, and polishing again is the ✦
  in the Raw field's bar — the one polish step, unchanged. (2026-12-10, #259)
- The Workbench text floats freely between its two bars: no extra frame or box
  around the Raw text, the Polished text or the "None Yet" line, and every
  content line starts at the same small distance from the left edge. (2026-12-10, #257)
- The Workbench fields finally read as one stack: no more "Raw"/"Polished"
  label rows — each field's bar above and below carries its own expand/collapse
  button (the chevron-and-icon on the left), and the text sits directly between
  the two bars. (2026-12-10, #256)
- Version 1.6.0 is on Google Play (alpha track) and F-Droid — the release that
  carries the keyboard-bar transcript, the send-only-commits IME contract and
  the never-lose-a-dictation Workbench rescue to every user. (2026-12-03, #234)
- The red action bar above and below the Raw text works exactly as before —
  language, polish, copy and share in both copies — now built from a single shared
  module, so a future change to that bar lands in both places at once. (2026-12-10, #250)
- The Workbench texts are fixed and shareable: the expanded text is reachable
  again, the language picker works (and survives rotation), collapsed fields
  show one tidy bar with a greyed preview or an honest "None Yet" instead of
  dead space, the action bar sticks to the bottom, and Share hands the text to
  any app — WhatsApp, Telegram, GitHub — through the chooser (since #264 with
  the remembered app's logo as a second, direct button beside the glyph); the
  open Raw field is as tall as its text, the page scrolls, the bars stay pinned
  and the caret stays in view. (2026-12-08, #244)
- The dictation preview now sits at the very top of the keyboard: it grows while
  you dictate, stops at half the free screen space and then scrolls (with a
  visible scrollbar, always showing the newest text) — only the five buttons at
  the bottom blink red, the rest of the bar stays a calm, solid red, and the
  blink itself is a proper recording red instead of a washed-out pink.
  (2026-12-01, #232)
- The field itself is only ever touched by your own commands now — Send inserts
  (immediate and final), the delete controls erase — while the transcript lives
  only in the keyboard bar; the old field-preview machinery is gone entirely.
  (2026-11-29, #231)
- While you dictate, the transcript grows in the keyboard bar itself — the text
  field stays untouched until you press Send. (2026-11-29, #229)
- A fresh install never types into your text field while you dictate — only Send
  commits, and exactly the polished text once. (2026-11-29, #230)
- Pausing a take silences the status bar completely — no microphone or pause symbol,
  even while the keyboard is visible. (2026-11-29, #230)
- The trash (Mistkübel) shows 0:00 immediately after the press — even for a paused
  take, whose timer used to freeze on the discarded duration. (2026-11-29, #228)
- A dictation that failed because of a fixed problem heals itself silently in the
  background — there is no banner and no toast; an unhealable one is a quiet page you
  can page to, whose reason names the real failure. (2026-11-29, #226)
- Discarded cross-app dictations land in the Workbench automatically — one toast
  confirms it; an Advanced checkbox turns the feature off (then every discard says so
  instead). (2026-11-28, #219)
- Toasts appear above the lower third of the screen — over the keyboard and in the
  Workbench — instead of hugging the bottom edge. (2026-11-28, #219)
- An untouched recording — the keyboard came up, nothing was dictated into it — is
  silently discarded at an app switch: no saved toast, no Workbench entry, in
  both keep configurations. A recording you touched (⏸/↺/X) or one holding at least
  3 s of audio is still secured like before. (2026-12-01, #233)
- Entering another app while a take is paused no longer stalls the keyboard — the take
  is secured in the Workbench and a fresh recording starts immediately. (2026-11-27, #217)
