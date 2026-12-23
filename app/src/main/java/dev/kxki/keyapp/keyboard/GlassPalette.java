package dev.kxki.keyapp.keyboard;

/**
 * Every color of the keyboard for one appearance.
 *
 * <p>There is one sheet of glass: a tint over the blurred app. Keys are light
 * fills on that sheet with a lit rim, not more glass, so the app shines through
 * once and evenly. The tint never gets thin enough to make text unreadable,
 * whatever is behind it (see GlassPaletteTest).
 */
public final class GlassPalette {
    public static final int DEFAULT_TRANSPARENCY = 100;

    private static final int WHITE = 0xffffffff;
    private static final int DARK_SHEET = 0xff1b1b20;
    private static final int LIGHT_SHEET = 0xffd9dce4;
    private static final float SOLID = 0.97f;
    private static final float THINNEST_DARK = 0.75f;
    private static final float THINNEST_LIGHT = 0.66f;

    public final boolean night;
    public final int sheet;
    /** Light caught by the upper edge of the sheet. */
    public final int sheetRim;
    public final int sheetSheen;

    public final int key;
    /** Keys that do something other than type: shift, delete, panels, return. */
    public final int functionKey;
    /** Return key that performs the app's action (search, send...). */
    public final int actionKey;
    /** Locked shift. */
    public final int activeKey;
    /** Laid over a pressed key and faded out on release. */
    public final int pressed;
    /** Light spreading from a touch over the neighbouring keys. */
    public final int glow;
    public final int rimTop;
    public final int rimBottom;

    public final int label;
    public final int secondary;
    public final int actionLabel;
    public final int activeLabel;
    public final int flickHint;
    public final int hairline;
    /** Behind the candidate that would be used next. */
    public final int pill;
    public final int privateAccent;
    public final int warning;
    public final int resizeFrame;

    private GlassPalette(boolean night, float tint) {
        this.night = night;
        sheet = KeyboardTheme.withAlpha(night ? DARK_SHEET : LIGHT_SHEET, Math.round(255 * tint));
        sheetRim = night ? 0x59ffffff : 0xccffffff;
        sheetSheen = night ? 0x0fffffff : 0x40ffffff;
        key = night ? 0x24ffffff : 0xb8ffffff;
        functionKey = night ? 0x12ffffff : 0x4d9298a8;
        actionKey = 0xff0f6bdc;
        activeKey = night ? 0xe6ffffff : 0xffffffff;
        pressed = night ? 0x24ffffff : 0x2e4a5168;
        glow = night ? 0x24ffffff : 0x80ffffff;
        rimTop = night ? 0x4dffffff : 0xe6ffffff;
        rimBottom = night ? 0x14ffffff : 0x33323846;
        label = night ? WHITE : 0xff0b0b0f;
        secondary = night ? 0xe6ffffff : 0xd60b0b0f;
        actionLabel = WHITE;
        activeLabel = 0xff0b0b0f;
        flickHint = night ? 0x99ffffff : 0x8c0b0b0f;
        hairline = night ? 0x33ffffff : 0x290b0b0f;
        pill = night ? 0x24ffffff : 0xb8ffffff;
        privateAccent = night ? 0xffffdc9a : 0xff5f3700;
        warning = night ? 0xffffdc9a : 0xff452700;
        resizeFrame = night ? 0xebe6e6f0 : 0xeb323846;
    }

    /**
     * @param transparency 0 (nearly solid) to 100 (as clear as text allows)
     * @param blurred      whether the system blurs what is behind the window;
     *                     without blur the sheet is solid, or text would sit on text
     */
    public static GlassPalette of(boolean night, int transparency, boolean blurred) {
        if (!blurred) return new GlassPalette(night, 1f);
        float amount = KeyboardGeometry.clamp(transparency, 0, 100) / 100f;
        float thinnest = night ? THINNEST_DARK : THINNEST_LIGHT;
        return new GlassPalette(night, SOLID + (thinnest - SOLID) * amount);
    }

    /** Every other color follows from these two. */
    @Override public boolean equals(Object other) {
        return other instanceof GlassPalette && ((GlassPalette) other).night == night
                && ((GlassPalette) other).sheet == sheet;
    }

    @Override public int hashCode() { return sheet; }
}
