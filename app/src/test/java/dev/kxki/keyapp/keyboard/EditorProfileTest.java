package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class EditorProfileTest {
    private static final int TEXT = 0x1;
    private static final int NUMBER = 0x2;
    private static final int PHONE = 0x3;

    @Test public void classifiesFields() {
        assertEquals(EditorProfile.Kind.TEXT, EditorProfile.classify(TEXT));
        assertEquals(EditorProfile.Kind.RAW, EditorProfile.classify(0));
        assertEquals(EditorProfile.Kind.PASSWORD, EditorProfile.classify(TEXT | 0x80));
        assertEquals(EditorProfile.Kind.PASSWORD, EditorProfile.classify(TEXT | 0x90));
        assertEquals(EditorProfile.Kind.PASSWORD, EditorProfile.classify(TEXT | 0xe0));
        assertEquals(EditorProfile.Kind.PASSWORD, EditorProfile.classify(NUMBER | 0x10));
        assertEquals(EditorProfile.Kind.EMAIL, EditorProfile.classify(TEXT | 0x20));
        assertEquals(EditorProfile.Kind.URI, EditorProfile.classify(TEXT | 0x10));
        assertEquals(EditorProfile.Kind.NUMBER, EditorProfile.classify(NUMBER));
        assertEquals(EditorProfile.Kind.PHONE, EditorProfile.classify(PHONE));
    }

    @Test public void initialPanelFollowsFieldType() {
        assertTrue(EditorProfile.from(NUMBER, 0).initialMode(false).numberMode);
        assertTrue(EditorProfile.from(PHONE, 0).initialMode(false).numberMode);
        assertTrue(EditorProfile.from(TEXT | 0x20, 0).initialMode(true).isEnglishPanel());
        assertTrue(EditorProfile.from(TEXT | 0x80, 0).initialMode(true).isEnglishPanel());
        assertTrue(EditorProfile.from(TEXT, 0).initialMode(true).isFlickEntry());
        assertTrue(EditorProfile.from(TEXT, 0).initialMode(false).isEnglishPanel());
    }

    @Test public void aPinIsAPasswordOnTheNumberPad() {
        EditorProfile pin = EditorProfile.from(NUMBER | 0x10, 0);
        EditorProfile password = EditorProfile.from(TEXT | 0x80, 0);
        assertTrue(pin.initialMode(false).numberMode);
        assertTrue(pin.initialMode(true).numberMode);
        assertFalse(pin.remembersLanguage());
        // A field that turns from one into the other needs the other panel.
        assertFalse(pin.isSameKind(password));
        assertTrue(pin.isSameKind(EditorProfile.from(NUMBER | 0x10, 6)));
        assertTrue(password.isSameKind(EditorProfile.from(TEXT | 0xe0, 0)));
    }

    /** The engine may still be loading when the first digit of a PIN is typed. */
    @Test public void digitsOfANumberFieldSkipTheEngine() {
        KeyboardMode numbers = KeyboardMode.japaneseNumbers();
        for (int inputType : new int[] {NUMBER, NUMBER | 0x10, PHONE, 4 /* date and time */}) {
            EditorProfile field = EditorProfile.from(inputType, 0);
            assertFalse(field.needsEngine(field.initialMode(true)));
            assertFalse(field.needsEngine(numbers.withClipboard(true)));
            assertTrue(field.needsEngine(KeyboardMode.japaneseKana()));
        }
        // Next to the kana panel, space on the number pad still converts.
        EditorProfile prose = EditorProfile.from(TEXT, 0);
        assertTrue(prose.needsEngine(numbers));
        assertTrue(prose.needsEngine(KeyboardMode.japaneseKana()));
        assertFalse(prose.needsEngine(KeyboardMode.english()));
        assertFalse(prose.needsEngine(KeyboardMode.symbolPanel()));
    }

    @Test public void helpersOnlyInProse() {
        assertTrue(EditorProfile.from(TEXT, 0).allowsAutoCaps());
        assertFalse(EditorProfile.from(TEXT | 0x20, 0).allowsAutoCaps());
        assertFalse(EditorProfile.from(TEXT | 0x10, 0).allowsDoubleSpacePeriod());
        assertFalse(EditorProfile.from(0, 0).allowsAutoCaps());
        assertTrue(EditorProfile.from(0, 0).remembersLanguage());
        assertFalse(EditorProfile.from(TEXT | 0x80, 0).remembersLanguage());
    }

    @Test public void multiLineOnlyForTextWithNewlineFlags() {
        assertFalse(EditorProfile.isMultiLine(TEXT));
        assertTrue(EditorProfile.isMultiLine(TEXT | 0x20000));
        assertTrue(EditorProfile.isMultiLine(TEXT | 0x40000));
        assertFalse(EditorProfile.isMultiLine(NUMBER | 0x20000));
        assertTrue(EditorProfile.from(0, 0).clampsCursorToText() == false);
        assertTrue(EditorProfile.from(TEXT, 0).clampsCursorToText());
    }

    @Test public void enterLabelFromImeAction() {
        assertEquals("search", EditorProfile.from(TEXT, 3).enterLabel);
        assertEquals("send", EditorProfile.from(TEXT, 4).enterLabel);
        assertEquals("next", EditorProfile.from(TEXT, 5).enterLabel);
        assertEquals("done", EditorProfile.from(TEXT, 6).enterLabel);
        assertEquals("", EditorProfile.from(TEXT, 0).enterLabel);
        assertEquals("", EditorProfile.from(TEXT, 6 | 0x40000000).enterLabel);
    }
}
