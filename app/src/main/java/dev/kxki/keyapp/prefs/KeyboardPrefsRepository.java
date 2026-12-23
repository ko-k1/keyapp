package dev.kxki.keyapp.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.view.WindowManager;

import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.keyboard.ThemeMode;

/**
 * SharedPreferences access for keyboard style, preview, privacy and frame.
 * Produces plain values ({@link KeyboardSettings}); it never depends on views.
 */
public final class KeyboardPrefsRepository {
    private static final String HEIGHT = "keyboard_height_";
    private static final String WIDTH = "keyboard_width_";
    private static final String LEFT = "keyboard_left_";
    private static final String BOTTOM_GAP = "keyboard_bottom_gap_";

    private KeyboardPrefsRepository() {}

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PrefsKeys.PREFERENCES, Context.MODE_PRIVATE);
    }

    public static boolean isManualPrivate(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.MANUAL_PRIVATE, false);
    }

    public static void setManualPrivate(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.MANUAL_PRIVATE, enabled).apply();
    }

    public static int keyGap(SharedPreferences preferences, int defValue) {
        return preferences.getInt(PrefsKeys.KEY_GAP, defValue);
    }

    public static int keyRadius(SharedPreferences preferences, int defValue) {
        return preferences.getInt(PrefsKeys.KEY_RADIUS, defValue);
    }

    public static boolean flickPreview(SharedPreferences preferences, boolean defValue) {
        return preferences.getBoolean(PrefsKeys.FLICK_PREVIEW, defValue);
    }

    public static void setFlickPreview(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.FLICK_PREVIEW, enabled).apply();
    }

    public static boolean hapticEnabled(SharedPreferences preferences, boolean defValue) {
        return preferences.getBoolean(PrefsKeys.HAPTIC_ENABLED, defValue);
    }

    public static void setHapticEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.HAPTIC_ENABLED, enabled).apply();
    }

    public static boolean keyFadeEnabled(SharedPreferences preferences, boolean defValue) {
        return preferences.getBoolean(PrefsKeys.KEY_FADE_ENABLED, defValue);
    }

    public static void setKeyFadeEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.KEY_FADE_ENABLED, enabled).apply();
    }

    public static boolean onboardingDone(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.ONBOARDING_DONE, false);
    }

    public static boolean autoCapsEnabled(SharedPreferences preferences, boolean defValue) {
        return preferences.getBoolean(PrefsKeys.AUTO_CAPS, defValue);
    }

    public static void setAutoCapsEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.AUTO_CAPS, enabled).apply();
    }

    public static boolean doubleSpacePeriodEnabled(SharedPreferences preferences, boolean defValue) {
        return preferences.getBoolean(PrefsKeys.DOUBLE_SPACE_PERIOD, defValue);
    }

    public static void setDoubleSpacePeriodEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.DOUBLE_SPACE_PERIOD, enabled).apply();
    }

    public static boolean doubleTapCapsLockEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.DOUBLE_TAP_CAPS_LOCK, true);
    }

    public static void setDoubleTapCapsLockEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.DOUBLE_TAP_CAPS_LOCK, enabled).apply();
    }

    public static void setOnboardingDone(SharedPreferences preferences, boolean done) {
        preferences.edit().putBoolean(PrefsKeys.ONBOARDING_DONE, done).apply();
    }

    public static void setKeyGap(SharedPreferences preferences, int value) {
        preferences.edit().putInt(PrefsKeys.KEY_GAP, value).apply();
    }

    public static void setKeyRadius(SharedPreferences preferences, int value) {
        preferences.edit().putInt(PrefsKeys.KEY_RADIUS, value).apply();
    }

    /** Typed int pref accessor so callers never touch raw keys. */
    public interface IntSetting {
        int get(SharedPreferences preferences, int defValue);
        void set(SharedPreferences preferences, int value);
    }

    public static final IntSetting KEY_GAP_SETTING = new IntSetting() {
        @Override public int get(SharedPreferences preferences, int defValue) {
            return keyGap(preferences, defValue);
        }
        @Override public void set(SharedPreferences preferences, int value) {
            setKeyGap(preferences, value);
        }
    };

    public static final IntSetting KEY_RADIUS_SETTING = new IntSetting() {
        @Override public int get(SharedPreferences preferences, int defValue) {
            return keyRadius(preferences, defValue);
        }
        @Override public void set(SharedPreferences preferences, int value) {
            setKeyRadius(preferences, value);
        }
    };

    public static final IntSetting KEY_TEXT_SCALE_SETTING = new IntSetting() {
        @Override public int get(SharedPreferences preferences, int defValue) {
            return preferences.getInt(PrefsKeys.KEY_TEXT_SCALE, defValue);
        }
        @Override public void set(SharedPreferences preferences, int value) {
            preferences.edit().putInt(PrefsKeys.KEY_TEXT_SCALE, value).apply();
        }
    };

    public static SplitMode splitMode(SharedPreferences preferences) {
        return SplitMode.fromPref(preferences.getString(PrefsKeys.SPLIT_MODE, null));
    }

    public static void setSplitMode(SharedPreferences preferences, SplitMode mode) {
        preferences.edit().putString(PrefsKeys.SPLIT_MODE, mode.prefValue).apply();
    }

    public static int splitGapPercent(SharedPreferences preferences) {
        return SplitMode.clampGapPercent(preferences.getInt(
                PrefsKeys.SPLIT_GAP_PERCENT, SplitMode.DEFAULT_GAP_PERCENT));
    }

    public static void setSplitGapPercent(SharedPreferences preferences, int percent) {
        preferences.edit().putInt(PrefsKeys.SPLIT_GAP_PERCENT,
                SplitMode.clampGapPercent(percent)).apply();
    }

    public static final IntSetting SPLIT_GAP_SETTING = new IntSetting() {
        @Override public int get(SharedPreferences preferences, int defValue) {
            return splitGapPercent(preferences);
        }
        @Override public void set(SharedPreferences preferences, int value) {
            setSplitGapPercent(preferences, value);
        }
    };

    public static ThemeMode theme(SharedPreferences preferences) {
        return ThemeMode.fromPref(preferences.getString(PrefsKeys.THEME, null));
    }

    public static void setTheme(SharedPreferences preferences, ThemeMode theme) {
        preferences.edit().putString(PrefsKeys.THEME, theme.prefValue).apply();
    }

    public static final IntSetting GLASS_TRANSPARENCY_SETTING = new IntSetting() {
        @Override public int get(SharedPreferences preferences, int defValue) {
            return preferences.getInt(PrefsKeys.GLASS_TRANSPARENCY, defValue);
        }
        @Override public void set(SharedPreferences preferences, int value) {
            preferences.edit().putInt(PrefsKeys.GLASS_TRANSPARENCY, value).apply();
        }
    };

    /** The palette for the user's theme and transparency under the current system state. */
    public static GlassPalette palette(
            Context context, SharedPreferences preferences, boolean blurred) {
        boolean systemNight = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return GlassPalette.of(theme(preferences).isNight(systemNight),
                GLASS_TRANSPARENCY_SETTING.get(preferences, GlassPalette.DEFAULT_TRANSPARENCY),
                blurred);
    }

    /** Whether the system blurs behind windows now; it can change at any time. */
    public static boolean isBlurEnabled(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && context.getSystemService(WindowManager.class).isCrossWindowBlurEnabled();
    }

    public static boolean englishSuggestionsEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.ENGLISH_SUGGESTIONS, true);
    }

    public static void setEnglishSuggestionsEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.ENGLISH_SUGGESTIONS, enabled).apply();
    }

    public static boolean autoCorrectEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.AUTO_CORRECT, false);
    }

    public static void setAutoCorrectEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.AUTO_CORRECT, enabled).apply();
    }

    /** Whether a language model may choose among Mozc's conversions. */
    public static boolean betterSentencesEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.BETTER_SENTENCES, true);
    }

    public static void setBetterSentencesEnabled(SharedPreferences preferences, boolean enabled) {
        preferences.edit().putBoolean(PrefsKeys.BETTER_SENTENCES, enabled).apply();
    }

    public static boolean lastJapanese(SharedPreferences preferences) {
        return preferences.getBoolean(PrefsKeys.LAST_JAPANESE, false);
    }

    public static void setLastJapanese(SharedPreferences preferences, boolean japanese) {
        if (lastJapanese(preferences) == japanese) return;
        preferences.edit().putBoolean(PrefsKeys.LAST_JAPANESE, japanese).apply();
    }

    public static KeyboardSettings loadSettings(SharedPreferences preferences) {
        return new KeyboardSettings(
                keyGap(preferences, KeyboardSettings.DEFAULT_KEY_GAP_DP),
                keyRadius(preferences, KeyboardSettings.DEFAULT_KEY_RADIUS_DP),
                KEY_TEXT_SCALE_SETTING.get(
                        preferences, KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT),
                flickPreview(preferences, true),
                keyFadeEnabled(preferences, true),
                hapticEnabled(preferences, true),
                doubleTapCapsLockEnabled(preferences),
                splitMode(preferences),
                splitGapPercent(preferences));
    }

    public static int loadHeight(Context context, int defValue) {
        return prefs(context).getInt(key(HEIGHT, context), defValue);
    }

    public static int loadWidth(Context context) {
        return prefs(context).getInt(key(WIDTH, context), screenWidthDp(context));
    }

    public static int loadLeft(Context context) {
        return prefs(context).getInt(key(LEFT, context), 0);
    }

    public static int loadBottomGap(Context context) {
        return prefs(context).getInt(key(BOTTOM_GAP, context), 0);
    }

    public static void saveFrame(Context context, int widthDp, int heightDp, int leftDp, int gapDp) {
        prefs(context).edit()
                .putInt(key(WIDTH, context), widthDp)
                .putInt(key(HEIGHT, context), heightDp)
                .putInt(key(LEFT, context), leftDp)
                .putInt(key(BOTTOM_GAP, context), gapDp)
                .apply();
    }

    public static String key(String prefix, Context context) {
        return prefix + (context.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE ? "landscape" : "portrait");
    }

    public static int screenWidthDp(Context context) {
        return Math.round(context.getResources().getDisplayMetrics().widthPixels
                / context.getResources().getDisplayMetrics().density);
    }
}
