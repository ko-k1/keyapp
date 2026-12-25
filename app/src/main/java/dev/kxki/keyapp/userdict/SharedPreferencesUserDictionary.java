package dev.kxki.keyapp.userdict;

import android.content.Context;
import android.content.SharedPreferences;

import dev.kxki.keyapp.prefs.KeyboardPrefsRepository;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/** SharedPreferences-backed {@link UserDictionaryProvider}. */
public final class SharedPreferencesUserDictionary implements UserDictionaryProvider {
    private final SharedPreferences preferences;
    /** Entries are looked up on every key; parse them only after a change. */
    private Set<String> parsedFrom;
    private List<UserDictionaryEntry> parsed = Collections.emptyList();

    public SharedPreferencesUserDictionary(Context context) {
        this.preferences = KeyboardPrefsRepository.prefs(context.getApplicationContext());
    }

    @Override public synchronized List<UserDictionaryEntry> entries() {
        // Preferences replace the set object on every write, so identity is a version.
        Set<String> stored = preferences.getStringSet(
                UserDictionaryRepository.KEY_ENTRIES, Collections.emptySet());
        if (stored != parsedFrom) {
            parsed = Collections.unmodifiableList(UserDictionaryRepository.loadAll(preferences));
            parsedFrom = stored;
        }
        return parsed;
    }

    @Override public boolean add(String reading, String word) {
        return UserDictionaryRepository.add(preferences, reading, word)
                == UserDictionaryRepository.Registration.ADDED;
    }
}
