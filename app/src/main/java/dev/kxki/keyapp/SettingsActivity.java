package dev.kxki.keyapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Scanner;
import java.util.function.BiConsumer;

import dev.kxki.keyapp.english.EnglishSuggester;
import dev.kxki.keyapp.ime.ImeCandidate;
import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.GlassSheet;
import dev.kxki.keyapp.keyboard.KeyboardFrame;
import dev.kxki.keyapp.keyboard.KeyboardMode;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.keyboard.ThemeMode;
import dev.kxki.keyapp.onboarding.OnboardingActivity;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.prefs.PrefsKeys;
import dev.kxki.keyapp.ui.Page;

/**
 * Settings in sections: setup, privacy, Japanese, English, look, layout,
 * maintenance. The keyboard in the look section is a real one, so every choice
 * can be seen and felt at once.
 */
public final class SettingsActivity extends Activity {
    private static final int PREVIEW_HEIGHT_DP = 240;

    private Page page;
    private SharedPreferences preferences;
    private KeyboardView preview;
    // Held here: the preferences keep only a weak reference.
    private final SharedPreferences.OnSharedPreferenceChangeListener onPreference =
            (changed, key) -> updatePreview();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(PrefsKeys.PREFERENCES, MODE_PRIVATE);
        page = new Page(this);
        page.title(R.string.settings_title, R.string.settings_subtitle);

