package dev.kxki.keyapp.prefs;

import android.content.SharedPreferences;

import dev.kxki.keyapp.keyboard.KeyboardGeometry;

/** A number within a range, with what it is until the user decides. */
public final class IntSetting {
    public final int minimum;
    public final int maximum;
    private final String key;
    private final int initial;

    IntSetting(String key, int initial, int minimum, int maximum) {
        this.key = key;
        this.initial = initial;
        this.minimum = minimum;
        this.maximum = maximum;
    }

    /** Within the range, whatever another version has stored. */
    public int get(SharedPreferences preferences) {
        return KeyboardGeometry.clamp(preferences.getInt(key, initial), minimum, maximum);
    }

    public void set(SharedPreferences preferences, int value) {
        preferences.edit()
                .putInt(key, KeyboardGeometry.clamp(value, minimum, maximum)).apply();
    }
}
