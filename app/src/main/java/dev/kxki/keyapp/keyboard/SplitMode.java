package dev.kxki.keyapp.keyboard;

/** When the keyboard divides into left/right halves for two-thumb typing. */
public enum SplitMode {
    OFF("off"),
    /** Split only when the keyboard is wide (landscape phones, tablets, foldables). */
    AUTO("auto"),
    ON("on");

    /** AUTO splits at or above this keyboard width. */
    public static final int AUTO_MIN_WIDTH_DP = 600;
    public static final int DEFAULT_GAP_PERCENT = 25;
    public static final int MIN_GAP_PERCENT = 5;
    public static final int MAX_GAP_PERCENT = 40;

    public final String prefValue;

    SplitMode(String prefValue) {
        this.prefValue = prefValue;
    }

    public static SplitMode fromPref(String value) {
        for (SplitMode mode : values()) if (mode.prefValue.equals(value)) return mode;
        return OFF;
    }

    public boolean isActive(int keyboardWidthDp) {
        switch (this) {
            case ON: return true;
            case AUTO: return keyboardWidthDp >= AUTO_MIN_WIDTH_DP;
            default: return false;
        }
    }

    public static int clampGapPercent(int percent) {
        return KeyboardGeometry.clamp(percent, MIN_GAP_PERCENT, MAX_GAP_PERCENT);
    }

    /** Gap between halves in dp for a keyboard of the given width. */
    public static int gapDp(int keyboardWidthDp, int gapPercent) {
        return Math.round(Math.max(0, keyboardWidthDp) * clampGapPercent(gapPercent) / 100f);
    }
}
