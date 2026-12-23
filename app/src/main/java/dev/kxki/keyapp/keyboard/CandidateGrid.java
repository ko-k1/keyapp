package dev.kxki.keyapp.keyboard;

/**
 * Places candidates of different lengths on a grid: each takes as many columns
 * as its text needs, and one that no longer fits starts the next row. Pure.
 */
public final class CandidateGrid {
    public final int columns;
    public final int rows;
    private final int[] row;
    private final int[] column;
    private final int[] span;

    private CandidateGrid(int columns, int rows, int[] row, int[] column, int[] span) {
        this.columns = columns;
        this.rows = rows;
        this.row = row;
        this.column = column;
        this.span = span;
    }

    /** @param widths room each candidate needs, in px */
    public static CandidateGrid of(float[] widths, int count, float totalWidth, float minColumn) {
        int columns = Math.max(1, (int) (totalWidth / Math.max(1f, minColumn)));
        float columnWidth = totalWidth / columns;
        int[] row = new int[count];
        int[] column = new int[count];
        int[] span = new int[count];
        int currentRow = 0;
        int next = 0;
        for (int i = 0; i < count; i++) {
            int needed = columnWidth <= 0 ? 1 : (int) Math.ceil(widths[i] / columnWidth);
            span[i] = KeyboardGeometry.clamp(needed, 1, columns);
            if (next + span[i] > columns) {
                if (i > 0) span[i - 1] += columns - next; // no hole at the end of a row
                currentRow++;
                next = 0;
            }
            row[i] = currentRow;
            column[i] = next;
            next += span[i];
        }
        return new CandidateGrid(columns, count == 0 ? 0 : currentRow + 1, row, column, span);
    }

    public int size() { return row.length; }

    public int row(int index) { return row[index]; }

    public int column(int index) { return column[index]; }

    public int span(int index) { return span[index]; }

    /** First candidate of {@code wantedRow} or a later one; {@link #size} past the end. */
    public int firstInRow(int wantedRow) {
        int low = 0;
        int high = row.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (row[middle] < wantedRow) low = middle + 1; else high = middle;
        }
        return low;
    }
}
