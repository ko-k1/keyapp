package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.InputType;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Queue;
import java.util.Set;

import dev.kxki.keyapp.clipboard.ClipboardCaptureController;
import dev.kxki.keyapp.english.EnglishSuggester;
import dev.kxki.keyapp.english.EnglishTyper;
import dev.kxki.keyapp.ime.ImeTransport;
import dev.kxki.keyapp.keyboard.KeyboardMode;

/** The service with its real keyboard view, typing into a real {@link BaseInputConnection}. */
@RunWith(AndroidJUnit4.class)
public final class ServiceInputTest {
    private final Context context = ApplicationProvider.getApplicationContext();
    private final Editable text = new SpannableStringBuilder();
    /** What waits for the engine thread, which runs only when a test says so. */
    private final Queue<Runnable> engineThread = new ArrayDeque<>();
    private EditableService service;
    private KeyboardView keyboard;

    private static final class EditableService extends KeyAppImeService {
        InputConnection editor;
        Intent started;
        EditableService(Context context) { attachBaseContext(context); }
        @Override public InputConnection getCurrentInputConnection() { return editor; }
        @Override public void startActivity(Intent intent) { started = intent; }
    }

    private void set(String name, Object value) throws ReflectiveOperationException {
        Field field = KeyAppImeService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private void create() throws ReflectiveOperationException {
        service = new EditableService(context);
        service.editor = new BaseInputConnection(new View(context), true) {
            @Override public Editable getEditable() { return text; }
        };
        Selection.setSelection(text, 0);
        // No engine: kana are composed as they are.
        ImeTransport none = fake(ImeTransport.class, Collections.emptySet());
        EditorSession session = new EditorSession(service, listener ->
                new JapaneseImeController(none, listener, engineThread::add, Runnable::run));
        set("session", session);
        set("controller", session.engine());
        set("typer", new EnglishTyper(service, session.text(),
                new EnglishSuggester(context, (words, result) -> {})));
        set("clipboard", new ClipboardCaptureController(context));
        set("preferences", fake(SharedPreferences.class,
                new HashSet<>(Collections.singleton("last_japanese"))));
        keyboard = new KeyboardView(context);
        keyboard.setAction(service);
        set("keyboard", keyboard);
    }

    /** Answers false, or true when asked about one of {@code on}. */
    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Set<String> on) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, arguments) -> {
                    Class<?> result = method.getReturnType();
                    if (result == boolean.class) {
                        return arguments != null && on.contains(arguments[0]);
                    }
                    if (result == int.class) return arguments[1];
                    return result == String.class
                            ? arguments != null && arguments.length > 1 ? arguments[1] : "" : null;
                });
    }

    private void start(int inputType, boolean restarting) {
        EditorInfo info = new EditorInfo();
        info.inputType = inputType;
        info.initialSelStart = info.initialSelEnd = Selection.getSelectionEnd(text);
        service.onStartInput(info, restarting);
        service.onStartInputView(info, false); // a rotation builds the view anew
    }

    private void runEngine() {
        while (!engineThread.isEmpty()) engineThread.remove().run();
    }

    private interface Steps { void run() throws ReflectiveOperationException; }

    private static void onMain(Steps steps) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            try {
                steps.run();
            } catch (ReflectiveOperationException broken) {
                throw new AssertionError(broken);
            }
        });
    }

    @Test public void aNumberFieldDoesNotWaitForTheEngine() {
        onMain(() -> {
            create();
            start(InputType.TYPE_CLASS_NUMBER, false);
            assertEquals(KeyboardMode.japaneseNumbers(), keyboard.mode());
            service.onRawText("1");
            service.onRawText("2");
            service.onBackspace(true);
            service.onRawText("3");
            assertEquals("13", text.toString());
            runEngine(); // and nothing arrives twice
            assertEquals("13", text.toString());
        });
    }

    @Test public void theNumberPadOfTheKanaPanelKeepsTheOrderOfKeys() {
        onMain(() -> {
            create();
            start(InputType.TYPE_CLASS_TEXT, false);
            assertEquals(KeyboardMode.japaneseKana(), keyboard.mode());
            service.onKana("あ");
            keyboard.resetForInput(KeyboardMode.japaneseNumbers());
            service.onModeChanged(keyboard.mode());
            service.onRawText("1");
            assertEquals("", text.toString());
            runEngine();
            assertEquals("あ1", text.toString());
        });
    }

    @Test public void aRotationKeepsWhatWasBeingComposed() {
        onMain(() -> {
            create();
            start(InputType.TYPE_CLASS_TEXT, false);
            service.onKana("あ");
            service.onKana("い");
            runEngine();
            assertEquals("あい", text.toString());
            start(InputType.TYPE_CLASS_TEXT, true);
            service.onKana("う");
            runEngine();
            assertEquals("あいう", text.toString());
        });
    }

    /** A dictionary screen that is still open would otherwise come back with the old reading. */
    @Test public void addingAWordOpensTheScreenAnew() {
        onMain(() -> {
            create();
            start(InputType.TYPE_CLASS_TEXT, false);
            service.onKana("か");
            runEngine();
            service.onAddWordRequested();
            assertEquals("か", service.started.getStringExtra(UserDictionaryActivity.EXTRA_READING));
            assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP,
                    service.started.getFlags());
        });
    }
}
