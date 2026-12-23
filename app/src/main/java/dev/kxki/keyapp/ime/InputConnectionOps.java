package dev.kxki.keyapp.ime;

import android.os.Build;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.SurroundingText;

import dev.kxki.keyapp.keyboard.DeleteRange;

import java.text.BreakIterator;

/** Small helpers for driving an {@link InputConnection} from IME callbacks. */
public final class InputConnectionOps {
    /**
     * "All of the text". Not Integer.MAX_VALUE: up to Android 13 editors add
     * the cursor position to it, which overflows and crashes the app.
     */
    private static final int WHOLE_TEXT = Integer.MAX_VALUE / 2;

    private InputConnectionOps() {}

    /** Sets composing text and restores the in-preedit cursor reported by the engine. */
    public static void setComposingText(InputConnection connection, String text, int cursor) {
        connection.beginBatchEdit();
        try {
            connection.setComposingText(text, 1);
            if (cursor < text.codePointCount(0, text.length())) {
                int end = absoluteCursor(connection);
                if (end >= 0) {
                    int trailing = text.length() - text.offsetByCodePoints(0, cursor);
                    int position = end - trailing;
                    if (position >= 0) connection.setSelection(position, position);
                }
            }
        } finally {
            connection.endBatchEdit();
        }
    }

    /**
     * Absolute caret offset, or -1 when unknown. API 31+ asks for zero
     * characters of surrounding text and reads its absolute offset, instead of
     * copying the whole document before the cursor on every keystroke.
     */
    static int absoluteCursor(InputConnection connection) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                SurroundingText surrounding = connection.getSurroundingText(0, 0, 0);
                if (surrounding != null && surrounding.getOffset() >= 0) {
                    return surrounding.getOffset() + surrounding.getSelectionEnd();
                }
            } catch (RuntimeException ignored) {
                // Fall back to counting the text before the cursor.
            }
        }
        CharSequence before = connection.getTextBeforeCursor(WHOLE_TEXT, 0);
        return before == null ? -1 : before.length();
    }

    /**
     * Deletes editor text around the cursor for a backspace-flick range. A
     * selection is part of the range too: deleteSurroundingText alone would
     * leave it behind.
     */
    public static void deleteRange(InputConnection connection, DeleteRange range) {
        connection.beginBatchEdit();
        try {
            CharSequence selected = connection.getSelectedText(0);
            if (selected != null && selected.length() > 0) connection.commitText("", 1);
            CharSequence before = range == DeleteRange.TO_END
                    ? null : connection.getTextBeforeCursor(WHOLE_TEXT, 0);
            CharSequence after = range == DeleteRange.TO_START
                    ? null : connection.getTextAfterCursor(WHOLE_TEXT, 0);
            int beforeLength = before == null ? 0 : before.length();
            int afterLength = after == null ? 0 : after.length();
            if (beforeLength > 0 || afterLength > 0) {
                connection.deleteSurroundingText(beforeLength, afterLength);
            }
        } finally {
            connection.endBatchEdit();
        }
    }

    public static void sendCursorKeys(
            InputConnection connection, int movement, int negativeKey, int positiveKey) {
        int keyCode = movement < 0 ? negativeKey : positiveKey;
        for (int i = 0; i < Math.abs(movement); i++) sendKey(connection, keyCode);
    }

    /** For editors without text of their own, which ignore deleteSurroundingText. */
    public static void sendBackspaceKey(InputConnection connection) {
        sendKey(connection, KeyEvent.KEYCODE_DEL);
    }

    private static void sendKey(InputConnection connection, int keyCode) {
        long time = SystemClock.uptimeMillis();
        for (int keyAction : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            connection.sendKeyEvent(new KeyEvent(time, time, keyAction, keyCode, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD,
                    InputDevice.SOURCE_KEYBOARD));
        }
    }

    public static void sendCursorLeftRight(InputConnection connection, int horizontal) {
        sendCursorKeys(connection, horizontal, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT);
    }

    public static void sendCursorUpDown(InputConnection connection, int vertical) {
        sendCursorKeys(connection, vertical, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN);
    }

    /**
     * Space-drag cursor move that stops at the text edges. A DPAD key the
     * editor cannot use (caret already at the start/end) is handed to the
     * app's focus search, which moved focus to neighbouring buttons (voice,
     * "+", search engine...). Horizontal steps are clamped to the characters
     * actually before/after the caret; vertical steps are dropped in
     * single-line fields and when there is no text in that direction.
     * Editors that report no text (null) keep the unclamped behaviour.
     */
    public static void moveCursorWithinText(
            InputConnection connection, int horizontal, int vertical, boolean multiLine) {
        sendCursorLeftRight(connection, clampHorizontal(connection, horizontal));
        sendCursorUpDown(connection, clampVertical(connection, vertical, multiLine));
    }

    static int clampHorizontal(InputConnection connection, int horizontal) {
        if (horizontal == 0) return 0;
        int wanted = Math.abs(horizontal);
        // Ask for extra code units so surrogate pairs and short grapheme
        // clusters still count as whole caret steps.
        int request = wanted * 4 + 16;
        CharSequence text = horizontal < 0
                ? connection.getTextBeforeCursor(request, 0)
                : connection.getTextAfterCursor(request, 0);
        if (text == null) return horizontal;
        int available = graphemeCount(text);
        int steps = Math.min(wanted, available);
        return horizontal < 0 ? -steps : steps;
    }

    static int clampVertical(InputConnection connection, int vertical, boolean multiLine) {
        if (vertical == 0) return 0;
        if (!multiLine) return 0;
        CharSequence text = vertical < 0
                ? connection.getTextBeforeCursor(1, 0)
                : connection.getTextAfterCursor(1, 0);
        if (text == null) return vertical;
        return text.length() == 0 ? 0 : vertical;
    }

    /**
     * UTF-16 length of the last visible character in {@code before}, so that
     * backspace removes a whole emoji instead of half of a surrogate pair.
     * 1 when the text is empty or unknown.
     */
    public static int lastCharacterLength(CharSequence before) {
        int end = before.length();
        if (end < 2 || before.charAt(end - 1) < 0x300) return 1; // no combining marks below
        BreakIterator iterator = BreakIterator.getCharacterInstance();
        iterator.setText(before.toString());
        iterator.last();
        int start = iterator.previous();
        return start == BreakIterator.DONE ? 1 : end - start;
    }

    static int graphemeCount(CharSequence text) {
        if (text.length() == 0) return 0;
        BreakIterator iterator = BreakIterator.getCharacterInstance();
        iterator.setText(text.toString());
        int count = 0;
        iterator.first();
        while (iterator.next() != BreakIterator.DONE) count++;
        return count;
    }
}
