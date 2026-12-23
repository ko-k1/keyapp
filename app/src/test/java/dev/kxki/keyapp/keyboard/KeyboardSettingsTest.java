package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public final class KeyboardSettingsTest {
    private static KeyboardSettings withTextScale(int percent) {
        return new KeyboardSettings(KeyboardSettings.DEFAULT_KEY_GAP_DP,
                KeyboardSettings.DEFAULT_KEY_RADIUS_DP, percent, true, true, true, true,
                SplitMode.OFF, SplitMode.DEFAULT_GAP_PERCENT);
    }

    @Test public void textScaleIsClamped() {
        assertEquals(KeyboardSettings.MIN_TEXT_SCALE_PERCENT, withTextScale(0).textScalePercent);
        assertEquals(KeyboardSettings.MAX_TEXT_SCALE_PERCENT, withTextScale(999).textScalePercent);
        assertEquals(85, withTextScale(85).textScalePercent);
    }

    @Test public void doubleTapCapsLockChangesTheSettings() {
        assertNotEquals(KeyboardSettings.defaults(),
                new KeyboardSettings(KeyboardSettings.DEFAULT_KEY_GAP_DP,
                        KeyboardSettings.DEFAULT_KEY_RADIUS_DP,
                        KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT, true, true, true, false,
                        SplitMode.OFF, SplitMode.DEFAULT_GAP_PERCENT));
    }

    /** The view skips settings equal to the current ones, so a new size must differ. */
    @Test public void textScaleChangesTheSettings() {
        assertEquals(KeyboardSettings.defaults(),
                withTextScale(KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT));
        assertNotEquals(KeyboardSettings.defaults(), withTextScale(110));
    }
}
