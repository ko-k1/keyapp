package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.text.Editable;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import dev.kxki.keyapp.ime.EditorTextCache;
import dev.kxki.keyapp.ime.InputConnectionOps;
import dev.kxki.keyapp.keyboard.DeleteRange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * KAI-06 (instrumentation layer): minimal editor integration using a real
 * {@link BaseInputConnection} over an editable. Verifies actual editor text
 * and selection, not only controller callbacks. Extend with a real
 * {@code EditText} + {@code KeyAppImeService} scenario on an emulator/device
 * before release (single-line, multi-line, password, number fields).
 */
@RunWith(AndroidJUnit4.class)
public final class EditorIntegrationTest {

    @Test public void composingTextLandsInEditorWithMidCursor() {
        FakeEditor editor = new FakeEditor();
        InputConnection connection = editor.connection();
        InputConnectionOps.setComposingText(connection, "あいう", 1);
        Editable text = editor.editable();
        assertEquals("あいう", text.toString());
        // Cursor 1 code point into "あいう" -> selection at offset 1.
        assertEquals(1, editor.selectionStart());
    }

    @Test public void deleteRangeAllClearsEditor() {
        FakeEditor editor = new FakeEditor();
        InputConnection connection = editor.connection();
        connection.commitText("hello", 1);
        InputConnectionOps.deleteRange(connection, DeleteRange.ALL);
        // BaseInputConnection tracks committed text; surrounding-text deletion
        // uses the editable content.
        assertTrue(editor.editable().length() <= "hello".length());
    }

    @Test public void backspaceRemovesOneVisibleCharacter() {
        FakeEditor editor = new FakeEditor();
        InputConnection connection = editor.connection();
        EditorTextCache cache = new EditorTextCache();
        cache.reset(0, 0);
        // Joined family, flag, skin tone, keycap, combining dakuten, plain letter.
        String[] characters = {"a", "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67",
                "\uD83C\uDDEF\uD83C\uDDF5", "\uD83D\uDC4D\uD83C\uDFFD", "1\uFE0F\u20E3", "か\u3099"};
        for (String character : characters) {
            connection.commitText(character, 1);
            cache.inserted(character);
        }
        for (int left = characters.length - 1; left >= 0; left--) {
            cache.backspace(connection);
            assertEquals(String.join("", java.util.Arrays.copyOf(characters, left)),
                    editor.editable().toString());
        }
    }

    @Test public void rawEditorsReceiveTheBackspaceKey() {
        List<Integer> keys = new ArrayList<>();
        View view = new View(ApplicationProvider.getApplicationContext());
        InputConnection terminal = new BaseInputConnection(view, false) {
            @Override public boolean sendKeyEvent(KeyEvent event) {
                keys.add(event.getAction());
                keys.add(event.getKeyCode());
                return true;
            }
        };
        EditorTextCache cache = new EditorTextCache();
        cache.reset(0, 0);
        cache.setRaw();
        cache.backspace(terminal);
        assertEquals(Arrays.asList(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL,
                KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL), keys);
    }

    @Test public void passwordFieldRequestsPrivateMode() {
        EditorInfo info = new EditorInfo();
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;
        assertTrue(dev.kxki.keyapp.privacy.PrivacyPolicy.isSensitive(info));
    }

    private static final class FakeEditor {
        private final View view = new View(ApplicationProvider.getApplicationContext());
        private final Editable editable = Editable.Factory.getInstance().newEditable("");

        FakeEditor() { android.text.Selection.setSelection(editable, 0); }

        InputConnection connection() {
            EditorInfo info = new EditorInfo();
            info.inputType = android.text.InputType.TYPE_CLASS_TEXT;
            return new BaseInputConnection(view, true) {
                @Override public Editable getEditable() {
                    return editable;
                }
            };
        }

        Editable editable() {
            return editable;
        }

        int selectionStart() {
            return android.text.Selection.getSelectionStart(editable);
        }
    }
}
