package dev.kxki.keyapp.keyboard;

/** Which appearance the keyboard uses. */
public enum ThemeMode {
    SYSTEM("system"), LIGHT("light"), DARK("dark");

    public final String prefValue;

    ThemeMode(String prefValue) { this.prefValue = prefValue; }

    public static ThemeMode fromPref(String value) {
        for (ThemeMode mode : values()) if (mode.prefValue.equals(value)) return mode;
        return SYSTEM;
    }

    public boolean isNight(boolean systemNight) {
        return this == SYSTEM ? systemNight : this == DARK;
    }
}
