package dev.kxki.keyapp.english;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Words this user has typed and what they typed next, kept only on the device.
 *
 * <p>Bounded: whatever was used longest ago makes room for new entries. The
 * caller decides what may be learned (never private mode or password fields).
 * Not thread-safe; owned by the suggestion thread.
 */
public final class PersonalLexicon {
    static final int MAX_WORDS = 2000;
    static final int MAX_CONTEXTS = 1200;
    static final int MAX_FOLLOWERS = 12;
    /** A word outside the dictionary may be a typo until it is typed again. */
    static final int TRUSTED_USES = 2;
    private static final int MAX_LENGTH = 32;

    /** Counts with the most recently used entry last. */
    private static final class Uses extends LinkedHashMap<String, Integer> {
        private final int limit;

        Uses(int limit) {
            this.limit = limit;
        }

        void add(String key, int count) {
            Integer known = remove(key);
            put(key, known == null ? count : known + count);
            if (size() > limit) remove(keySet().iterator().next());
        }
    }

    private final Uses words = new Uses(MAX_WORDS);
    private final Map<String, Uses> followers = new LinkedHashMap<>();
    private int total;
    private boolean changed;

    /** Records one use of {@code word}, typed after {@code previous} (or null). */
    public void learn(String previous, String word) {
        if (!isLearnable(word)) return;
        words.add(word, 1);
        total++;
        if (isLearnable(previous)) follow(previous, word, 1);
        changed = true;
    }

    private void follow(String previous, String word, int count) {
        Uses next = followers.remove(previous);
        if (next == null) next = new Uses(MAX_FOLLOWERS);
        next.add(word, count);
        followers.put(previous, next);
        if (followers.size() > MAX_CONTEXTS) {
            followers.remove(followers.keySet().iterator().next());
        }
    }

    public int count(String word) { return words.getOrDefault(word, 0); }

    /** Everything typed after {@code previous}, with counts. */
    Map<String, Integer> followersOf(String previous) {
        Uses next = previous == null ? null : followers.get(previous);
        return next == null ? Collections.emptyMap() : next;
    }

    Map<String, Integer> words() { return words; }

    int total() { return total; }

    public boolean isEmpty() { return words.isEmpty(); }

    /** Whether something was learned since the last {@link #load} or {@link #markSaved}. */
    public boolean isChanged() { return changed; }

    public void markSaved() { changed = false; }

    public void clear() {
        words.clear();
        followers.clear();
        total = 0;
        changed = true;
    }

    /** Replaces the content; lines that cannot be read are skipped. */
    public void load(Reader source) throws IOException {
        clear();
        BufferedReader reader = new BufferedReader(source);
        for (String line = reader.readLine(); line != null; line = reader.readLine()) {
            String[] fields = line.split("\t");
            int count = fields.length < 3 ? 0 : positive(fields[1]);
            if (count == 0 || !isLearnable(fields[2])) continue;
            if ("w".equals(fields[0])) {
                words.add(fields[2], count);
                total += count;
            } else if ("p".equals(fields[0]) && fields.length > 3 && isLearnable(fields[3])) {
                follow(fields[2], fields[3], count);
            }
        }
        changed = false;
    }

    /** Writes entries oldest first, so {@link #load} restores the same order. */
    public void save(Writer target) throws IOException {
        for (Map.Entry<String, Integer> word : words.entrySet()) {
            target.write("w\t" + word.getValue() + '\t' + word.getKey() + '\n');
        }
        for (Map.Entry<String, Uses> context : followers.entrySet()) {
            for (Map.Entry<String, Integer> next : context.getValue().entrySet()) {
                target.write("p\t" + next.getValue() + '\t' + context.getKey()
                        + '\t' + next.getKey() + '\n');
            }
        }
    }

    /** Letters with inner apostrophes or hyphens; no digits, links or symbols. */
    static boolean isLearnable(String word) {
        if (word == null || word.isEmpty() || word.length() > MAX_LENGTH) return false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            boolean inner = i > 0 && i < word.length() - 1;
            if (!Character.isLetter(c) && !(inner && KeyProximity.isMark(c))) return false;
        }
        return word.length() > 1 || word.equals("I") || word.equals("a");
    }

    private static int positive(String value) {
        try {
            return Math.max(0, Integer.parseInt(value));
        } catch (NumberFormatException damaged) {
            return 0;
        }
    }
}
