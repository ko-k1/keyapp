package dev.kxki.keyapp.layout;

/**
 * Declarative key inside a {@link RowSpec}: what it shows, what it sends, and
 * how much room it takes. Geometry is computed later by
 * {@link dev.kxki.keyapp.keyboard.KeyPlacer}, so panels stay pure data.
 */
public final class KeySpec {
    public final String label;
    public final String value;
    /** Relative width; 1 is one standard key. */
    public final float weight;
    /** Number of rows this key covers downward (the slots below must be spacers). */
    public final int rowSpan;
    /** Spacers reserve room but emit no key (e.g. under a two-row key). */
    public final boolean spacer;

    private KeySpec(String label, String value, float weight, int rowSpan, boolean spacer) {
        this.label = label == null ? "" : label;
        this.value = value == null ? "" : value;
        this.weight = weight > 0 ? weight : 1f;
        this.rowSpan = Math.max(1, rowSpan);
        this.spacer = spacer;
    }

    public static KeySpec key(String label, String value) {
        return new KeySpec(label, value, 1f, 1, false);
    }

    public static KeySpec key(String label, String value, float weight) {
        return new KeySpec(label, value, weight, 1, false);
    }

    /** Visible but inert key (no value): keeps the grid even without a dead action. */
    public static KeySpec blank() {
        return new KeySpec("", "", 1f, 1, false);
    }

    public static KeySpec spacer() {
        return new KeySpec("", "", 1f, 1, true);
    }

    public KeySpec spanRows(int rows) {
        return new KeySpec(label, value, weight, rows, spacer);
    }

    public KeySpec withWeight(float newWeight) {
        return new KeySpec(label, value, newWeight, rowSpan, spacer);
    }

    /** Single-character keys whose value equals the label (letters, digits, kana). */
    public static KeySpec[] chars(String text) {
        KeySpec[] keys = new KeySpec[text.codePointCount(0, text.length())];
        int index = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            String value = new String(Character.toChars(codePoint));
            keys[index++] = key(value, value);
            offset += Character.charCount(codePoint);
        }
        return keys;
    }
}
