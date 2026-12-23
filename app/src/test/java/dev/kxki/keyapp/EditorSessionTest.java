package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import dev.kxki.keyapp.ime.FakeEditor;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.ime.ImeState;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.keyboard.EditorProfile;

public final class EditorSessionTest {
    private static final EditorProfile PROSE = EditorProfile.plainText();

    private FakeEditor editor = new FakeEditor("");
    /** As the keyboard's labels show it. */
    private boolean labelled;
    private int actions;
    private ImeState shown;
    private final List<String> calls = new ArrayList<>();
    private boolean idle = true;
    private long lastToken;

    private final EditorSession session = new EditorSession(new EditorSession.Host() {
        @Override public InputConnection connection() {
            return editor == null ? null : editor.connection();
        }
        @Override public void performEditorAction() { actions++; }
        @Override public void onComposingChanged(boolean composing) { labelled = composing; }
        @Override public void onEngineEdits() {}
        @Override public void onEngineState(ImeState state) { shown = state; }
    }, listener -> (TextEngine) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {TextEngine.class}, (proxy, method, arguments) -> {
                if (method.getName().equals("isIdle")) return idle;
                calls.add(method.getName());
                return method.getReturnType() == long.class ? (Object) (++lastToken) : null;
            }));

    /** Returns the token of the new editor. */
    private long start(FakeEditor next, boolean isPrivate) {
        editor = next;
        EditorInfo info = new EditorInfo();
        info.inputType = InputType.TYPE_CLASS_TEXT;
        info.initialSelStart = next.selectionStart;
        info.initialSelEnd = next.selectionEnd;
        session.start(info, PROSE, isPrivate);
        return lastToken;
    }

    private long compose(String text) {
        long token = start(new FakeEditor("ab"), false);
        session.onComposing(token, text, text.length());
        report(2 + text.length(), 2, 2 + text.length());
        assertEquals(text, editor.composing());
        assertTrue(labelled);
        calls.clear();
        return token;
    }

    private void report(int cursor, int regionStart, int regionEnd) {
        session.onSelectionChanged(cursor, cursor, regionStart, regionEnd, true);
    }

    /** The next kana must neither replace what was there nor bring it back. */
    private void assertNothingIsComposed(String text) {
        assertEquals("", editor.composing());
        assertFalse(labelled);
        assertEquals(text, editor.toString());
        session.onComposing(lastToken, "ん", 1);
        assertEquals(text.replace("|", "ん|"), editor.toString());
        assertEquals("ん", editor.composing());
        assertEquals(editor.text.substring(0, editor.selectionStart),
                session.text().before(editor.connection()).toString());
    }

    @Test public void aRestartEndsTheComposition() {
        compose("かな");
        start(editor, false);
        assertNothingIsComposed("abかな|");
    }

    @Test public void theEngineEndsTheComposition() {
        long token = compose("かな");
        session.onFinishComposing(token);
        assertNothingIsComposed("abかな|");
    }

    @Test public void committingEndsTheComposition() {
        long token = compose("かな");
        session.onCommit(token, "仮名");
        assertNothingIsComposed("ab仮名|");
    }

    @Test public void aTapOutsideEndsTheComposition() {
        compose("かな");
        editor.moveTo(1);
        report(1, 2, 4);
        assertEquals(Collections.singletonList("resetComposition"), calls);
        assertNothingIsComposed("a|bかな");
    }

    @Test public void leavingTheEditorEndsTheComposition() {
        compose("かな");
        FakeEditor left = editor;
        session.finish();
        assertEquals(Collections.singletonList("abandon"), calls);
        assertEquals("abかな|", left.toString());
        assertEquals("", left.composing());
        assertFalse(labelled);
        start(new FakeEditor("x"), false);
        assertNothingIsComposed("x|");
    }

    /** The app may be gone already. */
    @Test public void aMissingConnectionDoesNotKeepTheCompositionAlive() {
        compose("かな");
        editor = null;
        session.finish();
        assertFalse(labelled);
        start(new FakeEditor("x"), false);
        assertNothingIsComposed("x|");
    }

    @Test public void editsForAnotherEditorOrCompositionAreDropped() {
        long old = compose("かな");
        editor.moveTo(1);
        report(1, 2, 4); // a tap outside: same editor, new composition
        assertLateEditsAreDropped(old, "a|bかな");

        long left = lastToken;
        start(new FakeEditor("x"), false);
        assertLateEditsAreDropped(left, "x|");
        session.finish();
        assertLateEditsAreDropped(lastToken, "x|");
        assertLateEditsAreDropped(0, "x|");
    }

    private void assertLateEditsAreDropped(long token, String text) {
        session.onEdits(token, () -> { throw new AssertionError("a late step ran"); });
        session.onComposing(token, "late", 4);
        session.onCommit(token, "late");
        session.onBackspace(token);
        session.onDeleteBefore(token, 1);
        session.onEditorAction(token);
        session.onState(token, new ImeState(true, false, Collections.emptyList(), ""));
        assertEquals(text, editor.toString());
        assertEquals(0, actions);
        assertNull(shown);
    }

    @Test public void directEditsWaitForTheEngineAndNeedAnEditor() {
        assertFalse(session.takesDirectEdits());
        start(new FakeEditor(""), false);
        assertTrue(session.takesDirectEdits());
        idle = false;
        assertFalse(session.takesDirectEdits());
        idle = true;
        session.performAction();
        assertEquals(1, actions);
        session.finish();
        assertFalse(session.takesDirectEdits());
        session.performAction();
        assertEquals(1, actions);
    }

    /** They were made for the text in front of the old position. */
    @Test public void movingTheCursorDropsSuggestionsEvenOnALatinPanel() {
        long token = start(new FakeEditor("abc"), false);
        ImeState state = new ImeState(true, false,
                Arrays.asList(new ImeCandidate(0, "は", "", false)), "");
        session.onState(token, state);
        assertSame(state, shown);
        assertSame(state, session.engineState());
        calls.clear();

        idle = false; // a key on its way decides itself
        assertTrue(session.onSelectionChanged(1, 1, -1, -1, false));
        assertEquals(Collections.emptyList(), calls);
        idle = true;
        assertTrue(session.onSelectionChanged(2, 2, -1, -1, false));
        assertEquals(Collections.singletonList("resetComposition"), calls);

        session.finish();
        assertNull(session.engineState());
        start(new FakeEditor("abc"), false);
        calls.clear();
        assertTrue(session.onSelectionChanged(1, 1, -1, -1, false));
        assertEquals("nothing to drop", Collections.emptyList(), calls);
    }
}
