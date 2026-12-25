package dev.kxki.keyapp.keyboard;

import android.content.Context;
import android.content.res.Configuration;

/** Which appearance the keyboard uses. */
public enum ThemeMode {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    public final String prefValue;

    ThemeMode(String prefValue) { this.prefValue = prefValue; }

    public static ThemeMode fromPref(String value) {
        for (ThemeMode mode : values()) if (mode.prefValue.equals(value)) return mode;
        return SYSTEM;
    }

    public static boolean isSystemNight(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    public boolean isNight(boolean systemNight) {
        return this == SYSTEM ? systemNight : this == DARK;
    }
}
