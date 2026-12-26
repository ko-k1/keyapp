# KeyApp: Issue Register & Improvement Roadmap

> Status: working roadmap — Phase 0 baseline green on 2026-10-12 (86 unit tests, `assembleDebug`, `verify-source-archive.sh`, `lintDebug`).  
> KAI-01/KAI-02/KAI-03 implemented with regression tests; KAI-05/KAI-06/KAI-08/KAI-09/KAI-10 have unit/instrumentation scaffolding. KAI-04 still needs a live-Mozc lifecycle check; KAI-06/KAI-07 still need emulator + physical-device runs.

## Goals

1. Make text entry reliable before expanding features.
2. Preserve Mozc as the conversion engine; introduce custom ranking only when measurements justify it.
3. Keep offline operation and privacy behavior explicit and testable.
4. Turn current unit-test coverage into end-to-end confidence for real Android editors and devices.
5. Avoid large rewrites where a focused state-model or test improvement is sufficient.

## Issue register

Priority meanings:
- **P0** — data loss, privacy leak, or release-blocking failure confirmed.
- **P1** — high-impact correctness risk; investigate before adding features.
- **P2** — important reliability, usability, or maintainability improvement.
- **P3** — enhancement that can wait until core behavior is stable.

No P0 issue is confirmed by this static review.

### KAI-01 — Separate visible preedit coordinates from reading coordinates

- **Priority:** P1
- **Status:** Resolved (2026-10-12: visible vs reading cursors split, segment-boundary mapping, regression tests in `CompositionCoordinateTest`)
- **Area:** `JapaneseImeController.java` (`project`, `kana`, `modifyKana`, `moveCursor`, `backspace`)
- **Observation:** `project()` builds a visible preedit string from segment values and a reading string from segment keys (falling back to values). It stores the reading in `rawKana`, but derives `preeditLength` from the visible string and clamps Mozc's cursor against that length. Later editing paths use `preeditCursor` to index `rawKana`.
- **Risk:** When visible text and reading have different code-point lengths, cursor movement, insertion, deletion, or kana modification may target the wrong position. This is a plausible state-model mismatch, not yet a reproduced defect.
- **Plan:**
  1. Document the exact meaning and coordinate unit of Mozc's preedit cursor.
  2. Introduce distinct fields/types for visible-preedit cursor and reading-edit cursor if the protocol requires both.
  3. Define how segment boundaries map visible text positions to reading positions.
  4. Add regression tests using multi-segment conversion where visible and reading lengths differ.
- **Acceptance criteria:** Cursor movement, insertion, backspace, kana modification, candidate navigation, and commit/cancel behave correctly in the middle and at both ends of mixed kana/kanji preedit. No operation indexes a string using a cursor expressed in a different coordinate space.

### KAI-02 — Make Mozc session creation and recovery explicit

- **Priority:** P1
- **Status:** Resolved (2026-10-12: `TURN_ON_IME` result checked, fresh-session `UPDATE_COMPOSITION` restore, backspace-on-dead-session repair, tests in `SessionRecoveryTest`)
- **Area:** `ime/SessionManager.java`, `JapaneseImeController.java`, `MozcEngine.java`
- **Observation:** `ensureSession()` creates a session and sends `TURN_ON_IME`, but the return value/result of that command is not explicitly checked before returning based on transport availability. `project()` invalidates a session after a failed or unsuccessful command. Some input paths then retry after `ensureSession()`.
- **Risk:** If a session is recreated while `rawKana` already contains text, the new Mozc session may not share that composition state. Depending on the failure path, a subsequent command could replace the visible composition, diverge from it, or drop input. This needs a targeted fake-transport test and runtime verification.
- **Plan:**
  1. Specify a small session lifecycle state machine: unavailable, opening, active, invalidated.
  2. Validate the `CREATE_SESSION` and `TURN_ON_IME` results consistently.
  3. Decide whether recovery restores composition from the current reading or intentionally falls back to kana-only mode.
  4. Ensure a failed command does not silently imply that Mozc and the displayed composition remain synchronized.
- **Acceptance criteria:** Injected failures during create, turn-on, key input, conversion, and reset never silently lose already-entered text. Recovery either restores a consistent composition or preserves the text in the documented kana-only fallback. Tests assert both editor output and session state.

### KAI-03 — Define a single source of truth for composition state

- **Priority:** P1
- **Status:** Resolved (2026-10-12: `clearComposition`/`setFallbackVisible` helpers, documented invariants, transition tests in `CompositionTransitionTest`)
- **Area:** `JapaneseImeController.java`
- **Observation:** Composition state is spread across `rawKana`, `preeditLength`, `preeditCursor`, `candidates`, and the current Mozc session. Several paths update these fields individually.
- **Risk:** Future fixes can update only part of the state, leaving candidate focus, editor composing text, or cursor values stale.
- **Plan:**
  1. Document invariants for each field and state transition.
  2. Add internal assertions/helpers for clearing, setting, and projecting composition state.
  3. Consolidate repeated reset sequences only after tests describe current behavior.
  4. Consider a dedicated immutable composition-state model if it simplifies transitions without adding unnecessary indirection.
