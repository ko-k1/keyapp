package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class KeyboardThemeTest {
    @Test public void fadeAlphaDecaysFromTheColorsOwnAlpha() {
        assertEquals(0x80, KeyboardTheme.fadeAlpha(0x80ffffff, 0f));
        assertEquals(0x40, KeyboardTheme.fadeAlpha(0x80ffffff, 0.5f));
        assertEquals(0, KeyboardTheme.fadeAlpha(0x80ffffff, 1f));
    }
}
