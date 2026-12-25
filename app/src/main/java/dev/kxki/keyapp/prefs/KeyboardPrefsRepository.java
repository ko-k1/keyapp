package dev.kxki.keyapp.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;
import android.view.WindowManager;

import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.KeyboardFrame;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.ResizeGeometry;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.keyboard.ThemeMode;

/**
 * SharedPreferences access for keyboard style, preview, privacy and frame.
 * Produces plain values ({@link KeyboardSettings}); it never depends on views.
 * Each setting names its key and default here once, for whoever reads it.
 */
public final class KeyboardPrefsRepository {
    public static final BooleanSetting MANUAL_PRIVATE =
            new BooleanSetting(PrefsKeys.MANUAL_PRIVATE, false);
    public static final BooleanSetting ONBOARDING_DONE =
            new BooleanSetting(PrefsKeys.ONBOARDING_DONE, false);
    /** Whether the user last typed Japanese in a field for prose. */
    public static final BooleanSetting LAST_JAPANESE =
            new BooleanSetting(PrefsKeys.LAST_JAPANESE, false);
    /** Whether a language model may choose among Mozc's conversions. */
    public static final BooleanSetting BETTER_SENTENCES =
            new BooleanSetting(PrefsKeys.BETTER_SENTENCES, true);

    public static final BooleanSetting ENGLISH_SUGGESTIONS =
            new BooleanSetting(PrefsKeys.ENGLISH_SUGGESTIONS, true);
    public static final BooleanSetting AUTO_CORRECT =
            new BooleanSetting(PrefsKeys.AUTO_CORRECT, false);
    public static final BooleanSetting AUTO_CAPS =
            new BooleanSetting(PrefsKeys.AUTO_CAPS, false);
    public static final BooleanSetting DOUBLE_TAP_CAPS_LOCK =
            new BooleanSetting(PrefsKeys.DOUBLE_TAP_CAPS_LOCK, true);
    public static final BooleanSetting DOUBLE_SPACE_PERIOD =
            new BooleanSetting(PrefsKeys.DOUBLE_SPACE_PERIOD, true);

    public static final BooleanSetting FLICK_PREVIEW =
            new BooleanSetting(PrefsKeys.FLICK_PREVIEW, true);
    public static final BooleanSetting HAPTICS =
            new BooleanSetting(PrefsKeys.HAPTIC_ENABLED, true);
    public static final BooleanSetting KEY_FADE =
            new BooleanSetting(PrefsKeys.KEY_FADE_ENABLED, true);

    public static final IntSetting KEY_GAP = new IntSetting(PrefsKeys.KEY_GAP,
            KeyboardSettings.DEFAULT_KEY_GAP_DP, 0, KeyboardSettings.MAX_KEY_GAP_DP);
    public static final IntSetting KEY_RADIUS = new IntSetting(PrefsKeys.KEY_RADIUS,
            KeyboardSettings.DEFAULT_KEY_RADIUS_DP, 0, KeyboardSettings.MAX_KEY_RADIUS_DP);
    public static final IntSetting KEY_TEXT_SCALE = new IntSetting(PrefsKeys.KEY_TEXT_SCALE,
            KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT,
            KeyboardSettings.MIN_TEXT_SCALE_PERCENT, KeyboardSettings.MAX_TEXT_SCALE_PERCENT);
    public static final IntSetting SPLIT_GAP = new IntSetting(PrefsKeys.SPLIT_GAP_PERCENT,
            SplitMode.DEFAULT_GAP_PERCENT, SplitMode.MIN_GAP_PERCENT, SplitMode.MAX_GAP_PERCENT);
    public static final IntSetting GLASS_TRANSPARENCY = new IntSetting(
            PrefsKeys.GLASS_TRANSPARENCY, GlassPalette.DEFAULT_TRANSPARENCY, 0, 100);

    private static final String HEIGHT = "keyboard_height_";
    private static final String WIDTH = "keyboard_width_";
    private static final String LEFT = "keyboard_left_";
    private static final String BOTTOM_GAP = "keyboard_bottom_gap_";

    private KeyboardPrefsRepository() {}

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PrefsKeys.PREFERENCES, Context.MODE_PRIVATE);
    }

    public static SplitMode splitMode(SharedPreferences preferences) {
        return SplitMode.fromPref(preferences.getString(PrefsKeys.SPLIT_MODE, null));
    }

    public static void setSplitMode(SharedPreferences preferences, SplitMode mode) {
        preferences.edit().putString(PrefsKeys.SPLIT_MODE, mode.prefValue).apply();
    }

    public static ThemeMode theme(SharedPreferences preferences) {
        return ThemeMode.fromPref(preferences.getString(PrefsKeys.THEME, null));
    }

    public static void setTheme(SharedPreferences preferences, ThemeMode theme) {
        preferences.edit().putString(PrefsKeys.THEME, theme.prefValue).apply();
    }

    /** The palette for the user's theme and transparency under the current system state. */
    public static GlassPalette palette(
            Context context, SharedPreferences preferences, boolean blurred) {
        return GlassPalette.of(theme(preferences).isNight(ThemeMode.isSystemNight(context)),
                GLASS_TRANSPARENCY.get(preferences), blurred);
    }

    /** Whether the system blurs behind windows now; it can change at any time. */
    public static boolean isBlurEnabled(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && context.getSystemService(WindowManager.class).isCrossWindowBlurEnabled();
    }

    public static KeyboardSettings loadSettings(SharedPreferences preferences) {
        return new KeyboardSettings(
                KEY_GAP.get(preferences),
                KEY_RADIUS.get(preferences),
                KEY_TEXT_SCALE.get(preferences),
                FLICK_PREVIEW.get(preferences),
                KEY_FADE.get(preferences),
                HAPTICS.get(preferences),
                DOUBLE_TAP_CAPS_LOCK.get(preferences),
                splitMode(preferences),
                SPLIT_GAP.get(preferences));
    }

    /** Portrait and landscape have a frame each. */
    public static ResizeGeometry.Frame loadFrame(Context context) {
        SharedPreferences preferences = prefs(context);
        ResizeGeometry.Frame initial = KeyboardFrame.DEFAULT;
        return new ResizeGeometry.Frame(
                preferences.getInt(key(WIDTH, context), initial.widthDp),
                preferences.getInt(key(HEIGHT, context), initial.heightDp),
                preferences.getInt(key(LEFT, context), initial.leftDp),
                preferences.getInt(key(BOTTOM_GAP, context), initial.bottomGapDp));
    }

    public static void saveFrame(Context context, ResizeGeometry.Frame frame) {
        prefs(context).edit()
                .putInt(key(WIDTH, context), frame.widthDp)
                .putInt(key(HEIGHT, context), frame.heightDp)
                .putInt(key(LEFT, context), frame.leftDp)
                .putInt(key(BOTTOM_GAP, context), frame.bottomGapDp)
                .apply();
    }

    private static String key(String prefix, Context context) {
        return prefix + (context.getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE ? "landscape" : "portrait");
    }
}
