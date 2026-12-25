package dev.kxki.keyapp.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class EditorTextCacheTest {
    private final FakeEditor editor = new FakeEditor("Hello ");
    private final EditorTextCache cache = new EditorTextCache();

    public EditorTextCacheTest() { cache.reset(6, 6); }

    private String before() { return cache.before(editor.connection()).toString(); }

    private void type(String text) {
        editor.connection().commitText(text, 1);
        cache.inserted(text);
    }

    @Test public void typingAsksTheAppOnlyOnce() {
        assertEquals("Hello ", before());
        for (char c : "world".toCharArray()) {
            type(String.valueOf(c));
            assertFalse(cache.onSelectionChanged(editor.selectionStart, editor.selectionEnd));
            assertEquals(editor.text.toString(), before());
        }
        assertEquals(1, editor.reads);
    }

    @Test public void lateReportsOfOwnEditsAreNotCursorMoves() {
        before();
        type("a");
        type("b");
        type("c");
        assertFalse(cache.onSelectionChanged(7, 7));
        assertFalse(cache.onSelectionChanged(9, 9));
    }

    @Test public void aTapElsewhereRereadsTheText() {
        before();
        type("abc");
        cache.onSelectionChanged(9, 9);
        editor.moveTo(2);
        assertTrue(cache.onSelectionChanged(2, 2));
        assertEquals("He", before());
        assertEquals(2, editor.reads);
    }

    @Test public void composingTextIsReplacedNotAppended() {
        before();
        for (String kana : new String[] {"か", "かな", "かんじ"}) {
            InputConnectionOps.setComposingText(editor.connection(), kana, kana.length());
            cache.composed(kana, kana.length());
            assertFalse(cache.onSelectionChanged(editor.selectionStart, editor.selectionEnd));
        }
        assertEquals("Hello かんじ", before());
        type("漢字");
        assertEquals("Hello 漢字", before());
        assertEquals("Hello 漢字|", editor.toString());
        assertFalse(cache.onSelectionChanged(editor.selectionStart, editor.selectionEnd));
        assertEquals(1, editor.reads);
    }

    @Test public void backspaceRemovesAWholeEmoji() {
        // Joined emoji (families, flags) need Android's own rules: see EditorIntegrationTest.
        FakeEditor smile = new FakeEditor("ok 😀");
        cache.reset(smile.selectionStart, smile.selectionStart);
        cache.backspace(smile.connection());
        assertEquals("ok |", smile.toString());
        assertEquals("ok ", cache.before(smile.connection()).toString());
    }

    @Test public void backspaceRemovesTheSelection() {
        editor.select(0, 5);
        cache.onSelectionChanged(0, 5);
        assertTrue(cache.hasSelection());
        cache.backspace(editor.connection());
        assertEquals("| ", editor.toString());
        assertFalse(cache.hasSelection());
    }

    /** The cursor is then where our last edit left it, but the selection is gone all the same. */
    @Test public void aSelectionThatCollapsesToItsStartIsGone() {
        before();
        editor.select(2, 5);
        assertTrue(cache.onSelectionChanged(2, 5));
        editor.moveTo(2);
        assertTrue(cache.onSelectionChanged(2, 2));
        assertFalse(cache.hasSelection());
        cache.backspace(editor.connection());
        assertEquals("H|llo ", editor.toString());
        assertFalse(cache.onSelectionChanged(1, 1));
    }

    @Test public void longTextIsReadAgainAfterDeletingMost() {
        FakeEditor letter = new FakeEditor("x".repeat(1000));
        cache.reset(1000, 1000);
        for (int i = 0; i < 300; i++) cache.backspace(letter.connection());
        assertEquals(700, letter.text.length());
        assertTrue(cache.before(letter.connection()).length() >= EditorTextCache.CAPACITY / 2);
        assertTrue("reads " + letter.reads, letter.reads <= 6);
    }

    @Test public void anAppThatHidesItsTextIsAskedOnce() {
        editor.mute = true;
        for (int i = 0; i < 5; i++) assertEquals("", before());
        assertEquals(1, editor.reads);
    }

    @Test public void hiddenTextIsNotAnEmptyField() {
        assertTrue(cache.isKnown(new FakeEditor("").connection()));
        cache.reset(6, 6);
        editor.mute = true;
        assertFalse(cache.isKnown(editor.connection()));
    }

    /** A busy app answers too late; that must not last until another field is opened. */
    @Test public void afterOneMissingAnswerACursorMoveAsksAgain() {
        editor.mute = true;
        assertEquals("", before());
        editor.mute = false;
        editor.moveTo(2);
        cache.onSelectionChanged(2, 2);
        assertEquals("He", before());
        assertTrue(cache.isKnown(editor.connection()));
    }

    /** Terminals and games keep no text of their own; they wait for the key. */
    @Test public void backspaceIsAKeyInRawEditors() {
        cache.setRaw();
        cache.backspace(editor.connection());
        assertEquals(2, editor.keyEvents);
        assertEquals("Hello |", editor.toString());
        cache.reset(6, 6);
        cache.backspace(editor.connection());
        assertEquals(2, editor.keyEvents);
        assertEquals("Hello|", editor.toString());
    }
}
