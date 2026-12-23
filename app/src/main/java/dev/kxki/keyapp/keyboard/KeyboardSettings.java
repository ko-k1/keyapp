package dev.kxki.keyapp.keyboard;

/**
 * Immutable user appearance/feel settings for the keyboard view. Loaded by
 * {@link dev.kxki.keyapp.prefs.KeyboardPrefsRepository}; the view only
 * consumes this value, so persistence never depends on the view class.
 */
public final class KeyboardSettings {
    public static final int DEFAULT_KEY_GAP_DP = 5;
    public static final int DEFAULT_KEY_RADIUS_DP = 9;
    public static final int MAX_KEY_GAP_DP = 12;
    public static final int MAX_KEY_RADIUS_DP = 24;

    public final int keyGapDp;
    public final int keyRadiusDp;
    public final boolean flickPreview;
    public final boolean keyFade;
    public final boolean haptics;
    public final SplitMode splitMode;
    public final int splitGapPercent;

    public KeyboardSettings(int keyGapDp, int keyRadiusDp, boolean flickPreview,
            boolean keyFade, boolean haptics, SplitMode splitMode, int splitGapPercent) {
        this.keyGapDp = KeyboardGeometry.clamp(keyGapDp, 0, MAX_KEY_GAP_DP);
        this.keyRadiusDp = KeyboardGeometry.clamp(keyRadiusDp, 0, MAX_KEY_RADIUS_DP);
        this.flickPreview = flickPreview;
        this.keyFade = keyFade;
        this.haptics = haptics;
        this.splitMode = splitMode == null ? SplitMode.OFF : splitMode;
        this.splitGapPercent = SplitMode.clampGapPercent(splitGapPercent);
    }

    public static KeyboardSettings defaults() {
        return new KeyboardSettings(DEFAULT_KEY_GAP_DP, DEFAULT_KEY_RADIUS_DP, true, true, true,
                SplitMode.OFF, SplitMode.DEFAULT_GAP_PERCENT);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof KeyboardSettings)) return false;
        KeyboardSettings that = (KeyboardSettings) other;
        return keyGapDp == that.keyGapDp && keyRadiusDp == that.keyRadiusDp
                && flickPreview == that.flickPreview && keyFade == that.keyFade
                && haptics == that.haptics && splitMode == that.splitMode
                && splitGapPercent == that.splitGapPercent;
    }

    @Override public int hashCode() {
        return java.util.Objects.hash(keyGapDp, keyRadiusDp, flickPreview, keyFade, haptics,
                splitMode, splitGapPercent);
    }
}