        page.section(R.string.section_setup);
        page.link(R.string.setup_keyboard, view ->
                startActivity(new Intent(this, OnboardingActivity.class)));
        page.link(R.string.open_keyboard_settings, view ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));

        page.section(R.string.section_privacy);
        addSwitch(R.string.always_private, KeyboardPrefsRepository.isManualPrivate(preferences),
                KeyboardPrefsRepository::setManualPrivate);

        page.section(R.string.section_japanese);
        page.toggle(R.string.better_sentences, R.string.better_sentences_summary,
                KeyboardPrefsRepository.betterSentencesEnabled(preferences), enabled ->
                        KeyboardPrefsRepository.setBetterSentencesEnabled(preferences, enabled));
        page.link(R.string.open_user_dictionary, view ->
                startActivity(new Intent(this, UserDictionaryActivity.class)));

        page.section(R.string.section_english);
        addSwitch(R.string.english_suggestions,
                KeyboardPrefsRepository.englishSuggestionsEnabled(preferences),
                KeyboardPrefsRepository::setEnglishSuggestionsEnabled);
        addSwitch(R.string.auto_correct, KeyboardPrefsRepository.autoCorrectEnabled(preferences),
                KeyboardPrefsRepository::setAutoCorrectEnabled);
        addSwitch(R.string.auto_caps, KeyboardPrefsRepository.autoCapsEnabled(preferences, false),
                KeyboardPrefsRepository::setAutoCapsEnabled);
        addSwitch(R.string.double_tap_caps_lock,
                KeyboardPrefsRepository.doubleTapCapsLockEnabled(preferences),
                KeyboardPrefsRepository::setDoubleTapCapsLockEnabled);
        addSwitch(R.string.double_space_period,
                KeyboardPrefsRepository.doubleSpacePeriodEnabled(preferences, true),
                KeyboardPrefsRepository::setDoubleSpacePeriodEnabled);

        page.section(R.string.section_appearance);
        page.row(createPreview());
        page.choice(R.string.theme, 0,
                new int[] {R.string.theme_system, R.string.theme_light, R.string.theme_dark},
                new ThemeMode[] {ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK},
                KeyboardPrefsRepository.theme(preferences),
                theme -> KeyboardPrefsRepository.setTheme(preferences, theme));
        addSlider(R.string.glass_transparency, R.string.value_percent,
                KeyboardPrefsRepository.GLASS_TRANSPARENCY_SETTING,
                GlassPalette.DEFAULT_TRANSPARENCY, 0, 100);
        if (!KeyboardPrefsRepository.isBlurEnabled(this)) page.info(R.string.glass_unavailable);
        addSlider(R.string.key_text_size, R.string.value_percent,
                KeyboardPrefsRepository.KEY_TEXT_SCALE_SETTING,
                KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT,
                KeyboardSettings.MIN_TEXT_SCALE_PERCENT,
                KeyboardSettings.MAX_TEXT_SCALE_PERCENT);
        addSlider(R.string.key_spacing, R.string.value_dp,
                KeyboardPrefsRepository.KEY_GAP_SETTING,
                KeyboardSettings.DEFAULT_KEY_GAP_DP, 0, KeyboardSettings.MAX_KEY_GAP_DP);
        addSlider(R.string.key_roundness, R.string.value_dp,
                KeyboardPrefsRepository.KEY_RADIUS_SETTING,
                KeyboardSettings.DEFAULT_KEY_RADIUS_DP, 0, KeyboardSettings.MAX_KEY_RADIUS_DP);
        addSwitch(R.string.show_flick_previews,
                KeyboardPrefsRepository.flickPreview(preferences, true),
                KeyboardPrefsRepository::setFlickPreview);
        addSwitch(R.string.haptic_feedback,
                KeyboardPrefsRepository.hapticEnabled(preferences, true),
                KeyboardPrefsRepository::setHapticEnabled);
        addSwitch(R.string.key_fade, KeyboardPrefsRepository.keyFadeEnabled(preferences, true),
                KeyboardPrefsRepository::setKeyFadeEnabled);

        page.section(R.string.section_layout);
        page.link(R.string.resize_keyboard, view ->
                startActivity(new Intent(this, KeyboardResizeActivity.class)));
        page.choice(R.string.split_keyboard, R.string.split_auto_hint,
                new int[] {R.string.split_off, R.string.split_auto, R.string.split_on},
                new SplitMode[] {SplitMode.OFF, SplitMode.AUTO, SplitMode.ON},
                KeyboardPrefsRepository.splitMode(preferences),
                mode -> KeyboardPrefsRepository.setSplitMode(preferences, mode));
        addSlider(R.string.split_gap, R.string.value_percent,
                KeyboardPrefsRepository.SPLIT_GAP_SETTING,
                SplitMode.DEFAULT_GAP_PERCENT, SplitMode.MIN_GAP_PERCENT,
                SplitMode.MAX_GAP_PERCENT);

        page.section(R.string.section_maintenance);
        page.link(R.string.open_source_notices, view -> showNotices());
        page.danger(R.string.clear_learning, view -> new AlertDialog.Builder(this)
                .setTitle(R.string.clear_learning_title)
                .setMessage(R.string.clear_learning_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (dialog, which) -> clearLearning(view))
                .show());

        TextView version = page.note(0);
        version.setText(versionName());
        version.append("\n");
        version.append(MozcEngine.bundledAssetStatus(this));
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, version.getLineHeight(), 0, 0);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true); // apps draw under the system bars since Android 15
        scroll.addView(page.view());
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        preferences.registerOnSharedPreferenceChangeListener(onPreference);
        updatePreview();
    }

    @Override protected void onStop() {
        preferences.unregisterOnSharedPreferenceChangeListener(onPreference);
        super.onStop();
    }

    /** Nothing listens to its keys: they move, vibrate and switch panels, but type nowhere. */
    private View createPreview() {
        preview = new KeyboardView(this);
        preview.setContentDescription(getString(R.string.keyboard_preview));
        preview.setKeyboardFrame(KeyboardFrame.UNBOUNDED, PREVIEW_HEIGHT_DP, 0, 0);
        preview.resetForInput(KeyboardMode.japaneseKana());
        preview.setCandidates(Arrays.asList(
                new ImeCandidate(0, "今日は", "", true), new ImeCandidate(1, "京は", "", false),
                new ImeCandidate(2, "きょうは", "", false)));
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundResource(R.drawable.preview_backdrop);
        backdrop.setPadding(0, Math.round(28 * density()), 0, 0);
        backdrop.addView(preview);
        return backdrop;
    }

    private void updatePreview() {
        GlassPalette palette = KeyboardPrefsRepository.palette(
                this, preferences, KeyboardPrefsRepository.isBlurEnabled(this));
        preview.setSettings(KeyboardPrefsRepository.loadSettings(preferences));
        preview.setPalette(palette);
        preview.setBackground(new GlassSheet(palette, density()));
        preview.setEngineState(true, KeyboardPrefsRepository.isManualPrivate(preferences));
    }

    private float density() { return getResources().getDisplayMetrics().density; }

    private void addSwitch(int label, boolean enabled,
            BiConsumer<SharedPreferences, Boolean> setter) {
        page.toggle(label, 0, enabled, checked -> setter.accept(preferences, checked));
    }

    private void addSlider(int label, int valueFormat, KeyboardPrefsRepository.IntSetting setting,
            int defaultValue, int minimum, int maximum) {
        page.slider(label, valueFormat, setting.get(preferences, defaultValue), minimum, maximum,
                value -> setting.set(preferences, value));
    }

    private String versionName() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return getString(R.string.app_name) + " " + info.versionName;
        } catch (Exception ignored) {
            return getString(R.string.app_name);
        }
    }

    private void clearLearning(View button) {
        button.setEnabled(false);
        new Thread(() -> {
            boolean english = EnglishSuggester.clearLearned(getApplicationContext());
            boolean japanese = MozcEngine.clearLearning(getApplicationContext());
            runOnUiThread(() -> {
                button.setEnabled(true);
                Toast.makeText(this,
                        english && japanese ? R.string.learning_cleared : R.string.mozc_unavailable,
                        Toast.LENGTH_SHORT).show();
            });
        }, "KeyApp-clear-learning").start();
    }

    private void showNotices() {
        try (InputStream input = getAssets().open("NOTICE.txt");
             Scanner scanner = new Scanner(input, "UTF-8").useDelimiter("\\A")) {
            String text = scanner.hasNext() ? scanner.next() : "";
            new AlertDialog.Builder(this)
                    .setTitle(R.string.open_source_notices)
                    .setMessage(text)
                    .setPositiveButton(R.string.close, null)
                    .show();
        } catch (IOException exception) {
            Toast.makeText(this, R.string.notices_unavailable, Toast.LENGTH_SHORT).show();
        }
    }
}
