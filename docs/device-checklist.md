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
- [ ] Rotation / resize / multi-window keeps the keyboard measurable and tappable.
- [ ] Backspace repeat deletes; directional delete ranges clear as labeled.
- [ ] Password field shows private indicator; clipboard capture paused.
- [ ] Airplane mode (offline) typing + conversion works; no network permission in manifest.
- [ ] Split keyboard (Always, and Wide screens only in landscape): no key in the center gap, every key reachable, flick preview stays on screen, resize still works.
- [ ] Field types pick the panel: number/phone → number pad, email/URL/password → English, chat field → last language; enter shows search/send/next where the app asks.
- [ ] Tap elsewhere in the text while composing kana: the text stays where it was and the next kana starts a new composition.
- [ ] Expanded candidate list (⌄) covers only the keys and closes after choosing; works in landscape.
- [ ] Hold backspace, slide away while it repeats, release: no extra or range delete.

## Metrics baseline (fill before any optimization)

- Cold start to first key render (ms):
- Tap-to-kana commit latency p50/p95 (ms):
- Conversion (space) to candidate latency p50/p95 (ms):
- Typing task: fixed 50-kana passage, error count, correction count, time:
- Notes (stuck states, mis-taps with coordinates):
