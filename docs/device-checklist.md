# KeyApp device checklist (KAI-07 baseline)

Record one row per device before judging typing quality or latency.

## Device under test

- Device / OS / security patch:
- Screen size, density, navigation mode:
- KeyApp version / APK hash:
- Mozc revision (`MozcAssetInstaller.REVISION`) / `mozc.data` version:
- Keyboard height/width/left/gap (from Resize activity):

## Functional pass (repeat on each device)

- [ ] Tap each 12-key center outputs the expected kana.
- [ ] Flick up/down/left/right on あ・か・さ・た・な rows outputs the documented kana.
- [ ] Diagonal flicks resolve to the nearest documented direction without crash.
- [ ] Tap-vs-flick boundary: small drifts stay tap, deliberate flicks convert.
- [ ] Pointer cancel (incoming call, gesture nav) clears highlights; no stuck key.
- [ ] Rapid alternating taps produce every kana in order.
- [ ] Candidate strip scrolls to the focused chip; tapping a chip commits it.
- [ ] Kana + space, several times: the highlighted chip is always the word in the text and moves one chip per press; also in private mode and for a reading with a user-dictionary word.
- [ ] Rotation / resize / multi-window keeps the keyboard measurable and tappable.
- [ ] Backspace repeat deletes; directional delete ranges clear as labeled.
- [ ] Password field shows private indicator; clipboard capture paused.
- [ ] Airplane mode (offline) typing + conversion works; no network permission in manifest.
- [ ] Split keyboard (Always, and Wide screens only in landscape): no key in the center gap, every key reachable, flick preview stays on screen, resize still works.
- [ ] Field types pick the panel: number/phone → number pad, email/URL/password → English, chat field → last language; enter shows search/send/next where the app asks.
- [ ] Tap elsewhere in the text while composing kana: the text stays where it was and the next kana starts a new composition.
- [ ] Expanded candidate list (⌄) covers only the keys and closes after choosing; works in landscape.
- [ ] Hold backspace, slide away while it repeats, release: no extra or range delete.
- [ ] Glass: the app shows blurred through the whole sheet including the navigation bar, top corners are round without a square behind them, navigation buttons stay visible in light and dark.
- [ ] Battery saver (or "Allow window-level blurs" off in developer options) turns the sheet solid at once; back on, glass returns.
- [ ] Key text size slider at 70 and 130: labels on the English, kana, number, symbol and clipboard panels change size and stay inside their keys, also on a keyboard of minimum height and while flicking.
- [ ] Theme setting and system dark mode switch the open keyboard; transparency slider at 0 and 100 stays readable over a white and a black app.
- [ ] English: three suggestions follow typing; choosing one adds a space, a period after it removes the space; no suggestions in password, email and URL fields.
- [ ] Auto-correct on: `teh` + space gives `the`, backspace restores `teh`, and it is not corrected again.
- [ ] Double-tap shift locks caps, also right after auto-capitalization; a tap unlocks. With the setting off, two taps only switch shift on and off.
- [ ] Text typed in private mode is never suggested later, in Japanese and in English; "Clear learned history" forgets both.
- [ ] Select text and press backspace: the selection goes. Backspace after a family or flag emoji removes it in one press.
- [ ] Kana panel with many candidates: swipe the strip down; the list follows the finger, springs open or shut on release, and can be caught on the way. Swipe up on the strip (or the arrow) closes it. Sideways still scrolls the strip.
- [ ] While the list moves nothing stutters (check at the highest refresh rate); choosing a word folds it away and the keys accept the next touch at once.
- [ ] "Remove animations" in accessibility settings: the list opens and closes at once.

## Metrics baseline (fill before any optimization)

- Cold start to first key render (ms):
- Tap-to-kana commit latency p50/p95 (ms):
- Conversion (space) to candidate latency p50/p95 (ms):
- Typing task: fixed 50-kana passage, error count, correction count, time:
- Notes (stuck states, mis-taps with coordinates):
