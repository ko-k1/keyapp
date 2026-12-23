package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class KeyboardThemeTest {
    @Test public void textScaleAppliesToEveryPanelAndLabelLength() {
        for (boolean twelveKey : new boolean[] {false, true}) {
            for (boolean oneCharacter : new boolean[] {false, true}) {
                float normal = KeyboardTheme.keyLabelDp(twelveKey, oneCharacter, 100);
                assertEquals(normal * 0.7f,
                        KeyboardTheme.keyLabelDp(twelveKey, oneCharacter, 70), 0.001f);
                assertEquals(normal * 1.3f,
                        KeyboardTheme.keyLabelDp(twelveKey, oneCharacter, 130), 0.001f);
            }
        }
    }

    @Test public void twelveKeyLabelsAreSmallerThanLatinOnes() {
        assertTrue(KeyboardTheme.keyLabelDp(true, true, 100)
                < KeyboardTheme.keyLabelDp(false, true, 100));
        assertTrue(KeyboardTheme.keyLabelDp(true, false, 100)
                < KeyboardTheme.keyLabelDp(false, false, 100));
    }

    /** Fitting shrinks a label down to the minimum, so it must never start below it. */
    @Test public void smallestTextScaleStaysAboveTheMinimumLabelSize() {
        int smallest = KeyboardSettings.MIN_TEXT_SCALE_PERCENT;
        assertTrue(KeyboardTheme.keyLabelDp(true, false, smallest)
                >= KeyboardTheme.KEY_LABEL_MIN_DP);
        assertTrue(KeyboardTheme.keyLabelDp(false, false, smallest)
                >= KeyboardTheme.KEY_LABEL_MIN_DP);
    }

    @Test public void fadeAlphaDecaysFromTheColorsOwnAlpha() {
        assertEquals(0x80, KeyboardTheme.fadeAlpha(0x80ffffff, 0f));
        assertEquals(0x40, KeyboardTheme.fadeAlpha(0x80ffffff, 0.5f));
        assertEquals(0, KeyboardTheme.fadeAlpha(0x80ffffff, 1f));
    }
}
