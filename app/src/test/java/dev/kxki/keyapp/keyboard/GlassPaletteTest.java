package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Glass must stay readable whatever app is behind it. */
public final class GlassPaletteTest {
    /** WCAG AA for text, and for large text and icons. */
    private static final double TEXT = 4.5;
    private static final double LARGE = 3.0;
    private static final int[] BACKDROPS = {0xff000000, 0xffffffff, 0xff808080, 0xffff0000,
            0xff00ff00, 0xff0000ff, 0xffffff00};

    @Test public void textIsReadableOverAnyAppAtFullTransparency() {
        for (boolean night : new boolean[] {false, true}) {
            GlassPalette palette = GlassPalette.of(night, 100, true);
            for (int backdrop : BACKDROPS) {
                int sheet = over(palette.sheet, backdrop);
                int bar = over(palette.sheetSheen, sheet);
                check("bar text", palette.label, bar, TEXT);
                check("bar icon", palette.secondary, bar, TEXT);
                check("private mode", palette.privateAccent, bar, TEXT);
                check("notice", palette.warning, bar, TEXT);
                check("list text", palette.label, sheet, TEXT);
                check("annotation", palette.secondary, sheet, TEXT);
                int pill = over(palette.pill, sheet);
                check("highlighted text", palette.label, pill, TEXT);
                check("highlighted annotation", palette.secondary, pill, TEXT);
                check("letter key", palette.label, over(palette.key, sheet), TEXT);
                check("function key", palette.label, over(palette.functionKey, sheet), TEXT);
                check("return key", palette.actionLabel, over(palette.actionKey, sheet), TEXT);
                check("locked shift", palette.activeLabel, over(palette.activeKey, sheet), TEXT);
            }
        }
    }

    @Test public void aPressedKeyKeepsItsLabel() {
        for (boolean night : new boolean[] {false, true}) {
            GlassPalette palette = GlassPalette.of(night, 100, true);
            for (int backdrop : BACKDROPS) {
                int key = over(palette.key, over(palette.sheet, backdrop));
                int pressed = over(palette.pressed, over(palette.glow, key));
                check("pressed key", palette.label, pressed, LARGE);
            }
        }
    }

    @Test public void withoutBlurNothingShowsThrough() {
        assertEquals(0xff, KeyboardTheme.alpha(GlassPalette.of(true, 100, false).sheet));
        assertEquals(0xff, KeyboardTheme.alpha(GlassPalette.of(false, 100, false).sheet));
    }

    @Test public void transparencyThinsTheTint() {
        int solid = KeyboardTheme.alpha(GlassPalette.of(true, 0, true).sheet);
        int half = KeyboardTheme.alpha(GlassPalette.of(true, 50, true).sheet);
        int clear = KeyboardTheme.alpha(GlassPalette.of(true, 100, true).sheet);
        assertTrue(solid > half && half > clear);
        assertEquals(clear, KeyboardTheme.alpha(GlassPalette.of(true, 900, true).sheet));
    }

    @Test public void equalPalettesNeedNoRedraw() {
        assertEquals(GlassPalette.of(true, 40, true), GlassPalette.of(true, 40, true));
        assertNotEquals(GlassPalette.of(true, 40, true), GlassPalette.of(true, 60, true));
        assertNotEquals(GlassPalette.of(true, 40, true), GlassPalette.of(false, 40, true));
    }

    @Test public void themeModeFollowsTheSystemUnlessChosen() {
        assertTrue(ThemeMode.fromPref(null).isNight(true));
        assertTrue(!ThemeMode.fromPref("unknown").isNight(false));
        assertTrue(ThemeMode.fromPref("dark").isNight(false));
        assertTrue(!ThemeMode.fromPref("light").isNight(true));
    }

    private static void check(String what, int text, int background, double minimum) {
        double contrast = contrast(over(text, background), background);
        assertTrue(what + " on #" + Integer.toHexString(background) + ": " + contrast,
                contrast >= minimum);
    }

    /** {@code top} laid over an opaque {@code bottom}. */
    private static int over(int top, int bottom) {
        float share = KeyboardTheme.alpha(top) / 255f;
        int out = 0xff;
        for (int shift = 16; shift >= 0; shift -= 8) {
            out = out << 8 | Math.round(channel(top, shift) * share
                    + channel(bottom, shift) * (1f - share));
        }
        return out;
    }

    private static int channel(int color, int shift) {
        return color >> shift & 0xff;
    }

    private static double contrast(int first, int second) {
        double a = luminance(first);
        double b = luminance(second);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * linear(channel(color, 16)) + 0.7152 * linear(channel(color, 8))
                + 0.0722 * linear(channel(color, 0));
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }
}
