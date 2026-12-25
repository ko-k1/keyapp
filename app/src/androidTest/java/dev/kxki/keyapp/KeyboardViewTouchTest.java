package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.KeyboardTheme;
import dev.kxki.keyapp.keyboard.SplitMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public final class KeyboardViewTouchTest {
    private static final int WIDTH = 1080;
    /** Longer than a flick slide. */
    private static final long SLIDE_MS = 250;

    private final RecordingAction action = new RecordingAction();
    private KeyboardView view;
    private float density;
    private long downTime;

    @Before public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        onMain(() -> {
            view = new KeyboardView(context);
            view.setAction(action);
            view.setKeyFadeEnabled(false);
            view.measure(
                    View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            view.layout(0, 0, WIDTH, view.getMeasuredHeight());
        });
    }

    /** The settings show a keyboard that types nowhere; its keys still move and switch panels. */
    @Test public void withoutAListenerEveryKeyCanBePressed() {
        onMain(() -> {
            view.setAction(null);
            view.setKeyFadeEnabled(true);
            view.setCandidates(Arrays.asList(new ImeCandidate(0, "a", "", true)));
        });
        KeyboardMode english = KeyboardMode.initial();
        for (KeyboardMode panel : new KeyboardMode[] {english, KeyboardMode.japaneseKana(),
                KeyboardMode.japaneseNumbers(), english.withSymbols(true),
                english.withClipboard(true)}) {
            for (float y = dp(6); y < view.getHeight(); y += dp(20)) {
                for (float x = dp(6); x < WIDTH; x += dp(20)) {
                    onMain(() -> view.resetForInput(panel));
                    tap(x, y);
                    onMain(() -> view.resetForInput(panel));
                    swipe(x, y, x, y - dp(48), 20);
                }
            }
        }
        assertTrue(action.rawTexts.isEmpty());
    }

    /** Fast typing overlaps: the order of the presses counts, not that of the releases. */
    @Test public void overlappingKeysTypeOnceInTheOrderTheyWerePressed() {
        float[] q = qCenter();
        float[] w = firstRowCenter(1);

        overlap(q, w, 0);
        assertEquals(Arrays.asList("q", "w"), action.rawTexts);

        action.rawTexts.clear();
        overlap(q, w, 1);
        assertEquals(Arrays.asList("q", "w"), action.rawTexts);
    }

    @Test public void aLetterTappedWhileShiftIsHeldIsACapital() {
        overlap(thirdRowCenter(0), qCenter(), 1);
        assertEquals(Arrays.asList("Q"), action.rawTexts);
        assertFalse(view.mode().shifted);
    }

    @Test public void aHeldPanelKeySwitchesOnlyWhenReleased() {
        overlap(japaneseKeyCenter(), qCenter(), 1);
        assertEquals(Arrays.asList("q"), action.rawTexts);
        assertEquals(0, action.kanas.size());
        assertTrue(view.mode().japanese);
    }

    /** New suggestions may arrive between touching a word and lifting the finger. */
    @Test public void aTapPicksTheWordThatWasPressed() {
        ImeCandidate help = new ImeCandidate(1, "help", "", false);
        ImeCandidate hello = new ImeCandidate(0, "hello", "", false);
        ImeCandidate held = new ImeCandidate(2, "held", "", false);
        float[] middle = {WIDTH / 2f, dp(20)};
        onMain(() -> view.setCandidates(Arrays.asList(help, hello, held)));
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{middle});
        onMain(() -> view.setCandidates(Arrays.asList(hello, held, help)));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{middle});
        assertEquals(0, action.candidateId);

        action.candidateId = -1;
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{middle});
        onMain(() -> view.setCandidates(Arrays.asList(help, hello)));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{middle});
        assertEquals("the pressed word is gone", -1, action.candidateId);
    }

    @Test public void gapMidpointsHitKeysButOuterMarginDoesNot() {
        float top = keyboardTop();
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 9) / 10f;
        float horizontalMidpoint = keyboardLeft() + margin() + keyWidth + gap / 2f;
        float verticalMidpoint = top + keyHeight() + gap / 2f;

        tap(horizontalMidpoint - 1, top + dp(21));
        tap(qCenter()[0], verticalMidpoint - 1);
        tap(margin() - 1, top + dp(21));

        assertEquals(Arrays.asList("q", "q"), action.rawTexts);
    }

    @Test public void wideGapsHaveNoDeadStrips() {
        onMain(() -> view.setKeyStyle(KeyboardSettings.MAX_KEY_GAP_DP, 9));
        float gap = dp(KeyboardSettings.MAX_KEY_GAP_DP);
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 9) / 10f;
        float x = keyboardLeft() + margin() + keyWidth + gap / 2f;
        tap(x - 1, keyboardTop() + dp(10));
        tap(x + 1, keyboardTop() + dp(10));
        assertEquals(Arrays.asList("q", "w"), action.rawTexts);
    }

    @Test public void cancelClearsHighlightsAndDelayedCallbacks() throws Exception {
        float[] delete = thirdRowCenter(8);
        float[] shift = thirdRowCenter(0);
        int shiftIdle = colorAt(shift[0], shift[1] - dp(12));

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{delete});
        touch(pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                new int[]{0, 1}, new float[][]{delete, shift});
        int deletePressed = colorAt(delete[0], delete[1] - dp(12));
        assertNotEquals(shiftIdle, colorAt(shift[0], shift[1] - dp(12)));

        touch(MotionEvent.ACTION_CANCEL, new int[]{0, 1}, new float[][]{delete, shift});
        assertNotEquals(deletePressed, colorAt(delete[0], delete[1] - dp(12)));
        assertEquals(shiftIdle, colorAt(shift[0], shift[1] - dp(12)));

        Thread.sleep(600);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(0, action.backspaces);
        tap(qCenter()[0], qCenter()[1]);
        assertEquals(Arrays.asList("q"), action.rawTexts);
    }

    @Test public void doubleTapOnShiftLocksCapsEvenAfterAutoCaps() {
        float[] shift = thirdRowCenter(0);
        onMain(() -> view.setShiftForAutoCaps(true));
        tap(shift[0], shift[1]);
        tap(shift[0], shift[1]);
        assertTrue(view.mode().shiftLocked);

        tap(shift[0], shift[1]);
        assertFalse(view.mode().shifted);
    }

    /** Suggestions are written the way the next letter will be. */
    @Test public void everyChangeOfShiftIsReported() throws Exception {
        float[] shift = thirdRowCenter(0);
        tap(shift[0], shift[1]);
        assertTrue(view.mode().shifted);
        assertEquals(1, action.shiftChanges);
        hold(shift);
        assertTrue(view.mode().shiftLocked);
        assertEquals(2, action.shiftChanges);
        hold(shift);
        assertFalse(view.mode().shifted);
        assertEquals(3, action.shiftChanges);
    }

    /** Long enough for a long press. */
    private void hold(float[] point) throws InterruptedException {
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{point});
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{point});
    }

    @Test public void shiftHighlightTracksPressAndLongPressLock() throws Exception {
        float[] shift = thirdRowCenter(0);
        float sampleY = shift[1] - dp(12);
        int unlocked = colorAt(shift[0], sampleY);

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{shift});
        assertNotEquals(unlocked, colorAt(shift[0], sampleY));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{shift});
        assertEquals(unlocked, colorAt(shift[0], sampleY));

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{shift});
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertNotEquals(unlocked, colorAt(shift[0], sampleY));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{shift});
        assertNotEquals("stays lit while locked", unlocked, colorAt(shift[0], sampleY));

        tap(shift[0], shift[1]);
        assertEquals(unlocked, colorAt(shift[0], sampleY));
    }

    @Test public void keyReleaseFadesOutThenClears() throws Exception {
        onMain(() -> {
            view.setKeyFadeEnabled(true);
            view.setKeyFadeDurationMs(160);
        });
        float[] q = qCenter();
        float sampleY = q[1] - dp(12);
        int idle = colorAt(q[0], sampleY);

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{q});
        int pressed = colorAt(q[0], sampleY);
        assertNotEquals(idle, pressed);

        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{q});
        int fading = colorAt(q[0], sampleY);
        assertNotEquals(idle, fading);

        Thread.sleep(400);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(idle, colorAt(q[0], sampleY));
        assertEquals(Arrays.asList("q"), action.rawTexts);
    }

    @Test public void candidateReleaseFadesOutThenClears() throws Exception {
        onMain(() -> {
            view.setKeyFadeEnabled(true);
            view.setKeyFadeDurationMs(160);
        });
        tap(japaneseKeyCenter()[0], japaneseKeyCenter()[1]);
        List<ImeCandidate> candidates = new ArrayList<>();
        candidates.add(new ImeCandidate(7, "あい", "", false));
        onMain(() -> view.setImeState(candidates, true, false));
        // Inside the candidate's highlight, next to its text.
        float sampleX = keyboardLeft() + dp(KeyboardTheme.BAR_BUTTON_DP + 8);
        float sampleY = dp(22);
        int idle = colorAt(sampleX, sampleY);

        float[] point = {sampleX, sampleY};
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{point});
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{point});
        assertEquals(7, action.candidateId);
        assertNotEquals(idle, colorAt(sampleX, sampleY));

        Thread.sleep(400);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(idle, colorAt(sampleX, sampleY));
    }

    @Test public void candidateStripScrollsThroughEverySuggestion() {
        tap(japaneseKeyCenter()[0], japaneseKeyCenter()[1]);
        List<ImeCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            candidates.add(new ImeCandidate(i, "候補候補候補", "", false));
        }
        onMain(() -> view.setImeState(candidates, true, false));
        float[] start = {WIDTH / 2f, dp(20)};
        float[] end = {-WIDTH * 4f, dp(20)};
        for (int swipe = 0; swipe < 6; swipe++) {
            touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{start});
            touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{end});
            touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{end});
        }
        tap(WIDTH - dp(KeyboardTheme.BAR_BUTTON_DP) * 2 - dp(20), dp(20));

        assertEquals(29, action.candidateId);
        assertEquals(0, action.addWordRequests);
    }

    @Test public void expandedListContinuesWhereTheStripEnds() {
        enterJapanese();
        List<ImeCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < 60; i++) candidates.add(new ImeCandidate(i, "候補候補", "", false));
        onMain(() -> view.setImeState(candidates, true, false));
        float width = keyboardWidth() - dp(KeyboardTheme.BAR_BUTTON_DP) * 3;
        int inStrip = (int) (width / dp(KeyboardTheme.CANDIDATE_TEXT_DP * 4 + 24));
        float expandX = keyboardLeft() + keyboardWidth() - dp(20);

        tap(expandX, dp(20));
        tap(keyboardLeft() + dp(20), rowCenter(0));
        assertEquals(inStrip, action.candidateId);
        assertEquals("the list covers the keys", 0, action.kanas.size());

        // Choosing closed the list, so the keys work again.
        tap(japaneseKeyCenter(0, 1)[0], japaneseKeyCenter(0, 1)[1]);
        assertEquals(Arrays.asList("あ"), action.kanas);
    }

    @Test public void swipingTheBarDownOpensTheListAndUpClosesIt() {
        int inStrip = showManyCandidates();
        float x = WIDTH / 2f;

        swipe(x, dp(20), x, rowCenter(3), 200);
        assertEquals("a swipe chooses nothing", -1, action.candidateId);
        tap(keyboardLeft() + dp(20), rowCenter(0));
        assertEquals("open", inStrip, action.candidateId);

        showManyCandidates();
        swipe(x, dp(20), x, rowCenter(3), 200);
        swipe(x, dp(30), x, -dp(200), 200);
        tap(japaneseKeyCenter(0, 1)[0], japaneseKeyCenter(0, 1)[1]);
        assertEquals("closed", Arrays.asList("あ"), action.kanas);
    }

    @Test public void aShortFlickOpensTheListButAShortPullDoesNot() {
        showManyCandidates();
        float x = WIDTH / 2f;
        float[] key = japaneseKeyCenter(0, 1);

        swipe(x, dp(10), x, dp(40), 400);
        tap(key[0], key[1]);
        assertEquals("a slow short pull falls back", Arrays.asList("あ"), action.kanas);

        swipe(x, dp(10), x, dp(60), 40);
        tap(key[0], key[1]);
        assertEquals("a quick one opens", 1, action.kanas.size());
    }

    @Test public void sidewaysStillScrollsAndTheListStaysClosed() throws Exception {
        showManyCandidates();
        swipe(WIDTH * 0.7f, dp(20), WIDTH * 0.2f, dp(34), 200);
        tap(japaneseKeyCenter(0, 1)[0], japaneseKeyCenter(0, 1)[1]);
        assertEquals(Arrays.asList("あ"), action.kanas);
        settle(); // a touch on a moving strip only stops it
        tap(keyboardLeft() + dp(KeyboardTheme.BAR_BUTTON_DP + 30), dp(20));
        assertTrue("scrolled", action.candidateId > 0);
    }

    @Test public void swipeDownWorksWhileTheStripStillCoasts() {
        int inStrip = showManyCandidates();
        swipe(WIDTH * 0.8f, dp(20), WIDTH * 0.5f, dp(20), 40);
        swipe(WIDTH / 2f, dp(20), WIDTH / 2f, rowCenter(3), 200);
        tap(keyboardLeft() + dp(20), rowCenter(0));
        assertEquals(inStrip, action.candidateId);
    }

    @Test public void aCancelledPullPutsTheListBack() {
        showManyCandidates();
        float x = WIDTH / 2f;
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{{x, dp(20)}});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{x, rowCenter(3)}});
        touch(MotionEvent.ACTION_CANCEL, new int[]{0}, new float[][]{{x, rowCenter(3)}});
        tap(japaneseKeyCenter(0, 1)[0], japaneseKeyCenter(0, 1)[1]);
        assertEquals(Arrays.asList("あ"), action.kanas);
        assertEquals(-1, action.candidateId);
    }

    @Test public void theListFollowsTheFinger() {
        showManyCandidates();
        float x = WIDTH / 2f;
        int closed = areaImage();
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{{x, dp(20)}});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{x, rowCenter(1)}});
        int partly = areaImage();
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{x, rowCenter(2)}});
        int further = areaImage();
        assertNotEquals(closed, partly);
        assertNotEquals(partly, further);
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{x, dp(20)}});
        assertEquals("and back again", closed, areaImage());
        touch(MotionEvent.ACTION_CANCEL, new int[]{0}, new float[][]{{x, dp(20)}});
    }

    @Test public void theListFoldsAwayAfterAChoice() throws Exception {
        showManyCandidates();
        int keysOnly = areaImage();
        swipe(WIDTH / 2f, dp(20), WIDTH / 2f, rowCenter(3), 200);
        settle();
        int open = areaImage();
        assertNotEquals(keysOnly, open);
        assertEquals("came to rest", open, areaImage());

        tap(keyboardLeft() + dp(20), rowCenter(0));
        List<ImeCandidate> next = Arrays.asList(new ImeCandidate(1, "火", "", false));
        onMain(() -> view.setImeState(next, true, false));
        assertNotEquals("not at once", keysOnly, areaImage());
        settle();
        assertEquals("the keys are back as they were", keysOnly, areaImage());
    }

    @Test public void latinWordsOnlyGiveALittleAndStayTappable() throws Exception {
        onMain(() -> view.setCandidates(Arrays.asList(new ImeCandidate(1, "help", "", false),
                new ImeCandidate(0, "hello", "", false), new ImeCandidate(2, "helped", "", false))));
        int before = areaImage();
        float x = WIDTH / 2f;
        swipe(x, dp(8), x, rowCenter(2), 200);
        assertEquals("nothing to open, nothing chosen", -1, action.candidateId);
        settle();
        assertEquals(before, areaImage());

        swipe(x, dp(8), x, dp(30), 60);
        assertEquals("a tap that slips down still counts", 0, action.candidateId);
        tap(qCenter()[0], qCenter()[1]);
        assertEquals(Arrays.asList("q"), action.rawTexts);
    }

    @Test public void expandIsOfferedOnlyWhenSomethingIsHidden() {
        enterJapanese();
        onMain(() -> view.setImeState(
                Arrays.asList(new ImeCandidate(1, "火", "", false)), true, false));
        tap(keyboardLeft() + keyboardWidth() - dp(20), dp(20));
        assertEquals(1, action.addWordRequests);
    }

    @Test public void latinSuggestionsFillThreeEqualSlots() {
        onMain(() -> view.setCandidates(Arrays.asList(new ImeCandidate(1, "help", "", false),
                new ImeCandidate(0, "hello", "", false), new ImeCandidate(2, "helped", "", false))));
        float start = keyboardLeft() + dp(KeyboardTheme.BAR_BUTTON_DP);
        float slot = (keyboardLeft() + keyboardWidth() - dp(6) - start) / 3f;
        int[] ids = {1, 0, 2};
        for (int i = 0; i < 3; i++) {
            tap(start + slot * (i + 0.5f), dp(20));
            assertEquals(ids[i], action.candidateId);
        }
    }

    @Test public void shortTapSpaceWorksInQwertyAndJapanese() {
        tap(qwertySpaceCenter()[0], qwertySpaceCenter()[1]);
        tap(japaneseKeyCenter()[0], japaneseKeyCenter()[1]);
        tap(japaneseSpaceCenter()[0], japaneseSpaceCenter()[1]);

        assertEquals(Arrays.asList(false, true), action.spaces);
    }

    @Test public void longPressSpaceAcceleratesHorizontalMovementAndDoesNotTypeSpace()
            throws Exception {
        float[] space = qwertySpaceCenter();
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{space});
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        float step = dp(12);
        float[] horizontal = {space[0] + 2 * step, space[1] + step};
        float[] vertical = {horizontal[0], horizontal[1] + 2 * step};
        float[] tied = {vertical[0] + step, vertical[1] + step};
        float[] medium = {tied[0] + 2 * step, tied[1]};
        float[] fastest = {medium[0] + 2 * step, medium[1]};
        long time = SystemClock.uptimeMillis() + 1000;
        touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{horizontal}, time);
        touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{vertical}, time + 1);
        touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{tied}, time + 1001);
        touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{medium}, time + 1028);
        touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{fastest}, time + 1029);
        touchAt(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{fastest}, time + 1030);

        assertEquals(Arrays.asList("2,0", "0,2", "1,0", "5,0", "6,0"),
                action.cursorMoves);
        assertEquals(0, action.spaces.size());
    }

    @Test public void japaneseCursorModeCancelsAndRestoresKeyboard() throws Exception {
        tap(japaneseKeyCenter()[0], japaneseKeyCenter()[1]);
        float[] space = japaneseSpaceCenter();
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{space});
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        touch(MotionEvent.ACTION_CANCEL, new int[]{0}, new float[][]{space});
        tap(space[0], space[1]);

        assertEquals(Arrays.asList(true), action.spaces);
        assertEquals(0, action.cursorMoves.size());
    }

    @Test public void japaneseFlickSlidesInsideTheKey() throws Exception {
        enterJapanese();
        float[] key = japaneseKeyCenter(2, 1);
        int idle = keyImage(2, 1);
        int neighbor = keyImage(0, 3);

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        int pressed = keyImage(2, 1);
        Thread.sleep(ViewConfiguration.getLongPressTimeout() + 100L);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        int hints = keyImage(2, 1);
        assertNotEquals("holding shows the four directions", pressed, hints);

        int[][] movement = {{-30, 0}, {0, -30}, {30, 0}, {0, 30}};
        Set<Integer> images = new HashSet<>(Arrays.asList(idle, pressed, hints));
        for (int[] move : movement) {
            float[] moved = {key[0] + dp(move[0]), key[1] + dp(move[1])};
            touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{moved});
            Thread.sleep(SLIDE_MS);
            assertTrue("each direction looks different", images.add(keyImage(2, 1)));
        }
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{key});
        Thread.sleep(SLIDE_MS);
        assertEquals(hints, keyImage(2, 1));
        assertEquals("nothing is drawn outside the key", neighbor, keyImage(0, 3));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{key});

        assertEquals(Arrays.asList("ま"), action.kanas);
        assertEquals(idle, keyImage(2, 1));
    }

    @Test public void flickOutputDoesNotDependOnThePreviewSetting() throws Exception {
        enterJapanese();
        float[] key = japaneseKeyCenter(0, 2);
        float[] right = {key[0] + dp(30), key[1]};
        float[] left = {key[0] - dp(30), key[1]};

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        int pressed = keyImage(0, 2);
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{right});
        Thread.sleep(SLIDE_MS);
        assertNotEquals(pressed, keyImage(0, 2));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{right});

        onMain(() -> view.setFlickPreviewEnabled(false));
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{left});
        Thread.sleep(SLIDE_MS);
        assertEquals(pressed, keyImage(0, 2));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{left});

        assertEquals(Arrays.asList("け", "き"), action.kanas);
    }

    @Test public void aCanceledFlickTypesNothing() {
        enterJapanese();
        float[] key = japaneseKeyCenter(3, 3);
        int idle = keyImage(3, 3);
        float[] up = {key[0], key[1] - dp(30)};

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{up});
        assertNotEquals(idle, keyImage(3, 3));
        touch(MotionEvent.ACTION_CANCEL, new int[]{0}, new float[][]{up});

        assertEquals(idle, keyImage(3, 3));
        assertEquals(0, action.kanas.size());
    }

    @Test public void japaneseDeleteRepeatsAndDeletesByDirection() throws Exception {
        enterJapanese();
        float[] key = japaneseKeyCenter(0, 4);
        float[] left = {key[0] - dp(40), key[1]};

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        int pressed = keyImage(0, 4);
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{left});
        assertEquals("delete has no flick characters", pressed, keyImage(0, 4));
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{left});
        assertEquals(Arrays.asList(DeleteRange.ALL), action.deleteRanges);

        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        Thread.sleep(475);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{key});
        assertTrue(action.backspaces > 0);
    }

    @Test public void clipboardHistoryPastesScrollsAndClears() {
        onMain(() -> view.setClipboardHistory(
                Arrays.asList("one", "two", "three", "four", "five")));
        tap(qwertyClipboardCenter()[0], qwertyClipboardCenter()[1]);
        tap(keyboardLeft() + keyboardWidth() / 2f, rowCenter(1));

        float[] start = {keyboardLeft() + keyboardWidth() / 2f, rowCenter(3)};
        float[] end = {keyboardLeft() + keyboardWidth() / 2f, rowCenter(1)};
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{start});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{end});
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{end});
        tap(keyboardLeft() + keyboardWidth() / 2f, rowCenter(3));

        assertEquals(Arrays.asList("one", "five"), action.rawTexts);
        tap(clipboardControlCenter(0)[0], clipboardControlCenter(0)[1]);
        assertEquals(1, action.clipboardClears);
    }

    @Test public void resizeFrameMovesFreelyAndOnlyChangesKeyRectangles() {
        onMain(() -> {
            view.setKeyboardFrame(pxToDp(WIDTH) - 20, 360, 10, 50);
            measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        });
        assertEquals(dp(410), view.getMeasuredHeight());
        int background = colorAt(keyboardLeft() + margin() / 2f, dp(330));
        assertEquals(background, colorAt(dp(5), dp(100)));
        assertEquals(background, colorAt(WIDTH - dp(5), dp(100)));
        assertEquals(background, colorAt(keyboardLeft() + margin() / 2f, dp(380)));
        assertEquals(Math.round(gap()), Math.round(keyPitch() - keyHeight()));
        assertEquals(48, KeyboardTheme.CANDIDATE_BAR_DP + KeyboardTheme.KEYS_TOP_PADDING_DP, 0f);

        onMain(() -> view.setResizeMode(true));
        tap(qCenter()[0], qCenter()[1]);
        assertEquals(0, action.rawTexts.size());

        int oldWidth = view.getKeyboardWidthDp();
        drag(keyboardLeft() + keyboardWidth() - dp(2), dp(150),
                keyboardLeft() + keyboardWidth() - dp(22), dp(150));
        assertEquals(oldWidth - 20, view.getKeyboardWidthDp()); // still above the minimum

        int oldLeft = view.getKeyboardLeftDp();
        int oldGap = view.getKeyboardBottomGapDp();
        drag(keyboardLeft() + keyboardWidth() / 2f, dp(150),
                keyboardLeft() + keyboardWidth() / 2f + dp(30), dp(110));
        assertEquals(oldLeft + 30, view.getKeyboardLeftDp());
        assertEquals(oldGap + 40, view.getKeyboardBottomGapDp());

        drag(keyboardLeft() + keyboardWidth() / 2f, dp(2),
                keyboardLeft() + keyboardWidth() / 2f, dp(102));
        assertEquals(260, view.getKeyboardHeightDp());

        onMain(() -> {
            view.setKeyboardFrame(pxToDp(WIDTH) - 120, 340, 60, 30);
            view.setResizeMode(false);
            measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        });
        tap(qCenter()[0], qCenter()[1]);
        assertEquals(Arrays.asList("q"), action.rawTexts);
    }

    @Test public void smallBackspaceDriftStaysASingleDelete() {
        enterJapanese();
        float[] key = japaneseKeyCenter(0, 4);
        float[] drift = {key[0] - dp(24), key[1]};
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{drift});
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{drift});
        assertEquals(0, action.deleteRanges.size());
        assertEquals(1, action.backspaces);
    }

    @Test public void backspaceRepeatDoesNotAddADeleteOrRangeOnRelease() throws Exception {
        enterJapanese();
        float[] key = japaneseKeyCenter(0, 4);
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{key});
        Thread.sleep(475);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        // Drifting while repeating must neither stop into a range delete nor tap.
        float[] drift = {key[0] - dp(60), key[1]};
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{drift});
        int repeated = action.backspaces;
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{drift});
        assertTrue(repeated > 0);
        assertEquals(repeated, action.backspaces);
        assertEquals(0, action.deleteRanges.size());
    }

    @Test public void languageKeysReportModeChanges() {
        enterJapanese();
        assertEquals(1, action.modes.size());
        assertTrue(action.modes.get(0).isFlickEntry());
        tap(japaneseKeyCenter(1, 0)[0], japaneseKeyCenter(1, 0)[1]);
        assertTrue(action.modes.get(1).isEnglishPanel());
    }

    @Test public void twoRowReturnKeyOnTheKanaPad() {
        enterJapanese();
        float[] lower = japaneseKeyCenter(3, 4);
        tap(lower[0], lower[1]);
        assertEquals(1, action.enters);
    }

    @Test public void splitKeyboardLeavesTheCenterEmpty() {
        onMain(() -> view.setSplit(SplitMode.ON, 25));
        float y = rowCenter(0);
        tap(keyboardLeft() + keyboardWidth() / 2f, y);
        assertEquals(0, action.rawTexts.size());
        // Outer keys still type.
        float[] q = {keyboardLeft() + margin() + dp(8), y};
        tap(q[0], q[1]);
        assertEquals(Arrays.asList("q"), action.rawTexts);
        float[] p = {keyboardLeft() + keyboardWidth() - margin() - dp(8), y};
        tap(p[0], p[1]);
        assertEquals(Arrays.asList("q", "p"), action.rawTexts);
    }

    @Test public void privacyBadgeTogglesWithoutCandidates() {
        tap(keyboardLeft() + dp(12), dp(20));
        assertEquals(1, action.privacyToggles);
    }

    private void overlap(float[] first, float[] second, int firstReleaseIndex) {
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{first});
        touch(pointerAction(MotionEvent.ACTION_POINTER_DOWN, 1),
                new int[]{0, 1}, new float[][]{first, second});
        touch(pointerAction(MotionEvent.ACTION_POINTER_UP, firstReleaseIndex),
                new int[]{0, 1}, new float[][]{first, second});
        int remaining = 1 - firstReleaseIndex;
        touch(MotionEvent.ACTION_UP, new int[]{remaining},
                new float[][]{remaining == 0 ? first : second});
    }

    private void tap(float x, float y) {
        float[] point = {x, y};
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{point});
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{point});
    }

    /** Sixty candidates of equal width; returns how many the strip shows. */
    private int showManyCandidates() {
        if (!view.mode().japanese) enterJapanese();
        List<ImeCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < 60; i++) candidates.add(new ImeCandidate(i, "候補候補", "", false));
        onMain(() -> {
            view.setImeState(new ArrayList<>(), true, false);
            view.setImeState(candidates, true, false);
        });
        float width = keyboardWidth() - dp(KeyboardTheme.BAR_BUTTON_DP) * 3;
        return (int) (width / dp(KeyboardTheme.CANDIDATE_TEXT_DP * 4 + 24));
    }

    /** A finger that moves evenly for {@code durationMs}. */
    private void swipe(float startX, float startY, float endX, float endY, long durationMs) {
        long start = SystemClock.uptimeMillis();
        touchAt(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{{startX, startY}}, start);
        int steps = 8;
        for (int i = 1; i <= steps; i++) {
            float part = (float) i / steps;
            touchAt(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{
                    startX + (endX - startX) * part, startY + (endY - startY) * part}},
                    start + durationMs * i / steps);
        }
        touchAt(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{{endX, endY}},
                start + durationMs);
    }

    /** Lets every running movement end. */
    private void settle() throws Exception {
        long end = SystemClock.uptimeMillis() + 3000;
        int still = 0;
        for (int last = viewImage(0); still < 3; ) {
            assertTrue("still moving", SystemClock.uptimeMillis() < end);
            Thread.sleep(40);
            int next = viewImage(0);
            still = next == last ? still + 1 : 0;
            last = next;
        }
    }

    /** Hash of everything below the bar as drawn now. */
    private int areaImage() { return viewImage(dp(KeyboardTheme.CANDIDATE_BAR_DP)); }

    /** Hash of everything below {@code top} as drawn now. */
    private int viewImage(int top) {
        int[] hash = new int[1];
        onMain(() -> {
            Bitmap bitmap = Bitmap.createBitmap(WIDTH, view.getHeight(), Bitmap.Config.ARGB_8888);
            view.draw(new Canvas(bitmap));
            int[] pixels = new int[WIDTH * (view.getHeight() - top)];
            bitmap.getPixels(pixels, 0, WIDTH, 0, top, WIDTH, view.getHeight() - top);
            hash[0] = Arrays.hashCode(pixels);
            bitmap.recycle();
        });
        return hash[0];
    }

    private void drag(float startX, float startY, float endX, float endY) {
        touch(MotionEvent.ACTION_DOWN, new int[]{0}, new float[][]{{startX, startY}});
        touch(MotionEvent.ACTION_MOVE, new int[]{0}, new float[][]{{endX, endY}});
        touch(MotionEvent.ACTION_UP, new int[]{0}, new float[][]{{endX, endY}});
    }

    private void measure(int heightMeasureSpec) {
        view.measure(View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
                heightMeasureSpec);
        view.layout(0, 0, WIDTH, view.getMeasuredHeight());
    }

    private void touch(int eventAction, int[] ids, float[][] points) {
        touchAt(eventAction, ids, points, SystemClock.uptimeMillis());
    }

    private void touchAt(int eventAction, int[] ids, float[][] points, long eventTime) {
        if ((eventAction & MotionEvent.ACTION_MASK) == MotionEvent.ACTION_DOWN) {
            downTime = eventTime;
        }
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[ids.length];
        MotionEvent.PointerCoords[] coordinates = new MotionEvent.PointerCoords[ids.length];
        for (int i = 0; i < ids.length; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = ids[i];
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coordinates[i] = new MotionEvent.PointerCoords();
            coordinates[i].x = points[i][0];
            coordinates[i].y = points[i][1];
            coordinates[i].pressure = 1;
            coordinates[i].size = 1;
        }
        MotionEvent event = MotionEvent.obtain(downTime, eventTime, eventAction,
                ids.length, properties, coordinates, 0, 0, 1, 1, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        onMain(() -> view.onTouchEvent(event));
        event.recycle();
    }

    private int colorAt(float x, float y) {
        int[] color = new int[1];
        onMain(() -> {
            Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
            view.draw(new Canvas(bitmap));
            color[0] = bitmap.getPixel((int) x, (int) y);
            bitmap.recycle();
        });
        return color[0];
    }

    private float[] qCenter() { return firstRowCenter(0); }

    private float[] firstRowCenter(int index) {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 9) / 10f;
        return new float[]{keyboardLeft() + margin()
                + index * (keyWidth + gap) + keyWidth / 2f, rowCenter(0)};
    }

    private float[] thirdRowCenter(int index) {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 8) / 9f;
        return new float[]{keyboardLeft() + margin()
                + index * (keyWidth + gap) + keyWidth / 2f, rowCenter(2)};
    }

    private float[] japaneseKeyCenter() {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 4) / 8f;
        return new float[]{keyboardLeft() + margin() + keyWidth + gap + keyWidth / 2f,
                rowCenter(3)};
    }

    private float[] qwertySpaceCenter() {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 4) / 8f;
        return new float[]{keyboardLeft() + margin()
                + 2 * (keyWidth + gap) + keyWidth * 2, rowCenter(3)};
    }

    private float[] japaneseSpaceCenter() {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 4) / 5f;
        return new float[]{keyboardLeft() + margin()
                + 4 * (keyWidth + gap) + keyWidth / 2f, rowCenter(1)};
    }

    private void enterJapanese() {
        tap(japaneseKeyCenter()[0], japaneseKeyCenter()[1]);
    }

    private float[] japaneseKeyCenter(int row, int column) {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 4) / 5f;
        return new float[]{keyboardLeft() + margin()
                + column * (keyWidth + gap) + keyWidth / 2f, rowCenter(row)};
    }

    /** Hash of everything drawn inside a key of the Japanese panel. */
    private int keyImage(int row, int column) {
        float[] center = japaneseKeyCenter(row, column);
        int width = (int) ((keyboardWidth() - 2 * margin() - gap() * 4) / 5f) - 2;
        int height = (int) keyHeight() - 2;
        int[] pixels = new int[width * height];
        onMain(() -> {
            Bitmap bitmap = Bitmap.createBitmap(
                    view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
            view.draw(new Canvas(bitmap));
            bitmap.getPixels(pixels, 0, width, (int) (center[0] - width / 2f),
                    (int) (center[1] - height / 2f), width, height);
            bitmap.recycle();
        });
        return Arrays.hashCode(pixels);
    }

    private float[] qwertyClipboardCenter() {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 4) / 8f;
        return new float[]{keyboardLeft() + margin() + keyWidth * 6.5f + gap * 3,
                rowCenter(3)};
    }

    private float[] clipboardControlCenter(int index) {
        float gap = gap();
        float keyWidth = (keyboardWidth() - 2 * margin() - gap * 2) / 3f;
        return new float[]{keyboardLeft() + margin()
                + index * (keyWidth + gap) + keyWidth / 2f, rowCenter(0)};
    }

    private float keyboardTop() {
        return dp(KeyboardTheme.CANDIDATE_BAR_DP) + dp(KeyboardTheme.KEYS_TOP_PADDING_DP);
    }
    private float gap() { return dp(KeyboardSettings.DEFAULT_KEY_GAP_DP); }
    private float margin() { return dp(KeyboardTheme.KEYS_SIDE_MARGIN_DP); }

    private float keyboardLeft() { return dp(view.getKeyboardLeftDp()); }
    private float keyboardWidth() { return dp(view.getKeyboardWidthDp()); }
    private float keyHeight() {
        return (dp(view.getKeyboardHeightDp()) - dp(KeyboardTheme.KEYS_BOTTOM_PADDING_DP)
                - keyboardTop() - 3 * gap()) / 4f;
    }
    private float keyPitch() { return keyHeight() + gap(); }
    private float rowCenter(int row) { return keyboardTop() + keyPitch() * row + keyHeight() / 2f; }

    private int pxToDp(int value) { return Math.round(value / density); }

    private int dp(float value) { return (int) (value * density + .5f); }

    private static int pointerAction(int action, int index) {
        return action | index << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
    }

    private static void onMain(Runnable runnable) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(runnable);
    }

    private static final class RecordingAction implements KeyboardView.OnKeyboardAction {
        final List<String> rawTexts = new ArrayList<>();
        final List<String> kanas = new ArrayList<>();
        final List<Boolean> spaces = new ArrayList<>();
        final List<String> cursorMoves = new ArrayList<>();
        final List<DeleteRange> deleteRanges = new ArrayList<>();
        int backspaces;
        int candidateId = -1;
        int clipboardClears;
        int addWordRequests;
        int enters;
        int privacyToggles;
        int shiftChanges;
        final List<KeyboardMode> modes = new ArrayList<>();

        @Override public void onKana(String kana) { kanas.add(kana); }
        @Override public void onKanaModifier() {}
        @Override public void onBackspace(boolean japanese) { backspaces++; }
        @Override public void onDeleteRange(DeleteRange range) {
            deleteRanges.add(range);
        }
        @Override public void onSpace(boolean japanese) { spaces.add(japanese); }
        @Override public void onCursorMove(int horizontal, int vertical) {
            cursorMoves.add(horizontal + "," + vertical);
        }
        @Override public void onEnter() { enters++; }
        @Override public void onRawText(String text) { rawTexts.add(text); }
        @Override public void onModeChanged(KeyboardMode mode) { modes.add(mode); }
        @Override public void onCandidate(int candidateId) { this.candidateId = candidateId; }
        @Override public void onPrivateModeToggle() { privacyToggles++; }
        @Override public void onShiftChanged() { shiftChanges++; }
        @Override public void onClipboardClear() { clipboardClears++; }
        @Override public void onAddWordRequested() { addWordRequests++; }
    }
}
