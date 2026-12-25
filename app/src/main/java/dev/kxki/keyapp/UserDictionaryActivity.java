package dev.kxki.keyapp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;
import dev.kxki.keyapp.ui.Page;
import dev.kxki.keyapp.userdict.UserDictionaryEntry;
import dev.kxki.keyapp.userdict.UserDictionaryRepository;
import dev.kxki.keyapp.userdict.UserDictionaryRepository.Registration;

/**
 * Local-only user dictionary: register reading to word pairs, list, delete.
 *
 * <p>Entries are stored on this device only, merged into conversion candidates
 * by {@link JapaneseImeController}, and never leave the device. They are
 * suppressed while private mode is active.
 */
public final class UserDictionaryActivity extends Activity {
    public static final String EXTRA_READING = "reading";

    private SharedPreferences preferences;
    private Page page;
    private TextView count;
    private EditText readingInput;
    private EditText wordInput;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = KeyboardPrefsRepository.prefs(this);

        page = new Page(this);
        page.title(R.string.user_dictionary_title, R.string.user_dictionary_description);

        readingInput = page.field(R.string.reading_hint);
        String preset = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_READING);
        if (preset != null && !preset.isEmpty()) readingInput.setText(preset);
        wordInput = page.field(R.string.word_hint);
        page.button(R.string.register_word, view -> registerFromInputs());
        count = page.section(0);

        setContentView(page.view());
    }

    @Override protected void onResume() {
        super.onResume();
        reload();
    }

    private void registerFromInputs() {
        String reading = readingInput.getText().toString().trim();
        String word = wordInput.getText().toString().trim();
        Registration result = UserDictionaryRepository.add(preferences, reading, word);
        Toast.makeText(this, message(result), Toast.LENGTH_SHORT).show();
        if (result != Registration.ADDED) return;
        wordInput.setText("");
        reload();
    }

    private static int message(Registration result) {
        switch (result) {
            case ADDED: return R.string.word_registered;
            case EXISTS: return R.string.word_exists;
            case FULL: return R.string.dictionary_full;
            default: return R.string.invalid_entry;
        }
    }

    private void reload() {
        page.clearCard();
        List<UserDictionaryEntry> entries =
                new ArrayList<>(UserDictionaryRepository.loadAll(preferences));
        Collections.sort(entries, Comparator.comparing((UserDictionaryEntry entry) -> entry.reading)
                .thenComparing(entry -> entry.word));
        count.setText(getString(R.string.dictionary_count, entries.size(),
                UserDictionaryRepository.MAX_ENTRIES));
        if (entries.isEmpty()) {
            page.info(R.string.dictionary_empty);
            return;
        }
        for (UserDictionaryEntry entry : entries) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(this, null, 0, R.style.Row_Word);
            label.setText(entry.reading + " → " + entry.word);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button delete = new Button(this, null, 0, R.style.Row_Quiet);
            delete.setText(R.string.delete_word);
            delete.setContentDescription(getString(R.string.delete_word) + " " + label.getText());
            delete.setOnClickListener(view -> confirmDelete(entry));
            row.addView(delete);
            page.row(row);
        }
    }

    private void confirmDelete(UserDictionaryEntry entry) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_word_title)
                .setMessage(getString(R.string.delete_word_message, entry.reading, entry.word))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete_word, (dialog, which) -> {
                    boolean removed = UserDictionaryRepository.delete(preferences, entry);
                    Toast.makeText(this,
                            removed ? R.string.word_deleted : R.string.invalid_entry,
                            Toast.LENGTH_SHORT).show();
                    reload();
                })
                .show();
    }
}
