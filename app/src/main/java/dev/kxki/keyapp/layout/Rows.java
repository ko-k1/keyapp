package dev.kxki.keyapp.layout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Row-building helpers shared by the panels. */
final class Rows {
    static final String DEFAULT_ENTER_QWERTY = "↵";
    static final String DEFAULT_ENTER_TWELVE_KEY = "return";

    private Rows() {}

    static String enterLabel(String requested, String fallback) {
        return requested == null || requested.isEmpty() ? fallback : requested;
    }

    /**
     * Bottom row with a space bar. In split mode the bar is duplicated so each
     * thumb has one; both halves keep five pitches like the letter rows.
     */
    static RowSpec spaceRow(boolean split, KeySpec left1, KeySpec left2,
            KeySpec right1, KeySpec right2) {
        if (split) {
            return RowSpec.of(left1, left2, KeySpec.key("space", " ", 3f),
                    KeySpec.key("space", " ", 3f), right1, right2).splitAt(3);
        }
        return RowSpec.of(left1, left2, KeySpec.key("space", " ", 4f), right1, right2);
    }

    static List<KeySpec> concat(KeySpec[]... groups) {
        List<KeySpec> out = new ArrayList<>();
        for (KeySpec[] group : groups) out.addAll(Arrays.asList(group));
        return out;
    }

    /**
     * 12-key pad rows: column 0 and 4 are function keys, 1-3 the pad itself.
     * Split mode keeps the 3x4 pad intact on the left (one thumb flicks every
     * kana, preserving muscle memory) and moves both function columns to the
     * right half's outer edge, in their original left-to-right order.
     */
    static List<RowSpec> twelveKey(KeySpec[][] grid, boolean split) {
        List<RowSpec> rows = new ArrayList<>(grid.length);
        for (KeySpec[] row : grid) {
            if (!split) {
                rows.add(RowSpec.of(row));
                continue;
            }
            rows.add(RowSpec.of(row[1], row[2], row[3], row[0], row[4])
                    .splitAt(3).rightOffset(1f));
        }
        return rows;
    }
}
