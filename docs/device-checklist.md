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
- [ ] Flick up/down/left/right on あ・か・さ・た・な rows outputs the documented kana. や: up and left give ゆ, down gives よ.
- [ ] Diagonal flicks resolve to the nearest documented direction without crash.
- [ ] Tap-vs-flick boundary: small drifts stay tap, deliberate flicks convert.
- [ ] Pointer cancel (incoming call, gesture nav) clears highlights; no stuck key.
- [ ] Rapid alternating taps produce every kana in order.
- [ ] Fast typing with both thumbs, the next key pressed before the last one is released: letters come out in the order they were pressed. Hold shift and tap a letter: one capital.
- [ ] Candidate strip scrolls to the focused chip; tapping a chip commits it.
- [ ] Kana + space, several times: the highlighted chip is always the word in the text and moves one chip per press; also in private mode and for a reading with a user-dictionary word.
- [ ] Type あめがふっているのでかさをもっていきます at normal speed: the first candidate becomes 雨が降っているので…, space converts to the same, and the bar does not flicker or change under the finger. On an older phone too: typing stays as quick as before.
- [ ] Pick another candidate for a word a few times: it stays in front afterwards, also inside a sentence. Register a rare spelling of a name in the user dictionary: sentences keep it.
- [ ] Settings, Japanese input: switch the better sentences off; the same sentence now starts with 雨が振っているので….
- [ ] Rotation / resize / multi-window keeps the keyboard measurable and tappable.
- [ ] Backspace repeat deletes; directional delete ranges clear as labeled.
- [ ] Password field shows private indicator; clipboard capture paused.
- [ ] Copy text in private mode, switch it off, open the clipboard panel: the text is not there. Clear the history, hide and show the keyboard: it stays empty.
- [ ] Copy a text and set the clock one day ahead: it is gone from the clipboard panel the next time the keyboard appears, and does not return.
- [ ] Copy a very long text (over 10,000 characters): the clipboard panel does not list it, pasting it from the app's own menu works.
- [ ] If a second phone is at hand, transfer the apps to it: KeyApp starts there without clipboard history, learned words and settings.
- [ ] Airplane mode (offline) typing + conversion works; no network permission in manifest.
- [ ] Split keyboard (Always, and Wide screens only in landscape): no key in the center gap, every key reachable, flick preview stays on screen, resize still works.
- [ ] Field types pick the panel: number/phone/PIN → number pad, email/URL/password → English, chat field → last language; enter shows search/send/next where the app asks.
- [ ] Tap elsewhere in the text while composing kana: the text stays where it was and the next kana starts a new composition.
- [ ] Tap between two kana that are still underlined: the next kana appears there. Check in a native app and in a web page.
- [ ] Type kana in a chat app and web chat and press the app's send button without committing: the next kana does not bring the sent text back.
- [ ] Type kana and rotate the phone before committing, in a browser and in a native app: the text stays, and the next kana follows it.
- [ ] Bluetooth keyboard, KeyApp never shown since the phone started: tap around in a text. No crash message.
- [ ] Fill the storage, clear the data of KeyApp and type kana: they stay plain kana. Free some storage and type on: within a minute the candidates are there, without restarting anything.
- [ ] Right after "Force stop", open a PIN or number field: the first digits appear at once.
- [ ] Tap the lock in a password field: it stays closed, and the next chat field is not private.
- [ ] Full-width keyboard, save in the resize screen, then unfold the phone or choose a smaller display size: it fills the new width.
- [ ] Terminal (Termux): backspace deletes.
- [ ] Cursor in the middle of a text, flick backspace to delete to the end: nothing crashes (Android 13 and older are the ones at risk).
- [ ] Switch to another keyboard, or turn KeyApp off in the system settings, while a field is open: no crash message.
- [ ] Android 14 or later: the setup screen opens and shows the right state. Android 15 or later: no status or navigation bar covers the setup and dictionary screens.
- [ ] Landscape: open the resize screen and save without dragging; the keyboard keeps its size.
- [ ] Expanded candidate list (⌄) covers only the keys and closes after choosing; works in landscape.
- [ ] Hold backspace, slide away while it repeats, release: no extra or range delete.
- [ ] Glass: the app shows blurred through the whole sheet including the navigation bar, top corners are round without a square behind them, navigation buttons stay visible in light and dark.
- [ ] Battery saver (or "Allow window-level blurs" off in developer options) turns the sheet solid at once; back on, glass returns.
- [ ] Key text size slider at 70 and 130: labels on the English, kana, number, symbol and clipboard panels change size and stay inside their keys, also on a keyboard of minimum height and while flicking.
- [ ] Theme setting and system dark mode switch the open keyboard; transparency slider at 0 and 100 stays readable over a white and a black app.
- [ ] English: three suggestions follow typing; choosing one adds a space, a period after it removes the space; no suggestions in password, email and URL fields.
- [ ] Auto-correct on: `teh` + space gives `the`, backspace restores `teh`, and it is not corrected again.
- [ ] Double-tap shift locks caps, also right after auto-capitalization; a tap unlocks. With the setting off, two taps only switch shift on and off.
- [ ] English: tap into the middle of a word, then tap the lock twice: no suggestions appear. Hold shift for caps lock while typing a word: the suggestions change to capitals.
- [ ] Type a reading, choose to add it to the dictionary, go back with the home gesture and do the same with another reading: the dictionary screen shows the second one. Rotate it while typing: the text stays.
- [ ] Text typed in private mode is never suggested later, in Japanese and in English; "Clear learned history" forgets both.
- [ ] Select text and press backspace: the selection goes. Backspace after a family or flag emoji removes it in one press.
- [ ] Kana panel with many candidates: swipe the strip down; the list follows the finger, springs open or shut on release, and can be caught on the way. Swipe up on the strip (or the arrow) closes it. Sideways still scrolls the strip.
- [ ] While the list moves nothing stutters (check at the highest refresh rate); choosing a word folds it away and the keys accept the next touch at once.
- [ ] "Remove animations" in accessibility settings: the list opens and closes at once.
- [ ] Settings: the keyboard in the appearance section follows every slider, switch and theme at once; its keys move and vibrate, and dragging over it up or down scrolls the page. Private mode closes its lock.
- [ ] Settings, setup, dictionary and resize screens: no grey system bars around the black, ripples stay inside the round corners, dialogs are readable. TalkBack reads each slider with its value and each switch with its state.

## Metrics baseline (fill before any optimization)

- Cold start to first key render (ms):
- Tap-to-kana commit latency p50/p95 (ms):
- Conversion (space) to candidate latency p50/p95 (ms):
- Typing task: fixed 50-kana passage, error count, correction count, time:
- Notes (stuck states, mis-taps with coordinates):
