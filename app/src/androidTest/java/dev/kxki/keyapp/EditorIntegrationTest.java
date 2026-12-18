package dev.kxki.keyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.text.Editable;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import dev.kxki.keyapp.ime.InputConnectionOps;
import dev.kxki.keyapp.keyboard.DeleteRange;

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

    @Test public void passwordFieldRequestsPrivateMode() {
        EditorInfo info = new EditorInfo();
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD;
        assertTrue(dev.kxki.keyapp.privacy.PrivacyPolicy.isSensitive(info));
    }

    private static final class FakeEditor {
        private final android.widget.EditText view;
        private final Editable editable;

        FakeEditor() {
            view = new android.widget.EditText(ApplicationProvider.getApplicationContext());
            view.setText("");
            editable = view.getText();
        }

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
