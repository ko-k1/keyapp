package dev.kxki.keyapp.english;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure English typing helpers without Android dependencies.
 *
 * <p>Covers the small quality-of-life rules missing from the raw QWERTY panel:
 * double-tap shift for caps lock, double-space for period, auto-caps after
 * sentence enders, and long-press alternates for letters.
 */
public final class EnglishTextRules {
    /** Max gap between two spaces to convert to a period. */
    public static final long DOUBLE_SPACE_TIMEOUT_MS = 800;
    /** How many chars before the cursor auto-caps inspects. */
    public static final int AUTO_CAPS_LOOKBACK = 32;

    private static final Map<String, String> LONG_PRESS_ALTS = buildLongPressAlts();

    private EnglishTextRules() {}

    /** Sentence-ending punctuation that triggers auto-caps. */
    public static boolean isSentenceEnder(int codePoint) {
        return codePoint == '.' || codePoint == '?' || codePoint == '!';
    }

    /** Closing quotes/brackets that may sit between a sentence ender and the space. */
    static boolean isCloser(int codePoint) {
        switch (codePoint) {
            case '"':
            case '\'':
            case ')':
            case ']':
            case '}':
            case '\u2019': // ’
            case '\u201D': // ”
                return true;
            default:
                return false;
        }
    }

    private static boolean isHorizontalSpace(char value) {
        return value == ' ' || value == '\t' || value == '\u00A0';
    }

    /**
     * Whether the next Latin letter should be auto-capitalized given the text
     * before the cursor. True at empty input, after a newline, or after a
     * sentence ender (optionally closed by quotes/brackets) followed by
     * whitespace. "www." or "e.g." directly before the cursor stays lowercase.
     */
    public static boolean shouldAutoCapitalize(CharSequence beforeCursor) {
        if (beforeCursor == null || beforeCursor.length() == 0) return true;
        int index = beforeCursor.length() - 1;
        boolean sawSpace = false;
        while (index >= 0 && isHorizontalSpace(beforeCursor.charAt(index))) {
            sawSpace = true;
            index--;
        }
        // Only whitespace before the cursor: start of the field.
        if (index < 0) return true;
        if (beforeCursor.charAt(index) == '\n') return true;
        if (!sawSpace) return false;
        while (index >= 0 && isCloser(beforeCursor.charAt(index))) index--;
        return index >= 0 && isSentenceEnder(beforeCursor.charAt(index));
    }

    /**
     * Whether a second fast space should become a period: only right after a
     * word (letter/digit, optionally closed by a quote or bracket). Refuses at
     * the field start, after punctuation such as "," and after an existing
     * sentence end, so repeated spaces never stack periods.
     */
    public static boolean isDoubleSpace(
            long nowMs, long lastSpaceMs, CharSequence beforeCursor) {
        if (lastSpaceMs == Long.MIN_VALUE) return false;
        if (nowMs - lastSpaceMs > DOUBLE_SPACE_TIMEOUT_MS) return false;
        if (beforeCursor == null || beforeCursor.length() < 2) return false;
        int end = beforeCursor.length();
        if (beforeCursor.charAt(end - 1) != ' ') return false;
        char previous = beforeCursor.charAt(end - 2);
        return Character.isLetterOrDigit(previous) || isCloser(previous);
    }

    /** Long-press alternate for a QWERTY letter value, or null when none. */
    public static String longPressAlt(String value) {
        if (value == null || value.length() != 1) return null;
        return LONG_PRESS_ALTS.get(value.toLowerCase(java.util.Locale.ROOT));
    }

    public static Map<String, String> longPressAlts() {
        return LONG_PRESS_ALTS;
    }

    private static Map<String, String> buildLongPressAlts() {
        Map<String, String> map = new HashMap<>();
        String top = "qwertyuiop";
        String digits = "1234567890";
        for (int i = 0; i < top.length(); i++) {
            map.put(String.valueOf(top.charAt(i)), String.valueOf(digits.charAt(i)));
        }
        map.put("a", "@");
        map.put("s", "#");
        map.put("d", "$");
        map.put("f", "%");
        map.put("g", "&");
        map.put("h", "*");
        map.put("j", "-");
        map.put("k", "+");
        map.put("l", "/");
        map.put("z", "?");
        map.put("x", "!");
        map.put("c", "'");
        map.put("v", "\"");
        map.put("b", ":");
        map.put("n", ";");
        map.put("m", ",");
        return Collections.unmodifiableMap(map);
    }
}