- **Acceptance criteria:** Every transition (begin, mode switch, insert, modify, backspace, cursor move, candidate select, commit, cancel, editor change, session failure) has tests for text, cursor, candidates, and session state.

### KAI-04 — Verify learning-clear behavior against live Mozc state

- **Priority:** P2
- **Status:** Verified on the live library (2026-12-23: the clear commands were sent while the shipped controller was composing; all three succeeded, typing went on and committed, and the learned phrase was gone afterwards). The settings button now also clears learned English words. Not yet repeated through the installed app.
- **Area:** `MozcEngine.clearLearning()`, `SettingsActivity.java`, JNI lifecycle
- **Observation:** The settings action calls a static helper that constructs a new `MozcEngine` and invokes global clear-history/prediction/sync commands. The JNI wrapper uses a static lock, while engine initialization state is instance-local.
- **Risk:** Whether a second engine initialization and global clear commands interact safely with an active IME session depends on Mozc's native lifecycle and data persistence behavior; source inspection alone cannot establish a defect.
- **Plan:**
  1. Verify Mozc's initialization and global-command requirements for the pinned revision.
  2. Test clearing while the IME is active, then continue typing and converting.
  3. Confirm that the UI reports success only when every required command succeeds.
  4. If needed, route clear operations through a single lifecycle owner or restart sessions in a controlled way.
- **Acceptance criteria:** After clearing, old learned suggestions no longer appear where expected; the IME remains usable; failures are surfaced honestly; no stale or partially initialized engine state is used.

### KAI-05 — Prove privacy-mode boundaries, including user dictionary and clipboard

- **Priority:** P1
- **Status:** Verify (2026-10-12: pure `isSensitive(inputType, imeOptions)` overload, `PrivacyBoundaryTest` for editor types/clipboard/user-dict/manifest, manifest has no network permission)
- **Area:** `JapaneseImeController.java`, `SessionManager.java`, `ClipboardCaptureController.java`, `SettingsActivity.java`
- **Observation:** Mozc requests receive the private-mode flag and user-dictionary matches are suppressed in private mode. The README also claims automatic private mode for sensitive fields and no network permission.
- **Risk:** These controls need end-to-end verification across field changes, manual toggles, clipboard UI, and any persisted learning or history. A privacy setting is only as reliable as all data paths it covers.
- **Plan:**
  1. Enumerate which editor input types automatically enable private mode and when that state resets.
  2. Test switching from a sensitive field to a normal field and back, including IME restart.
  3. Verify user dictionary suggestions are absent in private mode and are restored afterward.
  4. Verify clipboard capture/paste behavior and confirm that no clipboard content is persisted unintentionally.
  5. Add a build/manifest check that guards the no-network-permission requirement.
- **Acceptance criteria:** No private-mode user-dictionary suggestions or unintended app-managed history are exposed; Mozc receives the intended privacy request; state transitions are deterministic; the manifest contains no network permission unless the product policy changes explicitly.

### KAI-06 — Add Android editor integration tests

- **Priority:** P1
- **Status:** In progress (2026-10-12: unit layer `InputConnectionOpsTest` + instrumentation scaffold `EditorIntegrationTest` with real `BaseInputConnection`; still needs emulator/device matrix incl. password/number fields)
- **Area:** `app/src/androidTest`, `KeyAppImeService.java`, `ime/InputConnectionOps.java`
- **Observation:** The project has useful unit tests and Android touch tests, but unit tests with fake transports cannot prove behavior against real `InputConnection` implementations in third-party editors.
- **Plan:** Add a minimal test editor and exercise text entry, composing regions, cursor movement, delete-surrounding-text, selection, editor action, field changes, and IME restart. Include representative single-line, multi-line, password, and number fields.
- **Acceptance criteria:** Integration tests verify the actual text and selection in the editor, not only callbacks emitted by the controller. Critical paths pass on at least one emulator and one physical Android device before release.

### KAI-07 — Build a repeatable real-device input-quality checklist

- **Priority:** P2
- **Status:** In progress (2026-10-12: repeatable checklist added at `docs/device-checklist.md`; latency/error baselines still to be recorded on hardware)
- **Area:** `KeyboardView.java`, `kana/FlickMap.java`, `kana/KanaTable.java`, `KeyboardViewTouchTest.java`
- **Observation:** Existing pure logic tests and touch tests cover important behavior, but do not quantify real-world typing accuracy or perceived latency across devices.
- **Plan:** Record device/OS/screen scale, keyboard height, tap-vs-flick boundary behavior, diagonal flicks, pointer cancellation, rapid input, candidate scrolling, and rotation/resizing. Capture a short baseline task set rather than relying on subjective impressions alone.
- **Acceptance criteria:** No known touch-state stuck conditions; cancel/pointer-up paths reset state; regression checklist is reproducible and records device/build details. Establish latency and error-rate baselines before optimization.

### KAI-08 — Establish candidate-quality baselines before custom ranking

