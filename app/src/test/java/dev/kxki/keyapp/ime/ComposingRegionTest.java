package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.kxki.keyapp.ime.ComposingRegion.Change;

import org.junit.Test;

/** The composition starts at position 5 of the editor. */
public final class ComposingRegionTest {
    private static final boolean MOVED = true;
    private static final boolean ECHO = false;
    private final ComposingRegion region = new ComposingRegion();

    private Change report(boolean moved, int cursor, int length) {
        return region.onReport(moved, cursor, cursor, 5, 5 + length);
    }

    private Change reportWithoutRegion(boolean moved, int cursor) {
        return region.onReport(moved, cursor, cursor, -1, -1);
    }

    private void compose(String text) {
        region.show(text, text.length());
        assertEquals(Change.NONE, report(ECHO, 5 + text.length(), text.length()));
    }

    @Test public void aTapInsideMovesTheCursor() {
        compose("あいう");
        assertEquals(Change.CURSOR, report(MOVED, 6, 3));
        assertEquals(1, region.cursor());
        assertEquals("one tap after the other", Change.CURSOR, report(MOVED, 7, 3));
        assertEquals("back to the end", Change.CURSOR, report(MOVED, 8, 3));
        assertEquals("tapped again", Change.NONE, report(ECHO, 8, 3));
    }

    @Test public void codePointsAreCountedForTheEngine() {
        compose("𠮷野家");
        assertEquals(Change.CURSOR, report(MOVED, 7, 4));
        assertEquals(2, region.cursor());
        assertEquals(1, region.cursorInCodePoints());
    }

    /** Some editors report the end of new text first and the cursor we asked for next. */
    @Test public void anUnconfirmedCursorIsNoTap() {
        compose("あい");
        region.show("あかい", 2);
        assertEquals(Change.NONE, report(MOVED, 8, 3));
        assertEquals(Change.NONE, report(MOVED, 7, 3));
        assertEquals(2, region.cursor());
        assertEquals("confirmed by now", Change.CURSOR, report(MOVED, 8, 3));
    }

    @Test public void reportsOfAnOlderTextAreNoTaps() {
        compose("あい");
        region.show("あいう", 3);
        assertEquals(Change.NONE, report(MOVED, 6, 2));
        assertEquals(3, region.cursor());
    }

    @Test public void aSelectionInsideIsNoTap() {
        compose("あいう");
        assertEquals(Change.NONE, region.onReport(MOVED, 5, 7, 5, 8));
    }

    /** Sending it again would only cause more reports. */
    @Test public void whatTheEditorShowsIsNotSentAgain() {
        assertTrue(region.show("あい", 2));
        assertTrue("not confirmed yet", region.show("あい", 2));
        report(ECHO, 7, 2);
        assertFalse(region.show("あい", 2));
        report(MOVED, 6, 2);
        assertFalse("the engine followed the tap", region.show("あい", 1));
        assertTrue("the engine did not", region.show("あい", 2));
        report(ECHO, 7, 2);
        assertTrue("same place, other text", region.show("愛い", 2));
        assertTrue(region.show("", 0));
        assertFalse(region.isActive());
    }

    @Test public void theRegionEndsOnlyIfItWasThere() {
        region.show("あ", 1);
        assertEquals("older than the composition", Change.NONE, reportWithoutRegion(MOVED, 5));
        report(ECHO, 6, 1);
        assertEquals("the app is not done yet", Change.NONE, reportWithoutRegion(ECHO, 6));
        assertEquals(Change.LEFT, reportWithoutRegion(MOVED, 0));
        region.end();
        region.show("い", 1);
        assertEquals(Change.NONE, reportWithoutRegion(MOVED, 5));
    }

    @Test public void leavingTheRegionEndsIt() {
        compose("あいう");
        assertEquals(Change.LEFT, report(MOVED, 2, 3));
        region.end();
        assertEquals(Change.NONE, report(MOVED, 1, 3));
    }
}
