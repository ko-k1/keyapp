package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ShiftTapsTest {
    private static final long TIMEOUT = 300;
    private static final long PRESS = 80;

    private final ShiftTaps taps = new ShiftTaps();
    private KeyboardMode mode = KeyboardMode.english();
    private long now = 10_000;

    /** Lifts the finger for {@code pauseMs}, then taps. */
    private void tapAfter(long pauseMs) {
        long press = now + pauseMs;
        now = press + PRESS;
        mode = taps.tap(mode, press, now, TIMEOUT);
    }

    @Test public void singleTapShiftsWithoutLocking() {
        tapAfter(0);
        assertTrue(mode.shifted);
        assertFalse(mode.shiftLocked);
    }

    @Test public void doubleTapLocksAndTheNextTapUnlocks() {
        tapAfter(0);
        tapAfter(100);
        assertTrue(mode.shiftLocked);
        tapAfter(100);
        assertEquals(KeyboardMode.english(), mode);
    }

    /** The first tap switches the automatic shift off; the second must still lock. */
    @Test public void doubleTapLocksWhenAutoCapsHadShiftedAlready() {
        mode = KeyboardMode.english().withShift(true, false);
        tapAfter(0);
        assertFalse(mode.shifted);
        tapAfter(100);
        assertTrue(mode.shiftLocked);
    }

    /** Only the pause counts, not how long the second tap is held. */
    @Test public void pauseIsMeasuredFromReleaseToPress() {
        tapAfter(0);
        tapAfter(TIMEOUT);
        assertTrue(mode.shiftLocked);
    }

    @Test public void slowSecondTapSwitchesShiftOff() {
        tapAfter(0);
        tapAfter(TIMEOUT + 1);
        assertEquals(KeyboardMode.english(), mode);
    }

    @Test public void unlockingTapDoesNotStartADoubleTap() {
        mode = KeyboardMode.english().withShift(true, true);
        tapAfter(0);
        tapAfter(100);
        assertTrue(mode.shifted);
        assertFalse(mode.shiftLocked);
    }

    @Test public void anotherKeyInBetweenStartsOver() {
        tapAfter(0);
        taps.reset();
        mode = mode.afterCharacter();
        tapAfter(100);
        assertTrue(mode.shifted);
        assertFalse(mode.shiftLocked);
    }

    @Test public void switchedOffItOnlyToggles() {
        taps.setLocksCaps(false);
        tapAfter(0);
        tapAfter(100);
        assertEquals(KeyboardMode.english(), mode);
    }

    @Test public void symbolPagesNeverLock() {
        mode = KeyboardMode.symbolPanel();
        tapAfter(0);
        tapAfter(100);
        assertEquals(KeyboardMode.symbolPanel(), mode);
    }
}
