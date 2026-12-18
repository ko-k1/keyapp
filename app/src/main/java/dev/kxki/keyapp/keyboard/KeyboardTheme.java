package dev.kxki.keyapp.keyboard;

/**
 * Centralized keyboard appearance: every color and fixed dimension the view
 * draws with lives here, so a night/high-contrast theme is one class.
 *
 * <p>JVM-pure on purpose (raw ARGB literals, bit-math blending): no
 * {@code android.graphics.Color} calls so plain unit tests can exercise it.
 */
public final class KeyboardTheme {
    private KeyboardTheme() {}

    // Dimensions (dp).
    public static final float CANDIDATE_BAR_DP = 40f;
    public static final float KEYS_TOP_PADDING_DP = 8f;
    public static final float KEYS_BOTTOM_PADDING_DP = 12f;
    public static final float KEYS_SIDE_MARGIN_DP = 12f;
    public static final float MIN_KEY_HEIGHT_DP = 24f;
    public static final float CANDIDATE_ROW_DP = 36f;
    public static final float PRIVACY_BADGE_DP = 34f;
    public static final float EXPAND_BUTTON_DP = 38f;
    public static final float FLICK_TILE_DP = 48f;
    public static final float CURSOR_STEP_DP = 12f;
    public static final float CURSOR_ACCELERATION_DP_PER_SECOND = 1200f;
    public static final float KEY_LABEL_DP = 18f;
    public static final float KEY_LABEL_SMALL_DP = 14f;
    public static final float KEY_LABEL_MIN_DP = 9f;

    // Colors.
    public static final int HIGHLIGHT = 0xff50506e;
    public static final int SCRIM = 0xa01e1e28;
    public static final int KEY_BACKGROUND = 0xbe323241;
    public static final int KEY_LABEL = 0xffdcdce6;
    public static final int PRESSED_LABEL = 0xffffffff;
    public static final int CANDIDATE_CHIP = 0x7844445c;
    public static final int CANDIDATE_ROW = 0x8c44445c;
    public static final int CANDIDATE_LABEL = 0xffe1e1ee;
    public static final int CANDIDATE_ROW_LABEL = 0xffe8e8f2;
    public static final int CANDIDATE_ANNOTATION = 0xffafb4c8;
    public static final int BAR_ICON = 0xffd2d2e6;
    public static final int PRIVATE_BADGE = 0xffffcc6e;
    public static final int NORMAL_BADGE = 0xffb4bed2;
    public static final int WARNING_TEXT = 0xffffc278;
    public static final int FLICK_GUIDE = KEY_BACKGROUND;
    public static final int RESIZE_FRAME = 0xebe6e6f0;

    public static int keyBackground(boolean highlighted) {
        return highlighted ? HIGHLIGHT : KEY_BACKGROUND;
    }

    /** Blends {@code from} to {@code to} by {@code t} in [0, 1] using channel bit-math. */
    public static int blend(int from, int to, float t) {
        float clamped = t < 0f ? 0f : (t > 1f ? 1f : t);
        int a = Math.round(alpha(from) + (alpha(to) - alpha(from)) * clamped);
        int r = Math.round(red(from) + (red(to) - red(from)) * clamped);
        int g = Math.round(green(from) + (green(to) - green(from)) * clamped);
        int b = Math.round(blue(from) + (blue(to) - blue(from)) * clamped);
        return (a << 24) | ((r & 0xff) << 16) | ((g & 0xff) << 8) | (b & 0xff);
    }

    /** Remaining highlight alpha for a release fade at {@code progress} in [0, 1]. */
    public static int fadeAlpha(float progress) {
        float clamped = progress < 0f ? 0f : (progress > 1f ? 1f : progress);
        return Math.round(alpha(HIGHLIGHT) * (1f - clamped));
    }

    /** Highlight color for a release fade at {@code progress}. */
    public static int fadeColor(float progress) {
        return withAlpha(HIGHLIGHT, fadeAlpha(progress));
    }

    /** Label color while a key's release fade runs: white easing back to gray. */
    public static int fadingLabel(float progress) {
        return progress >= 1f ? KEY_LABEL : blend(PRESSED_LABEL, KEY_LABEL, progress);
    }

    public static int withAlpha(int color, int alpha) {
        return (alpha << 24) | (color & 0x00ffffff);
    }

    private static int alpha(int color) { return (color >>> 24) & 0xff; }
    private static int red(int color) { return (color >> 16) & 0xff; }
    private static int green(int color) { return (color >> 8) & 0xff; }
    private static int blue(int color) { return color & 0xff; }
}
