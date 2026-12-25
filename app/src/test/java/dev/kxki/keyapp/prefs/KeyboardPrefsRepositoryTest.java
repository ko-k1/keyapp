package dev.kxki.keyapp.prefs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import dev.kxki.keyapp.FakePreferences;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.SplitMode;

public final class KeyboardPrefsRepositoryTest {
    private final SharedPreferences preferences = new FakePreferences().proxy;

    @Test public void untouchedSettingsAreTheDefaults() {
        assertEquals(KeyboardSettings.defaults(), KeyboardPrefsRepository.loadSettings(preferences));
        assertFalse(KeyboardPrefsRepository.MANUAL_PRIVATE.get(preferences));
        assertFalse(KeyboardPrefsRepository.LAST_JAPANESE.get(preferences));
        assertFalse(KeyboardPrefsRepository.AUTO_CAPS.get(preferences));
        assertFalse(KeyboardPrefsRepository.AUTO_CORRECT.get(preferences));
        assertTrue(KeyboardPrefsRepository.ENGLISH_SUGGESTIONS.get(preferences));
        assertTrue(KeyboardPrefsRepository.DOUBLE_SPACE_PERIOD.get(preferences));
        assertTrue(KeyboardPrefsRepository.BETTER_SENTENCES.get(preferences));
    }

    /** An update must find what the user has chosen before it. */
    @Test public void settingsKeepTheirNames() {
        preferences.edit().putInt("key_gap", 7).putInt("key_radius", 3).putInt("key_text_scale", 120)
                .putInt("split_gap_percent", 30).putString("split_mode", "on")
                .putBoolean("flick_preview", false).putBoolean("key_fade_enabled", false)
                .putBoolean("haptic_enabled", false).putBoolean("double_tap_caps_lock", false)
                .apply();
        assertEquals(new KeyboardSettings(7, 3, 120, false, false, false, false, SplitMode.ON, 30),
                KeyboardPrefsRepository.loadSettings(preferences));
    }

    @Test public void numbersStayInTheirRange() {
        IntSetting gap = KeyboardPrefsRepository.SPLIT_GAP;
        gap.set(preferences, 1000);
        assertEquals(SplitMode.MAX_GAP_PERCENT, gap.get(preferences));
        preferences.edit().putInt("split_gap_percent", -5).apply();
        assertEquals(SplitMode.MIN_GAP_PERCENT, gap.get(preferences));
    }
}
