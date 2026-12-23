package dev.kxki.keyapp.keyboard;

/**
 * Tells a double tap on shift, which locks caps, from single taps. Counts the
 * taps themselves, not the shift state: auto-caps may have switched shift on
 * before the first tap.
 */
public final class ShiftTaps {
    private static final long NEVER = Long.MIN_VALUE / 2;

    private boolean locksCaps = true;
    private long lastReleaseMs = NEVER;

    /** Whether a double tap locks caps; if not, every tap only toggles shift. */
    public void setLocksCaps(boolean enabled) {
        locksCaps = enabled;
        reset();
    }

    /** Forgets the last tap. Call when anything but shift is pressed. */
    public void reset() { lastReleaseMs = NEVER; }

    /**
     * The mode after a tap on shift.
     *
     * @param timeoutMs longest pause between the first release and the second press
     */
    public KeyboardMode tap(KeyboardMode mode, long pressMs, long releaseMs, long timeoutMs) {
        // Elsewhere shift turns the page, and a tap on a lock only opens it.
        if (!locksCaps || !mode.isEnglishPanel() || mode.shiftLocked) {
            reset();
            return mode.toggledShift();
        }
        if (pressMs - lastReleaseMs <= timeoutMs) {
            reset();
            return mode.withShift(true, true);
        }
        lastReleaseMs = releaseMs;
        return mode.toggledShift();
    }
}
