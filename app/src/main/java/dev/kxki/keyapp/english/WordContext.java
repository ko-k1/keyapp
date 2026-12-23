package dev.kxki.keyapp.english;

/**
 * The word being typed and the one or two words before it, read from the text
 * in front of the cursor. Pure, so every boundary rule is unit-testable.
 */
public final class WordContext {
    /** Nothing sensible can be suggested here (inside links, codes, numbers...). */
    public static final WordContext NONE = new WordContext(null, null, null);
    /** Stands for "the start of a sentence" in {@link #newer}. */
    public static final String SENTENCE_START = "";

    /** Letters typed so far, empty between words, or null for {@link #NONE}. */
    public final String typed;
    /** The word before, {@link #SENTENCE_START}, or null when unknown. */
    public final String newer;
    public final String older;

    private WordContext(String typed, String newer, String older) {
        this.typed = typed;
        this.newer = newer;
        this.older = older;
    }

    public static WordContext before(CharSequence text) {
        int end = text.length();
        int start = wordStart(text, end);
        if (start > 0 && !canPrecedeWord(text.charAt(start - 1))) return NONE;
        String typed = text.subSequence(start, end).toString();
        int previousEnd = skipSpaces(text, start);
        String newer = wordEndingAt(text, previousEnd);
        String older = newer == null || newer.isEmpty() ? null
                : wordEndingAt(text, skipSpaces(text, previousEnd - newer.length()));
        return new WordContext(typed, newer, older);
    }

    /** Latin letters only: kana and kanji around an English word are not part of it. */
    static boolean isWordLetter(char value) {
        return value < 0x250 && Character.isLetter(value);
    }

    static boolean isApostrophe(char value) { return value == '\'' || value == '\u2019'; }

    /** Start of the letters (with inner apostrophes) that end at {@code end}. */
    private static int wordStart(CharSequence text, int end) {
        int start = end;
        while (start > 0 && (isWordLetter(text.charAt(start - 1))
                || start < end && isApostrophe(text.charAt(start - 1)))) {
            start--;
        }
        // A quote in front of a word opens a quotation; "don't" keeps its own.
        while (start < end && isApostrophe(text.charAt(start))) start++;
        // "don'" is a word in progress too.
        if (start == end && end > 1 && isApostrophe(text.charAt(end - 1))
                && isWordLetter(text.charAt(end - 2))) {
            return wordStart(text, end - 1);
        }
        return start;
    }

    private static boolean canPrecedeWord(char value) {
        return Character.isWhitespace(value) || "\"([{\u201c\u2018\u2014-'".indexOf(value) >= 0
                || value >= 0x2e80; // Japanese text needs no space before a word
    }

    private static int skipSpaces(CharSequence text, int end) {
        int at = end;
        while (at > 0 && text.charAt(at - 1) != '\n'
                && Character.isWhitespace(text.charAt(at - 1))) {
            at--;
        }
        return at;
    }

    private static String wordEndingAt(CharSequence text, int end) {
        if (end == 0 || text.charAt(end - 1) == '\n') return SENTENCE_START;
        int at = end;
        while (at > 0 && EnglishTextRules.isCloser(text.charAt(at - 1))) at--;
        if (at > 0 && EnglishTextRules.isSentenceEnder(text.charAt(at - 1))) return SENTENCE_START;
        int start = wordStart(text, end);
        if (start == end || start > 0 && !canPrecedeWord(text.charAt(start - 1))) return null;
        return text.subSequence(start, end).toString();
    }
}
