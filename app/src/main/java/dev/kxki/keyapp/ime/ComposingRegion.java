package dev.kxki.keyapp.ime;

/**
 * Main-thread mirror of the composing text in the editor. Selection reports
 * arrive late and mostly echo our own edits; this tells the user's taps and
 * the app's own changes apart from them. Positions are UTF-16 units.
 */
public final class ComposingRegion {
    /** What a selection report means for the composition. */
    public enum Change {
        NONE,
        /** The cursor is outside, or the app took the text away: the engine must forget it. */
        LEFT,
        /** The user put the cursor to {@link #cursor} inside the text. */
        CURSOR
    }

    private String text = "";
    private int cursor;
    /** The editor has reported the region of this composition. */
    private boolean reported;
    /** The editor has confirmed text and cursor, so any other cursor is not an echo. */
    private boolean settled;

    public boolean isActive() { return !text.isEmpty(); }

    public int cursor() { return cursor; }

    public int cursorInCodePoints() { return text.codePointCount(0, cursor); }

    /**
     * The engine wants {@code next} composed, or nothing if it is empty.
     *
     * @return false when the editor shows exactly that already
     */
    public boolean show(String next, int nextCursor) {
        if (text.isEmpty()) reported = settled = false;
        boolean samePlace = next.length() == text.length() && nextCursor == cursor;
        if (settled && samePlace && next.equals(text)) return false;
        settled &= samePlace; // an unchanged region is not reported again
        text = next;
        cursor = nextCursor;
        return true;
    }

    public void end() { text = ""; }

    /**
     * Takes a report of the editor's selection and composing region.
     *
     * @param moved whether something else than our edits moved the cursor
     */
    public Change onReport(boolean moved, int start, int end, int regionStart, int regionEnd) {
        if (!isActive()) return Change.NONE;
        if (regionStart < 0) {
            settled = false;
            // The report may be older than the composition, or the editor may never
            // report one. Only a region that was there can have been taken away.
            return moved && reported ? Change.LEFT : Change.NONE;
        }
        reported = true;
        if (start < regionStart || end > regionEnd) return Change.LEFT;
        if (start != end || regionEnd - regionStart != text.length()) return Change.NONE;
        int position = start - regionStart;
        if (position == cursor) {
            settled = true;
            return Change.NONE;
        }
        if (!moved || !settled) return Change.NONE;
        cursor = position;
        return Change.CURSOR;
    }
}
