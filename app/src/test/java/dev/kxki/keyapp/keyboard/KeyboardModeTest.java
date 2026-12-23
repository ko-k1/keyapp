package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class KeyboardModeTest {
    @Test public void initialIsEnglishUnshifted() {
        KeyboardMode mode = KeyboardMode.initial();
        assertFalse(mode.japanese);
        assertFalse(mode.symbols);
        assertFalse(mode.clipboard);
        assertFalse(mode.isFlickEntry());
        assertTrue(mode.isEnglishPanel());
    }

    @Test public void flickOnlyOnKanaPanel() {
        assertTrue(new KeyboardMode(true, false, false, false, false, false).isFlickEntry());
        assertFalse(new KeyboardMode(true, true, false, false, false, false).isFlickEntry());
        assertFalse(new KeyboardMode(true, false, true, false, false, false).isFlickEntry());
        assertFalse(new KeyboardMode(true, false, false, true, false, false).isFlickEntry());
    }

    @Test public void shiftToggleAndLockRelease() {
        KeyboardMode mode = KeyboardMode.initial().withShift(true, false);
        assertTrue(mode.shifted);
        KeyboardMode toggled = mode.toggledShift();
        assertFalse(toggled.shifted);
        KeyboardMode locked = KeyboardMode.initial().withShift(true, true);
        assertFalse(locked.toggledShift().shifted);
    }

    @Test public void oneShotShiftReleasesAfterCharacterButLockStays() {
        assertFalse(KeyboardMode.initial().withShift(true, false).afterCharacter().shifted);
        assertTrue(KeyboardMode.initial().withShift(true, true).afterCharacter().shiftLocked);
    }

    @Test public void resetForInputClearsPanels() {
        KeyboardMode mode = new KeyboardMode(true, true, true, true, true, true).resetForInput();
        assertEquals(KeyboardMode.initial(), mode);
    }

    @Test public void symbolKeyNeverOpensShiftedPageFromAutoCaps() {
        KeyboardMode autoCapped = KeyboardMode.english().withShift(true, false);
        KeyboardMode symbols = autoCapped.onPanelKey("#sym");
        assertTrue(symbols.symbols);
        assertFalse(symbols.shifted);
    }

    @Test public void panelKeysSwitchLanguage() {
        assertTrue(KeyboardMode.english().onPanelKey("#jp").isFlickEntry());
        assertTrue(KeyboardMode.japaneseKana().onPanelKey("#en").isEnglishPanel());
        KeyboardMode numbers = KeyboardMode.japaneseKana().onPanelKey("#num");
        assertTrue(numbers.japanese && numbers.numberMode);
        assertTrue(numbers.onPanelKey("#jp").isFlickEntry());
        assertTrue(KeyboardMode.symbolPanel().onPanelKey("#abc").isEnglishPanel());
    }

    @Test public void clipboardKeyTogglesOverCurrentPanel() {
        KeyboardMode clip = KeyboardMode.japaneseKana().onPanelKey("#clip");
        assertTrue(clip.clipboard);
        assertTrue(clip.japanese);
        assertTrue(clip.onPanelKey("#clip").isFlickEntry());
    }

    @Test public void twelveKeyPanelsAreKanaAndNumbersOnly() {
        assertTrue(KeyboardMode.japaneseKana().isTwelveKey());
        assertTrue(KeyboardMode.japaneseNumbers().isTwelveKey());
        assertFalse(KeyboardMode.english().isTwelveKey());
        assertFalse(KeyboardMode.symbolPanel().isTwelveKey());
        assertFalse(KeyboardMode.japaneseKana().withClipboard(true).isTwelveKey());
    }

    @Test public void panelKeyDetection() {
        assertTrue(KeyboardMode.isPanelKey("#sym"));
        assertFalse(KeyboardMode.isPanelKey("#del"));
        assertFalse(KeyboardMode.isPanelKey("a"));
    }
}
