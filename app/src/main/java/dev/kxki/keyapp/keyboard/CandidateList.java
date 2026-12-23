package dev.kxki.keyapp.keyboard;

import android.graphics.RectF;

import dev.kxki.keyapp.ime.ImeCandidate;

import java.util.Collections;
import java.util.List;

/**
 * The candidates that the strip has no room for, on a scrolling grid over the
 * keys. Only the scroll position changes, so a list can still fold away after
 * the bar got new candidates.
 */
final class CandidateList {
    static final CandidateList EMPTY =
            new CandidateList(Collections.emptyList(), 0, new float[0], new RectF(), 1f, 1f, 0f);
    /** Rows over which a candidate appears while the list opens. */
    private static final float FEATHER_ROWS = 1.7f;
    /** The right column follows the left one by this many rows. */
    private static final float WAVE_ROWS = 0.7f;

    /** Index in the bar of the first candidate of the list. */
    final int first;
    final float top;
    final float bottom;
    final float rowHeight;
    final float maxScroll;
    private final float left;
    private final float width;
    private final float[] textWidths;
    private final CandidateGrid grid;
    private List<ImeCandidate> items;
    private float scroll;

    /**
     * @param items      all candidates of the bar
     * @param textWidths measured widths, by index in {@code items}
     * @param padding    space around a text in its cell
     */
    CandidateList(List<ImeCandidate> items, int first, float[] textWidths, RectF area,
            float rowHeight, float minColumn, float padding) {
        this.items = items;
        this.first = first;
        this.rowHeight = rowHeight;
        left = area.left;
        top = area.top;
        bottom = area.bottom;
        width = Math.max(1f, area.width());
        int count = items.size() - first;
        this.textWidths = new float[count];
        float[] needs = new float[count];
        for (int i = 0; i < count; i++) {
            this.textWidths[i] = textWidths[first + i];
            needs[i] = textWidths[first + i] + padding;
        }
        grid = CandidateGrid.of(needs, count, width, minColumn);
        maxScroll = Math.max(0f, grid.rows * rowHeight - (bottom - top));
    }

    boolean isEmpty() { return grid.size() == 0; }

    int end() { return items.size(); }

    ImeCandidate item(int index) { return items.get(index); }

    /** Same words with another one focused. */
    void setItems(List<ImeCandidate> sameWords) { items = sameWords; }

    float textWidth(int index) { return textWidths[index - first]; }

    float scroll() { return scroll; }

    void scrollTo(float position) { scroll = KeyboardGeometry.clamp(position, 0f, maxScroll); }

    void reveal(int index) {
        float rowTop = grid.row(index - first) * rowHeight;
        scroll = CandidateStrip.reveal(scroll, bottom - top, rowTop, rowTop + rowHeight, maxScroll);
    }

    int firstVisible() { return first + grid.firstInRow((int) (scroll / rowHeight)); }

    void cellRect(int index, RectF out) {
        float column = width / grid.columns;
        int cell = index - first;
        float cellLeft = left + grid.column(cell) * column;
        float cellTop = top + grid.row(cell) * rowHeight - scroll;
        out.set(cellLeft, cellTop, cellLeft + grid.span(cell) * column, cellTop + rowHeight);
    }

    /** Lower edge of the part that is out when the list is open by {@code fraction}. */
    float edge(float fraction) {
        return top + fraction * (bottom - top + (FEATHER_ROWS + WAVE_ROWS) * rowHeight);
    }

    /** How much of the candidate in {@code cell} is there, 0 to 1: rows follow the edge. */
    float presence(RectF cell, float fraction) {
        if (fraction >= 1f) return 1f;
        float wave = WAVE_ROWS * rowHeight * (cell.left - left) / width;
        return KeyboardGeometry.clamp((edge(fraction) - Math.max(top, cell.top) - wave)
                / (FEATHER_ROWS * rowHeight), 0f, 1f);
    }

    /** Index of the candidate at this point, or -1. */
    int indexAt(float x, float y, RectF cell) {
        if (y < top || y >= bottom) return -1;
        for (int i = firstVisible(); i < end(); i++) {
            cellRect(i, cell);
            if (cell.top > y) break;
            if (cell.contains(x, y)) return i;
        }
        return -1;
    }
}
