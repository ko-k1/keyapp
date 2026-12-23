package dev.kxki.keyapp.onboarding;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ScrollView;

import dev.kxki.keyapp.KeyboardResizeActivity;
import dev.kxki.keyapp.R;
import dev.kxki.keyapp.SettingsActivity;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.ui.Page;

/**
 * Three-step setup flow for general users: enable, select, try.
 *
 * <p>The previous experience dropped users into a settings page with no guidance;
 * Play reviewers and non-technical users could not enable the keyboard. This activity
 * shows live enablement state and deep-links each step, then marks onboarding done.
 */
public final class OnboardingActivity extends Activity {
    private Button enable;
    private Button select;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Page page = new Page(this);
        page.title(R.string.onboarding_title, R.string.onboarding_intro);

        page.card();
        enable = page.link(R.string.onboarding_enable, view ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        select = page.link(R.string.onboarding_select, view -> {
            InputMethodManager manager =
                    (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (manager != null) manager.showInputMethodPicker();
        });
        page.link(R.string.onboarding_try, view ->
                startActivity(new Intent(this, KeyboardResizeActivity.class)));

        page.button(R.string.onboarding_done, view -> {
            KeyboardPrefsRepository.setOnboardingDone(
                    KeyboardPrefsRepository.prefs(this), true);
            startActivity(new Intent(this, SettingsActivity.class));
            finish();
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true); // apps draw under the system bars since Android 15
        scroll.addView(page.view());
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        refreshSteps();
    }

    private void refreshSteps() {
        boolean enabled = ImeStatus.isEnabled(this);
        boolean selected = ImeStatus.isSelected(this);
        Page.setText(enable, R.string.onboarding_enable, getString(enabled
                ? R.string.onboarding_enabled_yes : R.string.onboarding_enabled_no));
        Page.setText(select, R.string.onboarding_select, getString(selected
                ? R.string.onboarding_selected_yes : R.string.onboarding_selected_no));
    }
}
