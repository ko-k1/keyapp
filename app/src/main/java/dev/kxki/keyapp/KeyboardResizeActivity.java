package dev.kxki.keyapp;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.kxki.keyapp.keyboard.GlassPalette;
import dev.kxki.keyapp.keyboard.GlassSheet;
import dev.kxki.keyapp.keyboard.KeyboardGeometry;
import dev.kxki.keyapp.keyboard.ResizeGeometry;
import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.ui.Page;

public final class KeyboardResizeActivity extends Activity {
    private KeyboardView keyboard;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true); // apps draw under the system bars since Android 15

        TextView instructions = new TextView(this, null, 0, R.style.Text);
        instructions.setText(R.string.resize_keyboard_instructions);
        instructions.setGravity(Gravity.CENTER);
        instructions.setPadding(dp(20), dp(20), dp(20), dp(16));
        root.addView(instructions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout preview = new FrameLayout(this);
        preview.setBackgroundResource(R.color.surface);

        keyboard = new KeyboardView(this);
        keyboard.setResizeMode(true);
        SharedPreferences preferences = KeyboardPrefsRepository.prefs(this);
        keyboard.setSettings(KeyboardPrefsRepository.loadSettings(preferences));
        GlassPalette palette = KeyboardPrefsRepository.palette(this, preferences, false);
        keyboard.setPalette(palette);
        keyboard.setBackground(new GlassSheet(palette, getResources().getDisplayMetrics().density));
        keyboard.setKeyboardFrame(KeyboardPrefsRepository.loadWidth(this),
                KeyboardPrefsRepository.loadHeight(this, 300),
                KeyboardPrefsRepository.loadLeft(this),
                KeyboardPrefsRepository.loadBottomGap(this));
        FrameLayout.LayoutParams keyboardLayout = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        preview.addView(keyboard, keyboardLayout);
        root.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setPadding(dp(12), dp(12), dp(12), dp(12));
        addControl(controls, Page.quiet(this, R.string.reset, view ->
                keyboard.setKeyboardFrame(screenWidthDp(this), 300, 0, 0)));
        addControl(controls, Page.quiet(this, R.string.cancel, view -> finish()));
        addControl(controls, Page.primary(this, R.string.save, view -> save()));
        root.addView(controls);
        setContentView(root);
    }

    private void addControl(LinearLayout controls, Button button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        params.setMargins(dp(4), 0, dp(4), 0);
        controls.addView(button, params);
    }

    private void save() {
        // Not the size on this screen, where the buttons take room from the keyboard.
        ResizeGeometry.Frame frame = keyboard.getWantedFrame();
        KeyboardPrefsRepository.saveFrame(this,
                frame.widthDp, frame.heightDp, frame.leftDp, frame.bottomGapDp);
        finish();
    }

    private static int screenWidthDp(Context context) {
        return KeyboardPrefsRepository.screenWidthDp(context);
    }

    private int dp(int value) {
        return KeyboardGeometry.dpToPx(value, getResources().getDisplayMetrics().density);
    }
}
