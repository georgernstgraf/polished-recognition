---
type: Pitfalls
title: Pitfalls — Workbench
description: The Workbench store and its pages: instances, focus rules, and the dictation ring.
tags: [knowledge, pitfalls, workbench]
generated: { by: opencode/knowledge-persistence, at: 2026-12-30T14:00:00Z }
verified: { by: opencode/knowledge-persistence, at: 2026-12-30T14:00:00Z }
sources: ["#362", "#339", "#341", "#302", "#303"]
status: stable
---

# Pitfalls — Workbench

Moved out of `PITFALLS.md` in #206; entries are verbatim. New pitfalls in this area are appended here.

- **A save-failure listener runs under the store lock — and its toast must outlive the clipboard ack (2026-12-28, #341).** Three traps: (1) `onWriteFailed` is invoked inside `write()`'s `catch` while the calling `append()`/`update()` holds the store's `@Synchronized` lock — keep the callback lightweight and never call back into the store; a throwing listener is caught (`try/catch (Throwable)`) so a write path can never break on it. (2) The polish and copy paths call `deliver(notify = true)` right after the store call, and `Toasts.short` cancels the running message — a failure toast shown inline would be wiped by "Copied to clipboard" and the once-per-visit flag already consumed. Hence `Handler(Looper.getMainLooper()).post` defers the toast one main-loop turn; `WorkbenchActivityTest` pins both paths. (3) Throttling is once per Activity instance (`saveFailedNoticeShown`), NOT process-wide — a fresh visit shows the toast again — and the manual restore path suppresses the generic toast around `RecoveryRestore.restore` (`@Volatile suppressSaveFailedNotice`, cleared with its own toast) or `recovery_store_failed` would be overridden. Plus: a failed `update` still returns the transformed dictation, so fields/page cache run ahead of the stored file until the next read (Q3, documented in `decisions/workbench.md`).

- **A `.json.tmp` is not a loadable file — and an empty `raw` is not damage (2026-12-27, #339).** Three traps in the same file: (1) `DictationStore` addresses everything via `fileFor(id)` = `<id>.json`; a `<id>.json.tmp` silently adopted as `Stored` would be unreachable for `update()` (`null`), `pruneToSize()` (deletes `fileFor(it.id)`, not the `.tmp`) and `clear()` (deletes only `*.json`) — therefore #339 offers the temp remnant only as a **restore side**, and `restoreTemp` renames it to `<id>.json` (id from the JSON, `SAFE_ID` pattern without path separator, target must not exist). (2) `read()` discards a valid JSON with empty `raw`, but the app WRITES this state itself (`persistRawDraft`/`commitEdits` → `updateRaw` without empty check): if one reported it as damage, after clearing the raw field every process start would show a damage message plus toast. Damage is only what the app never writes: parse error, empty file, blank `id`. (3) The toast "1 dictation could not be loaded" is a **process**-once flag (`WorkbenchActivity.damagedNoticeShown`, `internal`) — Robolectric shares the class between tests, so `@Before` must reset it; and `ToastTextPolicyTest` keeps toasts in `toastStrings` or `toastPlurals` (plurals never in `toastStrings`).
- **A full-width child breaks in `FlexRow` only when measured as `match_parent` — and `centerInside` does NOT scale small vectors up (2026-12-19, #303).** (1) The portrait divider `raw_bar_row_line` is deliberately a `FlexRow` child with `layout_width="match_parent"`: `FlexRow.onMeasure` measures it at `lp.width == MATCH_PARENT` with `EXACTLY available`, so its `measuredWidth` is `== available`, and `FlexRowPolicy.rows()` closes the running row (`sum + available > available`) and opens a new one afterwards — the child stands alone in its row, without its own layout variant and without `dispatchDraw` (prohibition from #296). In landscape it is `GONE` (width 0 → skipped). Another rebuild of the `FlexRow` measurement path must preserve this case (`FlexRowPolicyTest` case „Vollbreiten-Kind bricht vorher und nachher"). (2) `ic_chevron_down` has an intrinsic size of 24 dp; in a 16-dp or 32-dp box with `scaleType="centerInside"` the glyph stays at 16 or 24 dp respectively. The doubling to 32 dp visible size therefore needs `fitCenter` — the test pins it at the layout. (3) The open language list needs the popup background padding in addition to the item padding, because `ListPopupWindow` adds it around the content (N1); otherwise the longest entry wraps. (4) `requestFocus()` without `showSoftInput` does not request a keyboard — that is a device assumption (OEMs can react differently; fallback would be to take focus out of `openFromPreview`), not a proven contract.

- **A cap that depends on its own layout position must be a FIXED POINT — and the `top` of a preview is SECTION-RELATIVE (2026-12-12, #279).** Three traps in one change: (1) The new cap of the lower preview computes against the **top edge** of the preview and the free space up to the pill — if one uses the OWN HEIGHT in the formula instead of the top edge, the cap oscillates across layout passes (each pass changes the next pass's input). The top edge solves this: it is independent of the preview's height, a second pass reproduces the same value. (2) `workbench_polished_preview_scroll` is a child of the SECTION, so its `top` is section-relative — computed in the cap it would be TOO SMALL by header + stamp + raw section, making the cap too large and the pill exactly what the issue forbids: pushed out. Always the PAGE coordinate (`pageTopOf(view)` or `section.top + view.top`), as `pinBars` and `scrollRawToCaret` do. (3) `MaxHeightScrollView` reads `maxHeightPx <= 0` as **UNCAPPED** — a cap clamped to 0 (empty window, unmeasured bar) disables the cap and the preview shoots to full text height. Therefore floor (`MIN_PREVIEW_LINES`), guards (`scrollRoot.height > 0`, `barHeight > 0`) and a policy that structurally never returns 0. Plus the assignment rule: write only on real change (`if (… != cap)`) — and then the `requestLayout` the scroller needs, because it reads the value only in `onMeasure`; without it the fresh cap remains invisible until the next foreign layout.

- **Android 11+ package visibility also applies to `resolveActivity` — a VIEW/directory `<queries>` entry is required on API 30+ (2026-12-30, #362).** Without `<queries>` the Debugging explorer guard `packageManager.resolveActivity(directoryIntent, 0) != null` finds NO DocumentsUI handler for the session-folder directory link (`com.android.externalstorage.documents`, MIME `vnd.android.document/directory`) in a fresh process on API 30+, so the button would silently stay hidden and the path text shown. Measured on the OnePlus 7T with `run-as` under a foreign app UID: "No activity found" while a settings query resolved; the app only saw DocumentsUI through a runtime "queryable via interaction" entry, and `forceQueryable` does not list it on the 7T. Fix: the `<queries>` `<intent>` with `ACTION_VIEW` + `<data android:mimeType="vnd.android.document/directory" />` (next to the #270 SEND text/plain entry), pinned by `SessionFilesQueryTest`. The same visibility rule applies to `startActivity` — without the entry the launch would throw `ActivityNotFoundException` too.

- **Android 11 package visibility also applies to the ICON — and an `AdaptiveIconDrawable` comes with EMPTY bounds (2026-12-10, #270, finding 14).** Two traps in one: (1) Without a `<queries>` intent for `ACTION_SEND text/plain`, a share target (Markor & co.) is INVISIBLE on API 30+ — `packageManager.getApplicationIcon(pkg)` throws `NameNotFoundException`, the loader catch silently makes `null` of it, and all four direct buttons show the dummy forever while the chooser callback happily fires and writes the keys (the diagnostic logs on the opo: `component` set, `icon=null`). The DIRECT component start (`startActivity` with explicit component) also needs this visibility — the same entry fixes both. (2) The returned `AdaptiveIconDrawable` carries `Rect(0,0-0,0)` — ImageView still only draws it when the bounds are set; the 32-dp pin in `SharePair.showTarget` ("empty OR larger than the icon area" → `setBounds`) is THEREFORE not a mere cosmetic guard, but the RENDER CONDITION. Both together (`dd6d183`), owner verdict: „passt super jetzt". Diagnostic pattern: TEMP `Log.i` on receiver + loader, ONE share on the device, `logcat -d -s <tag>` — Robolectric sees neither trap (injected loader, no visibility enforcement).

- **If you change a GROUND, re-measure the roles sitting ON it — and with a pale
  (translucent) accent on the COMPOSITE (2026-12-10, #270).** The pills were switched from red
  (`#D50000`, opaque) to pale green (`#1B5E20` @ 30 % alpha); the sand chip
  `logo_chip=#D8C9B2` was visible on the RED ground at 3.37:1 — on the green composite
  `#B1C2A8` it sank to 1.16:1, below the 1.3 perception floor: the chip was gone, and NO
  test noticed, because the old test pinned the pairs against the old opaque grounds. Two
  rules: (1) After every ground change, re-measure the background roles sitting on it (chips,
  outlines, stamps) AGAINST THE NEW ground — the old ratios are history.
  (2) A translucent accent has no honest ratio against itself: the pairs
  are computed on `Contrast.compositeOver(fill, surface)` (light AND night), and the test
  pins the transparency itself as design (alpha < 0xFF) so nobody "repairs" it.

- **A translucent ground on a Z-elevated sticky surface is a WINDOW — "pale"
  comes from the colour computation, never from real alpha (2026-12-10, #270, owner finding on the opo;
  #295; #302: the mask is now the theme page colour on the one upper bar).**
  The 30 % alpha pill did exactly what was wanted on the page (pale, like the composite) — but
  the #266 sticky bars are masking surfaces: Z-elevated over scrolling content they MUST
  cover, and with real alpha the field text shone through (the owner saw his
  dictation text through both pinned bars). Since #295 the green is entirely gone — since #302
  the one upper bar `raw_bar_top` carries the OPAQUE theme page colour
  `?android:attr/colorBackground` (root and Settings without own background), pixel-identical
  to the page ground, opaque over scrolled content; `SurfacePaletteContrastTest.assertWorkbenchMask`
  pins opacity and equality with the theme window background in light and night as contract.
  Until #302 both bar roots carried `@color/surface` (light `#F2EDE3`, night `#26221D`). An
  additional draw clip band between the bars (`StickyBars.topBand/bottomBand` →
  `StableScrollView.setContentBand`) was added the same day but retired again in the evening
  (finding 12): the bars are the edges of the band and children of the clipped
  ScrollView, the clip painted the bars themselves away (deep scroll = all four bars gone);
  with opaque bars the band was anyway a no-op for the content — the bars ARE the mask.

- **The flex row arithmetic belongs in a pure policy — Robolectric does not measure text widths
  (2026-12-17, #295).** `ui/FlexRow` measures its children and feeds `ui/FlexRowPolicy.rows()`
  (row packing `sum + width <= available`, exact fit stays, an overly wide child is alone
  clamped) and `positions()`/`gaps()` (`space-between`, `F = available − sum`, `g = F / k`,
  `r = F % k`, remainder outside→inside, with even gap count and odd remainder the left middle gap;
  `F < 0` clamps the gaps to 0 and overflows right). A test "long language name wraps"
  would be a test of a constant against `Paint.measureText` (always 18.0); the arrangement is
  pinned numerically only (`FlexRowPolicyTest`) and the structure at the layout (`WorkbenchLayoutPolicyTest`),
  the real text width is answered by the device. `GONE`/width-0 children deliver 0 and count neither
  in a row nor as a gap.

- **The canvas of a child `draw()` is in CONTENT coordinate space — the parent applies the
  child's own scroll offset when drawing; a clip in view coordinates
  only works at scrollY = 0 (2026-12-10, #270: the black-screen finding, finding 9).**
  The band clip of `StableScrollView` stood in view space; deep down (scrollY 5891,
  band 270..1146) the overlap viewport∩clip in the wrong space was empty — everything black,
  pinned bars included. Platform knowledge, valid independent of the (since retired) band: a rect
  measured in its own view coordinate must be shifted by `+scrollY` into content space at draw —
  the pin for it lived in `WorkbenchStickyBarsTest` and went with the band; the rule stays in the head,
  not in the test.

- **A background disc on a COLUMN button (0dp + weight) follows the column width, not
  48 dp — it becomes an oval (2026-12-10, #270, finding 10).** The chip under the direct button
  was designed as a circle (40 dp), but in a column arrangement the button gets `width=0dp
  weight=1` — the disc background then fills the COLUMN WIDTH and draws as an oval
  (owner: „elliptischer background"). The rule "scaleX/Y=1 + background on the bar button"
  does not save the shape — it was meant for the 48-dp box. Consequence in #270-revised: the
  disc goes entirely (`app_icon_chip`/`logo_chip` deleted, the button sits directly on the
  pill green). Whoever ever needs a painted underlay on a bar button again must
  paint it as a `src` drawable (inner padding in the drawable) or fixed `<inset>` — never as the
  background of the column button.

- **An arrangement that depends on measured WIDTH belongs in `onMeasure` — a layout listener decides one pass too late (2026-12-10, #265).** The pill should wrap on narrow devices, and `ui/RawBar` decided this first in an `OnLayoutChangeListener`. It fires AFTER the pass, so the first frame drew the XML default (two-row, +48 dp) and only the next the correct arrangement — measured on the renderer: pill 58 px tall with horizontally placed rows although the orientation was already vertical. Robolectric dumps show exactly this state and confuse diagnosis (child bounds are from BEFORE the flip). Solution: the hook `DividedRow.onMeasuredWidth` calls the decision BEFORE `super.onMeasure`, so the parameters are already right when measuring children; the layout listener remains only for later size changes.

- **The 1.5× glyph scaling of the `WorkbenchIconButton` style ALSO scales the background — a disc on it gets clipped by the 48-dp bar (2026-12-10, #264).** `android:scaleX/Y=1.5` on the button enlarges the whole view rendering, not only the icon: a 48-dp circle as background draws 72 dp and `clipChildren` of the bar cuts it top and bottom — a rounded rectangle remains instead of a circle. Anyone needing a background on a bar button sets `scaleX/Y=1` for that button and fixes the size via padding/`<inset>` (the share pair: chip 40 dp, logo 32 dp); the ripple then moves from `android:background` to `android:foreground`, otherwise it is gone. **(#270-revised: the chip is deleted — the case no longer exists; the mechanics rule "scaling also hits the background" remains valid. See also the column-width pitfall above.)**

- **A page in the ring can have NO text — and therefore must not get focus either (2026-11-22, #188).** The leftover sheet shows raw empty; `DictationStore.read()` discards every record with empty `raw`, and the IME commits only into the FOCUSED field. If raw is left focusable, the IME can write into it, `commitEdits()` finds no `currentId` — the input is gone without error. Therefore `render()` sets `isEnabled`/`isFocusable`/`isFocusableInTouchMode` false for a leftover page (in ONE `rendering` block, otherwise focus loss fires `onRawFieldLeft` and hands the page content to the clipboard), and `onRecordingStarted` decides `NEW` instead of `RAW_EDIT` there. Second trap: `isEnabled=false` takes focus from the field — the switch back to a stored dictation must RESET the flags and follow up `requestFocus()`, otherwise the next dictation lands nowhere.

- **A background is also the MEASUREMENT GROUND of the contrast audit (2026-12-10, #257).** `ThemeContrastAudit` resolves a text view's ground by walking backgrounds up the tree; `surface` as ground yields different ratios than `surface_card` (light #F2EDE3 vs #FBF7ED). Removing the content cards (#257) dropped the two "None Yet" lines in the OEM theme from 4.55 to 4.48 — below the 4.5 gate, in the measured but not gated OEM run (the app theme measures 4.92 and passes). Before every "cosmetic only" intervention on a background, read the reports (`app/build/contrast-report-*.txt`), not only the green test: the app-theme gate is the contract, the OEM run the early warning from the owner's device. (superseded by #333)

- **`DictationStore` has three instances, and `@Synchronized` is per instance (2026-11-22, #188).** The Workbench, the `RecoveryCoordinator` and every test build their own `DictationStore` object; the lock protects only against threads of the SAME instance. A recovery run can therefore write in parallel to an `append` of the Workbench — therefore after every intervention RE-READ (`store.loadAll()`), never reuse a cached `pages`/`dictations`, and the FIFO cap applies per write operation: a restored transcription can evict an old dictation (the store contract, not a bug).


**Also stored elsewhere** (ambiguous placement, cross-referenced per #206):
- [session-lifecycle.md](session-lifecycle.md) — "**`onFinished` in the `RecoveryCoordinator` is ONE slot — two owners mean a silent screen (2026-11-22, #188).** #185 had the Workbench AND the recovery screen as setters; whoever had `onResume` last got the outcome, the other silently showed nothing. Since #188 only the Workbench exists. Whoever ever needs a second setter needs an event bus first, not a second slot; `onPause` MUST set the slot to `null`, otherwise a finished run writes into a destroyed Activity."
