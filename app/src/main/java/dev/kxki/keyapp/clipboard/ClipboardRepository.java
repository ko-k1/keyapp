package dev.kxki.keyapp.clipboard;

import android.content.SharedPreferences;

import dev.kxki.keyapp.ClipboardLogic;

import java.util.List;
import java.util.Map;

/** Persists clipboard history; merge/normalize rules stay in {@link ClipboardLogic}. */
public final class ClipboardRepository {
    private static final String CLIPBOARD_COUNT = "clipboard_count";
    private static final String CLIPBOARD_ITEM = "clipboard_item_";
    private static final String CLIPBOARD_TIME = "clipboard_time_";
    /** Time stamp of the system clip that must stay out of the history. */
    private static final String IGNORED_CLIP = "clipboard_ignored";

    private ClipboardRepository() {}

    /**
     * @param times gets the time of copying of each text; {@code now} for clips
     *              that an older version stored without one
     */
    static void loadInto(List<String> out, Map<String, Long> times,
            SharedPreferences preferences, long now) {
        int count = Math.min(preferences.getInt(CLIPBOARD_COUNT, 0), ClipboardLogic.MAX_HISTORY);
        for (int i = 0; i < count; i++) {
            String value = preferences.getString(CLIPBOARD_ITEM + i, "");
            String normalized = ClipboardLogic.normalizeText(value);
            if (normalized == null) continue;
            if (out.contains(normalized)) continue;
            out.add(normalized);
            times.put(normalized, preferences.getLong(CLIPBOARD_TIME + i, now));
        }
    }

    static long ignoredClip(SharedPreferences preferences) {
        return preferences.getLong(IGNORED_CLIP, 0);
    }

    static void setIgnoredClip(SharedPreferences preferences, long time) {
        preferences.edit().putLong(IGNORED_CLIP, time).apply();
    }

    static void save(List<String> history, Map<String, Long> times, SharedPreferences preferences) {
        int previous = preferences.getInt(CLIPBOARD_COUNT, 0);
        SharedPreferences.Editor editor =
                preferences.edit().putInt(CLIPBOARD_COUNT, history.size());
        for (int i = 0; i < history.size(); i++) {
            editor.putString(CLIPBOARD_ITEM + i, history.get(i));
            editor.putLong(CLIPBOARD_TIME + i, times.get(history.get(i)));
        }
        for (int i = history.size(); i < previous; i++) {
            editor.remove(CLIPBOARD_ITEM + i).remove(CLIPBOARD_TIME + i);
        }
        editor.apply();
    }
}
