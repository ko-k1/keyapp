package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class SplitModeTest {
    @Test public void prefRoundTripDefaultsOff() {
        for (SplitMode mode : SplitMode.values()) {
            assertEquals(mode, SplitMode.fromPref(mode.prefValue));
        }
        assertEquals(SplitMode.OFF, SplitMode.fromPref(null));
        assertEquals(SplitMode.OFF, SplitMode.fromPref("bogus"));
    }

    @Test public void autoSplitsOnlyWideKeyboards() {
        assertFalse(SplitMode.AUTO.isActive(411));
        assertTrue(SplitMode.AUTO.isActive(SplitMode.AUTO_MIN_WIDTH_DP));
        assertTrue(SplitMode.ON.isActive(320));
        assertFalse(SplitMode.OFF.isActive(1200));
    }

    @Test public void gapIsClampedPercentOfWidth() {
        assertEquals(250, SplitMode.gapDp(1000, 25));
        assertEquals(400, SplitMode.gapDp(1000, 90));
        assertEquals(50, SplitMode.gapDp(1000, 0));
    }
}
