package dev.kxki.keyapp.ime;

import dev.kxki.keyapp.keyboard.DeleteRange;

/** Edit operations the controller projects from Mozc output. Runs on the main thread. */
public interface ImeListener {
    /** Runs all edits of one engine step; override to group them for the editor. */
    default void onEdits(long token, Runnable edits) { edits.run(); }

    void onComposing(long token, String text, int cursor);
    void onCommit(long token, String text);

    /** Backspace with nothing composing: the selection or one visible character. */
    default void onBackspace(long token) { onDeleteBefore(token, 1); }

    void onDeleteBefore(long token, int length);
    void onDeleteRange(long token, DeleteRange range);
    void onFinishComposing(long token);
    void onEditorAction(long token);
    void onEditorCursorMove(long token, int horizontal, int vertical);
    void onState(long token, ImeState state);
}
