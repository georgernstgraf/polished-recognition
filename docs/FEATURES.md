# What works

Short, user-visible state of the app — extended by one sentence at every
issue close (newest on top), maintained by the agent, never by the owner.

- Informative messages now appear as stacked bubbles that stay until you tap OK — in the keyboard and in the app's windows (an Activity keeps them at the bottom above the navigation bar and keyboard) — and a message raised while no window is open appears the next time you open the keyboard or the app; short confirmations like "Settings saved" still vanish by themselves. (2027-01-02, #374; owner device check pending)

- Unfinished dictations in the Workbench no longer offer Retry STT, Share audio or Dismiss: an unhealed page says "Not yet healed" with the last try time and the problem, and heals on its own when the app comes to the foreground, when you use the keyboard, when the network comes back while the Workbench is open, after a successful dictation or when you tap its status block; "Keep last N dictations" counts only your stored dictations — unhealed pages never count toward it and never disappear on their own — and a page whose text was already transcribed offers only Restore text. (2027-01-01, #375; updated 2027-01-02 after the device check)

- Settings → Debugging has a "Show seam markers in the dictation preview" switch: with it on, the keyboard's dictation preview marks every fragment boundary (⌁ good pause, ⟿ stitched seam, ⁀ forced cut, plus the following fragment's index matching session.json) while the committed text stays unchanged and carries no marker. (2026-12-31, #371)

- Touch and hold the Workbench's ＋ button to pick an audio file: its transcript becomes the Raw text of a new dictation (STT only — no polish runs, Polished stays empty), chunks are uploaded one at a time with flat memory, and a file without recognisable speech stores nothing. (2026-12-31, #370)

- Settings → Debugging now has an "Open session files in a file manager" button under the retention slider while retention is on: it hands the session-folder link to the phone's file manager (in the device probe on the OnePlus 7T the same link opened the app's audio folder with the session folders); where no file manager handles the folder link, the folder path is shown as text instead. The built button's behaviour is pending the owner's device check; in the probe on the Pixel 10a the same folder link opened "Downloads" instead (cause not measured). (2026-12-30, #362)

- Settings → Debugging now shows the app's log as lines newest on top — one line per log record and per keyboard lifecycle line, with local time and stream fixed on the left and the record scrolling sideways — and shows the session-folder path as text under the retention slider when no file manager handles the folder link; moving the retention slider does not change the lines. (2026-12-30, #360)

- Settings → Debugging has a second read-only panel that shows what the app knows about the active STT endpoint and model — the learned response format and prompt refusal, the shipped default when one exists, and the last Test STT result with its local date and time (path, latency and response fields; on failure the failure name only). (2026-12-30, #358)

- Provider settings has a "Test STT" button below Validate & Fetch Models: it tests the STT URL, token and model currently entered (disabled while one is missing or a dictation is running), shows the working request path, latency, response fields and probe transcript — or the same classified error the keyboard shows — and keeps the last result per endpoint and model. (2026-12-30, #357)

- While a dictation falls back to a simpler request shape, the keyboard's top bar says so ("Switching response format…", "Retrying without prompt…"); when no shape works the error adds "Check your STT settings". (2026-12-30, #353)

- When you dictate with a provider and model the app already knows, the first request now starts with the measured working format and prompt setting — a known `json`-only model transcribes without a failed first request — while a shape learned on your device still wins and fetching the model list returns to the shipped default. (2026-12-30, #355)

- Settings → Debugging has a read-only panel that explains the automatic fragment size and search window: it names the STT endpoint, model and encoding, shows the mode (auto or manual) and the value auto resolves to, and the measured basis — sample count (auto starts at 12 samples), fitted latency line, encode rate and seam counters since the last step. (2026-12-29, #351)

- When a provider refuses the response format or the prompt, the app now finds a working request shape without depending on the provider's error wording, and remembers the working shape for that endpoint and model — across app starts and until the model list is refreshed. (2026-12-29, #350)

- With an always-on VPN connected, a dictation to a public provider in airplane mode now stops immediately with "offline" instead of being sent into the dead tunnel (the VPN's stale connection used to make the app believe it was online, and the dictation only failed later at name resolution); local and home-network providers keep working offline, and online dictation behaves as before. (2027-01-01, #343)

- Settings has a new "Debugging" entry: it holds the "Keep session audio for diagnostics" slider (moved from Advanced, where the config export and import remain) and a read-only log viewer that lists the retained session text files newest first and shows the file you tap — audio files are never listed or opened, and the viewer changes nothing on the device. (2026-12-29, #348)

- The STT model list on OpenRouter no longer offers batch-only models that always fail. (2026-12-29, #349)

- A dictation to a local STT server on your phone or your local network (for example a local `whisper-server` at `127.0.0.1`) now works without internet: in airplane mode the app no longer stops it with "Offline", while public providers still wait for a validated internet connection. (2026-12-28, #337)

- A server that answers without supporting `/models` (for example a local `whisper-server`) no longer gets its saved token called "offline": saving says the token was not verified (HTTP 404), and Validate & Fetch Models says that the model list is unavailable so you can keep your typed model name instead of seeing a token error. (2026-12-28, #338)

- A dictation that fails to save is no longer saved silently: the Workbench shows one short toast ("Could not save the dictation") per visit, and a discarded dictation the keyboard keeps now says so instead of claiming it was saved. (2026-12-28, #341)

- Damaged dictation files no longer vanish silently from the Workbench: they appear as a read-only damaged page in the ring with the reason and a Dismiss action (with confirmation), a parseable interrupted-save `.json.tmp` can be restored as a normal dictation, and a one-time notice on entering the Workbench tells you when a dictation could not be loaded. (2026-12-27, #339)

In pause and in the empty bar the pause button rests as a calm 30 % disc inside its ring; the old circular-arrow symbol is gone. (2026-12-24, #334)

- Toasts are now standard Android system toasts everywhere — kept short so Android 12+ shows them without cutting anything off; an empty Workbench field names its text ("Enter Text here." in Raw, "No polished text available" in Polished); and dividers, field borders and button/help outlines share one quiet 30 % foreground line, with the Workbench language field no longer underlined. (2026-12-24, #333)

- The Settings screens (overview, Providers, Prompts, Output Control, Advanced) and the Help page keep their scroll position when you rotate the phone, fold or unfold it, or resize the window: the page stays where you were reading instead of jumping back to the top. (2026-12-24, #329)

- Settings → Advanced can duck background music and video while you dictate instead of pausing it — the audio turns down during the recording and returns when you pause, send or discard. (2026-12-23, #327)

- While you dictate, music or video playing in the background pauses for the duration of the recording and resumes when you pause, send or discard the dictation — the app only holds the audio focus while it is actually recording. (2026-12-23, #315)

- The Settings screens and Help keep their titles and content below the status bar: the page starts under the clock and status icons, a long help text no longer scrolls beneath them, and typing in a lower-half field keeps the focused field and the caret above the keyboard. (2026-12-23, #317)

- The app takes its colours from the system theme: text, backgrounds, icons, control lines and dividers follow the phone's light/dark mode, OEM skins and custom themes like the system settings themselves. Only the recording red stays the app's own colour. The keyboard stands opaque on the system background, its language list is readable like the Workbench's, its scrollbar thumb is the quiet system control tone, and its LLM checkbox is a native system checkbox. The settings show their category and action buttons in the same quiet outline with even, compact air around the text, the output presets sit 8dp apart, and the explanatory hints sit 8dp clear of the fields and buttons around them. (2026-12-21, #314)

- OpenRouter STT models that reject `verbose_json` now transcribe through an automatic `json` fallback — remembered per model and endpoint across restarts, and reset when you fetch the model list again. (2026-12-21, #215)

- OpenRouter is now a built-in STT provider preset: **Validate & Fetch Models** loads its transcription models (default `openai/whisper-large-v3-turbo`), a model name you type that is not in the fetched list is saved with a gentle hint instead of being blocked, and a provider URL missing its trailing slash is completed automatically. (2026-12-21, #215)

- The voice keyboard's top row has no divider bars any more: its controls space themselves evenly, the language list opens wide enough for the longest entry, in landscape all controls sit on one line, and the pause button's ring is fully solid. (2026-12-20, #308)

- The keyboard's Workbench button now wears a wrench/tools symbol instead of the table silhouette. (2026-12-19, #306)

- Editing a dictation no longer touches its summary: a raw edit keeps the headline and the share title; every ✦ re-polish asks for a fresh summary together with the polished text in one single model request. (2026-12-19, #305)

- The Workbench is simpler and calmer: one top bar carries every action (access ·
  target language · promote · polish ✦ · line-wrap · copy · share pair) with fine
  hairlines above and below, sits on the same background as Settings, and sticks at
  the top while you scroll. The bottom bar and the trash are gone. Both closed
  previews share the free screen space equally from at least seven lines each; one
  open field gives the closed one the room down to the window bottom. The language
  choice ends at its text. Promote now shows an upward arrow on a pedestal, and the
  ✦ turns while a polish runs. Touch and hold the Polished text (or its preview) to
  clear only the polish — the summary stays; a full dictation leaves the ring only
  through the automatic limit. Copy and both share ways send the polished text when
  present, otherwise the raw text, with the summary as the share title.
  (2026-12-19, #302)

- The public docs keep one checked help manual and a reproducible light/dark screenshot set of the current keyboard, Workbench and Settings; broken links, copied help passages and incomplete screenshot sets are caught before every push. (2026-12-18, #298)

- Settings → Advanced has a "Config backup / migration" section: one tap exports the
  whole configuration (providers incl. API keys, models, prompts, languages, behaviour)
  as a single plaintext JSON file — the dialog warns that the file contains your API
  keys — and one tap imports such a file back with an explicit replace-all
  confirmation, e.g. when moving to a new device. (2026-12-17, #223)

- The Workbench bars have no vertical hairlines between their icons any more,
  and the line-wrap spinner now sits after the ✦, before the share pair. Copy
  and both share ways (chooser and direct) wrap their text at the global width
  once — Raw and Polished alike — while the Workbench fields and stored
  dictations stay unwrapped; dictating into a foreign app still wraps (with
  per-app overrides), and dictating into the app's own fields stays unwrapped.
  (2026-12-17, #296)

- The Workbench bars sit on the page colour with one raw pill of flat 48-pixel
  buttons, a polished bar of fixed buttons, and the trash in the raw bar deletes
  the whole dictation on a touch-and-hold (a tap only explains the gesture); the
  new icons show a copy pair, a round share glyph, an outline bin, one upright
  polish star and a paper plane, and the keyboard's Workbench button wears a
  table silhouette. (2026-12-17, #295)

- The voice bar's bottom row keeps clear of the navigation bar also with
  Samsung One UI 3-button navigation: the keyboard takes the navigation-bar
  floor relative to its own window, so a missing or smaller visible inset
  still lifts the bottom row. (2026-12-16, #216)

- The Workbench shows two green bars with a bold divider between the Raw and
  Polished fields — the duplicate middle bar is gone, and every action still
  lives in the top or bottom bar. (2026-12-16, #291)

- In a field that only takes numbers the voice keyboard steps aside and your typing keyboard comes up — switch back to Polished when you leave that field. (2026-12-15, #290)

- (Superseded by the #291 entry above: two bars and a divider.) The two
  Workbench fields share one bar at their seam, so the page showed three
  bars instead of four; the Polished field closes and reopens on a tap on its own
  text, and Raw keeps its chevron to close. (2026-12-13, #288)

- The keyboard's Workbench button does nothing when you are already dictating
  in the Workbench's own Raw field — no pause, no new entry, the take just keeps
  running; in any other app (and in the Settings fields) it still opens the
  Workbench and brings the dictation along. (2026-12-13, #287)

- The keyboard's top-row button now answers a long-press with a short hint
  at the top of the screen — the same overlay the other buttons show — instead
  of opening the Help screen and interrupting a running dictation. Help stays
  one tap away in Settings → About. (2026-12-13, #286)

- A reasoning model's thinking levels are pickable: when the provider advertises
  effort levels for the selected model, a spinner appears below the model dropdown
  with exactly the provider's own vocabulary — pick one and every polish run sends
  it; models without levels show no spinner at all. (2026-12-13, #153)

- A provider field's red error ball clears the moment you edit that field — token,
  URL or model alike; no more stale error sticking while you correct it. Provider
  switching is memory-safe too: every provider URL remembers its own token, so
  switching presets empties or refills the token field from that memory, and
  switching back brings the token without retyping. (2026-12-13, #214)

- Leaving the Workbench with Back no longer starts a dictation: the keyboard
  may stay or come back in the app you land in, but it arrives empty and idle
  (nothing to send, the New-take button live, `0:00`) — ready for pasting or
  typing; the New-take button starts a take deliberately. An ordinary focus
  anywhere still records as before.
  (2026-12-12, #284)

- The keyboard's top-row gear is gone: the button there now opens the
  Workbench — and a dictation in progress comes along. The take keeps
  recording in the Workbench's Raw field and ends as one entry there (a take
  you had paused continues where it stopped); nothing typed in the foreign
  field, nothing lost. Settings still lives in the Workbench header, Help on
  a long-press of the button. (2026-12-12, #282)

- Very short dictations you leave by switching apps now disappear without a
  word — no toast, no Workbench entry; from seven seconds on everything stays
  as before, and the hint under the checkbox names that limit. (2026-12-12, #281)

- After you send, the status bar goes quiet as well: the voice notification
  disappears with the take instead of claiming a dictation that is no longer
  running — whichever way a take ends, not only after a send. (2026-12-12, #280)

- After you send, the voice keyboard closes so it is out of your way — it only
  hides, so the next text field you tap brings it back and starts recording
  right away; a take you had paused in the same app is continued instead.
  (2026-12-12, #277)

- A collapsed Workbench now uses the room it has: with both fields folded, the
  lower (polished) reading area fills the space down to its bottom bar — no text
  cut off behind the bar, no empty strip in front of it — while the upper field
  keeps its seven lines. (2026-12-12, #279)
- A mistyped provider token no longer slips into Settings unnoticed: if the
  provider rejects it, the app puts your previous token back — and says so only
  after checking that the app really holds it again; if that previous token is
  rejected too, it is removed and you are asked for a valid one. If the token
  simply cannot be checked (offline, LAN server away), it is kept and the
  message says it was not verified. (2026-12-12, #278)
- The Workbench wears a warm, central color world: paper ground, cream cards
  separated by a hairline instead of shadows, and the language and polish rows
  as strong red pills — with a night twin, while the keyboard bar keeps its
  calm red. (2026-12-12, #238)
- Nothing you do while dictating can shift the Workbench page: the text grows
  inside its field, the bars stay where they are, and scrolling is always your
  own move. (2026-12-12, #239, #240)
- Sharing a dictation now carries a headline: the ✦ run also writes a one-line
  summary, and a target app that reads a title (the GitHub app, for an issue)
  gets it as the title while the text stays the body. The same summary leads the
  line under the header — `Fix the dns flush (21:48 · 18 words)` — and it is
  written in the language you picked for that run, renewed when you change the
  language or the text. A dictation you never polished simply has no headline,
  and the summary prompt is editable in Manage Prompts (empty turns it off).
  (2026-12-12, #271)

- A dictation to a self-hosted provider on the local network keeps working on
  Android 17: the app asks for the system's local-network permission and, if it
  is missing, saves the audio and says so instead of failing silently.
  (2026-12-11, #246)
- Polished now also runs on Android 10 and newer phones: the voice keyboard, the
  Workbench and both dictation paths are the same build, with the same setting toggles.
  (2026-12-11, #245)
- Opening the Workbench is quiet now: every field starts collapsed with its greyed
  preview and no keyboard — the keyboard comes only from an action (the ＋, a preview
  tap, starting a take). The remembered app's logo sits on all four share buttons,
  painted from the remembered package alone when no component is kept, so a direct
  share always shows where it lands. The sticky bars never clip the page away — the
  band clipping is gone, the opaque pills are the only mask, and the text glides
  cleanly under them. Both collapsed previews obey one contract: seven wrapped lines,
  scrollable inside, a resting thumb as the invitation, and the scroll position held
  across collapse and app switch, forgotten only by a page change. (2026-12-10, epic #270)
- (Superseded by the #291 entry above: two bars and a divider.) The Workbench is a stack of sandwiches: every field carries
  two identical bars — red for Raw, neutral for Polished — above and below its text
  in every state, so the page showed four bars and expanding moved nothing; the
  bars stick to the window
  edges while you scroll through their field and separate their buttons with a fine
  hairline — the neutral bar spreads them as equal columns, the red pill keeps its
  48-dp squares and lets the language choice take the slack, and on a narrow phone it
  breaks after the language choice instead — and every bar ends in a share pair (the
  glyph opens the chooser, the remembered app's logo sends straight there). In the red
  bar's first line a small spinner sets the line-wrap width — 80, 120, 200 or off — and
  it is the same setting as Settings → Output Control, never a second one (a stored 90
  shows as itself). The stamp under the header counts Raw's words live. A closed field
  shows a greyed preview (Raw capped and scrollable, Polished three lines) or "None
  Yet" — tap it and the field opens, Raw with the keyboard; an open Raw is as tall as
  its text, has no cap and no inner scroller, the page scrolls and the caret stays
  between the bars. (2026-12-10, epic #249)
- Version 1.6.0 is on Google Play (alpha track) and F-Droid — the release that
  carries the keyboard-bar transcript, the send-only-commits IME contract and
  the never-lose-a-dictation Workbench rescue to every user. (2026-12-03, #234)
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
- An untouched recording — the keyboard came up, nothing was dictated into it — is
  silently discarded at an app switch: no saved toast, no Workbench entry, in
  both keep configurations. A recording you touched (pause, New-take, X) or one holding at least
  3 s of audio is still secured like before. (2026-12-01, #233)
- Entering another app while a take is paused no longer stalls the keyboard — the take
  is secured in the Workbench and a fresh recording starts immediately. (2026-11-27, #217)
