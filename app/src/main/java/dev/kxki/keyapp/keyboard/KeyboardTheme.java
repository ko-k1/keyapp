package dev.kxki.keyapp.keyboard;

/**
 * Fixed dimensions (dp) and color arithmetic. Colors live in
 * {@link GlassPalette}.
 *
 * <p>JVM-pure on purpose (raw ARGB, no {@code android.graphics.Color}), so
 * plain unit tests can exercise it.
 */
public final class KeyboardTheme {
    private KeyboardTheme() {}

    public static final float SHEET_RADIUS_DP = 22f;
    /** Standard deviation of the blur behind the window. */
    public static final float BLUR_RADIUS_DP = 24f;

    public static final float CANDIDATE_BAR_DP = 44f;
    public static final float KEYS_TOP_PADDING_DP = 4f;
    public static final float KEYS_BOTTOM_PADDING_DP = 8f;
    public static final float KEYS_SIDE_MARGIN_DP = 6f;
    public static final float MIN_KEY_HEIGHT_DP = 24f;
    public static final float CANDIDATE_ROW_DP = 46f;
    /** Narrowest column of the expanded candidate list. */
    public static final float CANDIDATE_COLUMN_DP = 62f;
    public static final float BAR_BUTTON_DP = 40f;
    public static final float ICON_DP = 22f;

    public static final float CURSOR_STEP_DP = 12f;
    public static final float CURSOR_ACCELERATION_DP_PER_SECOND = 1200f;

    public static final float KEY_LABEL_DP = 21f;
    public static final float KEY_LABEL_SMALL_DP = 15f;
    /** Kana fill their em box, so the 12-key panels need less than Latin letters. */
    public static final float TWELVE_KEY_LABEL_DP = 19f;
    public static final float TWELVE_KEY_LABEL_SMALL_DP = 14f;
    public static final float KEY_LABEL_MIN_DP = 9f;
    public static final float CANDIDATE_TEXT_DP = 17f;
    public static final float ANNOTATION_TEXT_DP = 10f;

    /** Size of a one-character or a longer key label, before it is fitted to its key. */
    public static float keyLabelDp(boolean twelveKey, boolean oneCharacter, int scalePercent) {
        float size = twelveKey
                ? (oneCharacter ? TWELVE_KEY_LABEL_DP : TWELVE_KEY_LABEL_SMALL_DP)
                : (oneCharacter ? KEY_LABEL_DP : KEY_LABEL_SMALL_DP);
        return size * scalePercent / 100f;
    }

    /** Alpha left of {@code color} when a release fade is at {@code progress} in [0, 1]. */
    public static int fadeAlpha(int color, float progress) {
        return Math.round(alpha(color) * (1f - KeyboardGeometry.clamp(progress, 0f, 1f)));
    }

    /** {@code color} with {@code share} (0 to 1) of its own alpha. */
    public static int faded(int color, float share) {
        return withAlpha(color, fadeAlpha(color, 1f - share));
    }

    public static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00ffffff);
    }

    public static int alpha(int color) { return (color >>> 24) & 0xff; }
}
