package dev.kxki.keyapp.ime;

import android.view.inputmethod.InputConnection;

/**
 * Local copy of the text before the cursor.
 *
 * <p>Asking the app for its text is a blocking round trip to another process.
 * This copy follows the keyboard's own edits instead, so typing needs none;
 * when the editor reports a cursor position those edits do not explain, the
 * copy is dropped and read again the next time it is needed. Main thread only.
 */
public final class EditorTextCache {
    /** Enough for sentence rules and two words of context. */
    static final int CAPACITY = 128;
    private static final int UNKNOWN = -1;

    private final StringBuilder before = new StringBuilder();
    private boolean valid;
    /** Older text exists that did not fit. */
    private boolean truncated;
    /** The editor gave no text; do not ask again before the cursor moves. */
    private boolean unanswered;
    /** The app handles keys itself and has no text to edit, like a terminal. */
    private boolean raw;
    /** Cursor after our edits, and the one the editor confirmed last. */
    private int expected = UNKNOWN;
    private int reported = UNKNOWN;
    private boolean selection;
    /** Characters of our composing text in front of the cursor. */
    private int composing;

    /** A new editor with its initial selection. */
    public void reset(int selectionStart, int selectionEnd) {
        unanswered = false;
        raw = false;
        valid = false;
        composing = 0;
        expected = reported = selectionStart;
        selection = selectionStart != selectionEnd;
    }

    /** The new editor takes key events instead of edits. */
    public void setRaw() { raw = true; }

    /** Forgets the text after an edit this class was not told about. */
    public void drop() {
        valid = false;
        expected = UNKNOWN;
        composing = 0;
    }

    /** Whether the text before the cursor could be read, so that "" means there is none. */
    public boolean isKnown(InputConnection connection) {
        before(connection);
        return valid;
    }

    /** Up to {@link #CAPACITY} characters before the cursor; also empty when unknown. */
    public CharSequence before(InputConnection connection) {
        if (valid || unanswered || connection == null) return valid ? before : "";
        CharSequence text;
        try {
            text = connection.getTextBeforeCursor(CAPACITY, 0);
        } catch (RuntimeException broken) {
            text = null;
        }
        before.setLength(0);
        if (text == null) {
            unanswered = true;
            return "";
        }
        before.append(text);
        valid = true;
        truncated = text.length() >= CAPACITY;
        return before;
    }

    public boolean hasSelection() { return selection; }

    /** We committed {@code text}, replacing composing text or a selection. */
    public void inserted(CharSequence text) {
        replaceComposing(text);
        composing = 0;
    }

    /** We set composing text with the cursor {@code cursor} characters into it. */
    public void composed(String text, int cursor) {
        replaceComposing(text.substring(0, cursor));
        composing = cursor;
    }

    /** The user put the cursor {@code cursor} characters into our composing text. */
    public void placedInComposing(int cursor) { composing = cursor; }

    /** The composing text became normal text where it is. */
    public void finishedComposing() { composing = 0; }

    private void replaceComposing(CharSequence text) {
        if (composing > 0) deleted(composing);
        before.append(text);
        if (before.length() > CAPACITY) {
            before.delete(0, before.length() - CAPACITY);
            truncated = true;
        }
        if (expected != UNKNOWN) expected += text.length();
        selection = false;
    }

    /** Deletes the selection, or the last visible character (all of an emoji). */
    public void backspace(InputConnection connection) {
        if (raw) {
            InputConnectionOps.sendBackspaceKey(connection);
            drop();
            return;
        }
        if (selection) {
            connection.commitText("", 1);
            inserted("");
            return;
        }
        int length = InputConnectionOps.lastCharacterLength(before(connection));
        connection.deleteSurroundingText(length, 0);
        deleted(length);
    }

    /** We deleted {@code count} characters before the cursor. */
    public void deleted(int count) {
        before.setLength(Math.max(0, before.length() - count));
        if (truncated && before.length() < CAPACITY / 2) valid = false;
        if (expected != UNKNOWN) expected = Math.max(0, expected - count);
    }

    /**
     * Takes a selection report from the editor. Reports arrive late and may
     * still describe an earlier one of our edits, so any position between the
     * last report and the expected one is ours. None of our edits leaves a
     * selection, so when one ends without an edit somebody else moved the cursor.
     *
     * @return true when something else moved the cursor
     */
    public boolean onSelectionChanged(int start, int end) {
        boolean ours = start == end && !selection && expected != UNKNOWN
                && start >= Math.min(reported, expected) && start <= Math.max(reported, expected);
        reported = start;
        if (ours) return false;
        selection = start != end;
        expected = start;
        valid = false;
        unanswered = false;
        return true;
    }
}
