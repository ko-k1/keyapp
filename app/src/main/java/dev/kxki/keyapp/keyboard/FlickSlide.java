package dev.kxki.keyapp.keyboard;

/**
 * In-key flick feedback: when the flick direction changes, the old character
 * slides out toward the flick direction and the new one slides in behind it.
 *
 * <p>Indices follow {@code FlickMap}: 0 center, 1 left, 2 up, 3 right, 4 down.
 * JVM-pure so the motion math is unit-testable.
 */
public final class FlickSlide {
    private FlickSlide() {}

    public static final long DURATION_MS = 110;

    private static final int[] XS = {0, -1, 0, 1, 0};
    private static final int[] YS = {0, 0, -1, 0, 1};

    /** Unit x of a flick index (0 for center or out of range). */
    public static int dirX(int index) {
        return index > 0 && index < XS.length ? XS[index] : 0;
    }

    /** Unit y of a flick index (0 for center or out of range). */
    public static int dirY(int index) {
        return index > 0 && index < YS.length ? YS[index] : 0;
    }

    /**
     * Slide direction {x, y} for a change {@code from} → {@code to}: the new
     * flick direction, or for a return to center the reverse of the old one.
     */
    public static int[] motion(int from, int to) {
        if (to != 0) return new int[] {dirX(to), dirY(to)};
        return new int[] {-dirX(from), -dirY(from)};
    }

    /** Eased 0..1 progress (ease-out cubic) at {@code elapsedMs}. */
    public static float progress(long elapsedMs) {
        if (elapsedMs <= 0) return 0f;
        if (elapsedMs >= DURATION_MS) return 1f;
        float t = 1f - (float) elapsedMs / DURATION_MS;
        return 1f - t * t * t;
    }
}
