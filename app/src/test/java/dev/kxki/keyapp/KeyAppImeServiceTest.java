package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import dev.kxki.keyapp.clipboard.ClipboardCaptureController;
import dev.kxki.keyapp.english.EnglishSuggester;
import dev.kxki.keyapp.english.EnglishTyper;
import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.FakeEditor;
import dev.kxki.keyapp.ime.ImeListener;
import dev.kxki.keyapp.ime.TextEngine;
import dev.kxki.keyapp.keyboard.EditorProfile;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;

/** What the service makes of the selection reports an editor sends. */
public final class KeyAppImeServiceTest {
    private static final String RESET = "resetComposition";
    private static final long TOKEN = 2;

    private final List<String> calls = new ArrayList<>();
    /** Null for the tests that only look at what the engine is told. */
    private FakeEditor editor;
    private final KeyAppImeService service = new KeyAppImeService() {
        @Override public InputConnection getCurrentInputConnection() {
            return editor == null ? null : editor.connection();
        }
    };
    private EditorTextCache cache;

    @Before public void setUp() throws Exception {
        TextEngine engine = (TextEngine) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {TextEngine.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("isIdle")) return true;
                    calls.add(arguments == null ? method.getName()
                            : method.getName() + Arrays.toString(arguments));
                    Class<?> type = method.getReturnType();
                    return type == long.class ? (Object) TOKEN : type == boolean.class ? (Object) true
                            : type == String.class ? "" : null;
                });
        EditorSession session = new EditorSession(service, listener -> engine);
        cache = session.text();
        field("session").set(service, session);
        field("controller").set(service, engine);
        field("typer").set(service, new EnglishTyper(service, cache,
                new EnglishSuggester(context(), (context, result) -> {})));
        session.start(null, EditorProfile.plainText(), false);
        calls.clear();
    }

    private static Field field(String name) throws ReflectiveOperationException {
        Field field = KeyAppImeService.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Context context() {
        return new ContextWrapper(null) {
            @Override public Context getApplicationContext() { return this; }
            @Override public Object getSystemService(String name) { return null; }
            @Override public File getFilesDir() { return new File("build/no-learned-words"); }
        };
    }

    /** The composition starts at 5, and the editor has said so unless {@code late}. */
    private void compose(String text, boolean late) throws Exception {
        if (editor == null) editor = new FakeEditor("12345");
        ((EditorSession) field("session").get(service)).onComposing(TOKEN, text, text.length());
        int end = 5 + text.length();
        if (!late) report(end, 5, end);
        assertEquals(Collections.emptyList(), calls);
    }

    private void report(int cursor, int regionStart, int regionEnd) {
        service.onUpdateSelection(-1, -1, cursor, cursor, regionStart, regionEnd);
    }

    @Test public void aTapOutsideTheCompositionEndsIt() throws Exception {
        cache.reset(5, 5);
        compose("あいう", false);
        report(2, 5, 8);
        assertTrue(calls.toString(), calls.contains(RESET));
    }

    /** Else the next kana would appear at the end, not where the user tapped. */
    @Test public void aTapInsideTheCompositionMovesTheEngineToo() throws Exception {
        cache.reset(5, 5);
        compose("あいう", false);
        report(6, 5, 8);
        assertEquals(Collections.singletonList("placeCursor[1]"), calls);
        // The next kana is inserted there, and its report is an echo again.
        cache.composed("あかいう", 2);
        assertFalse(cache.onSelectionChanged(7, 7));
    }

    @Test public void anAppThatClearsItsTextEndsTheComposition() throws Exception {
        cache.reset(5, 5);
        compose("あいう", false);
        report(0, -1, -1);
        assertTrue(calls.toString(), calls.contains(RESET));
    }

    @Test public void clearingInTwoStepsEndsTheComposition() throws Exception {
        cache.reset(5, 5);
        compose("あいう", false);
        report(8, -1, -1);
        report(0, -1, -1);
        assertTrue(calls.toString(), calls.contains(RESET));
    }

    /** After Enter the cursor is unknown, and its report comes when kana are typed again. */
    @Test public void aLateReportOfAnOlderEditKeepsTheComposition() throws Exception {
        cache.reset(4, 4);
        cache.drop();
        compose("あ", true);
        report(5, -1, -1);
        report(6, 5, 6);
        assertEquals(Collections.emptyList(), calls);
    }

    @Test public void anEditorThatNeverReportsARegionKeepsTheComposition() throws Exception {
        cache.reset(4, 4);
        cache.drop();
        compose("あ", true);
        report(5, -1, -1);
        report(6, -1, -1);
        assertEquals(Collections.emptyList(), calls);
    }

    /** A hardware keyboard, or an app that restores a draft: nothing was shown yet. */
    @Test public void theCursorMayMoveBeforeTheKeyboardWasEverShown() {
        cache.reset(5, 5);
        report(2, -1, -1);
        assertEquals(Collections.emptyList(), calls);
    }

    /** The system restarts the input of the same editor, which still underlines the text. */
    @Test public void aRotationKeepsWhatWasBeingComposed() throws Exception {
        field("clipboard").set(service, new ClipboardCaptureController(context()));
        field("preferences").set(service, new FakePreferences().proxy);
        editor = new FakeEditor("");
        cache.reset(0, 0);
        compose("あい", true);
        assertEquals("あい", editor.composing());

        service.onStartInput(editorOf(InputType.TYPE_CLASS_TEXT), true);
        assertEquals("", editor.composing());
        editor.connection().setComposingText("う", 1);
        assertEquals("あいう|", editor.toString());
    }

    /** The lock is closed there anyway, so the user would not see what the tap has changed. */
    @Test public void theLockOfAPasswordFieldDoesNotChangeOtherFields() throws Exception {
        SharedPreferences preferences = new FakePreferences().proxy;
        field("clipboard").set(service, new ClipboardCaptureController(context()));
        field("preferences").set(service, preferences);
        for (boolean chosen : new boolean[] {false, true}) {
            KeyboardPrefsRepository.MANUAL_PRIVATE.set(preferences, chosen);
            service.onStartInput(editorOf(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD), false);
            service.onPrivateModeToggle();
            assertEquals(chosen, KeyboardPrefsRepository.MANUAL_PRIVATE.get(preferences));
            service.onFinishInput();
        }
        // Elsewhere it does what it says.
        service.onStartInput(editorOf(InputType.TYPE_CLASS_TEXT), false);
        service.onPrivateModeToggle();
        assertFalse(KeyboardPrefsRepository.MANUAL_PRIVATE.get(preferences));
    }

    private static EditorInfo editorOf(int inputType) {
        EditorInfo info = new EditorInfo();
        info.inputType = inputType;
        return info;
    }

    @Test public void rawFieldsGetABackspaceKey() throws Exception {
        field("clipboard").set(service, new ClipboardCaptureController(context()));
        field("preferences").set(service, new FakePreferences().proxy);
        FakeEditor editor = new FakeEditor("ab");
        EditorInfo field = new EditorInfo();
        field.inputType = InputType.TYPE_NULL;
        service.onStartInput(field, false);
        cache.backspace(editor.connection());
        assertEquals(2, editor.keyEvents);

        field.inputType = InputType.TYPE_CLASS_TEXT;
        service.onStartInput(field, false);
        cache.backspace(editor.connection());
        assertEquals("a|", editor.toString());
    }

    /** Copying after a password field closed is not private, and must reach the history. */
    @Test public void privacyOfAPasswordFieldEndsWithIt() throws Exception {
        field("clipboard").set(service, new ClipboardCaptureController(context()));
        field("forcedPrivate").set(service, true);
        service.onFinishInput();
        assertFalse(field("forcedPrivate").getBoolean(service));
    }

    /** InputMethodService.onDestroy() still calls onFinishInput(). */
    @Test public void callsAfterCloseAreIgnored() {
        ImeListener listener = (ImeListener) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {ImeListener.class}, (proxy, method, arguments) -> null);
        JapaneseImeController engine = new JapaneseImeController(context(), listener);
        engine.close();
        engine.abandon();
        engine.kana("あ");

        EnglishSuggester suggester = new EnglishSuggester(context(), (context, result) -> {});
        suggester.close();
        suggester.save();
        suggester.close();
    }
}
