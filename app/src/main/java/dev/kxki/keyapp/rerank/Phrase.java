package dev.kxki.keyapp.rerank;

import org.mozc.android.inputmethod.japanese.protobuf.ProtoCandidateWindow.CandidateWord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * One phrase of a conversion with what may stand in its place, Mozc's own
 * choice first.
 *
 * <p>Mozc offers much that a language model has no say in: emoji, other
 * brackets and digits, half-width kana, words for a similar reading. Those are
 * left out, they stay in Mozc's list for the user to pick.
 */
public final class Phrase {
    /** Limits of native/ranker.c. */
    static final int MAX_OPTIONS = 10;
    static final int MAX_LENGTH = 47;

    /** Plain kana is always possible and seldom meant when Mozc prefers something else. */
    private static final int HIRAGANA_COST = 2000;
    private static final int KATAKANA_COST = 3000;

    public final String reading;
    /** Whether the options were compared with the words of the user. */
    public final boolean isChecked;
    private final List<String> options;
    private final List<Integer> costs;

    private Phrase(String reading, boolean isChecked, List<String> options, List<Integer> costs) {
        this.reading = reading;
        this.isChecked = isChecked;
        this.options = options;
        this.costs = costs;
    }

    /** @return null when Mozc's choice is empty or too long to be judged */
    public static Phrase of(String reading, String mozcs, List<CandidateWord> candidates) {
        if (mozcs.isEmpty() || length(mozcs) > MAX_LENGTH) return null;
        List<String> options = new ArrayList<>(MAX_OPTIONS);
        List<Integer> costs = new ArrayList<>(MAX_OPTIONS);
        options.add(mozcs);
        costs.add(0);
        String signs = signs(mozcs);
        String katakana = katakana(reading);
        for (CandidateWord candidate : candidates) {
            if (options.size() == MAX_OPTIONS) break;
            String value = candidate.getValue();
            if (value.isEmpty() || length(value) > MAX_LENGTH || options.contains(value)
                    || !reading.startsWith(candidate.getKey()) || !isSpelledAs(reading, value)
                    || !signs(value).equals(signs)) {
                continue;
            }
            options.add(value);
            costs.add(value.equals(reading) ? HIRAGANA_COST
                    : value.equals(katakana) ? KATAKANA_COST : 0);
        }
        return new Phrase(reading, false, options, costs);
    }

    /**
     * A word of the user is not replaced by one they never used, however much
     * more common that is: think of names. Between words of theirs the model
     * may choose.
     *
     * @param users what the user typed before or registered for this reading
     */
    public Phrase checked(Set<String> users) {
        if (!users.contains(mozcs())) return new Phrase(reading, true, options, costs);
        List<String> kept = new ArrayList<>(options.size());
        List<Integer> keptCosts = new ArrayList<>(options.size());
        for (int i = 0; i < options.size(); i++) {
            if (!users.contains(options.get(i))) continue;
            kept.add(options.get(i));
            keptCosts.add(costs.get(i));
        }
        return new Phrase(reading, true, kept, keptCosts);
    }

    public String mozcs() { return options.get(0); }

    public String option(int index) { return options.get(index); }

    public int size() { return options.size(); }

    int cost(int index) { return costs.get(index); }

    public static String text(List<Phrase> phrases, int[] choice) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < phrases.size(); i++) {
            text.append(phrases.get(i).option(choice == null ? 0 : choice[i]));
        }
        return text.toString();
    }

    /** Everything but kanji, kana and letters: where that differs it is Mozc's to decide. */
    static String signs(String text) {
        StringBuilder signs = new StringBuilder();
        text.codePoints().filter(character -> !isWriting(character)).forEach(signs::appendCodePoint);
        return signs.toString();
    }

    private static boolean isWriting(int c) {
        if (c >= 0x3041 && c <= 0x30FF) return c != '・';
        if (c == '々' || c == '〆') return true;
        if (c == '〇') return false;
        if (Character.isIdeographic(c)) return true;
        return Character.isLetter(c) && (c < 0x3000 || c >= 0xFF21 && c <= 0xFF5A);
    }

    /**
     * Mozc also offers words for a similar reading, "ですが" for "ですか", and names
     * the reading of the stem only. The kana around it have to be those typed.
     */
    static boolean isSpelledAs(String reading, String value) {
        String text = hiragana(value);
        int start = 0;
        while (start < text.length() && isHiragana(text.charAt(start))) start++;
        int end = text.length();
        while (end > 0 && isHiragana(text.charAt(end - 1))) end--;
        if (start == text.length()) return text.equals(reading);
        return reading.startsWith(text.substring(0, start)) && reading.endsWith(text.substring(end));
    }

    private static boolean isHiragana(char c) { return c >= 0x3041 && c <= 0x3094 || c == 'ー'; }

    /** ヵ and ヶ stay: they stand for か and が. */
    private static String hiragana(String text) {
        StringBuilder result = new StringBuilder(text);
        for (int i = 0; i < result.length(); i++) {
            char c = result.charAt(i);
            if (c >= 0x30A1 && c <= 0x30F4) result.setCharAt(i, (char) (c - 0x60));
        }
        return result.toString();
    }

    static String katakana(String text) {
        StringBuilder result = new StringBuilder(text);
        for (int i = 0; i < result.length(); i++) {
            char c = result.charAt(i);
            if (c >= 0x3041 && c <= 0x3096) result.setCharAt(i, (char) (c + 0x60));
        }
        return result.toString();
    }

    private static int length(String text) { return text.codePointCount(0, text.length()); }

    static List<Integer> characters(String text) {
        List<Integer> result = new ArrayList<>(text.length());
        text.codePoints().forEach(result::add);
        return Collections.unmodifiableList(result);
    }
}
