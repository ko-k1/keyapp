package dev.kxki.keyapp;

import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import java.util.function.Function;

import dev.kxki.keyapp.ime.ComposingRegion;
import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.InputConnectionOps;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.keyboard.DeleteRange;
import dev.kxki.keyapp.keyboard.EditorProfile;

/**
 * The editor being typed into, and what is composed there. That text exists
 * several times: in the editor, in the engine, in two local copies of what the
 * editor shows, and as labels on the keyboard. When one of them forgets it and
 * another does not, the next kana replaces text or appears twice, so all of
 * them are started, moved and ended here and nowhere else.
 *
 * <p>Edits of the engine arrive late. Each carries the token of the editor and
 * composition it was made for, and is dropped when those are gone. Main thread only.
 */
final class EditorSession implements ImeListener {
    /** What a session needs from the service. */
    interface Host {
        /** The editor's connection, or null when it has none. */
        InputConnection connection();
        /** Search, send, next..., or a new line. */
        void performEditorAction();
        void onComposingChanged(boolean composing);
        /** Edits of the engine have reached the editor. */
        void onEngineEdits();
        void onEngineState(ImeState state);
    }

    private final Host host;
    private final TextEngine engine;
    private final EditorTextCache text = new EditorTextCache();
    private final ComposingRegion composing = new ComposingRegion();
    private EditorProfile profile = EditorProfile.plainText();
    private ImeState engineState;
    /** From the engine, new for each editor and each composition cut short; 0 without an editor. */
    private long token;

    /** @param engine creates the engine, which reports to this session */
    EditorSession(Host host, Function<ImeListener, TextEngine> engine) {
        this.host = host;
        this.engine = engine.apply(this);
    }

    /** For keys and settings. Starting and ending its composition is up to this class. */
    TextEngine engine() { return engine; }

    /** The text in front of the cursor. */
    EditorTextCache text() { return text; }

    /** What the engine reported last for this editor, or null. */
    ImeState engineState() { return engineState; }

    /** Whether the editor may be changed without overtaking an edit of the engine. */
    boolean takesDirectEdits() { return token != 0 && engine.isIdle(); }

    // --------------------------------------------------------------- lifecycle

    /** @param attribute null when the system knows nothing about the editor */
    void start(EditorInfo attribute, EditorProfile profile, boolean isPrivate) {
        // After a rotation the same editor goes on and still underlines our text.
        if (composing.isActive()) endComposing();
        this.profile = profile;
        token = engine.begin(isPrivate);
        if (attribute == null) text.reset(-1, -1);
        else text.reset(attribute.initialSelStart, attribute.initialSelEnd);
        if (profile.kind == EditorProfile.Kind.RAW) text.setRaw();
    }

    void finish() {
        endComposing();
        engine.abandon();
        token = 0;
        engineState = null;
    }

    /** What is composed becomes normal text where it is. */
    private void endComposing() {
        InputConnection connection = host.connection();
        if (connection != null) connection.finishComposingText();
        forgetComposing();
    }

    private void forgetComposing() {
        composing.end();
        text.finishedComposing();
        host.onComposingChanged(false);
    }

    // --------------------------------------------------------------- selection

    /**
     * Takes the editor's report of its selection and composing region.
     *
     * <p>When the user taps outside the composing text the editor commits it
     * where it is, and an app that clears its field ("send") takes it away;
     * the engine must forget it, or the next kana would be composed together
     * with stale text at the new cursor. A tap inside the text moves the
     * engine's cursor along.
     *
     * @param engineInUse whether the visible panel types through the engine
     * @return whether something else than our own edits moved the cursor
     */
    boolean onSelectionChanged(
            int start, int end, int regionStart, int regionEnd, boolean engineInUse) {
        boolean moved = text.onSelectionChanged(start, end);
        switch (composing.onReport(moved, start, end, regionStart, regionEnd)) {
            case LEFT:
                endComposing();
                text.drop();
                token = engine.resetComposition();
                break;
            case CURSOR:
                text.placedInComposing(composing.cursor());
                // A key on its way brings its own cursor, which wins.
                if (engine.isIdle()) engine.placeCursor(composing.cursorInCodePoints());
                break;
            default:
                // Suggestions for the next word made sense at the old position only,
                // and the text in front of the cursor is another one now.
                if (moved && !composing.isActive() && engine.isIdle()
                        && (engineInUse || hasCandidates())) {
                    token = engine.resetComposition();
                }
        }
        return moved;
    }

    private boolean hasCandidates() {
        return engineState != null && !engineState.candidates.isEmpty();
    }

    // ------------------------------------------- the keyboard's own direct edits

    void deleteRange(DeleteRange range) { onDeleteRange(token, range); }

    void moveCursor(int horizontal, int vertical) {
        onEditorCursorMove(token, horizontal, vertical);
    }

    void performAction() { onEditorAction(token); }

    // ------------------------------------------------------- edits of the engine

    /** Null for edits that come too late. */
    private InputConnection connection(long token) {
        return token == this.token && token != 0 ? host.connection() : null;
    }

    @Override public void onEdits(long token, Runnable edits) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.beginBatchEdit();
        try {
            edits.run();
        } finally {
            connection.endBatchEdit();
        }
        host.onEngineEdits();
    }

    @Override public void onComposing(long token, String next, int cursor) {
        InputConnection connection = connection(token);
        if (connection == null || next.isEmpty() && !composing.isActive()) return;
        int position = next.offsetByCodePoints(0, cursor);
        if (!composing.show(next, position)) return;
        host.onComposingChanged(composing.isActive());
        InputConnectionOps.setComposingText(connection, next, cursor);
        text.composed(next, position);
    }

    @Override public void onCommit(long token, String committed) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.commitText(committed, 1);
        text.inserted(committed);
        forgetComposing();
    }

    @Override public void onFinishComposing(long token) {
        if (connection(token) != null && composing.isActive()) endComposing();
    }

    @Override public void onBackspace(long token) {
        InputConnection connection = connection(token);
        if (connection != null) text.backspace(connection);
    }

    @Override public void onDeleteBefore(long token, int length) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        connection.deleteSurroundingText(length, 0);
        text.deleted(length);
    }

    @Override public void onDeleteRange(long token, DeleteRange range) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        InputConnectionOps.deleteRange(connection, range);
        text.drop();
    }

    @Override public void onEditorAction(long token) {
        if (connection(token) == null) return;
        host.performEditorAction();
        text.drop();
    }

    @Override public void onEditorCursorMove(long token, int horizontal, int vertical) {
        InputConnection connection = connection(token);
        if (connection == null) return;
        if (profile.clampsCursorToText()) {
            InputConnectionOps.moveCursorWithinText(
                    connection, horizontal, vertical, profile.multiLine);
        } else {
            InputConnectionOps.sendCursorLeftRight(connection, horizontal);
            InputConnectionOps.sendCursorUpDown(connection, vertical);
        }
    }

    @Override public void onState(long token, ImeState next) {
        if (token != this.token || token == 0) return;
        engineState = next;
        host.onEngineState(next);
    }
}
