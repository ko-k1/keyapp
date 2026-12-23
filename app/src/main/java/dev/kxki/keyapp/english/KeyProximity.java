package dev.kxki.keyapp.english;

/**
 * How surprising each kind of typo is, in log-probability units (nats): 0 is
 * certain, and every added unit makes a reading about 2.7 times less likely.
 * Hitting a neighbouring key is far likelier than hitting a distant one.
 */
final class KeyProximity {
    private static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    /** Keys are taller than wide, so slipping to another row is a longer way. */
    private static final float ROW_DISTANCE = 1.3f;
    private static final float NEIGHBOR_DISTANCE = 1.75f;

    /** An apostrophe or hyphen the typist skipped: "dont", "email". */
    static final float SKIPPED_MARK = 0.5f;
    static final float SKIPPED_LETTER = 4.6f;
    static final float SKIPPED_DOUBLE = 3.2f;
    static final float EXTRA_LETTER = 5.0f;
    static final float EXTRA_DOUBLE = 3.4f;
    static final float SWAPPED = 3.8f;
    /** A last letter nobody meant: the word was already over. */
    static final float EXTRA_AT_END = 2.5f;
    /** Spelling by ear: "definately", "seperate". */
    private static final float MIXED_VOWELS = 4.8f;
    private static final float DISTANT_KEY = 7.5f;
    /** The first letter is rarely wrong. */
    static final float FIRST_LETTER = 1.5f;

    private static final float[][] SUBSTITUTION = new float[26][26];

    static {
        for (int a = 0; a < 26; a++) {
            for (int b = 0; b < 26; b++) {
                char typed = (char) ('a' + a);
                char meant = (char) ('a' + b);
                float distance = distance(typed, meant);
                SUBSTITUTION[a][b] = distance <= NEIGHBOR_DISTANCE ? 2.6f + 1.2f * distance
                        : isVowel(typed) && isVowel(meant) ? MIXED_VOWELS : DISTANT_KEY;
            }
        }
    }

    private KeyProximity() {}

    /** Cost of having typed {@code typed} when {@code meant} was intended. */
    static float substitution(char typed, char meant) {
        if (!isLetter(typed) || !isLetter(meant)) return DISTANT_KEY;
        return SUBSTITUTION[typed - 'a'][meant - 'a'];
    }

    static boolean areNeighbors(char first, char second) {
        return isLetter(first) && isLetter(second) && first != second
                && distance(first, second) <= NEIGHBOR_DISTANCE;
    }

    static boolean isMark(char value) { return value == '\'' || value == '-'; }

    private static boolean isVowel(char value) { return "aeiou".indexOf(value) >= 0; }

    private static boolean isLetter(char value) { return value >= 'a' && value <= 'z'; }

    /** Distance between key centers in key widths of the QWERTY panel. */
    private static float distance(char first, char second) {
        float[] a = center(first);
        float[] b = center(second);
        return (float) Math.hypot(a[0] - b[0], (a[1] - b[1]) * ROW_DISTANCE);
    }

    private static float[] center(char letter) {
        for (int row = 0; row < ROWS.length; row++) {
            int column = ROWS[row].indexOf(letter);
            if (column < 0) continue;
            // Rows below the first hold nine keys; the third starts after shift.
            float keys = row == 0 ? 10f : 9f;
            return new float[] {(column + (row == 2 ? 1.5f : 0.5f)) / keys * 10f, row};
        }
        throw new IllegalArgumentException("Not a letter key: " + letter);
    }
}