- **Priority:** P2
- **Status:** Baseline measured on the live library (2026-12-23, see KAI-12). A bounded reranker followed with KAI-16: measured before and after, off in one switch, nothing learned or used as context in private fields. The corpus and its runner are not in the repository yet.
- **Area:** `ime/CandidateReader.java`, `JapaneseImeController.displayedCandidates()`, user dictionary
- **Observation:** Mozc candidate order is preserved, while local user-dictionary matches are merged ahead of Mozc candidates. The current merge does not appear to use a measured per-user selection-frequency ranking.
- **Risk:** Adding a custom ranker before measuring the baseline could degrade Mozc's ranking and make results less predictable.
- **Plan:**
  1. Create a small fixed Japanese typing corpus with expected readings and representative contexts.
  2. Record top-1/top-5 candidate quality, correction count, and latency for the bundled Mozc version.
  3. Measure user-dictionary collision cases and candidate ordering.
  4. Only then prototype a bounded reranker, with a feature flag or easy rollback.
- **Acceptance criteria:** A ranking change has a before/after evaluation set, does not regress core cases beyond an agreed threshold, respects privacy mode, and can be disabled independently.

### KAI-09 — Make build and release verification reproducible

- **Priority:** P2
- **Status:** In progress (2026-10-12: `.github/workflows/keyapp-ci.yml` runs unit tests + debug build; local baseline recorded; the source archive is no longer tracked, see KAI-21; Mozc prebuilt refresh still manual)
- **Area:** Gradle scripts, Mozc prebuilts
- **Observation:** The repository documents `testDebugUnitTest assembleDebug`, pins Mozc, and provides a script to refresh Mozc prebuilts.
- **Plan:** Ensure a clean environment can build the app and run tests; verify bundled native/data versions; record artifact hashes and target ABI coverage in release notes. Add CI if a suitable runner can build the Android and Mozc assets reproducibly.
- **Acceptance criteria:** A clean build has a documented command and result; tests run in CI or a release checklist; the APK's Mozc revision/data version and supported ABIs are known and checked.

### KAI-10 — Improve fallback-mode observability without leaking typed text

- **Priority:** P3
- **Status:** Verify (2026-12-18: the `Kana only · Mozc unavailable` notice was effectively never drawn — the bar only rendered with candidates. The bar is now always present and shows the notice on the kana panel when Mozc is down; diagnostics carry no typed/clipboard content)
- **Area:** `ImeState`, `SessionManager`, settings/diagnostics
- **Observation:** The engine exposes availability/error state and has a safe kana-only path when Mozc is unavailable.
- **Plan:** Show a clear, non-intrusive status when conversion is unavailable and provide a diagnostics summary containing engine/data status and error category, but never log entered text, candidate contents, clipboard contents, or sensitive editor values.
- **Acceptance criteria:** Users can distinguish kana-only fallback from normal conversion; diagnostic output is useful without collecting typed content.

### KAI-11 — 2026-12-18 refactor and defect sweep (record of changed behavior)

- **Status:** Implemented; unit tests green (118), `assembleDebug` and androidTest compilation pass. Device run still required (see `docs/device-checklist.md`).
- **Structure:** `KeyboardView` now renders from one `KeyboardMode`; candidate bar (`CandidateBar`), haptics (`Haptics`), fades (`KeyFadeTracker`), resize (`ResizeGeometry`) and theme colors (`KeyboardTheme`) are separate classes. Panels are declarative rows (`layout/RowSpec`, `KeySpec`) placed by the pure `KeyPlacer`. Prefs produce a `KeyboardSettings` value and no longer import the view. `KeyboardView.Candidate`/`CandidateStrip.Item` duplicates were replaced by `ImeCandidate`.
- **Split keyboard:** Settings → Layout → Split keyboard: Off (default) / Wide screens only (≥ 600 dp keyboard) / Always, plus the gap between halves (5–40 % of the width). QWERTY/symbols split t|y, g|h, v|b with natural stagger (home row half a key in, wide ⇧/⌫, the gap follows the stagger) and a space bar per thumb; 12-key pads keep the normal key order with the gap after the first column (clip/ABC/123 for the left thumb, the kana/digit pad plus ⌫/space/return for the right thumb). Clipboard rows never split.
- **Defects fixed:**
  - Backspace: release after auto-repeat deleted one extra character; drifting during repeat then released as a *range* delete (left = whole field). Range flicks now need 32 dp.
  - Auto-caps one-shot shift made `123` open the second symbols page.
  - Expanded candidate list grew the IME window by 116 dp (clipped in landscape, app re-layout); it now overlays the keys and closes on selection or new candidates.
  - Privacy badge was only visible/tappable while candidates showed (never in password fields); user-dictionary candidates were invisible without Mozc.
  - Every field reset to English: the panel now follows the field (number/phone/date → number pad, email/URL/password → English, prose → last language used). Same-field restarts keep the panel.
  - Tapping outside the composition left Mozc composing stale text that merged with the next kana (`onUpdateSelection` guard + `TextEngine.resetComposition()`).
  - Space with only post-commit suggestions sent SPACE to Mozc (full-width space); backspace in that state was swallowed.
  - Landscape fullscreen extract mode covered the app; disabled.
  - Enter ignored the editor action label (search/send/next/done…); labels now shrink/ellipsize to fit (clipboard rows overflowed).
  - Auto-caps fired right after "." without a space (`www.`, `e.g.`); double-space turned a leading space or ", " into a period. Both helpers are off in URL/email/password fields.
  - Katakana user-dictionary readings never matched (stored readings are now hiragana-normalized; duplicates rejected with "Already registered").
  - Range delete left a selection behind; mid-composition caret used `getTextBeforeCursor(MAX)` per keystroke (API 31+ now reads the absolute offset).
  - Mozc native init re-ran in the same process (settings "clear learning"); the 19 MB data file was re-hashed on every start (now a verified stamp) and interrupted copies leaked temp files.
  - Double-tap shift caps lock (documented, never implemented); inert filler keys highlighted and vibrated; keys were rebuilt on every touch event and frame.
  - `gradle.properties` hardcoded a local aapt2 path, which breaks CI and every other machine; `build-termux-proot.sh` now detects a native aapt2 on aarch64.

