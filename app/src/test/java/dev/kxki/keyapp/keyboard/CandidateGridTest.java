package dev.kxki.keyapp.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public final class CandidateGridTest {
    private static CandidateGrid grid(float... widths) {
        return CandidateGrid.of(widths, widths.length, 600f, 100f);
    }

    @Test public void shortCandidatesShareARow() {
        CandidateGrid grid = grid(50, 50, 50, 50, 50, 50, 50);
        assertEquals(6, grid.columns);
        assertEquals(2, grid.rows);
        assertEquals(0, grid.row(5));
        assertEquals(1, grid.row(6));
        assertEquals(0, grid.column(6));
    }

    @Test public void longCandidatesTakeMoreColumns() {
        CandidateGrid grid = grid(150, 50, 350);
        assertEquals(2, grid.span(0));
        assertEquals(1, grid.row(2));
        assertEquals(4, grid.span(2));
        // The one before it fills the hole.
        assertEquals(4, grid.span(1));
    }

    @Test public void aCandidateWiderThanTheListStillFits() {
        CandidateGrid grid = grid(5000);
        assertEquals(6, grid.span(0));
        assertEquals(1, grid.rows);
    }

    @Test public void emptyAndTinyInputsAreSafe() {
        assertEquals(0, CandidateGrid.of(new float[0], 0, 600f, 100f).rows);
        assertEquals(1, CandidateGrid.of(new float[] {40f}, 1, 10f, 100f).columns);
        assertEquals(1, CandidateGrid.of(new float[] {40f}, 1, 0f, 0f).rows);
    }

    @Test public void cellsNeverOverlapAndRowsHaveNoHoles() {
        Random random = new Random(7);
        for (int round = 0; round < 200; round++) {
            float[] widths = new float[1 + random.nextInt(60)];
            for (int i = 0; i < widths.length; i++) widths[i] = random.nextInt(900);
            CandidateGrid grid = grid(widths);
            for (int i = 0; i < widths.length; i++) {
                int end = grid.column(i) + grid.span(i);
                assertTrue(end <= grid.columns);
                if (i + 1 == widths.length) break;
                if (grid.row(i + 1) == grid.row(i)) {
                    assertEquals(end, grid.column(i + 1));
                } else {
                    assertEquals(grid.row(i) + 1, grid.row(i + 1));
                    assertEquals(0, grid.column(i + 1));
                    assertEquals(grid.columns, end);
                }
            }
        }
    }

    @Test public void findsTheFirstCandidateOfARow() {
        CandidateGrid grid = grid(300, 300, 300, 300, 50);
        assertEquals(0, grid.firstInRow(0));
        assertEquals(2, grid.firstInRow(1));
        assertEquals(4, grid.firstInRow(2));
        assertEquals(5, grid.firstInRow(3));
    }
}
