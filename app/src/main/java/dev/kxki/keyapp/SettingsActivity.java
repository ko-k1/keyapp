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
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.util.Scanner;
import java.util.function.BiConsumer;

import dev.kxki.keyapp.english.EnglishSuggester;
import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.KeyboardSettings;
import dev.kxki.keyapp.keyboard.SplitMode;
import dev.kxki.keyapp.keyboard.ThemeMode;
import dev.kxki.keyapp.onboarding.OnboardingActivity;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.prefs.PrefsKeys;

/** Settings in sections: setup, privacy, Japanese, English, dictionary, look, layout, maintenance. */
public final class SettingsActivity extends Activity {
    private LinearLayout root;
    private SharedPreferences preferences;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(PrefsKeys.PREFERENCES, MODE_PRIVATE);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 64, 48, 48);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText(R.string.settings_title);
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        root.addView(title);
        TextView status = new TextView(this);
        status.setText(MozcEngine.bundledAssetStatus(this));
        status.setGravity(Gravity.CENTER);
        root.addView(status);

        addSection(R.string.section_setup);
        addButton(R.string.setup_keyboard, view ->
                startActivity(new Intent(this, OnboardingActivity.class)));
        addButton(R.string.open_keyboard_settings, view ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));

        addSection(R.string.section_privacy);
        addSwitch(R.string.always_private, KeyboardPrefsRepository.isManualPrivate(preferences),
                KeyboardPrefsRepository::setManualPrivate);

        addSection(R.string.section_japanese);
        addSwitch(R.string.better_sentences,
                KeyboardPrefsRepository.betterSentencesEnabled(preferences),
                KeyboardPrefsRepository::setBetterSentencesEnabled);

        addSection(R.string.section_english);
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

        addSection(R.string.section_dictionary);
        addButton(R.string.open_user_dictionary, view ->
                startActivity(new Intent(this, UserDictionaryActivity.class)));

        addSection(R.string.section_appearance);
        addChoice(R.string.theme,
                new int[] {R.string.theme_system, R.string.theme_light, R.string.theme_dark},
                new ThemeMode[] {ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK},
                KeyboardPrefsRepository.theme(preferences), KeyboardPrefsRepository::setTheme);
        addSlider(R.string.glass_transparency, KeyboardPrefsRepository.GLASS_TRANSPARENCY_SETTING,
                GlassPalette.DEFAULT_TRANSPARENCY, 0, 100);
        if (!KeyboardPrefsRepository.isBlurEnabled(this)) {
            TextView solid = new TextView(this);
            solid.setText(R.string.glass_unavailable);
            root.addView(solid);
        }
        addSwitch(R.string.show_flick_previews,
                KeyboardPrefsRepository.flickPreview(preferences, true),
                KeyboardPrefsRepository::setFlickPreview);
        addSwitch(R.string.haptic_feedback,
                KeyboardPrefsRepository.hapticEnabled(preferences, true),
                KeyboardPrefsRepository::setHapticEnabled);
        addSwitch(R.string.key_fade, KeyboardPrefsRepository.keyFadeEnabled(preferences, true),
                KeyboardPrefsRepository::setKeyFadeEnabled);
        addSlider(R.string.key_text_size, KeyboardPrefsRepository.KEY_TEXT_SCALE_SETTING,
                KeyboardSettings.DEFAULT_TEXT_SCALE_PERCENT,
                KeyboardSettings.MIN_TEXT_SCALE_PERCENT,
                KeyboardSettings.MAX_TEXT_SCALE_PERCENT);
        addSlider(R.string.key_spacing, KeyboardPrefsRepository.KEY_GAP_SETTING,
                KeyboardSettings.DEFAULT_KEY_GAP_DP, 0, KeyboardSettings.MAX_KEY_GAP_DP);
        addSlider(R.string.key_roundness, KeyboardPrefsRepository.KEY_RADIUS_SETTING,
                KeyboardSettings.DEFAULT_KEY_RADIUS_DP, 0, KeyboardSettings.MAX_KEY_RADIUS_DP);

        addSection(R.string.section_layout);
        addChoice(R.string.split_keyboard,
                new int[] {R.string.split_off, R.string.split_auto, R.string.split_on},
                new SplitMode[] {SplitMode.OFF, SplitMode.AUTO, SplitMode.ON},
                KeyboardPrefsRepository.splitMode(preferences),
                KeyboardPrefsRepository::setSplitMode);
        addSlider(R.string.split_gap, KeyboardPrefsRepository.SPLIT_GAP_SETTING,
                SplitMode.DEFAULT_GAP_PERCENT, SplitMode.MIN_GAP_PERCENT,
                SplitMode.MAX_GAP_PERCENT);

        addSection(R.string.section_maintenance);
        addButton(R.string.resize_keyboard, view ->
                startActivity(new Intent(this, KeyboardResizeActivity.class)));
        addButton(R.string.clear_learning, view -> new AlertDialog.Builder(this)
                .setTitle(R.string.clear_learning_title)
                .setMessage(R.string.clear_learning_message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.clear, (dialog, which) -> clearLearning(view))
                .show());
        addButton(R.string.open_source_notices, view -> showNotices());

        TextView version = new TextView(this);
        version.setText(versionName());
        version.setGravity(Gravity.CENTER);
        version.setPadding(0, 24, 0, 0);
        root.addView(version);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true); // apps draw under the system bars since Android 15
        scroll.addView(root);
        setContentView(scroll);
    }

    private void addSection(int labelResource) {
        TextView section = new TextView(this);
        section.setText(labelResource);
        section.setTextSize(16);
        section.setPadding(0, 32, 0, 8);
        section.setGravity(Gravity.CENTER);
        root.addView(section);
    }

    private void addButton(int labelResource, View.OnClickListener onClick) {
        Button button = new Button(this);
        button.setText(labelResource);
        button.setOnClickListener(onClick);
        root.addView(button);
    }

    private void addSwitch(int labelResource, boolean enabled,
            BiConsumer<SharedPreferences, Boolean> setter) {
        Switch toggle = new Switch(this);
        toggle.setText(labelResource);
        toggle.setChecked(enabled);
        toggle.setOnCheckedChangeListener((button, checked) -> setter.accept(preferences, checked));
        root.addView(toggle);
    }

    private <T> void addChoice(int labelResource, int[] optionLabels, T[] values, T current,
            BiConsumer<SharedPreferences, T> setter) {
        TextView label = new TextView(this);
        label.setText(labelResource);
        root.addView(label);
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        for (int i = 0; i < values.length; i++) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setText(optionLabels[i]);
            T value = values[i];
            group.addView(option);
            if (value == current) group.check(option.getId());
            option.setOnCheckedChangeListener((button, checked) -> {
                if (checked) setter.accept(preferences, value);
            });
        }
        root.addView(group);
    }

    private void addSlider(int labelResource, KeyboardPrefsRepository.IntSetting setting,
            int defaultValue, int minimum, int maximum) {
        TextView label = new TextView(this);
        SeekBar slider = new SeekBar(this);
        slider.setMin(minimum);
        slider.setMax(maximum);
        slider.setProgress(setting.get(preferences, defaultValue));
        label.setText(getString(labelResource, slider.getProgress()));
        slider.setContentDescription(label.getText());
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                label.setText(getString(labelResource, value));
                seekBar.setContentDescription(label.getText());
                setting.set(preferences, value);
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        root.addView(label);
        root.addView(slider);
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