### KAI-12 — 2026-12-23 glass UI, English suggestions, engine set-up (record of changed behavior)

- **Status:** Implemented; 197 unit tests, 30 of the 31 instrumentation tests (touch and editor, run on the phone's framework without installing) and end-to-end runs against the real Mozc library pass. The IME window itself (blur, navigation bar, corners) has not been looked at on a device: see `docs/device-checklist.md`.
- **Privacy defect fixed:** Mozc takes its request only from `SET_REQUEST`; the flag attached to other commands was ignored. A field that *started* private was therefore not incognito, and its text could be suggested in normal fields later; after switching private mode on once, normal fields stopped learning. The request is now sent before every session and on every change, and without confirmation there is no session (plain kana instead).
- **Japanese quality** (177 words, 28 sentences, fixed corpus; before → after): first candidate right 92.1 → 94.9 %, in the first three 96.6 → 99.4 %; typed without dakuten, first 2 → 67 %, in the first five 3 → 89 %; long sentences that can be picked piece by piece 21 → 28 of 28. Done with Mozc's own phone settings, no custom ranking. User words are imported, so they also convert inside sentences.
- **English:** new offline model (2.4 MB, `scripts/build-english-model.py`) for completions, typo fixes and next words. Held-out text: next word among the three shown 43.8 %, keystrokes saved 57.6 %. Auto-correction is off by default. Learned words stay in `files/english-learned.tsv` and are neither written nor shown in private mode.
- **Performance:** letters on Latin panels are typed on the main thread without the engine and without asking the app for its text (0 blocking calls in 544 keys, p95 0.9 ms). Drawing a frame costs about 35 % less on QWERTY and 65–75 % less on the kana panel, with about 90 bytes allocated instead of 1.2–3.4 KB.
- **UI:** one glass sheet as the window background with system blur (solid without it), light/dark/system theme, transparency slider; text contrast over any backdrop is enforced by `GlassPaletteTest`. Three equal English slots; the kana strip expands into a grid that continues where the strip ends. Space and return on the kana panel say what they do.
- **Other defects fixed:** backspace deleted the character before a selection instead of the selection, and could cut an emoji in half; Enter on a composition threw away the suggestions for the next word; key spacing above 6 dp left strips between keys that ignored touches.

### KAI-13 — 2026-12-23 candidate list opens with a swipe (record of changed behavior)

- **Status:** Implemented; unit, touch (34) and editor (4) tests pass, and the movement was rendered on the phone's GPU outside the app. Not yet tried by hand: see `docs/device-checklist.md`.
- **Gesture:** swiping the candidate strip down pulls the list out under the finger; distance or speed decides where it springs on release. Swiping up on the strip closes it, as does swiping up on a list too short to scroll. Latin panels never have more than the three words shown, so there the words only give a little and a tap that slips still counts.
- **Structure:** `ListExpansion` (state, pure) on `Spring` (pure, same motion at any refresh rate), `CandidateList` (grid over the keys, split from `CandidateBar`), `RecedingKeys` (keys fading behind the list; blurred on Android 12 and later). A list whose words were replaced folds away with its old words.
- **Performance:** animations ran at half the refresh rate, because each frame posted a callback that only then invalidated; they now run at the full rate. A frame while pulling takes 4.0 ms (p95 7.7 ms) until the GPU is done, about the same as with the list at rest; the budget at 90 Hz is 11.1 ms. The blur by the system behind the window comes on top and is not included.

### KAI-14 — 2026-12-23 review of likely logic bugs (record of changed behavior)

- **Status:** Implemented; every fix has a regression test that fails without it, except the two layout flags, which are checked in the source (`SystemBarsTest`). Unit tests, touch tests and editor tests pass, the last two on the phone's framework without installing, and so do end-to-end runs of the service against the real Mozc library. Not yet tried by hand: see `docs/device-checklist.md`.
- **Crashes fixed:**
  - The service crashed when the system destroyed it with a field open: `onDestroy()` still ends the input, on executors that were already shut down.
  - The setup screen crashed on Android 14 and later, where apps may no longer read the list of enabled keyboards from the settings.
  - "Delete to end" with the cursor inside the text crashed the app being typed into on Android 13 and older (integer overflow).
- **Privacy defect fixed:** private mode only skipped a clip when it arrived. The next time the keyboard showed, the clip was read from the system clipboard and saved; "clear" brought the newest clip back the same way. The time stamp of such a clip is now remembered.
- **Composition:** an app that clears its field ends the composition instead of getting the old kana back with the next key. A tap inside the composing text moves the engine's cursor as well. `ComposingRegion` (pure) tells both from the late echoes of our own edits.
- **Touch:** overlapping presses are typed in the order they were pressed, not released, so a letter tapped while shift is held is a capital. A tap on the bar picks the word that was pressed, or nothing if it is gone by the time the finger lifts.
- **English:** a typo with a confident correction is no longer learned as a word by repeating it; undoing a correction or tapping the quoted word still teaches it. `I'` offers `I'm` instead of `I'M`. A picked word uses up one-shot shift. Where an app hides its text nothing is capitalised or suggested, and one missing answer no longer switches the text cache off for the whole field.
- **Fields and screens:** flicking や up gives ゆ (was よ; left still gives ゆ, down よ). PIN fields open the number pad. Editors without text of their own (terminals) get the backspace key. The resize screen no longer saves the size it had to squeeze the keyboard to. Setup and dictionary screens stay clear of the system bars.

### KAI-15 — 2026-12-23 Mozc update and larger dictionary (record of changed behavior)

- **Status:** Implemented. Unit tests, the androidTest classes and end-to-end runs of the controller and the service pass on the phone's own runtime with the library and data taken from the built APK, including a profile written by the old library. Not yet installed and tried by hand.
- **Engine:** Mozc `7f1973b` (2026-07-09) → `e5f1494` (2026-10-28), the artifact of Google's own CI run named in the manifest. Not the newest: on 2026-10-30 Mozc removed the particles offered after a word (学校 → の, を, が), for a next-word model that the open-source version does not have. With the newest engine 4 of 18 common words were followed by suggestions, with this one 18 of 18, as before. The changes left out are mostly cleanup and hardening against damaged data. `MozcInstallationTest` checks for the particles, so the next update cannot lose them unnoticed.
- **Mozc's dictionary:** `12158a2` (2026-12-22), i.e. the Q3 2026 words and costs and the tuned phrase boundaries. The bonus for left-out particles that newer engines have by default is switched on in the request. Together this converts all test sets below exactly as well as the newest engine does.
- **Added words:** 485,059 from the Mozc UT dictionaries (personal names, place names, SudachiDict; permissive licenses, see `NOTICE.txt`). Only words with a reading of four or more kana that are the title of a Japanese Wikipedia article. `mozc.data` grows from 19 to 27 MB. Built by `scripts/build-mozc-data.sh`; built from Google's newest revision without the added words, the file equals Google's bit for bit.
- **Quality** (first candidate right after typing, %):

  | Test set | Old | New engine and data | + selected UT words (shipped) | + all UT words |
  |---|---|---|---|---|
  | AJIMEE-Bench, 200 hard sentences | 50.5 | 53.0 | **55.0** | 54.5 |
  | Names and terms, 120 (own list) | 85.0 | 85.8 | **95.8** | 95.8 |
  | Anthy corpus.1, 1,668 sentences | 64.5 | 65.0 | **65.0** | 65.0 |
  | Mozc's own evaluation, 306 | 69.3 | 75.8 | **75.8** | 76.5 |
  | Everyday words, 177 | 94.9 | 95.5 | **95.5** | 94.4 |
  | Everyday sentences, 28 | 75.0 | 78.6 | **78.6** | 78.6 |
  | `mozc.data` | 19 MB | 19 MB | **27 MB** | 46 MB |

  Mozc's own evaluation is what its developers tune against, so it flatters the update. AJIMEE-Bench is made from Wikipedia sentences, which favors words picked by Wikipedia titles a little.
- **Looked at and not taken:** `fcitx/mozc` has the same converter, predictor and dictionary as Google's (identical source trees). All UT words, which adds the vocabulary taken from Wikipedia (CC BY-SA) and the short readings: larger, no better on names and slightly worse on everyday words. Sending the text before the cursor to Mozc gained 1 sentence of 200, not worth reading more of the user's text.
- **User words:** Mozc dropped the import command. The words are now written to the engine's `user_dictionary.db`, followed by a reload that is waited for (under 10 ms with 201 words), so a private field has none of them from the first key. A reload also reads the learned history again, therefore unsaved learning is saved first.
- **Known limit, not new:** Google's `libmozc.so` needs unwinder symbols that Android's libc has since Android 11. On Android 8 to 10 it most likely does not load and KeyApp stays kana-only; found by reading the symbols, not tried on such a device.

### KAI-16 — 2026-12-23 Better sentences with a language model on top of Mozc (record of changed behavior)

- **Status:** Implemented. Unit tests, androidTest classes and runs of the controller and the whole service pass on the phone's own runtime with the real engine, dictionary and model. Not yet installed and tried by hand.
- **What it does:** Mozc stays the engine. For each phrase of its conversion the character model of Mitsume v1 nano weighs Mozc's first ten options, and the best combination takes the place of Mozc's own sentence, in the bar and after space. It can only choose what Mozc offers; emoji, digits, brackets and words for a similar reading are never its choice. Picking the sentence goes through Mozc, which learns it as usual.
- **Quality** (first candidate after typing, %; no text in front unless noted):

  | Test set | Mozc | With the model | Better / worse |
  |---|---|---|---|
  | AJIMEE-Bench, 200 hard sentences | 55.0 | **77.0** | +45 / −1 |
  | the same with the text in front, 100 items have one | 55.0 | **80.0** | +52 / −2 |
  | Anthy corpus.1, 1,668 sentences | 65.2 | **71.0** | +113 / −16 |
  | Mozc's own evaluation, 306 | 75.8 | **86.3** | +35 / −3 |
  | Names and terms, 120 | 95.8 | **97.5** | +2 / −0 |
  | Everyday words, 177 | 96.0 | **97.7** | +3 / −0 |
  | Everyday sentences, 28 | 78.6 | **89.3** | +3 / −0 |

  About two thirds of the 16 in the Anthy row are equally good or better spellings (病気を直す → 治す).

  The weights were tuned on half of the sets (a sixth of Anthy; AJIMEE only watched). On the other half: Anthy 62.2 → 70.1, Mozc's evaluation 77.1 → 86.3, everyday words 97.7 → 97.7. The Anthy and "in front" rows come from the scorer alone, the others from typing key by key into the controller.
- **Mozc's order counts.** Left to itself the model prefers rare homophones and plain kana when there is no context: everyday words fell from 96 to 59 %. So another option needs a clearly better score, plain kana an even better one, and a lone word a margin on top.
- **The user's own words** are never replaced by words they have not used, however much more common those are: neither what Mozc learned from typing nor the user dictionary (規久知さん does not become 菊池さん). Between two words the user has both used, the context decides. Sentences typed before stay in front.
- **Typed kana stay as typed.** Mozc also offers words for a similar reading (ですが for ですか) and names the reading of the stem only, so the kana around it are compared with the keys.
- **Can be switched off** in the settings under Japanese input; that applies from the next key and leaves no extra work.
- **Typing does not wait.** Mozc's list appears as before; the model works on a thread of its own and its answer changes the list only while the reading is the same, nothing is being converted and at most 200 ms have passed, so nothing moves under a finger. On the development phone the answer came about 10 ms after the key (median; 95 % within 30 ms), for the long AJIMEE sentences about 20 ms (95 % within 90 ms; 11 to 26 of 5,820 keys missed the limit). A slower phone misses it more often and then shows Mozc's order.
- **Cost:** the APK grows by 9.3 MB, memory by about 8 MB plus the mapped model. After each key a second Mozc session reads the phrases, about 2 ms, after the key is on the screen and only when no other key waits.
- **Privacy:** everything stays on the device. As context the model gets at most the last 40 characters that KeyApp itself has just written in the same place, never the app's text; nothing in private fields. It is dropped when the field, the cursor position or the mode changes.
- **Correctness of the scorer:** `native/ranker.c` is an own implementation without dependencies. Unquantised its scores equal those of Mitsume's engine to 0.0002; 8-bit weights change them by 0.5 on average and the results not measurably. Tested with random and damaged requests and files under bounds and undefined-behavior checks; AddressSanitizer does not run in proot.
- **Limits:** arm64 only; on x86 emulators Mozc's order stays. A phrase boundary that Mozc gets wrong stays wrong. Phones without the dot-product instructions (before about 2018) need three times as long.
- **Looked at and not taken:** Mitsume's own converter with its 158 MB dictionary, which would replace Mozc. Re-ordering only the sentences Mozc lists, which could gain 4 points on AJIMEE at most.

### KAI-17 — 2026-12-23 rich black settings (record of changed behavior)

- **Status:** Implemented. Unit tests and lint pass. The four screens were drawn on the phone's own framework without installing, in English and Japanese, portrait and landscape, and at 320 dp with 200 % text. Not yet installed and tried by hand: see `docs/device-checklist.md`.
- **Look:** settings, setup, dictionary and resize screens share one design: cards on a nearly black background with the cool undertone of the dark glass. As on the keyboard, what is on is white and what performs an action is blue. Colors, sizes and drawables are resources (`colors.xml`, `styles.xml`); `ui/Page` only builds the structure. `ScreenColorsTest` keeps the contrast. No new dependency.
- **Preview:** the appearance section shows a real `KeyboardView` that follows every setting at once. Its keys can be tried but type nowhere, since nothing listens to them.
- **Moved:** the user dictionary is now under Japanese input, resizing under Layout, the version of the Mozc data at the bottom. Stored settings are unchanged.
- **Touch targets:** every control is at least 48 dp high; the switches were 27 dp.

### KAI-18 — 2026-12-23 six reproduced bugs (record of changed behavior)

- **Status:** Fixed, each with a regression test that fails without the fix. `ServiceInputTest` ran on the phone's own framework (Android 16) without installing the app. Not yet tried by hand: see `docs/device-checklist.md`.
- **Crash:** the cursor may move before the keyboard was first shown (hardware keyboard, an app restoring a draft).
- **Lost text:** a rotation restarts the input of the same editor. What was being composed is now finished there; the next kana used to replace it.
- **Private mode:** the lock does nothing in a field that is private by itself. It used to switch the setting for all fields without showing it.
- **Keyboard width:** the full width is stored as such, not as the width of the current screen. A width that an older version saved stays until the resize screen is saved once more on the screen it was made for, or reset.
- **Number fields:** digits skip the engine and appear while it is still loading. The number pad of the kana panel still goes through it, because space converts there.
- **English learning:** a word counts once however it ends, and what is left of a partly replaced word is not learned.

### KAI-19 — 2026-12-23 stored data stays short-lived and on the phone (record of changed behavior)

- **Status:** Implemented with unit tests. The phone's own backup parser (Android 16) reads the compiled rules as "exclude everything" for both modes. No real transfer between two phones was tried.
- **Backup:** `allowBackup="false"` no longer stops every transfer to a new phone since Android 12. `data_extraction_rules.xml` excludes all data from cloud backups and transfers. Settings and the user dictionary do not move either, as before Android 12.
- **Clipboard history:** a text is forgotten 24 hours after it was copied, and copying it again starts over. Texts over 10,000 characters stay out; the system clipboard still has them. Both limits are constants in `ClipboardLogic`.
- **Remaining limitation:** expiry is checked when the keyboard starts or appears. While KeyApp is not used at all, an expired text stays in its private storage until then.
- **Update:** clips stored by an older version count as copied at the first start of the new one.

### KAI-20 — 2026-12-23 one owner for the composing text (refactor, no changed behavior)

- **Status:** Done. `EditorSession` starts, moves and ends everything that knows about the composing text: the editor's region, the engine's composition and its token, `ComposingRegion`, `EditorTextCache` and the labels on the keyboard. Before, `KeyAppImeService` did that by hand in four places, and the rotation bug of KAI-18 was one that left a part out.
- **Rule:** nothing but `EditorSession` calls `begin`, `abandon` or `resetComposition` of the engine, or writes composing text. `KeyAppImeService` routes keys, settings and the view.
- **Check:** the service before and after got the same 183,000 random steps (keys, taps, reports, rotations, field changes, late engine answers) on the phone's framework, and every call to the editor was the same. The engine was the kana-only fallback; `EditorSessionTest` covers suggestions.
- **Next to it:** `JapaneseImeController` and `KeyboardView` are still large; splitting them can wait until there is work to do in them.

### KAI-21 — 2026-12-23 the source archive is out of git

- **Status:** Done. `keyapp-source.zip` held a second copy of the tracked source and had to be rebuilt with every commit that changed source. Its 24 versions are 57 of the 109 MB of a clone, and 588 MB in a working repository that git has not packed yet. Git ignores it now, and CI no longer checks it. `scripts/sync-source-archive.sh` still writes it when a copy without git is wanted.
- **Left as it is:** the old versions stay in the history, so a clone does not get smaller. Removing them means rewriting history and a force-push.

### KAI-22 — 2026-12-25 bug sweep and one place for repeated logic (record of changed behavior)

- **Status:** Done. The bugs below have a test that failed before the fix, unless the text says otherwise.
- **Backspace after a selection:** a selection that collapsed to its start was still taken for a selection, so backspace did nothing.
- **Suggestions inside a word:** they were offered in the middle of a word after private mode was switched, or after a tap into a word on the kana panel followed by a change to English. Choosing one would have replaced only the start of the word. Whether the cursor is inside a word is now asked when it matters.
- **Caps lock by long press:** the suggestions were not told and kept the old case.
- **Clear learned history:** a save under way could bring the English words back, and a leftover `.new` copy survived. Saving and clearing now exclude each other. Forced to collide, the old code brought the words back in 3905 of 7762 rounds, the new code in none of 6668.
- **User dictionary:** the limit now counts the entries that the list shows, and the message names the real reason for a refusal. Typed text survives a rotation of the screen.
- **Adding a word while the dictionary screen is still open:** the screen should now open with the new reading. From the documented behavior of `FLAG_ACTIVITY_NEW_TASK`; the old behavior was not observed, and the test checks only the flags.
- **Clipboard:** a clip with several texts was stored again each time the keyboard appeared.
- **One place each for:** the key, default and range of a setting (`BooleanSetting`, `IntSetting`), the stored keyboard frame, the scrolling root of the screens (`Page`), background threads (`WorkerThread`), the Mozc commands that two sessions send, the rows that English and symbols share, and password detection. Preference names are unchanged. 864 drawings of the panels are the same to the pixel before and after, and real Mozc gives the same phrases for five test sentences.
- **Looked at, no bug found:** Mozc reloads a user dictionary that is rewritten twice within a second.
- **Remaining limitation:** when Mozc fails to install or answers with an error once, `MozcEngine` does not try again until Android restarts the keyboard service. Fixed in KAI-23.

### KAI-23 — 2026-12-25 Mozc is tried again after a failure (record of changed behavior)

- **Status:** Done. The keyboard used to stay with plain kana after a single failure, until Android restarted its service. Reproduced with the real engine for a failed installation, a failed command and a damaged data file.
- **Failed set-up** (storage full, for example): tried again after 2 seconds, then after twice the time, at most a minute. Not at every key, because an attempt can copy 27 MB while keys are waiting.
- **Failed command:** the next key opens the engine again and gives a new session the whole reading. For the rest of the failed step the engine stays closed: the old session may still hold text that the user has dropped.
- **Settings for Mozc** (phone keymap, optional dakuten) counted as sent even when Mozc had not answered. They are sent again now.
- **Damaged data file:** Mozc starts with an empty dictionary (version 0.0.0), says that all is well, and ignores a second start in the same process. The file was also trusted again at every later start. Now it is verified and installed again when the process starts next.
- **Remaining limitation:** with a damaged data file the running process stays with plain kana.

### KAI-24 — 2026-12-25 the sentence ranker and English suggestions are tried again as well (record of changed behavior)

- **Status:** Done. Both load a model from the APK, and one failure, for example when memory is short, used to switch them off until Android restarted the keyboard service. For the ranker this was reproduced on the phone's framework with the real model, for English in a unit test.
- **Now:** both wait like Mozc's set-up in KAI-23: 2 seconds, then twice as long after every failure, at most a minute. `RetryDelay` is the one place for this.
- **While the ranker waits** it says that it is not available, so Mozc is not asked for phrases that nobody will judge.
- **Learned English words** are read once the model is there, and a save before that leaves their file alone.
- **On x86 emulators,** which have no ranker library, loading is tried about once a minute, on the ranker's own thread.

## Roadmap sequence

### Phase 0 — Establish a trustworthy baseline

- [x] Run `./gradlew testDebugUnitTest` in a working Android SDK environment (86 tests green).
- [x] Run `./gradlew assembleDebug` and record supported ABIs (debug: arm64-v8a + x86_64; release: arm64-v8a; Mozc `libmozc.so` + `mozc.data` bundled).
- [x] Run `scripts/verify-source-archive.sh` (passed on the committed index; removed with KAI-21).
- [ ] Record current unit/instrumentation test results and device used.
- [ ] Confirm whether each Investigate item reproduces before changing implementation.

**Exit gate:** The baseline build is reproducible and suspected defects have a minimal failing test or are explicitly ruled out.

### Phase 1 — Composition correctness and recovery

- [ ] Resolve KAI-01 (preedit coordinate mapping).
- [ ] Resolve KAI-02 (session creation/recovery contract).
- [ ] Implement KAI-03 invariants and transition regression tests.
- [ ] Test commit, cancel, backspace, cursor editing, mode switch, and editor restart under injected transport failures.

**Exit gate:** No silent loss or mismatch between editor text, visible composition, reading state, and cursor in the covered scenarios.

### Phase 2 — Privacy and editor integration

- [ ] Complete KAI-05 privacy-path audit.
- [ ] Add KAI-06 test editor and real `InputConnection` tests.
- [ ] Verify sensitive-field transitions and clipboard behavior.
- [ ] Check manifest permissions and offline behavior.

**Exit gate:** Critical editor and privacy flows are tested end-to-end.

### Phase 3 — Physical-device usability and performance

- [ ] Complete KAI-07 device checklist.
- [ ] Establish typing-accuracy and latency baselines.
- [ ] Fix measured touch, candidate-strip, resize, or startup bottlenecks.
- [ ] Avoid speculative animation/UI work until core input metrics are known.

**Exit gate:** Repeatable device test results exist and major usability defects are triaged.

### Phase 4 — Conversion quality and release engineering

- [x] Resolve KAI-04 learning-clear lifecycle behavior.
- [ ] Complete KAI-08 candidate-quality baseline.
- [x] Decide whether custom ranking has enough evidence to justify implementation (it has, see KAI-16).
- [ ] Complete KAI-09 build/release checks.
- [ ] Add KAI-10 diagnostics if fallback confusion is observed.

**Exit gate:** Ranking changes are evidence-backed, privacy remains intact, and release artifacts are reproducible.

## Definition of done for an issue

An issue is not complete merely because the code compiles. Each issue should include:

1. A reproducible scenario or an explicit statement that the suspected defect was ruled out.
2. A regression test at the lowest appropriate layer, plus integration coverage when the Android framework or native Mozc behavior is involved.
3. Verification that fallback mode still works when Mozc is unavailable.
4. A privacy check if the change touches typed text, candidates, clipboard, or persistence.
5. A short note describing changed behavior and any remaining limitation.

## Explicit non-goals for the first roadmap cycle

- Do not replace Mozc's conversion engine.
- Do not implement a custom ranking model before collecting baseline data.
- Do not add network features or runtime model/data downloads.
- Do not undertake a broad UI redesign while composition correctness remains unverified.
- Do not label a code-path risk as a confirmed bug until a test or reproducible observation supports it.

## Review note

This roadmap is based on static inspection of the source archive, not a successful build, executed test suite, emulator run, or physical-device session. Priorities should be updated when runtime evidence is available.
