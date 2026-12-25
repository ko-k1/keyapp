package dev.kxki.keyapp.prefs;

import android.content.SharedPreferences;

/** A choice between on and off, with what it is until the user decides. */
public final class BooleanSetting {
    private final String key;
    private final boolean initial;

    BooleanSetting(String key, boolean initial) {
        this.key = key;
        this.initial = initial;
    }

    public boolean get(SharedPreferences preferences) {
        return preferences.getBoolean(key, initial);
    }

    public void set(SharedPreferences preferences, boolean value) {
        preferences.edit().putBoolean(key, value).apply();
    }
}
